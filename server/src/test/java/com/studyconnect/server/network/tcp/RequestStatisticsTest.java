package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.StatusCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RequestStatisticsTest {
    @Test
    void summarizesByActionAndFiltersRecentRequests() {
        RequestStatistics statistics = new RequestStatistics();
        statistics.record(ActionType.AI_RAG_QUERY, 1L, StatusCode.SUCCESS, 100);
        statistics.record(ActionType.AI_RAG_QUERY, 2L, StatusCode.SERVER_ERROR, 300);
        statistics.record(ActionType.PING, null, StatusCode.SUCCESS, 1);

        RequestStatistics.ActionSummary ai = statistics.summaries().stream()
                .filter(item -> item.action() == ActionType.AI_RAG_QUERY)
                .findFirst().orElseThrow();
        assertEquals(2, ai.total());
        assertEquals(1, ai.failed());
        assertEquals(200, ai.averageMillis());
        assertEquals(300, ai.maxMillis());

        List<RequestStatistics.RequestRecord> recent = statistics.recent(ActionType.AI_RAG_QUERY);
        assertEquals(2, recent.size());
        assertTrue(recent.stream().allMatch(item -> item.action() == ActionType.AI_RAG_QUERY));
        assertEquals(3, statistics.recent(null).size());
    }
}
