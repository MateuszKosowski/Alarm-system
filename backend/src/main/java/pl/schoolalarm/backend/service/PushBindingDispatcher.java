package pl.schoolalarm.backend.service;

import java.time.Clock;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.PushOutboxProperties;
import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.repository.PushBindingRepository;

@Component
public class PushBindingDispatcher extends PushQueueDispatcher {
    @Autowired
    public PushBindingDispatcher(PushBindingWorker worker, PushBindingRepository outbox, PushyClient client,
            PushOutboxProperties properties, @Qualifier("pushBindingScheduler") TaskScheduler scheduler,
            @Qualifier("pushBindingRecoveryScheduler") TaskScheduler recoveryScheduler,
            @Qualifier("pushOutboxClock") Clock clock, PushyProperties pushy) {
        this(worker, outbox, client, properties, scheduler, recoveryScheduler, clock, pushy, System::nanoTime);
    }

    PushBindingDispatcher(PushBindingWorker worker, PushBindingRepository outbox, PushyClient client,
            PushOutboxProperties properties, TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, PushyProperties pushy, LongSupplier ticker) {
        super(worker, outbox, client, properties, scheduler, recoveryScheduler, clock, pushy, ticker);
    }
}
