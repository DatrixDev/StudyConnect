package com.studyconnect.server.model.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Đọc phiên bản schema từ bảng schema_migrations (có từ V10). Chỉ để cảnh báo lúc khởi động: Server vẫn chạy
 * ở chế độ tương thích khi database cũ hơn, không tự chạy migration.
 */
public final class SchemaStatus {
    /** Phiên bản migration mà mã hiện tại cần để bật đầy đủ các chức năng. */
    public static final int REQUIRED_VERSION = 15;

    /** Chức năng mỗi migration bật thêm; thiếu migration nào thì chức năng đó chạy chế độ tương thích. */
    private static final java.util.Map<Integer, String> FEATURES = java.util.Map.of(
            10, "phân quyền RBAC và nhật ký kiểm toán",
            11, "báo cáo vi phạm, kiểm duyệt và hạn chế quyền",
            12, "thống kê tài liệu, quota tải lên và bảng xếp hạng",
            13, "lịch sử hội thoại Nexora AI, hàng đợi AI và lập chỉ mục tài liệu",
            14, "học tập với Nexora (tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu)",
            15, "Nexora gợi ý kiểm duyệt và phân tích bảo mật");

    public record Result(int version, boolean ledgerMissing) {
        public boolean upToDate() {
            return !ledgerMissing && version >= REQUIRED_VERSION;
        }

        public String describe() {
            if (ledgerMissing) {
                return "Database chưa áp dụng migration V10 (chưa có bảng schema_migrations): "
                        + "Server chạy chế độ tương thích, phân quyền theo cột users.role, không ghi audit_logs "
                        + "và chưa có " + FEATURES.get(11) + ", " + FEATURES.get(12) + ", " + FEATURES.get(13)
                        + ". Xem docs/DATABASE_MIGRATION.md.";
            }
            if (version < REQUIRED_VERSION) {
                StringBuilder missing = new StringBuilder();
                for (int next = Math.max(10, version + 1); next <= REQUIRED_VERSION; next++) {
                    if (missing.length() > 0) missing.append("; ");
                    missing.append("V").append(next).append(": ").append(FEATURES.getOrDefault(next, "--"));
                }
                return "Database đang ở migration V" + version + ", mã hiện tại cần V" + REQUIRED_VERSION
                        + ". Chưa bật: " + missing + ". Xem docs/DATABASE_MIGRATION.md.";
            }
            return "Database ở migration V" + version + ".";
        }
    }

    private SchemaStatus() {
    }

    public static Result read() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COALESCE(MAX(version), 0) FROM schema_migrations");
             ResultSet result = statement.executeQuery()) {
            result.next();
            return new Result(result.getInt(1), false);
        } catch (SQLException exception) {
            if ("42S02".equals(exception.getSQLState()) || exception.getErrorCode() == 1146) {
                return new Result(0, true);
            }
            throw exception;
        }
    }
}
