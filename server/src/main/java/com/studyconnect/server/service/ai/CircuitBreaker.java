package com.studyconnect.server.service.ai;

import java.util.function.LongSupplier;






public final class CircuitBreaker {
    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final String name;
    private final int failureThreshold;
    private final long openMillis;
    private final LongSupplier clock;

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAt;
    private boolean trialInFlight;
    private long totalOpens;

    public CircuitBreaker(String name, int failureThreshold, long openMillis, LongSupplier clock) {
        if (failureThreshold < 1 || openMillis < 1) throw new IllegalArgumentException("Cấu hình circuit breaker không hợp lệ");
        this.name = name;
        this.failureThreshold = failureThreshold;
        this.openMillis = openMillis;
        this.clock = clock;
    }

    public String name() {
        return name;
    }


    public synchronized boolean tryAcquire() {
        switch (state) {
            case CLOSED -> {
                return true;
            }
            case OPEN -> {
                if (clock.getAsLong() - openedAt < openMillis) return false;
                state = State.HALF_OPEN;
                trialInFlight = true;
                return true;
            }
            default -> {
                if (trialInFlight) return false;
                trialInFlight = true;
                return true;
            }
        }
    }

    public synchronized void onSuccess() {
        consecutiveFailures = 0;
        trialInFlight = false;
        state = State.CLOSED;
    }

    public synchronized void onFailure() {
        trialInFlight = false;
        if (state == State.HALF_OPEN) {
            open();
            return;
        }
        consecutiveFailures++;
        if (state == State.CLOSED && consecutiveFailures >= failureThreshold) open();
    }


    public synchronized void release() {
        if (state == State.HALF_OPEN) trialInFlight = false;
    }

    private void open() {
        state = State.OPEN;
        openedAt = clock.getAsLong();
        totalOpens++;
    }

    public synchronized State state() {
        if (state == State.OPEN && clock.getAsLong() - openedAt >= openMillis) return State.HALF_OPEN;
        return state;
    }


    public synchronized long retryAfterMillis() {
        if (state != State.OPEN) return 0;
        return Math.max(0, openedAt + openMillis - clock.getAsLong());
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized long totalOpens() {
        return totalOpens;
    }
}
