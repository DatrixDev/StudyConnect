package com.studyconnect.server.security;

import com.studyconnect.server.model.dao.AuditLogDAO;
import com.studyconnect.server.model.dao.RbacDAO;
import com.studyconnect.server.model.dao.SecurityEventDAO;
import com.studyconnect.server.util.ServerLog;

import java.sql.SQLException;

/**
 * Ghi nhật ký kiểm toán và sự kiện bảo mật. Ghi "best-effort": lỗi database không làm hỏng thao tác
 * chính, nhưng luôn được ghi vào ServerLog. Không bao giờ nhận mật khẩu, token hay secret.
 */
public class AuditService {
    public static final String SEVERITY_INFO = "INFO";
    public static final String SEVERITY_LOW = "LOW";
    public static final String SEVERITY_MEDIUM = "MEDIUM";
    public static final String SEVERITY_HIGH = "HIGH";
    public static final String SEVERITY_CRITICAL = "CRITICAL";

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_DENIED = "DENIED";
    public static final String RESULT_FAILED = "FAILED";

    private static volatile AuditService shared;

    private final AuditLogDAO auditLogDAO;
    private final SecurityEventDAO securityEventDAO;
    private volatile boolean tablesMissingLogged;

    /** Người thực hiện. OPERATOR là người vận hành GUI Server chưa đăng nhập quản trị. */
    public record Actor(Long userId, String type, String name, String sourceIp) {
        public static Actor user(long userId, String name, String sourceIp) {
            return new Actor(userId, "USER", name, sourceIp);
        }

        public static Actor operator(String name) {
            return new Actor(null, "OPERATOR", name == null ? "server-operator" : name, null);
        }

        public static Actor system() {
            return new Actor(null, "SYSTEM", "system", null);
        }

        public String display() {
            return (name == null ? type : name) + (userId == null ? "" : " #" + userId);
        }
    }

    public AuditService(AuditLogDAO auditLogDAO, SecurityEventDAO securityEventDAO) {
        this.auditLogDAO = auditLogDAO;
        this.securityEventDAO = securityEventDAO;
    }

    public static AuditService getDefault() {
        AuditService current = shared;
        if (current == null) {
            synchronized (AuditService.class) {
                if (shared == null) shared = new AuditService(new AuditLogDAO(), new SecurityEventDAO());
                current = shared;
            }
        }
        return current;
    }

    /** Dùng trong test: không ghi database, chỉ ghi ServerLog. */
    public static AuditService logOnly() {
        return new AuditService(null, null);
    }

    public void record(Actor actor, String action, String targetType, Object targetId, String result,
                       String detail) {
        Actor who = actor == null ? Actor.system() : actor;
        String cleanDetail = clean(detail, 1000);
        ServerLog.getInstance().log(ServerLog.Category.ADMIN, "[AUDIT] " + who.display() + " " + action
                + (targetType == null ? "" : " " + targetType + "#" + targetId) + " " + result
                + (cleanDetail == null ? "" : " - " + cleanDetail));
        if (auditLogDAO == null) return;
        try {
            auditLogDAO.insert(new AuditLogDAO.Entry(who.userId(), who.type(), clean(who.name(), 100),
                    clean(action, 60), clean(targetType, 30), targetId == null ? null : clean(targetId.toString(), 64),
                    result, cleanDetail, clean(who.sourceIp(), 45)));
        } catch (SQLException exception) {
            reportFailure("audit_logs", exception);
        }
    }

    public void success(Actor actor, String action, String targetType, Object targetId, String detail) {
        record(actor, action, targetType, targetId, RESULT_SUCCESS, detail);
    }

    public void securityEvent(String eventType, String severity, Long userId, String loginName, String sourceIp,
                              String detail) {
        String cleanDetail = clean(detail, 500);
        ServerLog.getInstance().log(ServerLog.Category.AUTH, "[SECURITY/" + severity + "] " + eventType
                + (userId == null ? "" : " user#" + userId)
                + (loginName == null ? "" : " login=" + clean(loginName, 100))
                + (sourceIp == null ? "" : " ip=" + sourceIp)
                + (cleanDetail == null ? "" : " - " + cleanDetail));
        if (securityEventDAO == null) return;
        try {
            securityEventDAO.insert(new SecurityEventDAO.Entry(clean(eventType, 40), severity, userId,
                    clean(loginName, 100), clean(sourceIp, 45), cleanDetail));
        } catch (SQLException exception) {
            reportFailure("security_events", exception);
        }
    }

    private void reportFailure(String table, SQLException exception) {
        if (RbacDAO.isMissingTable(exception)) {
            if (!tablesMissingLogged) {
                tablesMissingLogged = true;
                ServerLog.getInstance().log(ServerLog.Category.ERROR,
                        "Chưa có bảng " + table + " (chưa chạy migration V10); nhật ký chỉ ghi vào file log.");
            }
            return;
        }
        ServerLog.getInstance().log(ServerLog.Category.ERROR,
                "Không thể ghi " + table + ": " + exception.getMessage());
    }

    /** Bỏ ký tự điều khiển (chống chèn dòng giả vào log) và cắt độ dài. */
    static String clean(String value, int maxLength) {
        if (value == null) return null;
        StringBuilder builder = new StringBuilder(Math.min(value.length(), maxLength));
        for (int i = 0; i < value.length() && builder.length() < maxLength; i++) {
            char c = value.charAt(i);
            builder.append(Character.isISOControl(c) ? ' ' : c);
        }
        String result = builder.toString().trim();
        return result.isEmpty() ? null : result;
    }
}
