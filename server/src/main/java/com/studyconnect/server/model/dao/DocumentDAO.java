package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.server.model.database.DatabaseConnection;
import com.studyconnect.server.model.database.SchemaFeatures;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;


public class DocumentDAO {
    public record NewDocument(long uploaderId, String requestId, String title, String description, String subject,
                              String fileKind, String originalName, String extension, String mimeType,
                              long sizeBytes, String sha256, String storedName, String visibility,
                              Long studyGroupId) {
    }

    public record InsertResult(long id, boolean created, String storedName) {
    }

    public record AdminDocumentRow(long id, String title, String subject, String fileKind, String originalName,
                                   String mimeType, long sizeBytes, String storedName, long uploaderId,
                                   String uploaderName, String visibility, Long studyGroupId, String groupName,
                                   String status, int downloadCount, int openReports, long createdAt,
                                   long updatedAt) {
    }

    public record AdminReportRow(long id, long documentId, String documentTitle, String documentStatus,
                                 long reporterId, String reporterName, String reason, String detail,
                                 String status, String resolutionNote, long createdAt, long resolvedAt) {
    }

    private static final String COLUMNS_HEAD = """
            SELECT d.id, d.uploader_id, d.title, d.description, d.subject, d.file_kind, d.original_name,
                   d.extension, d.mime_type, d.size_bytes, d.visibility, d.study_group_id, d.status,
                   d.download_count, %s AS view_count, d.created_at, d.updated_at, d.stored_name,
                   COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS uploader_name, u.avatar_url,
                   g.name AS group_name, s.chat_group_id,
            """;
    private static final String COLUMNS_TAIL = """
              FROM documents d
              JOIN users u ON u.id = d.uploader_id
              LEFT JOIN study_groups s ON s.id = d.study_group_id
              LEFT JOIN chat_groups g ON g.id = s.chat_group_id
            """;
    /**
     * Từ V11 báo cáo tài liệu nằm trong content_reports (đã chép dữ liệu cũ); trước V11 vẫn đọc document_reports.
     */
    static boolean useContentReports() {
        return SchemaFeatures.contentReports();
    }

    /** Từ V12 có documents.view_count; trước V12 lượt xem luôn là 0. */
    static String viewCountColumn() {
        return SchemaFeatures.documentStats() ? "d.view_count" : "0";
    }

    private static String columns() {
        String reportedByMe = useContentReports()
                ? "EXISTS (SELECT 1 FROM content_reports r WHERE r.target_type = 'DOCUMENT' AND r.target_id = d.id"
                + " AND r.reporter_id = ? AND r.status IN ('PENDING', 'IN_REVIEW')) AS reported_by_me\n"
                : "EXISTS (SELECT 1 FROM document_reports r WHERE r.document_id = d.id AND r.reporter_id = ?"
                + " AND r.status = 'OPEN') AS reported_by_me\n";
        return COLUMNS_HEAD.formatted(viewCountColumn()) + "       " + reportedByMe + COLUMNS_TAIL;
    }

    static String openReportsColumn() {
        return useContentReports()
                ? "(SELECT COUNT(*) FROM content_reports r WHERE r.target_type = 'DOCUMENT' AND r.target_id = d.id"
                + " AND r.status IN ('PENDING', 'IN_REVIEW')) AS open_reports"
                : "(SELECT COUNT(*) FROM document_reports r WHERE r.document_id = d.id AND r.status = 'OPEN')"
                + " AS open_reports";
    }


    public Optional<DocumentDTO> findById(long documentId, long viewerId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(columns() + " WHERE d.id = ?")) {
            statement.setLong(1, viewerId);
            statement.setLong(2, documentId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        }
    }

    public Optional<String> findStoredName(long documentId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT stored_name FROM documents WHERE id = ?")) {
            statement.setLong(1, documentId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getString(1)) : Optional.empty();
            }
        }
    }


    public InsertResult insert(NewDocument document) throws SQLException {
        String sql = """
                INSERT INTO documents (uploader_id, client_request_id, title, description, subject, file_kind,
                                       original_name, extension, mime_type, size_bytes, sha256, stored_name,
                                       visibility, study_group_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection()) {
            Optional<InsertResult> existing = findByRequest(connection, document.uploaderId(), document.requestId());
            if (existing.isPresent()) return existing.get();
            try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                statement.setLong(1, document.uploaderId());
                statement.setString(2, document.requestId());
                statement.setString(3, document.title());
                setNullable(statement, 4, document.description());
                statement.setString(5, document.subject());
                statement.setString(6, document.fileKind());
                statement.setString(7, document.originalName());
                statement.setString(8, document.extension());
                statement.setString(9, document.mimeType());
                statement.setLong(10, document.sizeBytes());
                statement.setString(11, document.sha256());
                statement.setString(12, document.storedName());
                statement.setString(13, document.visibility());
                if (document.studyGroupId() == null) statement.setNull(14, Types.BIGINT);
                else statement.setLong(14, document.studyGroupId());
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Không nhận được ID tài liệu");
                    return new InsertResult(keys.getLong(1), true, document.storedName());
                }
            } catch (SQLIntegrityConstraintViolationException duplicate) {

                return findByRequest(connection, document.uploaderId(), document.requestId()).orElseThrow(() -> duplicate);
            }
        }
    }

    private Optional<InsertResult> findByRequest(Connection connection, long uploaderId, String requestId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, stored_name FROM documents WHERE uploader_id = ? AND client_request_id = ?")) {
            statement.setLong(1, uploaderId);
            statement.setString(2, requestId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(new InsertResult(result.getLong(1), false, result.getString(2)))
                        : Optional.empty();
            }
        }
    }


    public List<DocumentDTO> search(long viewerId, String scope, long studyGroupId, String query, String subject,
                                    String fileKind, int offset, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(columns()).append("""
                  LEFT JOIN chat_group_members me
                         ON me.group_id = s.chat_group_id AND me.user_id = ? AND me.status = 'ACTIVE'
                 WHERE (d.visibility = 'PUBLIC' OR (me.user_id IS NOT NULL AND g.status = 'ACTIVE'))
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(viewerId);
        parameters.add(viewerId);
        if (DocumentCommandDTO.SCOPE_MINE.equals(scope)) {
            sql.append(" AND d.uploader_id = ? AND d.status IN ('ACTIVE', 'HIDDEN')");
            parameters.add(viewerId);
        } else {
            sql.append(" AND d.status = 'ACTIVE'");
            if (DocumentCommandDTO.SCOPE_PUBLIC.equals(scope)) sql.append(" AND d.visibility = 'PUBLIC'");
            if (DocumentCommandDTO.SCOPE_GROUPS.equals(scope)) sql.append(" AND d.visibility = 'STUDY_GROUP'");
        }
        if (studyGroupId > 0) {
            sql.append(" AND d.study_group_id = ?");
            parameters.add(studyGroupId);
        }
        if (query != null && !query.isBlank()) {
            String pattern = "%" + StudyGroupDAO.escapeLike(query.trim()) + "%";
            sql.append(" AND (d.title LIKE ? OR d.description LIKE ? OR d.original_name LIKE ?)");
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        if (subject != null && !subject.isBlank()) {
            sql.append(" AND d.subject LIKE ?");
            parameters.add("%" + StudyGroupDAO.escapeLike(subject.trim()) + "%");
        }
        if (fileKind != null && !fileKind.isBlank()) {
            sql.append(" AND d.file_kind = ?");
            parameters.add(fileKind);
        }
        sql.append(" ORDER BY d.created_at DESC, d.id DESC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        List<DocumentDTO> documents = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            bind(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) documents.add(map(result));
            }
        }
        return documents;
    }

    public void updateMetadata(long documentId, String title, String description, String subject,
                               String visibility, Long studyGroupId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE documents SET title = ?, description = ?, subject = ?, visibility = ?, study_group_id = ?
                      WHERE id = ? AND status <> 'DELETED'
                     """)) {
            statement.setString(1, title);
            setNullable(statement, 2, description);
            statement.setString(3, subject);
            statement.setString(4, visibility);
            if (studyGroupId == null) statement.setNull(5, Types.BIGINT);
            else statement.setLong(5, studyGroupId);
            statement.setLong(6, documentId);
            if (statement.executeUpdate() == 0) throw new java.util.NoSuchElementException("Không tìm thấy tài liệu");
        }
    }


    public boolean softDelete(long documentId, Long actorId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE documents SET status = 'DELETED', deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                      WHERE id = ? AND status <> 'DELETED'
                     """)) {
            if (actorId == null) statement.setNull(1, Types.BIGINT);
            else statement.setLong(1, actorId);
            statement.setLong(2, documentId);
            return statement.executeUpdate() > 0;
        }
    }


    public boolean setStatus(long documentId, String status) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE documents
                        SET status = ?,
                            deleted_at = CASE WHEN ? = 'DELETED' THEN COALESCE(deleted_at, CURRENT_TIMESTAMP) ELSE NULL END,
                            deleted_by = CASE WHEN ? = 'DELETED' THEN deleted_by ELSE NULL END
                      WHERE id = ? AND status <> ?
                     """)) {
            statement.setString(1, status);
            statement.setString(2, status);
            statement.setString(3, status);
            statement.setLong(4, documentId);
            statement.setString(5, status);
            return statement.executeUpdate() > 0;
        }
    }

    public void incrementDownloads(long documentId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE documents SET download_count = download_count + 1 WHERE id = ?")) {
            statement.setLong(1, documentId);
            statement.executeUpdate();
        }
    }


    public boolean createReport(long documentId, long reporterId, String reason, String detail) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO document_reports (document_id, reporter_id, reason, detail) VALUES (?, ?, ?, ?)
                     """)) {
            statement.setLong(1, documentId);
            statement.setLong(2, reporterId);
            statement.setString(3, reason);
            setNullable(statement, 4, detail);
            statement.executeUpdate();
            return true;
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            return false;
        }
    }



    public List<AdminDocumentRow> findForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT d.id, d.title, d.subject, d.file_kind, d.original_name, d.mime_type, d.size_bytes,
                       d.stored_name, d.uploader_id, COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS uploader_name,
                       d.visibility, d.study_group_id, g.name AS group_name, d.status, d.download_count,
                       d.created_at, d.updated_at,
                       %s
                  FROM documents d
                  JOIN users u ON u.id = d.uploader_id
                  LEFT JOIN study_groups s ON s.id = d.study_group_id
                  LEFT JOIN chat_groups g ON g.id = s.chat_group_id
                 ORDER BY d.id DESC LIMIT ?
                """.formatted(openReportsColumn());
        List<AdminDocumentRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    long groupId = result.getLong("study_group_id");
                    rows.add(new AdminDocumentRow(result.getLong("id"), result.getString("title"),
                            result.getString("subject"), result.getString("file_kind"),
                            result.getString("original_name"), result.getString("mime_type"),
                            result.getLong("size_bytes"), result.getString("stored_name"),
                            result.getLong("uploader_id"), result.getString("uploader_name"),
                            result.getString("visibility"), result.wasNull() ? null : groupId,
                            result.getString("group_name"), result.getString("status"),
                            result.getInt("download_count"), result.getInt("open_reports"),
                            millis(result.getTimestamp("created_at")), millis(result.getTimestamp("updated_at"))));
                }
            }
        }
        return rows;
    }

    public List<AdminReportRow> findReportsForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT r.id, r.document_id, d.title, d.status AS document_status, r.reporter_id,
                       COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS reporter_name, r.reason, r.detail,
                       r.status, r.resolution_note, r.created_at, r.resolved_at
                  FROM document_reports r
                  JOIN documents d ON d.id = r.document_id
                  JOIN users u ON u.id = r.reporter_id
                 ORDER BY (r.status = 'OPEN') DESC, r.id DESC LIMIT ?
                """;
        List<AdminReportRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new AdminReportRow(result.getLong("id"), result.getLong("document_id"),
                            result.getString("title"), result.getString("document_status"),
                            result.getLong("reporter_id"), result.getString("reporter_name"),
                            result.getString("reason"), result.getString("detail"), result.getString("status"),
                            result.getString("resolution_note"), millis(result.getTimestamp("created_at")),
                            millis(result.getTimestamp("resolved_at"))));
                }
            }
        }
        return rows;
    }


    public boolean resolveReport(long reportId, String status, String note) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE document_reports SET status = ?, resolution_note = ?, resolved_at = CURRENT_TIMESTAMP
                      WHERE id = ? AND status = 'OPEN'
                     """)) {
            statement.setString(1, status);
            setNullable(statement, 2, note);
            statement.setLong(3, reportId);
            return statement.executeUpdate() > 0;
        }
    }


    public int resolveOpenReports(long documentId, String status, String note) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE document_reports SET status = ?, resolution_note = ?, resolved_at = CURRENT_TIMESTAMP
                      WHERE document_id = ? AND status = 'OPEN'
                     """)) {
            statement.setString(1, status);
            setNullable(statement, 2, note);
            statement.setLong(3, documentId);
            return statement.executeUpdate();
        }
    }

    /** Tài liệu chưa xóa của một người, nhiều lượt tải nhất trước (thống kê đóng góp). */
    public List<DocumentDTO> findTopByUploader(long uploaderId, int limit) throws SQLException {
        String sql = columns() + " WHERE d.uploader_id = ? AND d.status <> 'DELETED'"
                + " ORDER BY d.download_count DESC, d.id DESC LIMIT ?";
        List<DocumentDTO> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, uploaderId);
            statement.setLong(2, uploaderId);
            statement.setInt(3, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) rows.add(map(result));
            }
        }
        return rows;
    }

    /** Tài liệu chưa xóa của chính người tải lên có cùng SHA-256 (khác yêu cầu tải lên này). */
    public Optional<DocumentDTO> findOwnDuplicate(long uploaderId, String sha256, String requestId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT id FROM documents
                      WHERE uploader_id = ? AND sha256 = ? AND status <> 'DELETED' AND client_request_id <> ?
                      ORDER BY id LIMIT 1
                     """)) {
            statement.setLong(1, uploaderId);
            statement.setString(2, sha256);
            statement.setString(3, requestId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return findById(result.getLong(1), uploaderId);
            }
        }
    }

    public long countDocuments() throws SQLException {
        return count("SELECT COUNT(*) FROM documents WHERE status = 'ACTIVE'");
    }

    public long countOpenReports() throws SQLException {
        return count(useContentReports()
                ? "SELECT COUNT(*) FROM content_reports WHERE target_type = 'DOCUMENT' AND status IN ('PENDING', 'IN_REVIEW')"
                : "SELECT COUNT(*) FROM document_reports WHERE status = 'OPEN'");
    }

    private long count(String sql) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }



    private static DocumentDTO map(ResultSet result) throws SQLException {
        DocumentDTO document = new DocumentDTO();
        document.setId(result.getLong("id"));
        document.setUploaderId(result.getLong("uploader_id"));
        document.setTitle(result.getString("title"));
        document.setDescription(result.getString("description"));
        document.setSubject(result.getString("subject"));
        document.setFileKind(result.getString("file_kind"));
        document.setOriginalName(result.getString("original_name"));
        document.setExtension(result.getString("extension"));
        document.setMimeType(result.getString("mime_type"));
        document.setSizeBytes(result.getLong("size_bytes"));
        document.setVisibility(result.getString("visibility"));
        document.setStudyGroupId(result.getLong("study_group_id"));
        document.setStatus(result.getString("status"));
        document.setDownloadCount(result.getInt("download_count"));
        document.setViewCount(result.getInt("view_count"));
        document.setCreatedAt(millis(result.getTimestamp("created_at")));
        document.setUpdatedAt(millis(result.getTimestamp("updated_at")));
        document.setUploaderName(result.getString("uploader_name"));
        document.setUploaderAvatarUrl(result.getString("avatar_url"));
        document.setStudyGroupName(result.getString("group_name"));
        document.setChatGroupId(result.getLong("chat_group_id"));
        document.setReportedByMe(result.getBoolean("reported_by_me"));
        return document;
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }

    private static void setNullable(PreparedStatement statement, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) statement.setNull(index, Types.VARCHAR);
        else statement.setString(index, value);
    }

    private static void bind(PreparedStatement statement, List<?> parameters) throws SQLException {
        for (int index = 0; index < parameters.size(); index++) {
            Object value = parameters.get(index);
            if (value instanceof Long number) statement.setLong(index + 1, number);
            else if (value instanceof Integer number) statement.setInt(index + 1, number);
            else statement.setString(index + 1, value == null ? null : value.toString());
        }
    }
}
