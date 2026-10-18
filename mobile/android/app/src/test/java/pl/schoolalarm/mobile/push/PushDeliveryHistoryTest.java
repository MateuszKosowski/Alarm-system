package pl.schoolalarm.mobile.push;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class PushDeliveryHistoryTest {
    private static final String FIRST = "dc2d5b11-a34c-4f55-86d0-86160c81b11d";
    private static final String SECOND = "3c4a4152-5157-41df-9f99-a94a93fa23eb";
    private static final String THIRD = "0ebdc9dc-74e0-4963-bc04-e985a7de1a5a";

    @Test
    public void rejectsDuplicatesAfterProcessStateIsRestored() {
        PushDeliveryHistory original = new PushDeliveryHistory("", 100, 128);
        assertTrue(original.claim(FIRST, 200, 100, 128));
        PushDeliveryHistory restored = new PushDeliveryHistory(original.serialize(), 101, 128);
        assertFalse(restored.claim(FIRST, 200, 101, 128));
    }

    @Test
    public void expiredEntriesDoNotConsumeCapacityAndExpiredMessagesCannotBeClaimed() {
        PushDeliveryHistory history = new PushDeliveryHistory(FIRST + ":100", 100, 1);
        assertTrue(history.claim(SECOND, 200, 100, 1));
        assertFalse(history.claim(THIRD, 100, 100, 1));
        assertFalse(history.claim(SECOND, 200, 101, 1));
    }

    @Test
    public void fullHistoryRejectsNewEventsWithoutAllowingReplayOfLiveEvents() {
        PushDeliveryHistory history = new PushDeliveryHistory("", 100, 2);
        assertTrue(history.claim(FIRST, 200, 100, 2));
        assertTrue(history.claim(SECOND, 200, 100, 2));
        assertFalse(history.claim(THIRD, 200, 100, 2));
        assertFalse(history.claim(FIRST, 200, 100, 2));
        PushDeliveryHistory restored = new PushDeliveryHistory(history.serialize(), 101, 2);
        assertFalse(restored.claim(FIRST, 200, 101, 2));
        assertFalse(restored.claim(THIRD, 200, 101, 2));
        assertTrue(history.serialize().contains(FIRST));
        assertTrue(history.serialize().contains(SECOND));
        assertFalse(history.serialize().contains(THIRD));
    }

    @Test
    public void expiredEntriesFreeCapacityWithoutDiscardingOtherLiveIds() {
        PushDeliveryHistory history = new PushDeliveryHistory("", 100, 2);
        assertTrue(history.claim(FIRST, 101, 100, 2));
        assertTrue(history.claim(SECOND, 200, 100, 2));
        assertFalse(history.claim(THIRD, 200, 100, 2));
        assertTrue(history.claim(THIRD, 200, 101, 2));
        assertFalse(history.claim(SECOND, 200, 101, 2));
    }

    @Test
    public void loweringCapacityPreservesPreviouslyAcceptedLiveIds() {
        PushDeliveryHistory history = new PushDeliveryHistory("", 100, 2);
        assertTrue(history.claim(FIRST, 200, 100, 2));
        assertTrue(history.claim(SECOND, 200, 100, 2));
        PushDeliveryHistory smaller = new PushDeliveryHistory(history.serialize(), 101, 1);
        assertFalse(smaller.claim(FIRST, 200, 101, 1));
        assertFalse(smaller.claim(SECOND, 200, 101, 1));
        assertFalse(smaller.claim(THIRD, 200, 101, 1));
    }

    @Test
    public void malformedLocalEntriesDoNotBlockValidMessages() {
        PushDeliveryHistory history = new PushDeliveryHistory(
                "invalid:999\n" + FIRST + ":invalid\n" + SECOND + ":200", 100, 128);
        assertTrue(history.claim(FIRST, 200, 100, 128));
        assertFalse(history.claim(SECOND, 200, 100, 128));
    }
}
