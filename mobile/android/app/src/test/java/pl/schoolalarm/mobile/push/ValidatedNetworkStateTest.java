package pl.schoolalarm.mobile.push;

import org.junit.Test;

import static org.junit.Assert.*;

public final class ValidatedNetworkStateTest {
    @Test public void availabilityRequiresValidationAndDoesNotRepeatOnCapabilityUpdates() {
        ValidatedNetworkState<String> state = new ValidatedNetworkState<>();
        assertNull(state.capabilities("wifi", false));
        assertEquals("network_available", state.capabilities("wifi", true));
        assertNull(state.capabilities("wifi", true));
        assertNull(state.capabilities("wifi", true));
    }

    @Test public void handoverReconcilesEvenWithoutAnOfflineGapAndOldLossIsIgnored() {
        ValidatedNetworkState<String> state = new ValidatedNetworkState<>();
        assertEquals("network_available", state.capabilities("wifi", true));
        assertEquals("network_available", state.capabilities("lte", true));
        assertNull(state.lost("wifi"));
        assertNull(state.capabilities("lte", true));
        assertEquals("network_lost", state.lost("lte"));
        assertNull(state.lost("lte"));
        assertEquals("network_available", state.capabilities("lte", true));
    }

    @Test public void captivePortalAndValidationLossWaitForInternetBeforeReconnecting() {
        ValidatedNetworkState<String> state = new ValidatedNetworkState<>();
        assertEquals("network_available", state.capabilities("wifi", true));
        assertEquals("network_lost", state.capabilities("wifi", false));
        assertNull(state.capabilities("wifi", false));
        assertNull(state.lost("wifi"));
        assertEquals("network_available", state.capabilities("wifi", true));
    }

    @Test public void staleValidatedCapabilitiesCannotRestoreThePreviousDefaultNetwork() {
        ValidatedNetworkState<String> state = new ValidatedNetworkState<>();
        state.available("wifi");
        assertEquals("network_available", state.capabilities("wifi", true));
        state.available("lte");
        assertNull(state.capabilities("wifi", true));
        assertEquals("network_available", state.capabilities("lte", true));
        assertNull(state.capabilities("wifi", true));
        assertNull(state.lost("wifi"));
    }
}
