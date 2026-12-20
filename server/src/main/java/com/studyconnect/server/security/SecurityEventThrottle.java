package com.studyconnect.server.security;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;






public final class SecurityEventThrottle {
    private static final int MAX_KEYS = 10_000;

    private final long windowMillis;
    private final LongSupplier clock;
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    private static final class Slot {
        long windowStart;
        int suppressed;
    }


    public record Decision(boolean record, int suppressed) {
    }

    public SecurityEventThrottle(long windowMillis) {
        this(windowMillis, System::currentTimeMillis);
    }

    SecurityEventThrottle(long windowMillis, LongSupplier clock) {
        this.windowMillis = Math.max(1, windowMillis);
        this.clock = clock;
    }

    public Decision check(String key) {
        long now = clock.getAsLong();
        if (slots.size() > MAX_KEYS) prune(now);
        Slot slot = slots.computeIfAbsent(key, ignored -> {
            Slot created = new Slot();
            created.windowStart = Long.MIN_VALUE;
            return created;
        });
        synchronized (slot) {
            if (slot.windowStart != Long.MIN_VALUE && now - slot.windowStart < windowMillis) {
                slot.suppressed++;
                return new Decision(false, 0);
            }
            int suppressed = slot.suppressed;
            slot.windowStart = now;
            slot.suppressed = 0;
            return new Decision(true, suppressed);
        }
    }


    public static String withSuppressed(String detail, int suppressed) {
        if (suppressed <= 0) return detail;
        String suffix = " (+" + suppressed + " lần tương tự trước đó chưa ghi riêng)";
        return detail == null ? suffix.trim() : detail + suffix;
    }

    private void prune(long now) {
        for (Iterator<Map.Entry<String, Slot>> iterator = slots.entrySet().iterator(); iterator.hasNext(); ) {
            Slot slot = iterator.next().getValue();
            synchronized (slot) {
                if (slot.suppressed == 0 && now - slot.windowStart >= windowMillis) iterator.remove();
            }
        }
    }
}
