package pl.schoolalarm.mobile.notifications;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Process-local replay/cancellation guard, including requests not delivered to the service yet. */
final class AlarmPlaybackRequests {
    static final int HISTORY_LIMIT = 128;

    static final class Request {
        final String key;
        final int token;
        final long deadlineMs;
        boolean claimed;
        boolean cancelled;
        boolean retryFallback;
        String fallbackResult;

        Request(String key, int token, long deadlineMs) {
            this.key = key;
            this.token = token;
            this.deadlineMs = deadlineMs;
        }
    }

    private final LinkedHashMap<String, Request> history = new LinkedHashMap<>();
    private int sequence;

    synchronized Request accept(String key, long deadlineMs) {
        if (key == null || key.isEmpty() || key.length() > 256 || history.containsKey(key)) return null;
        trimForInsert();
        if (history.size() >= HISTORY_LIMIT) return null;
        Request request = new Request(key, ++sequence, deadlineMs);
        history.put(key, request);
        return request;
    }

    synchronized Request claim(String key, int token) {
        Request request = history.get(key);
        if (request == null || request.token != token || request.claimed || request.cancelled) return null;
        request.claimed = true;
        return request;
    }

    synchronized Request find(String key) {
        return history.get(key);
    }

    synchronized Request cancel(String key, int token) {
        Request request = history.get(key);
        if (request == null || request.token != token) return null;
        request.cancelled = true;
        request.retryFallback = false;
        request.fallbackResult = null;
        return request;
    }

    synchronized Request cancel(String key) {
        Request request = history.get(key);
        if (request != null) {
            request.cancelled = true;
            request.retryFallback = false;
            request.fallbackResult = null;
        }
        return request;
    }

    synchronized Request abort(String key) {
        Request request = history.get(key);
        if (request != null && !request.cancelled) {
            request.cancelled = true;
            request.retryFallback = true;
            request.fallbackResult = "foreground_start_rejected";
        }
        return request;
    }

    synchronized void reject(String key, String result) {
        Request request = history.get(key);
        if (request == null) return;
        request.cancelled = true;
        request.retryFallback = true;
        request.fallbackResult = result;
    }

    synchronized Request cancelAll() {
        Request latest = null;
        for (Request request : history.values()) {
            request.cancelled = true;
            request.retryFallback = false;
            request.fallbackResult = null;
        }
        for (Request request : history.values()) latest = request;
        return latest;
    }

    synchronized boolean isAllowed(Request request) {
        return history.get(request.key) == request && !request.cancelled;
    }

    synchronized boolean isLatest(int token) {
        return token == sequence;
    }

    private void trimForInsert() {
        if (history.size() < HISTORY_LIMIT) return;
        Iterator<Map.Entry<String, Request>> entries = history.entrySet().iterator();
        while (history.size() >= HISTORY_LIMIT && entries.hasNext()) {
            Request candidate = entries.next().getValue();
            // Never evict an undelivered request: a later START must still respect an earlier CANCEL.
            if (candidate.claimed || candidate.cancelled) entries.remove();
        }
    }
}
