package pl.schoolalarm.backend.service;

import java.time.Clock;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.repository.PushOutboxRepository;

@Component
public class PushOutboxDispatcher extends PushQueueDispatcher {
    @Autowired
    public PushOutboxDispatcher(PushOutboxWorker worker, PushOutboxRepository outbox, PushyClient client,
            PushOutboxProperties properties, @Qualifier("pushOutboxScheduler") TaskScheduler scheduler,
            @Qualifier("pushOutboxRecoveryScheduler") TaskScheduler recoveryScheduler,
            @Qualifier("pushOutboxClock") Clock clock, PushyProperties pushy) {
        this(worker, outbox, client, properties, scheduler, recoveryScheduler, clock, pushy, System::nanoTime);
    }

    PushOutboxDispatcher(PushOutboxWorker worker, PushOutboxRepository outbox, PushyClient client,
            PushOutboxProperties properties, TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, PushyProperties pushy, LongSupplier ticker) {
        super(worker, outbox, client, properties, scheduler, recoveryScheduler, clock, pushy, ticker);
    }
}
