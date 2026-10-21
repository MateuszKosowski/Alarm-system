package pl.schoolalarm.mobile.push;

/** Suppresses capability chatter and stale onLost callbacks after a default-network handover. */
final class ValidatedNetworkState<T> {
    private T available;
    private T currentDefault;

    void available(T network) { currentDefault = network; }

    String capabilities(T network, boolean validated) {
        if (currentDefault != null && !network.equals(currentDefault)) return null;
        if (validated) {
            if (network.equals(available)) return null;
            available = network;
            return "network_available";
        }
        return lost(network);
    }

    String lost(T network) {
        if (!network.equals(available)) return null;
        available = null;
        return "network_lost";
    }
}
