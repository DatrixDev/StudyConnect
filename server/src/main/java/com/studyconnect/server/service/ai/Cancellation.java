package com.studyconnect.server.service.ai;

import java.util.ArrayList;
import java.util.List;


public final class Cancellation {
    private final List<Runnable> actions = new ArrayList<>();
    private boolean cancelled;

    public void cancel() {
        List<Runnable> toRun;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            toRun = new ArrayList<>(actions);
            actions.clear();
            notifyAll();
        }
        for (Runnable action : toRun) {
            try {
                action.run();
            } catch (RuntimeException ignored) {

            }
        }
    }

    public synchronized boolean isCancelled() {
        return cancelled;
    }


    public void onCancel(Runnable action) {
        synchronized (this) {
            if (!cancelled) {
                actions.add(action);
                return;
            }
        }
        action.run();
    }

    public synchronized void removeOnCancel(Runnable action) {
        actions.remove(action);
    }


    public synchronized void sleep(long millis) throws AiException {
        long deadline = System.currentTimeMillis() + millis;
        while (!cancelled) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return;
            try {
                wait(remaining);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AiException(AiException.Code.CANCELLED, "Đã hủy", exception);
            }
        }
        throw new AiException(AiException.Code.CANCELLED, "Đã hủy");
    }

    public void throwIfCancelled() throws AiException {
        if (isCancelled()) throw new AiException(AiException.Code.CANCELLED, "Đã hủy");
    }
}
