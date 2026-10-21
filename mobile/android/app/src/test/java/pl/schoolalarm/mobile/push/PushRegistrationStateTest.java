package pl.schoolalarm.mobile.push;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Test;

public final class PushRegistrationStateTest {
    private static final String ORIGIN = "https://school.example";
    private static final String PUSH_TOKEN = "synthetic_pushy_installation_address";
    private static final String NEXT_REQUEST = "53e02ba8-2c68-40bf-baba-e1962014eb56";
    private static final MembershipCredential MEMBER = member(PushBindingChallengeTest.DEVICE, ORIGIN,
            "synthetic_bearer", "generation-one");

    @Test
    public void proofIsAcceptedOnlyForAnExplicitlyInitiatedMatchingRequest() {
        PushRegistrationState pending = pending();
        assertFalse(pending.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW));
        PushRegistrationState proved = pending.receive(challenge(), MEMBER, PUSH_TOKEN);
        assertNotSame(pending, proved);
        assertTrue(proved.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW));
        assertFalse(pending.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW));
    }

    @Test
    public void crossDeviceServerCredentialGenerationAndSdkTokenCannotCollectOrExposeProof() {
        PushRegistrationState pending = pending();
        PushRegistrationState proved = pending.receive(challenge(), MEMBER, PUSH_TOKEN);
        for (MembershipCredential other : new MembershipCredential[] {
                member("another-device", ORIGIN, "synthetic_bearer", "generation-one"),
                member(PushBindingChallengeTest.DEVICE, "https://another.example", "synthetic_bearer", "generation-one"),
                member(PushBindingChallengeTest.DEVICE, ORIGIN, "rotated-bearer", "generation-one"),
                member(PushBindingChallengeTest.DEVICE, ORIGIN, "synthetic_bearer", "generation-two"), null}) {
            assertSame(pending, pending.receive(challenge(), other, PUSH_TOKEN));
            assertFalse(proved.hasCurrentProof(other, PUSH_TOKEN, PushBindingChallengeTest.NOW));
        }
        assertSame(pending, pending.receive(challenge(), MEMBER, "rotated-pushy-token"));
        assertFalse(proved.hasCurrentProof(MEMBER, "rotated-pushy-token", PushBindingChallengeTest.NOW));
        assertFalse(proved.hasCurrentProof(MEMBER, null, PushBindingChallengeTest.NOW));
    }

    @Test
    public void matchingMembershipCannotAcceptChallengeForAnotherDeviceOrRequest() {
        for (String field : new String[] {"device_id", "request_id"}) {
            Map<String, Object> input = PushBindingChallengeTest.payload();
            input.put(field, NEXT_REQUEST);
            PushBindingChallenge foreign = PushBindingChallenge.parse(input, PushBindingChallengeTest.NOW, 600, 30);
            PushRegistrationState pending = pending();
            assertSame(pending, pending.receive(foreign, MEMBER, PUSH_TOKEN));
        }
    }

    @Test
    public void duplicateDeliveryAndRestoreOfSameRequestPreserveProof() {
        PushRegistrationState proved = pending().receive(challenge(), MEMBER, PUSH_TOKEN);
        assertSame(proved, proved.receive(challenge(), MEMBER, PUSH_TOKEN));
        assertTrue(proved.sameRequest(PushBindingChallengeTest.REQUEST, PUSH_TOKEN, MEMBER));
        assertFalse(proved.sameRequest(NEXT_REQUEST, PUSH_TOKEN, MEMBER));
        assertFalse(proved.sameRequest(PushBindingChallengeTest.REQUEST, PUSH_TOKEN,
                member(PushBindingChallengeTest.DEVICE, ORIGIN, "synthetic_bearer", "generation-two")));
    }

    @Test
    public void proofStopsBeingExposedAtExpiryEvenWhenStillStored() {
        PushRegistrationState proved = pending().receive(challenge(), MEMBER, PUSH_TOKEN);
        assertTrue(proved.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW + 119));
        assertFalse(proved.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW + 120));
        assertFalse(proved.hasCurrentProof(MEMBER, PUSH_TOKEN, -1));
    }

    @Test
    public void staleHttpCompletionCannotClearANewerPendingRequest() {
        PushRegistrationState newer = new PushRegistrationState(NEXT_REQUEST, PUSH_TOKEN, MEMBER);
        assertFalse(newer.canClear(PushBindingChallengeTest.REQUEST));
        assertTrue(newer.canClear(NEXT_REQUEST));
        assertTrue(newer.canClear(null));
    }

    @Test
    public void persistedDigestIdentityCanBeReconstructedWithoutCopyingBearer() {
        MembershipCredential restored = new MembershipCredential(MEMBER.deviceId, MEMBER.origin,
                MEMBER.tokenDigest, MEMBER.generation);
        PushRegistrationState restoredPending = new PushRegistrationState(PushBindingChallengeTest.REQUEST,
                PUSH_TOKEN, restored).receive(challenge(), restored, PUSH_TOKEN);
        assertTrue(restoredPending.hasCurrentProof(MEMBER, PUSH_TOKEN, PushBindingChallengeTest.NOW));
    }

    @Test
    public void uninitializedGenerationInvalidRequestOrInvalidSdkAddressCannotCreatePendingState() {
        assertThrows(IllegalArgumentException.class,
                () -> new PushRegistrationState(PushBindingChallengeTest.REQUEST, PUSH_TOKEN,
                        member(PushBindingChallengeTest.DEVICE, ORIGIN, "synthetic_bearer", "")));
        assertThrows(IllegalArgumentException.class, () -> new PushRegistrationState("invalid", PUSH_TOKEN, MEMBER));
        assertThrows(IllegalArgumentException.class,
                () -> new PushRegistrationState(PushBindingChallengeTest.REQUEST, "topics/school", MEMBER));
        assertThrows(IllegalArgumentException.class,
                () -> new PushRegistrationState(PushBindingChallengeTest.REQUEST, PUSH_TOKEN, null));
    }

    private static PushBindingChallenge challenge() {
        return PushBindingChallenge.parse(PushBindingChallengeTest.payload(), PushBindingChallengeTest.NOW, 600, 30);
    }

    private static PushRegistrationState pending() {
        return new PushRegistrationState(PushBindingChallengeTest.REQUEST, PUSH_TOKEN, MEMBER);
    }

    private static MembershipCredential member(String deviceId, String origin, String bearer, String generation) {
        return MembershipCredential.authenticated(deviceId, origin, bearer, generation);
    }
}
