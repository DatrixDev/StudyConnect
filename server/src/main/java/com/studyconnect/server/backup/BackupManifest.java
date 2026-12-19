package com.studyconnect.server.backup;

import java.util.List;

/**
 * Mô tả nội dung một bản sao lưu, lưu ở mục {@code manifest.json} trong tệp zip. Mỗi mục dữ liệu có SHA-256 riêng
 * để kiểm tra từng phần trước khi khôi phục. Không chứa mật khẩu, token hay khóa.
 */
public record BackupManifest(int format, String createdAt, String kind, String requestedBy, Database database,
                             List<Entry> entries, List<Storage> storage, List<Component> components,
                             List<MissingFile> missingFiles) {

    public static final int FORMAT = 1;
    public static final String NAME = "manifest.json";
    public static final String DATABASE_ENTRY = "database/studyconnect.sql";

    public record Database(String name, Integer schemaVersion, List<Table> tables, int triggers, int views,
                           String entry) {
        public long totalRows() {
            return tables == null ? 0 : tables.stream().mapToLong(Table::rows).sum();
        }
    }

    public record Table(String name, long rows) {
    }

    /** Một mục trong zip (database, tệp tải lên, cấu hình, snapshot) với kích thước và SHA-256. */
    public record Entry(String path, long bytes, String sha256) {
    }

    /**
     * Một thư mục lưu trữ của Server được sao lưu, ví dụ {@code posts} → server-data/uploads/posts.
     *
     * @param skipped đường dẫn tương đối bị bỏ qua (liên kết tượng trưng, tệp không đọc được) kèm lý do
     */
    public record Storage(String component, String directory, int files, long bytes, List<String> skipped) {
    }

    /** Trạng thái từng thành phần: OK, SKIPPED (chưa cấu hình) hoặc FAILED (kèm lý do). */
    public record Component(String name, String status, String detail) {
        public boolean failed() {
            return "FAILED".equals(status);
        }
    }

    /** Tệp được database tham chiếu nhưng không có trong kho lúc sao lưu. */
    public record MissingFile(String component, String name) {
    }

    public Entry entry(String path) {
        if (entries == null) return null;
        for (Entry entry : entries) {
            if (entry.path().equals(path)) return entry;
        }
        return null;
    }
}
