package pl.schoolalarm.mobile.push;

/** Immutable request state; every proof and clear stays bound to one membership generation. */
final class PushRegistrationState {
    final String requestId;
    final String pushToken;
    final MembershipCredential membership;
    final PushBindingChallenge proof;

    PushRegistrationState(String requestId, String pushToken, MembershipCredential membership) {
        this(requestId, pushToken, membership, null);
    }

    private PushRegistrationState(String requestId, String pushToken, MembershipCredential membership,
            PushBindingChallenge proof) {
        this.requestId = PushBindingChallenge.uuid(requestId);
        if (pushToken == null || !pushToken.matches("[A-Za-z0-9_-]{1,512}")
                || membership == null || membership.generation.isEmpty()) {
            throw new IllegalArgumentException("Invalid push registration");
        }
        this.pushToken = pushToken;
        this.membership = membership;
        this.proof = proof;
    }

    boolean matches(MembershipCredential current, String currentPushToken) {
        return membership.sameGeneration(current) && pushToken.equals(currentPushToken);
    }

    boolean sameRequest(String expectedRequest, String expectedPushToken, MembershipCredential current) {
        return requestId.equals(expectedRequest) && matches(current, expectedPushToken);
    }

    boolean canClear(String expectedRequest) {
        return expectedRequest == null || requestId.equals(expectedRequest);
    }

    PushRegistrationState receive(PushBindingChallenge incoming, MembershipCredential current, String currentPushToken) {
        if (incoming == null || !matches(current, currentPushToken) || !requestId.equals(incoming.requestId)
                || !membership.deviceId.equals(incoming.deviceId) || proof != null) {
            return this;
        }
        return new PushRegistrationState(requestId, pushToken, membership, incoming);
    }

    boolean hasCurrentProof(MembershipCredential current, String currentPushToken, long now) {
        return proof != null && matches(current, currentPushToken) && now >= 0 && proof.expiresAt > now;
    }
}
