package pl.schoolalarm.backend.service;

import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.function.LongSupplier;

import org.springframework.scheduling.TaskScheduler;

import pl.schoolalarm.backend.repository.PushBindingRepository;

class PushBindingDispatcherTest extends PushQueueDispatcherTest<PushBindingWorker, PushBindingRepository> {
    PushBindingDispatcherTest() {
        super(mock(PushBindingWorker.class), mock(PushBindingRepository.class));
    }

    @Override
    PushQueueDispatcher createDispatcher(TaskScheduler scheduler, TaskScheduler recoveryScheduler,
            Clock clock, LongSupplier ticker) {
        return new PushBindingDispatcher(worker, outbox, client, properties,
                scheduler, recoveryScheduler, clock, pushy, ticker);
    }
}
