package pl.schoolalarm.mobile.notifications;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public final class AlarmTestVibrationTest {
    private final FakeDevice device = new FakeDevice();
    private final FakeDeadline clock = new FakeDeadline();
    private final AlarmTestVibration vibration = new AlarmTestVibration(device, clock);

    @Test
    public void stopsAtFourPointSevenSecondsAndNotBefore() {
        vibration.start();

        assertTrue(device.running);
        assertEquals(1, device.starts);
        assertEquals(4_700, clock.tasks.get(0).dueAt);
        clock.advanceBy(4_699);
        assertTrue(device.running);
        clock.advanceBy(1);
        assertFalse(device.running);
        assertEquals(1, device.cancels);
    }

    @Test
    public void stopCancelsBothHardwareAndDeadline() {
        vibration.start();

        vibration.stop();

        assertFalse(device.running);
        assertTrue(clock.tasks.get(0).cancelled);
        clock.advanceBy(4_700);
        assertEquals(1, device.cancels);
    }

    @Test
    public void restartStopsPreviousSessionAndGetsNewFullDeadline() {
        vibration.start();
        clock.advanceBy(2_000);
        vibration.start();

        assertTrue(clock.tasks.get(0).cancelled);
        assertEquals(2, device.starts);
        assertEquals(1, device.cancels);
        assertEquals(6_700, clock.tasks.get(1).dueAt);
        clock.advanceBy(2_699);
        assertTrue(device.running);
        clock.advanceBy(2_001);
        assertFalse(device.running);
    }

    @Test
    public void alreadyDequeuedOldDeadlineCannotStopRestartedSession() {
        vibration.start();
        Runnable oldDeadline = clock.tasks.get(0).action;
        vibration.start();

        oldDeadline.run();

        assertTrue(device.running);
        assertEquals(1, device.cancels);
        clock.advanceBy(4_700);
        assertFalse(device.running);
    }

    @Test
    public void staleDeadlineAfterManualStopCannotStopLaterTest() {
        vibration.start();
        Runnable oldDeadline = clock.tasks.get(0).action;
        vibration.stop();
        vibration.start();

        oldDeadline.run();

        assertTrue(device.running);
        assertEquals(1, device.cancels);
    }

    @Test
    public void partialStartFailureCancelsHardwareAndAllowsAnotherTest() {
        device.failStart = true;

        assertThrows(IllegalStateException.class, vibration::start);

        assertFalse(device.running);
        assertEquals(1, device.cancels);
        assertTrue(clock.tasks.isEmpty());
        device.failStart = false;
        vibration.start();
        clock.advanceBy(4_700);
        assertFalse(device.running);
        assertEquals(2, device.cancels);
    }

    @Test
    public void deadlineSchedulingFailureCancelsHardwareInsteadOfLoopingForever() {
        clock.failScheduling = true;

        assertThrows(IllegalStateException.class, vibration::start);

        assertFalse(device.running);
        assertEquals(1, device.cancels);
        assertTrue(clock.tasks.isEmpty());
    }

    @Test
    public void stopIsSafeBeforeStartAndAfterCompletion() {
        vibration.stop();
        vibration.start();
        clock.advanceBy(4_700);
        vibration.stop();
        vibration.stop();

        assertFalse(device.running);
        assertEquals(1, device.cancels);
    }

    private static final class FakeDevice implements AlarmTestVibration.Device {
        private boolean running;
        private boolean failStart;
        private int starts;
        private int cancels;

        @Override
        public void start() {
            starts++;
            running = true;
            if (failStart) {
                throw new IllegalStateException("Simulated partial vibration start failure.");
            }
        }

        @Override
        public void cancel() {
            cancels++;
            running = false;
        }
    }

    private static final class FakeDeadline implements AlarmTestVibration.Deadline {
        private final List<Task> tasks = new ArrayList<>();
        private long now;
        private boolean failScheduling;

        @Override
        public AlarmTestVibration.Cancellation schedule(Runnable action, long delayMillis) {
            if (failScheduling) {
                throw new IllegalStateException("Simulated unavailable deadline scheduler.");
            }
            Task task = new Task(action, now + delayMillis);
            tasks.add(task);
            return () -> task.cancelled = true;
        }

        private void advanceBy(long milliseconds) {
            now += milliseconds;
            for (Task task : tasks) {
                if (!task.cancelled && !task.executed && task.dueAt <= now) {
                    task.executed = true;
                    task.action.run();
                }
            }
        }
    }

    private static final class Task {
        private final Runnable action;
        private final long dueAt;
        private boolean cancelled;
        private boolean executed;

        private Task(Runnable action, long dueAt) {
            this.action = action;
            this.dueAt = dueAt;
        }
    }
}
