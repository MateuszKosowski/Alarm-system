package pl.schoolalarm.backend.model;

/** A committed change may have introduced work or changed the next required wake-up. */
public record PushOutboxChanged() {
}
