package com.studyconnect.server.network.guard;

import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;





public final class ConnectionGuard {
    public static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_TRACKED = 20_000;

    private final int maxConcurrent;
    private final int maxPerMinute;
    private final LongSupplier clock;
    private final Map<String, State> states = new HashMap<>();
    private long rejected;

    private static final class State {
        int open;
        final Deque<Long> recent = new ArrayDeque<>();
        long lastRejectedAt;
        long rejected;
    }


    public record Decision(boolean allowed, String reason) {
        static final Decision OK = new Decision(true, null);
    }


    public record Snapshot(String ip, int open, int lastMinute, long rejected, long lastRejectedAt) {
    }

    public ConnectionGuard(int maxConcurrent, int maxPerMinute) {
        this(maxConcurrent, maxPerMinute, System::currentTimeMillis);
    }

    public ConnectionGuard(int maxConcurrent, int maxPerMinute, LongSupplier clock) {
        if (maxConcurrent < 1 || maxPerMinute < 1) throw new IllegalArgumentException("Giới hạn kết nối phải lớn hơn 0");
        this.maxConcurrent = maxConcurrent;
        this.maxPerMinute = maxPerMinute;
        this.clock = clock;
    }


    public synchronized Decision tryAcquire(InetAddress address) {
        String ip = key(address);
        long now = clock.getAsLong();
        if (states.size() >= MAX_TRACKED) sweep(now);
        State state = states.computeIfAbsent(ip, ignored -> new State());
        trim(state, now);
        String reason = null;
        if (state.open >= maxConcurrent) {
            reason = "IP " + ip + " đã mở " + state.open + " kết nối (giới hạn " + maxConcurrent + ")";
        } else if (state.recent.size() >= maxPerMinute) {
            reason = "IP " + ip + " mở quá " + maxPerMinute + " kết nối mới trong một phút";
        }
        if (reason != null) {
            state.rejected++;
            state.lastRejectedAt = now;
            rejected++;
            return new Decision(false, reason);
        }
        state.open++;
        state.recent.addLast(now);
        return Decision.OK;
    }

    public synchronized void release(InetAddress address) {
        State state = states.get(key(address));
        if (state != null && state.open > 0) state.open--;
    }

    public synchronized long rejectedTotal() {
        return rejected;
    }


    public synchronized List<Snapshot> snapshot() {
        long now = clock.getAsLong();
        List<Snapshot> rows = new ArrayList<>();
        for (Map.Entry<String, State> entry : states.entrySet()) {
            State state = entry.getValue();
            trim(state, now);
            boolean recentlyRejected = state.lastRejectedAt > 0 && now - state.lastRejectedAt < 15 * WINDOW_MILLIS;
            if (state.open == 0 && !recentlyRejected) continue;
            rows.add(new Snapshot(entry.getKey(), state.open, state.recent.size(), state.rejected,
                    state.lastRejectedAt));
        }
        rows.sort(Comparator.comparingLong(Snapshot::rejected).thenComparingInt(Snapshot::open).reversed());
        return rows;
    }

    public int maxConcurrent() {
        return maxConcurrent;
    }

    public int maxPerMinute() {
        return maxPerMinute;
    }

    private void trim(State state, long now) {
        while (!state.recent.isEmpty() && now - state.recent.peekFirst() >= WINDOW_MILLIS) state.recent.removeFirst();
    }

    private void sweep(long now) {
        Iterator<State> iterator = states.values().iterator();
        while (iterator.hasNext()) {
            State state = iterator.next();
            trim(state, now);
            if (state.open == 0 && state.recent.isEmpty() && now - state.lastRejectedAt >= 15 * WINDOW_MILLIS) {
                iterator.remove();
            }
        }
    }

    private static String key(InetAddress address) {
        return address == null ? "--" : address.getHostAddress();
    }
}
