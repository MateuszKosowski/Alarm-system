package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushySendResult;
import pl.schoolalarm.backend.repository.PushBindingRepository;
import pl.schoolalarm.backend.repository.PushEndpointRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.security.PushBindingSecrets;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Committed durable jobs, real database leases, threads, and a provider test double. */
@SpringBootTest(properties={"alarm.pushy.secret-api-key=test-only-binding-provider-key","alarm.push-outbox.enabled=false"})
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class PushBindingWorkerIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired PushBindingService service;
    @Autowired PushBindingRepository bindings;
    @Autowired PushEndpointRepository endpoints;
    @Autowired DeviceApiTokenService tokens;
    @Autowired PushBindingSecrets secrets;
    @Autowired PlatformTransactionManager transactions;
    @Autowired AdminDeletionService deletion;
    private UUID school;
    private String schoolName;
    private final List<String> tokenHashes=new ArrayList<>();

    @BeforeEach void fixtures() {
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).containsIgnoringCase("test");
        schoolName="Binding worker test "+UUID.randomUUID();
        school=jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id",UUID.class,schoolName);
    }

    @AfterEach void cleanupOwnedFixtures() {
        if (school!=null) deletion.deleteSchool(school,schoolName,"binding-test-cleanup");
        for (String hash:tokenHashes) jdbc.update("DELETE FROM push_binding_rate_limits WHERE token_hash=?",hash);
    }

    @Test void aRestartRecoversTheLeaseAndRetransmitsExactlyTheSameProofWithNoOpenTransactionDuringHttp() {
        DeviceRecord device=installation();String token=token();UUID request=UUID.randomUUID();
        service.initiate(device,token,request);
        String original=proof(device,request);
        var abandoned=bindings.claimNext(java.time.Duration.ofSeconds(30)).orElseThrow();
        assertThat(abandoned.attemptCount()).isEqualTo(1);
        jdbc.update("UPDATE push_binding_challenges SET locked_until=clock_timestamp()-interval '1 second' WHERE id=?",abandoned.id());
        PushyClient client=mock(PushyClient.class);
        when(client.isConfigured()).thenReturn(true);
        List<String> received=new ArrayList<>();
        when(client.sendBindingChallenge(eq(token),eq(request),eq(device.id()),anyString(),any(),any()))
                .thenAnswer(call->{
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    received.add(call.getArgument(3));return new PushySendResult("test-only-acceptance");
                });
        PushOutboxProperties operational=new PushOutboxProperties();
        PushBindingWorker restarted=new PushBindingWorker(bindings,secrets,client,operational);
        assertThat(restarted.processBatch(()->{})).isEqualTo(1);
        var persisted=bindings.find(device.id(),request,false).orElseThrow();
        assertThat(persisted.attemptCount()).isEqualTo(2);
        assertThat(persisted.lockToken()).isNull();
        assertThat(received).containsExactly(original);
        jdbc.update("UPDATE push_binding_challenges SET next_attempt_at=clock_timestamp()-interval '1 second' WHERE id=?",persisted.id());
        PushBindingWorker anotherRestart=new PushBindingWorker(bindings,secrets,client,operational);
        assertThat(anotherRestart.processBatch(()->{})).isEqualTo(1);
        assertThat(received).containsExactly(original,original);
        service.confirm(device,request,original);
        assertThat(anotherRestart.processBatch(()->{})).isZero();
        assertThat(bindings.nextWakeDelay()).isEmpty();
    }

    @Test void rollbackCreatesNoDurableChallengeOrProviderJob() {
        DeviceRecord device=installation();String token=token();UUID request=UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            service.initiate(device,token,request);status.setRollbackOnly();
        });
        assertThat(bindings.find(device.id(),request,false)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_rate_limits WHERE token_hash=?",Integer.class,PushBindingSecrets.hash(token))).isZero();
        assertThat(bindings.nextWakeDelay()).isEmpty();
    }

    @Test void twoConcurrentProofsCannotRevokeTheWinningNewOwnerOrLeaveTwoActiveRoutes() throws Exception {
        DeviceRecord old=installation(),first=installation(),second=installation();String token=token();
        existingEndpoint(old,token);UUID one=UUID.randomUUID(),two=UUID.randomUUID();
        service.initiate(first,token,one);service.initiate(second,token,two);
        String firstProof=proof(first,one),secondProof=proof(second,two);
        CountDownLatch start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{start.await();return confirmResult(first,one,firstProof);});
            var b=pool.submit(()->{start.await();return confirmResult(second,two,secondProof);});
            start.countDown();
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_endpoints WHERE token=? AND active",Integer.class,token)).isEqualTo(1);
        UUID winner=jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE token=? AND active",UUID.class,token);
        assertThat(jdbc.queryForObject("SELECT api_token_hash IS NOT NULL FROM devices WHERE id=?",Boolean.class,winner)).isTrue();
        assertThat(jdbc.queryForObject("SELECT api_token_hash IS NULL FROM devices WHERE id=?",Boolean.class,old.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE token_hash=? AND status='PENDING'",Integer.class,PushBindingSecrets.hash(token))).isZero();
    }

    @Test void aConfirmationThatRollsBackDoesNotRevokeOldCredentialsOrChangeAnyRoutes() {
        DeviceRecord old=installation(),replacement=installation();String token=token();UUID original=existingEndpoint(old,token);
        UUID request=UUID.randomUUID();service.initiate(replacement,token,request);String proof=proof(replacement,request);
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            service.confirm(replacement,request,proof);status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT api_token_hash IS NOT NULL FROM devices WHERE id=?",Boolean.class,old.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE id=?",Boolean.class,original)).isTrue();
        assertThat(bindings.find(replacement.id(),request,false).orElseThrow().status()).isEqualTo("PENDING");
        assertThat(service.confirm(replacement,request,proof).active()).isTrue();
    }

    @Test void completingAnOldTransportLeaseCannotRestoreAConfirmedOrRejectedChallenge() {
        DeviceRecord device=installation();String token=token();UUID request=UUID.randomUUID();
        service.initiate(device,token,request);String proof=proof(device,request);
        var inFlight=bindings.claimNext(java.time.Duration.ofSeconds(30)).orElseThrow();
        service.confirm(device,request,proof);
        bindings.deliveryFinished(inFlight,"TRANSPORT_ERROR",true);
        var result=bindings.find(device.id(),request,false).orElseThrow();
        assertThat(result.status()).isEqualTo("CONFIRMED");assertThat(result.encryptedNonce()).isNull();
        assertThat(bindings.nextWakeDelay()).isEmpty();
    }

    @Test void aChangedRouteWhileTheProofIsPendingRequiresANewRequestRatherThanRevokingTheCurrentOwner() {
        DeviceRecord old=installation(),replacement=installation();String token=token();UUID endpoint=existingEndpoint(old,token);
        UUID request=UUID.randomUUID();service.initiate(replacement,token,request);String proof=proof(replacement,request);
        endpoints.setActive(endpoint,false);
        assertThatThrownBy(()->service.confirm(replacement,request,proof)).isInstanceOfSatisfying(PushApiException.class,
                failure->assertThat(failure.code()).isEqualTo("PUSH_REGISTRATION_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT api_token_hash IS NOT NULL FROM devices WHERE id=?",Boolean.class,old.id())).isTrue();
    }

    private int confirmResult(DeviceRecord device,UUID request,String proof) {
        try { service.confirm(device,request,proof);return 200; }
        catch(PushApiException error) { return error.status(); }
    }
    private String token() {String value=tokens.generate();tokenHashes.add(PushBindingSecrets.hash(value));return value;}
    private String proof(DeviceRecord device,UUID request) {
        var challenge=bindings.find(device.id(),request,false).orElseThrow();
        return secrets.decrypt(device.id(),request,challenge.tokenHash(),challenge.encryptedNonce());
    }
    private UUID existingEndpoint(DeviceRecord device,String token) {
        return jdbc.queryForObject("INSERT INTO push_endpoints(device_id,provider_id,token) SELECT ?,id,? FROM push_providers WHERE name='PUSHY' RETURNING id",UUID.class,device.id(),token);
    }
    private DeviceRecord installation() {
        UUID id=jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,1,1,?) RETURNING id",UUID.class,school,tokens.hash(tokens.generate()));
        return new DeviceRecord(id,school,schoolName,(short)1,"ANDROID",(short)1,"STUDENT",Instant.now(),null);
    }
}
