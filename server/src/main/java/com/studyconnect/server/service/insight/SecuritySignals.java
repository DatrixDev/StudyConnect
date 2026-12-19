package com.studyconnect.server.service.insight;

import com.studyconnect.server.model.dao.InsightStore;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Phát hiện dấu hiệu bất thường trong security_events bằng luật cố định (Giai đoạn 6). Kết quả là số liệu đo được và
 * chính là dữ liệu duy nhất gửi cho Nexora khi tạo báo cáo; AI chỉ diễn giải, không quyết định chặn hay cho phép.
 * Ngưỡng được ghi trong docs/AI_ADMIN_GUIDE.md.
 */
public final class SecuritySignals {
    public static final int MIN_WINDOW_HOURS = 1;
    public static final int MAX_WINDOW_HOURS = 168;

    static final int BRUTE_FORCE_IP = 10;
    static final int BRUTE_FORCE_IP_HIGH = 30;
    static final int SPRAY_ACCOUNTS = 5;
    static final int TARGETED_FAILURES = 10;
    static final int TARGETED_IPS = 3;
    static final int SUCCESS_AFTER_FAILURES = 5;
    static final int LOCKED_ATTEMPTS = 3;
    static final int PERMISSION_PROBING = 10;
    static final int PERMISSION_PROBING_HIGH = 30;
    static final int UPLOAD_REJECTED = 5;
    static final int UPLOAD_REJECTED_HIGH = 20;
    static final int FILE_CONNECTIONS = 20;
    static final int NEW_IP_LOOKBACK_DAYS = 30;

    private static final List<String> SEVERITY_ORDER = List.of("INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL");

    /** Một phát hiện; subjects là IP/tài khoản liên quan (tối đa 10), evidence là số liệu đã đếm. */
    public record Finding(String code, String severity, String title, String detail, int count,
                          List<String> subjects, long firstAt, long lastAt) {
    }

    public record Analysis(int windowHours, long since, long until, List<Finding> findings,
                           List<InsightStore.EventCount> eventCounts, List<InsightStore.EventRow> notableEvents) {
        public String riskLevel() {
            String level = "INFO";
            for (Finding finding : findings) {
                if (rank(finding.severity()) > rank(level)) level = finding.severity();
            }
            return findings.isEmpty() ? null : level;
        }

        public int totalEvents() {
            return eventCounts.stream().mapToInt(InsightStore.EventCount::count).sum();
        }
    }

    private final InsightStore store;
    private final java.util.function.LongSupplier clock;

    public SecuritySignals(InsightStore store) {
        this(store, System::currentTimeMillis);
    }

    SecuritySignals(InsightStore store, java.util.function.LongSupplier clock) {
        this.store = store;
        this.clock = clock;
    }

    public static int clampWindow(int hours) {
        return Math.max(MIN_WINDOW_HOURS, Math.min(MAX_WINDOW_HOURS, hours));
    }

    public Analysis analyze(int windowHours) throws SQLException {
        int hours = clampWindow(windowHours);
        long until = clock.getAsLong();
        long since = until - hours * 3_600_000L;
        List<Finding> findings = new ArrayList<>();

        // Một IP chỉ cho một phát hiện: thử nhiều tài khoản (spray) được ưu tiên hơn dò một tài khoản (brute force).
        for (InsightStore.SourceCount ip : store.eventsByIp(List.of("LOGIN_FAILED"), since,
                Math.min(BRUTE_FORCE_IP, SPRAY_ACCOUNTS))) {
            if (ip.distinctOther() >= SPRAY_ACCOUNTS) {
                findings.add(finding("PASSWORD_SPRAY", "HIGH", "Một IP thử đăng nhập nhiều tài khoản khác nhau",
                        "IP " + ip.key() + " đăng nhập sai vào " + ip.distinctOther() + " tài khoản (" + ip.count()
                                + " lần)", ip, List.of(ip.key())));
            } else if (ip.count() >= BRUTE_FORCE_IP) {
                findings.add(finding("BRUTE_FORCE_IP", ip.count() >= BRUTE_FORCE_IP_HIGH ? "HIGH" : "MEDIUM",
                        "Nhiều lần đăng nhập sai từ một IP",
                        ip.count() + " lần sai từ IP " + ip.key() + ", nhắm vào " + ip.distinctOther() + " tài khoản",
                        ip, List.of(ip.key())));
            }
        }
        for (InsightStore.SourceCount login : store.eventsByLogin(List.of("LOGIN_FAILED"), since, TARGETED_FAILURES)) {
            if (login.distinctOther() < TARGETED_IPS) continue;
            findings.add(finding("TARGETED_ACCOUNT", "MEDIUM", "Một tài khoản bị thử mật khẩu từ nhiều IP",
                    "Tài khoản " + login.key() + ": " + login.count() + " lần sai từ " + login.distinctOther() + " IP",
                    login, List.of(login.key())));
        }
        for (InsightStore.SourceCount pair : store.successAfterFailures(since, SUCCESS_AFTER_FAILURES)) {
            findings.add(finding("SUCCESS_AFTER_FAILURES", "MEDIUM", "Đăng nhập thành công ngay sau nhiều lần sai",
                    pair.key() + ": thành công sau " + pair.count() + " lần sai trong vòng 1 giờ. Cần xác nhận với "
                            + "chủ tài khoản.", pair, List.of(pair.key())));
        }
        for (InsightStore.NewIpLogin login : store.adminLoginsFromNewIp(since, NEW_IP_LOOKBACK_DAYS)) {
            findings.add(new Finding("ADMIN_NEW_IP", "MEDIUM", "Tài khoản quản trị đăng nhập từ IP mới",
                    "Tài khoản " + login.loginName() + " đăng nhập từ " + login.sourceIp() + ", IP chưa thấy trong "
                            + NEW_IP_LOOKBACK_DAYS + " ngày trước đó", 1,
                    List.of(login.loginName() + " @ " + login.sourceIp()), login.at(), login.at()));
        }
        for (InsightStore.SourceCount ip : store.eventsByIp(List.of("LOGIN_RATE_LIMITED", "REGISTER_RATE_LIMITED"),
                since, 1)) {
            findings.add(finding("RATE_LIMITED", ip.count() >= 5 ? "MEDIUM" : "LOW", "IP bị tạm chặn do vượt giới hạn",
                    "IP " + ip.key() + " bị chặn đăng nhập/đăng ký " + ip.count() + " lần", ip, List.of(ip.key())));
        }
        for (InsightStore.SourceCount login : store.eventsByLogin(List.of("LOGIN_LOCKED_ACCOUNT"), since,
                LOCKED_ATTEMPTS)) {
            findings.add(finding("LOCKED_ACCOUNT_ATTEMPTS", "LOW", "Thử đăng nhập tài khoản đang bị khóa",
                    "Tài khoản " + login.key() + " bị thử " + login.count() + " lần từ " + login.distinctOther()
                            + " IP", login, List.of(login.key())));
        }
        for (InsightStore.SourceCount user : store.eventsByUser(List.of("PERMISSION_DENIED"), since,
                PERMISSION_PROBING)) {
            findings.add(finding("PERMISSION_PROBING", user.count() >= PERMISSION_PROBING_HIGH ? "HIGH" : "MEDIUM",
                    "Nhiều yêu cầu bị từ chối quyền",
                    "Người dùng #" + user.key() + " bị từ chối " + user.count() + " lần (" + user.distinctOther()
                            + " IP). Có thể là Client cũ hoặc dò quyền.", user, List.of("#" + user.key())));
        }
        for (InsightStore.SourceCount user : store.eventsByUser(List.of("ADMIN_LOGIN_DENIED"), since, 1)) {
            findings.add(finding("ADMIN_LOGIN_DENIED", "MEDIUM", "Đăng nhập quản trị bị từ chối",
                    "Người dùng #" + user.key() + " thử đăng nhập GUI quản trị " + user.count() + " lần khi không có "
                            + "quyền", user, List.of("#" + user.key())));
        }
        for (InsightStore.SourceCount ip : store.eventsByIp(List.of("UPLOAD_REJECTED"), since, UPLOAD_REJECTED)) {
            findings.add(finding("UPLOAD_REJECTED", ip.count() >= UPLOAD_REJECTED_HIGH ? "MEDIUM" : "LOW",
                    "Nhiều lần tải tệp lên bị từ chối",
                    "IP " + ip.key() + ": " + ip.count() + " lần tải lên bị từ chối (đã gộp lặp lại trong 1 phút)",
                    ip, List.of(ip.key())));
        }
        for (InsightStore.SourceCount ip : store.eventsByIp(List.of("FILE_CONNECTION_REJECTED",
                "FILE_CONNECTION_ABORTED"), since, FILE_CONNECTIONS)) {
            findings.add(finding("FILE_CONNECTIONS", "MEDIUM", "Kết nối bất thường tới File Server",
                    "IP " + ip.key() + ": " + ip.count() + " lần mở kết nối không gửi thao tác hoặc bị từ chối vì quá "
                            + "số phiên", ip, List.of(ip.key())));
        }
        List<InsightStore.EventRow> privileged = store.events(List.of("ADMIN_ROLE_GRANTED", "SUPER_ADMIN_BOOTSTRAP"),
                since, 20);
        if (!privileged.isEmpty()) {
            boolean bootstrap = privileged.stream().anyMatch(event -> "SUPER_ADMIN_BOOTSTRAP".equals(event.eventType()));
            List<String> subjects = new ArrayList<>();
            for (InsightStore.EventRow event : privileged) {
                if (subjects.size() < 10 && event.userId() != null) subjects.add("#" + event.userId());
            }
            findings.add(new Finding("PRIVILEGE_CHANGE", bootstrap ? "CRITICAL" : "HIGH",
                    "Cấp quyền quản trị trong khoảng thời gian này",
                    privileged.size() + " lần cấp vai trò quản trị" + (bootstrap ? " (có tạo SUPER_ADMIN đầu tiên)" : "")
                            + ". Đối chiếu nhật ký kiểm toán để xác nhận là thao tác hợp lệ.", privileged.size(),
                    subjects, privileged.get(privileged.size() - 1).createdAt(), privileged.get(0).createdAt()));
        }
        findings.sort(Comparator.comparingInt((Finding finding) -> -rank(finding.severity()))
                .thenComparing(Comparator.comparingInt(Finding::count).reversed()));
        List<InsightStore.EventRow> notable = store.events(List.of("ADMIN_ROLE_GRANTED", "SUPER_ADMIN_BOOTSTRAP",
                "ADMIN_LOGIN_DENIED", "LOGIN_RATE_LIMITED", "REGISTER_RATE_LIMITED", "FILE_CONNECTION_REJECTED"), since, 30);
        return new Analysis(hours, since, until, List.copyOf(findings), store.eventCounts(since), notable);
    }

    static int rank(String severity) {
        int index = SEVERITY_ORDER.indexOf(severity);
        return index < 0 ? 0 : index;
    }

    private static Finding finding(String code, String severity, String title, String detail,
                                   InsightStore.SourceCount source, List<String> subjects) {
        return new Finding(code, severity, title, detail, source.count(), subjects, source.firstAt(), source.lastAt());
    }

    /** Nhãn tiếng Việt cho mã sự kiện trong security_events. */
    public static String eventLabel(String type) {
        return EVENT_LABELS.getOrDefault(type, type);
    }

    private static final Map<String, String> EVENT_LABELS = Map.ofEntries(
            Map.entry("LOGIN_FAILED", "Đăng nhập sai"),
            Map.entry("LOGIN_SUCCEEDED", "Đăng nhập thành công"),
            Map.entry("LOGIN_RATE_LIMITED", "Tạm chặn đăng nhập"),
            Map.entry("LOGIN_LOCKED_ACCOUNT", "Đăng nhập tài khoản bị khóa"),
            Map.entry("REGISTER_RATE_LIMITED", "Tạm chặn đăng ký"),
            Map.entry("PERMISSION_DENIED", "Bị từ chối quyền"),
            Map.entry("ADMIN_LOGIN_DENIED", "Đăng nhập quản trị bị từ chối"),
            Map.entry("ADMIN_ROLE_GRANTED", "Cấp vai trò quản trị"),
            Map.entry("SUPER_ADMIN_BOOTSTRAP", "Tạo SUPER_ADMIN đầu tiên"),
            Map.entry("UPLOAD_REJECTED", "Tải tệp lên bị từ chối"),
            Map.entry("FILE_CONNECTION_REJECTED", "File Server từ chối kết nối"),
            Map.entry("FILE_CONNECTION_ABORTED", "Kết nối File Server bị bỏ dở"));
}
