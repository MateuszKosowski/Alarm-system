package pl.schoolalarm.backend.service;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.model.PushySendResult;
import pl.schoolalarm.backend.repository.PushBindingRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.security.PushBindingSecrets;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real committed transaction events and schedulers, with no external provider calls. */
@SpringBootTest(properties={"alarm.pushy.secret-api-key=test-only-binding-provider-key","alarm.push-outbox.enabled=true"})
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class PushBindingDispatchIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired PushBindingService service;
    @Autowired PushBindingRepository bindings;
    @Autowired PushBindingDispatcher dispatcher;
    @Autowired DeviceApiTokenService tokens;
    @Autowired PlatformTransactionManager transactions;
    @Autowired AdminDeletionService deletion;
    @MockitoBean PushyClient client;
    private DeviceRecord device;
    private UUID school;
    private String schoolName;
    private String token;
    private CountDownLatch delivered;
    private AtomicReference<String> receivedProof;
    private AtomicReference<Thread> sendingThread;

    @BeforeEach void setup() {
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).containsIgnoringCase("test");
        schoolName="Binding dispatch test "+UUID.randomUUID();
        school=jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id",UUID.class,schoolName);
        UUID id=jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,1,1,?) RETURNING id",UUID.class,school,tokens.hash(tokens.generate()));
        device=new DeviceRecord(id,school,schoolName,(short)1,"ANDROID",(short)1,"STUDENT",Instant.now(),null);
        token=tokens.generate();delivered=new CountDownLatch(1);receivedProof=new AtomicReference<>();sendingThread=new AtomicReference<>();
        when(client.isConfigured()).thenReturn(true);
        when(client.sendBindingChallenge(eq(token),any(),eq(id),anyString(),any(),any())).thenAnswer(call->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            receivedProof.set(call.getArgument(3));sendingThread.set(Thread.currentThread());delivered.countDown();
            return new PushySendResult("test-only-acceptance");
        });
    }

    @AfterEach void cleanup() throws InterruptedException {
        if (school!=null) deletion.deleteSchool(school,schoolName,"binding-test-cleanup");
        if (token!=null) jdbc.update("DELETE FROM push_binding_rate_limits WHERE token_hash=?",PushBindingSecrets.hash(token));
        awaitIdle();
    }

    @Test void onlyACommittedInitiationStartsAnAsynchronousControlMessage() throws Exception {
        UUID request=UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            assertThat(service.initiate(device,token,request).active()).isFalse();
            verify(client,never()).sendBindingChallenge(anyString(),any(),any(),anyString(),any(),any());
        });
        assertThat(delivered.await(5,TimeUnit.SECONDS)).isTrue();
        assertThat(sendingThread.get()).isNotEqualTo(Thread.currentThread());
        assertThat(receivedProof.get()).matches("[A-Za-z0-9_-]{43}");
        assertThat(service.confirm(device,request,receivedProof.get()).active()).isTrue();
        awaitIdle();
        assertThat(bindings.nextWakeDelay()).isEmpty();
    }

    @Test void anOuterRollbackDoesNotWakeDeliveryOrLeaveAChallenge() throws Exception {
        UUID request=UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status->{service.initiate(device,token,request);status.setRollbackOnly();});
        assertThat(delivered.await(250,TimeUnit.MILLISECONDS)).isFalse();
        verify(client,never()).sendBindingChallenge(anyString(),any(),any(),anyString(),any(),any());
        assertThat(bindings.find(device.id(),request,false)).isEmpty();
    }

    private void awaitIdle() throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        do {
            if ("IDLE".equals(dispatcher.health().getDetails().get("state"))) return;
            Thread.sleep(20);
        } while (System.nanoTime()<deadline);
        assertThat(dispatcher.health().getDetails().get("state")).isEqualTo("IDLE");
    }
}
