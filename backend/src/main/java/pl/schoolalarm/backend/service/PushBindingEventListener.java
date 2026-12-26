package pl.schoolalarm.backend.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import pl.schoolalarm.backend.model.PushBindingChanged;

@Component
public class PushBindingEventListener {
    private final PushBindingDispatcher dispatcher;

    public PushBindingEventListener(PushBindingDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void changed(PushBindingChanged ignored) {
        dispatcher.wakeUp();
    }
}
