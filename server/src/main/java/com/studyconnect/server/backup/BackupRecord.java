package com.studyconnect.server.backup;

import java.util.List;

/**
 * Trạng thái một bản sao lưu, lưu ở tệp {@code <tên>.zip.json} cạnh tệp zip (không lưu trong database, để danh
 * sách bản sao lưu vẫn còn sau khi khôi phục database về thời điểm cũ).
 *
 * <p>{@code status}: COMPLETED (đủ mọi thành phần), PARTIAL (database và tệp đủ, thành phần phụ như Qdrant/n8n
 * lỗi), FAILED, MISSING (tệp zip đã mất). {@code verifyStatus}: UNVERIFIED, CHECKSUM_OK, VERIFIED (đã khôi phục thử
 * thành công), FAILED. Theo spec §28, bản sao lưu chỉ được coi là hoàn thành khi đã khôi phục thử.</p>
 */
public record BackupRecord(String name, String kind, String status, String createdAt, String finishedAt,
                           long bytes, String sha256, String requestedBy, Integer schemaVersion, int tables,
                           long rows, int files, long fileBytes, int missingFiles,
                           List<BackupManifest.Component> components, String verifyStatus, String verifiedAt,
                           String verifyDetail, String offsiteStatus, String error, long durationMillis) {

    public static final String COMPLETED = "COMPLETED";
    public static final String PARTIAL = "PARTIAL";
    public static final String FAILED = "FAILED";
    public static final String MISSING = "MISSING";

    public static final String UNVERIFIED = "UNVERIFIED";
    public static final String CHECKSUM_OK = "CHECKSUM_OK";
    public static final String VERIFIED = "VERIFIED";
    public static final String VERIFY_FAILED = "FAILED";

    public boolean usable() {
        return COMPLETED.equals(status) || PARTIAL.equals(status);
    }

    public boolean verified() {
        return VERIFIED.equals(verifyStatus);
    }

    public BackupRecord withStatus(String newStatus) {
        return new BackupRecord(name, kind, newStatus, createdAt, finishedAt, bytes, sha256, requestedBy,
                schemaVersion, tables, rows, files, fileBytes, missingFiles, components, verifyStatus, verifiedAt,
                verifyDetail, offsiteStatus, error, durationMillis);
    }

    public BackupRecord withVerification(String status, String at, String detail) {
        return new BackupRecord(name, kind, this.status, createdAt, finishedAt, bytes, sha256, requestedBy,
                schemaVersion, tables, rows, files, fileBytes, missingFiles, components, status, at, detail,
                offsiteStatus, error, durationMillis);
    }

    public BackupRecord withOffsite(String status) {
        return new BackupRecord(name, kind, this.status, createdAt, finishedAt, bytes, sha256, requestedBy,
                schemaVersion, tables, rows, files, fileBytes, missingFiles, components, verifyStatus, verifiedAt,
                verifyDetail, status, error, durationMillis);
    }

    public static String kindLabel(String kind) {
        if (kind == null) return "--";
        return switch (kind) {
            case "MANUAL" -> "Thủ công";
            case "SCHEDULED" -> "Tự động";
            case "PRE_RESTORE" -> "Trước khôi phục";
            default -> kind;
        };
    }

    public static String statusLabel(String status) {
        if (status == null) return "--";
        return switch (status) {
            case COMPLETED -> "Đã tạo";
            case PARTIAL -> "Thiếu thành phần phụ";
            case FAILED -> "Thất bại";
            case MISSING -> "Mất tệp";
            default -> status;
        };
    }

    public static String verifyLabel(String status) {
        if (status == null) return "Chưa kiểm thử";
        return switch (status) {
            case UNVERIFIED -> "Chưa kiểm thử khôi phục";
            case CHECKSUM_OK -> "Checksum đúng, chưa khôi phục thử";
            case VERIFIED -> "Đã khôi phục thử thành công";
            case VERIFY_FAILED -> "Kiểm tra thất bại";
            default -> status;
        };
    }
}
