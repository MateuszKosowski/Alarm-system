package pl.schoolalarm.mobile.push;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class MembershipCredentialTest {
    private static final String DEVICE = "bca4a622-a02e-4407-8c53-039cd7137151";
    private static final String ORIGIN = "https://school.example";
    private static final String TOKEN = "synthetic_test_installation_credential_one";

    @Test
    public void sameAuthenticatedRequestGenerationCanInvalidateCurrentCredential() {
        MembershipCredential requested = identity(DEVICE, ORIGIN, TOKEN, "generation-one");
        MembershipCredential current = identity(DEVICE, ORIGIN, TOKEN, "generation-one");
        assertTrue(requested.sameGeneration(current));
    }

    @Test
    public void delayedUnauthorizedResponseCannotInvalidateRejoinedSessionEvenWithRepeatedCredential() {
        MembershipCredential requested = identity(DEVICE, ORIGIN, TOKEN, "generation-one");
        MembershipCredential rejoined = identity(DEVICE, ORIGIN, TOKEN, "generation-two");
        assertTrue(requested.sameCredential(rejoined));
        assertFalse(requested.sameGeneration(rejoined));
    }

    @Test
    public void differentDeviceOriginOrRotatedTokenNeverMatches() {
        MembershipCredential requested = identity(DEVICE, ORIGIN, TOKEN, "generation-one");
        assertFalse(requested.sameGeneration(identity("a-different-device", ORIGIN, TOKEN, "generation-one")));
        assertFalse(requested.sameGeneration(identity(DEVICE, "https://other.example", TOKEN, "generation-one")));
        assertFalse(requested.sameGeneration(identity(DEVICE, ORIGIN, "a-rotated-test-token", "generation-one")));
    }

    @Test
    public void persistedRevocationRejectsCredentialAcrossProcessGenerationsWithoutDuplicatingToken() {
        MembershipCredential rejected = identity(DEVICE, ORIGIN, TOKEN, "generation-one");
        MembershipCredential marker = new MembershipCredential(DEVICE, ORIGIN, rejected.tokenDigest, "");
        assertNotEquals(TOKEN, marker.tokenDigest);
        assertTrue(marker.sameCredential(identity(DEVICE, ORIGIN, TOKEN, "generation-two")));
        assertFalse(marker.sameCredential(identity(DEVICE, ORIGIN, "newly-authorized-token", "generation-two")));
    }

    @Test
    public void missingGenerationDoesNotAuthorizeDestructiveCleanup() {
        MembershipCredential legacy = identity(DEVICE, ORIGIN, TOKEN, "");
        assertFalse(legacy.sameGeneration(identity(DEVICE, ORIGIN, TOKEN, "")));
        assertFalse(legacy.sameGeneration(null));
    }

    private static MembershipCredential identity(String device, String origin, String token, String generation) {
        return MembershipCredential.authenticated(device, origin, token, generation);
    }
}
