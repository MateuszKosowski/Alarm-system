package pl.schoolalarm.mobile.notifications;

/** Owns one finite vibration test independently of Android's notification scheduling. */
final class AlarmTestVibration {
    static final long DURATION_MS = 4_700;

    interface Device {
        void start();
        void cancel();
    }

    interface Deadline {
        Cancellation schedule(Runnable action, long delayMillis);
    }

    interface Cancellation {
        void cancel();
    }

    private final Device device;
    private final Deadline deadlines;
    private Cancellation deadline;
    private long generation;
    private boolean running;

    AlarmTestVibration(Device device, Deadline deadlines) {
        this.device = device;
        this.deadlines = deadlines;
    }

    synchronized void start() {
        stop();
        long session = ++generation;
        running = true;
        try {
            device.start();
            Cancellation scheduled = deadlines.schedule(() -> stopSession(session), DURATION_MS);
            if (running && session == generation) {
                deadline = scheduled;
            } else {
                scheduled.cancel();
            }
        } catch (RuntimeException exception) {
            stop();
            throw exception;
        }
    }

    synchronized void stop() {
        generation++;
        Cancellation previous = deadline;
        deadline = null;
        if (previous != null) {
            previous.cancel();
        }
        if (running) {
            running = false;
            device.cancel();
        }
    }

    private synchronized void stopSession(long session) {
        if (session == generation) {
            stop();
        }
    }
}
