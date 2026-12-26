package pl.schoolalarm.backend.service;

import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.function.LongSupplier;

import org.springframework.scheduling.TaskScheduler;

import pl.schoolalarm.backend.repository.PushOutboxRepository;

class PushOutboxDispatcherTest extends PushQueueDispatcherTest<PushOutboxWorker, PushOutboxRepository> {
    PushOutboxDispatcherTest() {
        super(mock(PushOutboxWorker.class), mock(PushOutboxRepository.class));
    }

    @Override
    PushQueueDispatcher createDispatcher(TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, LongSupplier ticker) {
        return new PushOutboxDispatcher(worker, outbox, client, properties,
                scheduler, recoveryScheduler, clock, pushy, ticker);
    }
}
