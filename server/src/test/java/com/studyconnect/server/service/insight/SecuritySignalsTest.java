package com.studyconnect.server.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.studyconnect.server.model.dao.InMemoryInsightStore;
import com.studyconnect.server.model.dao.InsightStore;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SecuritySignalsTest {
    private static final long NOW = 1_800_000_000_000L;

    private InMemoryInsightStore store;
    private SecuritySignals signals;

    @BeforeEach
    void setUp() {
        store = new InMemoryInsightStore(() -> NOW);
        signals = new SecuritySignals(store, () -> NOW);
    }

    private static InsightStore.SourceCount source(String key, int count, int distinctOther) {
        return new InsightStore.SourceCount(key, count, distinctOther, NOW - 3_600_000L, NOW - 60_000L);
    }

    private List<String> codes(SecuritySignals.Analysis analysis) {
        return analysis.findings().stream().map(SecuritySignals.Finding::code).toList();
    }

    @Test
    void quietWindowHasNoFindingAndNoRiskLevel() throws SQLException {
        store.eventCounts.add(new InsightStore.EventCount("LOGIN_FAILED", "LOW", 3, NOW));
        store.byIp.put("LOGIN_FAILED", List.of(source("10.0.0.1", 3, 1)));
        SecuritySignals.Analysis analysis = signals.analyze(24);
        assertTrue(analysis.findings().isEmpty());
        assertNull(analysis.riskLevel());
        assertEquals(3, analysis.totalEvents());
        assertEquals(NOW - 24 * 3_600_000L, store.lastSince);
    }

    @Test
    void sprayTakesPriorityOverBruteForceForTheSameIp() throws SQLException {
        store.byIp.put("LOGIN_FAILED", List.of(source("10.0.0.5", 40, 6), source("10.0.0.6", 12, 1),
                source("10.0.0.7", 31, 2), source("10.0.0.8", 7, 2)));
        SecuritySignals.Analysis analysis = signals.analyze(24);
        assertEquals(List.of("PASSWORD_SPRAY", "BRUTE_FORCE_IP", "BRUTE_FORCE_IP"), codes(analysis));
        assertEquals("HIGH", analysis.findings().get(0).severity());
        assertEquals("HIGH", analysis.findings().get(1).severity(), "31 lần sai là HIGH");
        assertEquals("MEDIUM", analysis.findings().get(2).severity(), "12 lần sai là MEDIUM");
        assertEquals(List.of("10.0.0.5"), analysis.findings().get(0).subjects());
        assertEquals("HIGH", analysis.riskLevel());
    }

    @Test
    void accountAndPrivilegeRules() throws SQLException {
        store.byLogin.put("LOGIN_FAILED", List.of(source("an", 12, 4), source("binh", 15, 1)));
        store.successAfterFailures.add(source("an @ 10.0.0.9", 6, 1));
        store.newIpLogins.add(new InsightStore.NewIpLogin(1, "admin", "100.64.0.9", NOW - 1000));
        store.byUser.put("PERMISSION_DENIED", List.of(source("7", 35, 1)));
        store.byUser.put("ADMIN_LOGIN_DENIED", List.of(source("8", 1, 1)));
        store.byLogin.put("LOGIN_LOCKED_ACCOUNT", List.of(source("cuong", 3, 2)));
        store.byIp.put("LOGIN_RATE_LIMITED,REGISTER_RATE_LIMITED", List.of(source("10.0.0.2", 2, 1)));
        store.byIp.put("UPLOAD_REJECTED", List.of(source("10.0.0.3", 25, 1)));
        store.byIp.put("FILE_CONNECTION_REJECTED,FILE_CONNECTION_ABORTED", List.of(source("10.0.0.4", 20, 1)));
        store.eventRows.put("SUPER_ADMIN_BOOTSTRAP", List.of(
                new InsightStore.EventRow("SUPER_ADMIN_BOOTSTRAP", "CRITICAL", 1L, "root", "127.0.0.1", null, NOW - 5000)));
        SecuritySignals.Analysis analysis = signals.analyze(6);

        List<String> codes = codes(analysis);
        assertEquals("PRIVILEGE_CHANGE", codes.get(0), "CRITICAL đứng đầu");
        assertEquals("CRITICAL", analysis.riskLevel());
        assertTrue(codes.containsAll(List.of("TARGETED_ACCOUNT", "SUCCESS_AFTER_FAILURES", "ADMIN_NEW_IP",
                "PERMISSION_PROBING", "ADMIN_LOGIN_DENIED", "LOCKED_ACCOUNT_ATTEMPTS", "RATE_LIMITED", "UPLOAD_REJECTED",
                "FILE_CONNECTIONS")), codes::toString);
        assertEquals(1, codes.stream().filter("TARGETED_ACCOUNT"::equals).count(), "binh chỉ bị thử từ 1 IP");
        SecuritySignals.Finding probing = analysis.findings().stream()
                .filter(f -> f.code().equals("PERMISSION_PROBING")).findFirst().orElseThrow();
        assertEquals("HIGH", probing.severity());
        SecuritySignals.Finding uploads = analysis.findings().stream()
                .filter(f -> f.code().equals("UPLOAD_REJECTED")).findFirst().orElseThrow();
        assertEquals("MEDIUM", uploads.severity());
        SecuritySignals.Finding rate = analysis.findings().stream()
                .filter(f -> f.code().equals("RATE_LIMITED")).findFirst().orElseThrow();
        assertEquals("LOW", rate.severity());
        for (int i = 1; i < analysis.findings().size(); i++) {
            assertTrue(SecuritySignals.rank(analysis.findings().get(i - 1).severity())
                    >= SecuritySignals.rank(analysis.findings().get(i).severity()), "Sắp theo mức độ giảm dần");
        }
    }

    @Test
    void thresholdsAreAskedFromTheStore() throws SQLException {
        signals.analyze(24);
        assertEquals(SecuritySignals.SPRAY_ACCOUNTS, store.minimums.get("ip:LOGIN_FAILED"));
        assertEquals(SecuritySignals.TARGETED_FAILURES, store.minimums.get("login:LOGIN_FAILED"));
        assertEquals(SecuritySignals.SUCCESS_AFTER_FAILURES, store.minimums.get("successAfterFailures"));
        assertEquals(SecuritySignals.PERMISSION_PROBING, store.minimums.get("user:PERMISSION_DENIED"));
        assertEquals(SecuritySignals.NEW_IP_LOOKBACK_DAYS, store.minimums.get("newIpLookbackDays"));
    }

    @Test
    void windowIsClamped() throws SQLException {
        assertEquals(1, signals.analyze(0).windowHours());
        assertEquals(168, signals.analyze(10_000).windowHours());
        assertEquals("Đăng nhập sai", SecuritySignals.eventLabel("LOGIN_FAILED"));
        assertEquals("CUSTOM", SecuritySignals.eventLabel("CUSTOM"));
    }
}
