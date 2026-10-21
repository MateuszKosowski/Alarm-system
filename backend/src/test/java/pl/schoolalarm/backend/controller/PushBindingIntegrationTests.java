package pl.schoolalarm.backend.controller;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.repository.PushBindingRepository;
import pl.schoolalarm.backend.repository.PushEndpointRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.security.PushBindingSecrets;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real PostgreSQL and authenticated HTTP; delivery is disabled and the provider is never contacted. */
@SpringBootTest(properties={"alarm.pushy.secret-api-key=test-only-binding-provider-key",
        "alarm.push-outbox.enabled=false","alarm.push-api.endpoint-device-limit=10000","alarm.push-api.endpoint-ip-limit=10000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class PushBindingIntegrationTests {
    private static final String ROUTE="/api/devices/me/push-endpoint";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceApiTokenService tokens;
    @Autowired PushBindingSecrets secrets;
    @Autowired PushBindingRepository bindings;
    @Autowired PushEndpointRepository endpoints;
    @Autowired JsonMapper json;
    private UUID school;

    @BeforeEach void fixtures() {
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).containsIgnoringCase("test");
        school=jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id",UUID.class,"Binding test "+UUID.randomUUID());
    }

    @Test void aNewUnclaimedRouteIsPendingAndItsNonceNeverAppearsInHttpOrStoredPlaintext() throws Exception {
        Installation owner=installation(); String token=tokens.generate(); UUID request=UUID.randomUUID();
        MvcResult result=initiate(owner,token,request);
        JsonNode response=json.readTree(result.getResponse().getContentAsString());
        assertThat(response.get("active").booleanValue()).isFalse();
        assertThat(response.get("status").asString()).isEqualTo("PENDING");
        assertThat(response.get("requestId").asString()).isEqualTo(request.toString());
        assertThat(response.size()).isEqualTo(6);
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(activeCount(owner.id())).isZero();
        var stored=bindings.find(owner.id(),request,false).orElseThrow();
        String nonce=nonce(owner,request);
        assertThat(nonce).matches("[A-Za-z0-9_-]{43}");
        assertThat(stored.encryptedNonce()).doesNotContain(nonce,owner.bearer(),token);
        assertThat(stored.nonceHash()).isEqualTo(PushBindingSecrets.hash(nonce));
        assertThat(stored.toString()).doesNotContain(nonce,token,stored.encryptedNonce());
        assertThat(result.getResponse().getContentAsString()).doesNotContain(nonce,token,owner.bearer());
        confirm(owner,request,nonce).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        assertThat(activeCount(owner.id())).isEqualTo(1);
    }

    @Test void aLegacyClientMayOnlyKeepAnAlreadyActiveRouteOwnedByItsAuthenticatedInstallation() throws Exception {
        Installation owner=installation(); String token=tokens.generate();
        mvc.perform(put(ROUTE).header("Authorization",owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PUSH_VERIFICATION_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE device_id=?",Integer.class,owner.id())).isZero();
        existingEndpoint(owner,token);
        mvc.perform(put(ROUTE).header("Authorization",owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test void retriesOfTheSameRequestReuseTheSameProofAndDoNotSpendAdditionalBucketTokens() throws Exception {
        Installation owner=installation();String token=tokens.generate();UUID request=UUID.randomUUID();
        String first=initiate(owner,token,request).getResponse().getContentAsString();
        String nonce=nonce(owner,request);
        for (int index=0;index<5;index++) assertThat(initiate(owner,token,request).getResponse().getContentAsString()).isEqualTo(first);
        assertThat(nonce(owner,request)).isEqualTo(nonce);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE device_id=?",Integer.class,owner.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT available_tokens FROM push_binding_rate_limits WHERE token_hash=?",Integer.class,PushBindingSecrets.hash(token))).isEqualTo(2);
        mvc.perform(put(ROUTE).header("Authorization",owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",tokens.generate(),"requestId",request))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test void knowingTheRoutingTokenOrAnotherInstallationsProofCannotTakeOverItsRoute() throws Exception {
        Installation old=installation();Installation replacement=installation();Installation stranger=installation();
        String token=tokens.generate();UUID endpoint=existingEndpoint(old,token);UUID request=UUID.randomUUID();
        initiate(replacement,token,request);String proof=nonce(replacement,request);
        assertThat(oldAccess(old.id())).isTrue();
        assertThat(endpointOwner(endpoint)).isEqualTo(old.id());
        confirm(replacement,request,"A".repeat(43)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        confirm(stranger,request,proof).andExpect(status().isBadRequest());
        confirm(replacement,UUID.randomUUID(),proof).andExpect(status().isBadRequest());
        mvc.perform(post(ROUTE+"/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("requestId",request,"nonce",proof)))).andExpect(status().isUnauthorized());
        assertThat(oldAccess(old.id())).isTrue();assertThat(activeCount(old.id())).isEqualTo(1);
        assertThat(activeCount(replacement.id())).isZero();
    }

    @Test void validProofTransfersOnlyTheRouteAndDoesNotRestoreAnOldTeacherRoleOrSchool() throws Exception {
        UUID oldSchool=jdbc.queryForObject("INSERT INTO schools(name) VALUES ('Old binding school') RETURNING id",UUID.class);
        UUID person=jdbc.queryForObject("INSERT INTO persons(school_id,first_name,last_name) VALUES (?,'Jan','Testowy') RETURNING id",UUID.class,oldSchool);
        String oldBearer=tokens.generate();
        UUID oldId=jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash,person_id) VALUES (?,1,2,?,?) RETURNING id",UUID.class,oldSchool,tokens.hash(oldBearer),person);
        Installation old=new Installation(oldId,oldBearer);
        Installation replacement=installation();Installation unrelated=installation();
        String token=tokens.generate();UUID oldEndpoint=existingEndpoint(old,token);
        UUID otherOldRoute=existingEndpointInactive(old,tokens.generate());
        existingEndpoint(unrelated,tokens.generate());
        UUID pending=enqueue(oldEndpoint,"PENDING");UUID processing=enqueue(oldEndpoint,"PROCESSING");
        UUID request=UUID.randomUUID();initiate(replacement,token,request);String proof=nonce(replacement,request);
        confirm(replacement,request,proof).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(oldAccess(old.id())).isFalse();assertThat(oldAccess(unrelated.id())).isTrue();
        assertThat(activeCount(old.id())).isZero();assertThat(activeCount(replacement.id())).isEqualTo(1);
        assertThat(endpointOwner(oldEndpoint)).isEqualTo(old.id());
        assertThat(jdbc.queryForObject("SELECT released_for_reassignment FROM push_endpoints WHERE id=?",Boolean.class,otherOldRoute)).isTrue();
        assertThat(jdbc.queryForList("SELECT status FROM notification_outbox WHERE id IN (?,?)",String.class,pending,processing)).containsOnly("SKIPPED");
        assertThat(jdbc.queryForObject("SELECT school_id FROM devices WHERE id=?",UUID.class,replacement.id())).isEqualTo(school);
        assertThat(jdbc.queryForObject("SELECT r.code FROM devices d JOIN roles r ON r.id=d.role_id WHERE d.id=?",String.class,replacement.id())).isEqualTo("STUDENT");
        assertThat(jdbc.queryForObject("SELECT person_id FROM devices WHERE id=?",UUID.class,replacement.id())).isNull();
        mvc.perform(get("/api/devices/me").header("Authorization",old.auth())).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT encrypted_nonce FROM push_binding_challenges WHERE device_id=? AND request_id=?",String.class,replacement.id(),request)).isNull();
    }

    @Test void aLostConfirmationResponseIsRecoverableWithoutRevokingTheNewOwnerOrCreatingAnotherEndpoint() throws Exception {
        Installation old=installation();Installation replacement=installation();String token=tokens.generate();existingEndpoint(old,token);
        UUID request=UUID.randomUUID();initiate(replacement,token,request);String proof=nonce(replacement,request);
        confirm(replacement,request,proof).andExpect(status().isOk());
        UUID endpoint=jdbc.queryForObject("SELECT id FROM push_endpoints WHERE device_id=? AND active",UUID.class,replacement.id());
        confirm(replacement,request,proof).andExpect(status().isOk());
        initiate(replacement,token,request);
        assertThat(oldAccess(replacement.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT id FROM push_endpoints WHERE device_id=? AND active",UUID.class,replacement.id())).isEqualTo(endpoint);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_endpoints WHERE device_id=?",Integer.class,replacement.id())).isEqualTo(1);
    }

    @Test void expiredAndChangedRoutesNeverRevokeThePreviousOwner() throws Exception {
        Installation old=installation();Installation replacement=installation();String token=tokens.generate();UUID endpoint=existingEndpoint(old,token);
        UUID expired=UUID.randomUUID();initiate(replacement,token,expired);String proof=nonce(replacement,expired);
        jdbc.update("UPDATE push_binding_challenges SET created_at=clock_timestamp()-interval '3 minutes',expires_at=clock_timestamp()-interval '1 minute' WHERE device_id=? AND request_id=?",replacement.id(),expired);
        confirm(replacement,expired,proof).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("PUSH_REGISTRATION_EXPIRED"));
        mvc.perform(put(ROUTE).header("Authorization",replacement.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token,"requestId",expired))))
                .andExpect(status().isGone());
        UUID changed=UUID.randomUUID();initiate(replacement,token,changed);String second=nonce(replacement,changed);
        endpoints.setActive(endpoint,false);endpoints.setActive(endpoint,true);
        confirm(replacement,changed,second).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PUSH_REGISTRATION_CONFLICT"));
        assertThat(oldAccess(old.id())).isTrue();assertThat(activeCount(old.id())).isEqualTo(1);
    }

    @Test void aSuccessfulTransferRejectsOtherPendingProofsForThatToken() throws Exception {
        Installation old=installation();Installation first=installation();Installation second=installation();String token=tokens.generate();existingEndpoint(old,token);
        UUID one=UUID.randomUUID(),two=UUID.randomUUID();initiate(first,token,one);initiate(second,token,two);
        String firstProof=nonce(first,one),secondProof=nonce(second,two);
        confirm(first,one,firstProof).andExpect(status().isOk());
        confirm(second,two,secondProof).andExpect(status().isConflict());
        assertThat(oldAccess(first.id())).isTrue();assertThat(oldAccess(second.id())).isTrue();
        assertThat(activeCount(first.id())).isEqualTo(1);assertThat(activeCount(second.id())).isZero();
        assertThat(bindings.find(second.id(),two,false).orElseThrow().encryptedNonce()).isNull();
    }

    @Test void disablingNotificationsInvalidatesAnOutstandingProof() throws Exception {
        Installation owner=installation();String token=tokens.generate();UUID request=UUID.randomUUID();initiate(owner,token,request);String proof=nonce(owner,request);
        mvc.perform(delete(ROUTE).header("Authorization",owner.auth())).andExpect(status().isNoContent());
        confirm(owner,request,proof).andExpect(status().isConflict());
        assertThat(activeCount(owner.id())).isZero();
    }

    @Test void tokenScopedQuotaCannotBeResetByCreatingAnotherMembershipAndRefillsOneWholeTokenAtATime() throws Exception {
        String token=tokens.generate();String hash=PushBindingSecrets.hash(token);
        for (int index=0;index<3;index++) initiate(installation(),token,UUID.randomUUID());
        Installation extra=installation();UUID request=UUID.randomUUID();
        mvc.perform(put(ROUTE).header("Authorization",extra.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token,"requestId",request))))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        jdbc.update("UPDATE push_binding_rate_limits SET refilled_at=clock_timestamp()-interval '90 seconds' WHERE token_hash=?",hash);
        initiate(extra,token,request);
        assertThat(jdbc.queryForObject("SELECT available_tokens FROM push_binding_rate_limits WHERE token_hash=?",Integer.class,hash)).isZero();
        double remaining=jdbc.queryForObject("SELECT extract(epoch FROM clock_timestamp()-refilled_at) FROM push_binding_rate_limits WHERE token_hash=?",Double.class,hash);
        assertThat(remaining).isBetween(29.0,35.0);
        mvc.perform(put(ROUTE).header("Authorization",installation().auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token,"requestId",UUID.randomUUID()))))
                .andExpect(status().isTooManyRequests());
    }

    @Test void noPendingChallengesMeansNoWakeDeadlineAndCleanupRemovesExpiredSecrets() throws Exception {
        assertThat(bindings.nextWakeDelay()).isEmpty();
        Installation owner=installation();String token=tokens.generate();UUID request=UUID.randomUUID();initiate(owner,token,request);
        assertThat(bindings.nextWakeDelay()).isPresent();
        jdbc.update("UPDATE push_binding_challenges SET created_at=clock_timestamp()-interval '3 minutes',expires_at=clock_timestamp()-interval '1 minute' WHERE device_id=?",owner.id());
        bindings.recoverExpiredJobs(10);
        assertThat(bindings.find(owner.id(),request,false).orElseThrow().status()).isEqualTo("EXPIRED");
        assertThat(bindings.find(owner.id(),request,false).orElseThrow().encryptedNonce()).isNull();
        assertThat(bindings.nextWakeDelay()).isEmpty();
    }

    private Installation installation() {
        String bearer=tokens.generate();
        UUID id=jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,1,1,?) RETURNING id",UUID.class,school,tokens.hash(bearer));
        return new Installation(id,bearer);
    }
    private UUID existingEndpoint(Installation owner,String token) {
        return jdbc.queryForObject("INSERT INTO push_endpoints(device_id,provider_id,token) SELECT ?,id,? FROM push_providers WHERE name='PUSHY' RETURNING id",UUID.class,owner.id(),token);
    }
    private UUID existingEndpointInactive(Installation owner,String token) {
        return jdbc.queryForObject("INSERT INTO push_endpoints(device_id,provider_id,token,active) SELECT ?,id,?,FALSE FROM push_providers WHERE name='PUSHY' RETURNING id",UUID.class,owner.id(),token);
    }
    private UUID enqueue(UUID endpoint,String state) {
        return jdbc.queryForObject("""
                INSERT INTO notification_outbox(push_endpoint_id,event_type,message,request_id,status,expires_at,locked_until,lock_token)
                VALUES (?,'TEST','Test',?,?,clock_timestamp()+interval '2 minutes',
                    CASE WHEN ?='PROCESSING' THEN clock_timestamp()+interval '30 seconds' ELSE NULL END,
                    CASE WHEN ?='PROCESSING' THEN gen_random_uuid() ELSE NULL END) RETURNING id
                """,UUID.class,endpoint,UUID.randomUUID(),state,state,state);
    }
    private MvcResult initiate(Installation owner,String token,UUID request) throws Exception {
        return mvc.perform(put(ROUTE).header("Authorization",owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token",token,"requestId",request))))
                .andExpect(status().isOk()).andReturn();
    }
    private org.springframework.test.web.servlet.ResultActions confirm(Installation owner,UUID request,String proof) throws Exception {
        return mvc.perform(post(ROUTE+"/confirm").header("Authorization",owner.auth()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("requestId",request,"nonce",proof))));
    }
    private String nonce(Installation owner,UUID request) {
        var stored=bindings.find(owner.id(),request,false).orElseThrow();
        return secrets.decrypt(owner.id(),request,stored.tokenHash(),stored.encryptedNonce());
    }
    private long activeCount(UUID device) { return jdbc.queryForObject("SELECT count(*) FROM push_endpoints WHERE device_id=? AND active",Long.class,device); }
    private boolean oldAccess(UUID device) { return jdbc.queryForObject("SELECT api_token_hash IS NOT NULL FROM devices WHERE id=?",Boolean.class,device); }
    private UUID endpointOwner(UUID endpoint) { return jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE id=?",UUID.class,endpoint); }
    private record Installation(UUID id,String bearer) { String auth() { return "Bearer "+bearer; } }
}
