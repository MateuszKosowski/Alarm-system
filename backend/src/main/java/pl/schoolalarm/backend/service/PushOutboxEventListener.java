package pl.schoolalarm.backend.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import pl.schoolalarm.backend.model.PushOutboxChanged;

@Component
public class PushOutboxEventListener {
    private final PushOutboxDispatcher dispatcher;

    public PushOutboxEventListener(PushOutboxDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOutboxChanged(PushOutboxChanged event) {
        dispatcher.wakeUp();
    }
}
