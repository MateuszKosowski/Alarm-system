package pl.schoolalarm.backend.repository;

import java.time.Duration;
import java.util.Optional;

public interface PushQueueSchedule {
    /** Time until the next delivery or lease recovery. An empty queue needs no timer. */
    Optional<Duration> nextWakeDelay();
}
