package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.StatusCode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Thống kê request theo action trong lần chạy hiện tại của TCP Server.
 * Chỉ lưu metadata (action, user, trạng thái, thời gian xử lý), không lưu nội dung request.
 */
public class RequestStatistics {
    private static final int RECENT_LIMIT = 500;

    private final Map<ActionType, Counter> counters = new EnumMap<>(ActionType.class);
    private final ArrayDeque<RequestRecord> recent = new ArrayDeque<>();

    public synchronized void record(ActionType action, Long userId, StatusCode status, long elapsedMillis) {
        if (action == null) return;
        Counter counter = counters.computeIfAbsent(action, ignored -> new Counter());
        counter.total++;
        if (status != StatusCode.SUCCESS) counter.failed++;
        counter.totalMillis += Math.max(0, elapsedMillis);
        counter.maxMillis = Math.max(counter.maxMillis, elapsedMillis);
        recent.addLast(new RequestRecord(System.currentTimeMillis(), action, userId,
                status == null ? StatusCode.SERVER_ERROR : status, elapsedMillis));
        while (recent.size() > RECENT_LIMIT) recent.removeFirst();
    }

    public synchronized List<ActionSummary> summaries() {
        List<ActionSummary> result = new ArrayList<>();
        for (Map.Entry<ActionType, Counter> entry : counters.entrySet()) {
            Counter counter = entry.getValue();
            result.add(new ActionSummary(entry.getKey(), counter.total, counter.failed,
                    counter.total == 0 ? 0 : counter.totalMillis / counter.total, counter.maxMillis));
        }
        return result;
    }

    public synchronized List<RequestRecord> recent(ActionType action) {
        List<RequestRecord> result = new ArrayList<>();
        for (RequestRecord record : recent) {
            if (action == null || record.action() == action) result.add(record);
        }
        return result;
    }

    public record ActionSummary(ActionType action, long total, long failed, long averageMillis, long maxMillis) {
    }

    public record RequestRecord(long time, ActionType action, Long userId, StatusCode status, long elapsedMillis) {
    }

    private static final class Counter {
        private long total;
        private long failed;
        private long totalMillis;
        private long maxMillis;
    }
}
