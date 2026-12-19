package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.UserDTO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;


public class InMemoryDocumentDAO extends DocumentDAO {
    private final InMemoryStudyGroupDAO studyGroups;
    private final InMemoryUserDAO users;
    private final Map<Long, Row> rows = new LinkedHashMap<>();
    private final List<Report> reports = new ArrayList<>();
    private long nextId = 1;
    private long clock = 1_800_000_000_000L;

    public InMemoryDocumentDAO(InMemoryStudyGroupDAO studyGroups, InMemoryUserDAO users) {
        this.studyGroups = studyGroups;
        this.users = users;
    }

    private static final class Row {
        NewDocument data;
        long id;
        String title;
        String description;
        String subject;
        String visibility;
        Long studyGroupId;
        String status = DocumentDTO.ACTIVE;
        int downloads;
        long createdAt;
        long updatedAt;
    }

    private record Report(long documentId, long reporterId, String reason, String detail, String[] status) {
    }

    @Override
    public synchronized Optional<DocumentDTO> findById(long documentId, long viewerId) throws SQLException {
        Row row = rows.get(documentId);
        return row == null ? Optional.empty() : Optional.of(map(row, viewerId));
    }

    @Override
    public synchronized Optional<String> findStoredName(long documentId) {
        Row row = rows.get(documentId);
        return row == null ? Optional.empty() : Optional.of(row.data.storedName());
    }

    @Override
    public synchronized InsertResult insert(NewDocument document) {
        for (Row row : rows.values()) {
            if (row.data.uploaderId() == document.uploaderId() && row.data.requestId().equals(document.requestId())) {
                return new InsertResult(row.id, false, row.data.storedName());
            }
        }
        Row row = new Row();
        row.id = nextId++;
        row.data = document;
        row.title = document.title();
        row.description = document.description();
        row.subject = document.subject();
        row.visibility = document.visibility();
        row.studyGroupId = document.studyGroupId();
        row.createdAt = row.updatedAt = clock += 1000;
        rows.put(row.id, row);
        return new InsertResult(row.id, true, document.storedName());
    }

    @Override
    public synchronized List<DocumentDTO> search(long viewerId, String scope, long studyGroupId, String query,
                                                 String subject, String fileKind, int offset, int limit)
            throws SQLException {
        List<DocumentDTO> result = new ArrayList<>();
        List<Row> ordered = new ArrayList<>(rows.values());
        ordered.sort(Comparator.comparingLong((Row row) -> row.createdAt).reversed());
        for (Row row : ordered) {
            boolean visible = DocumentDTO.PUBLIC.equals(row.visibility) || isActiveMember(row.studyGroupId, viewerId);
            if (!visible) continue;
            if (DocumentCommandDTO.SCOPE_MINE.equals(scope)) {
                if (row.data.uploaderId() != viewerId || DocumentDTO.DELETED.equals(row.status)) continue;
            } else {
                if (!DocumentDTO.ACTIVE.equals(row.status)) continue;
                if (DocumentCommandDTO.SCOPE_PUBLIC.equals(scope) && !DocumentDTO.PUBLIC.equals(row.visibility)) continue;
                if (DocumentCommandDTO.SCOPE_GROUPS.equals(scope) && DocumentDTO.PUBLIC.equals(row.visibility)) continue;
            }
            if (studyGroupId > 0 && (row.studyGroupId == null || row.studyGroupId != studyGroupId)) continue;
            if (query != null && !contains(row.title, query) && !contains(row.description, query)
                    && !contains(row.data.originalName(), query)) continue;
            if (subject != null && !contains(row.subject, subject)) continue;
            if (fileKind != null && !fileKind.equals(row.data.fileKind())) continue;
            result.add(map(row, viewerId));
        }
        int from = Math.min(offset, result.size());
        return new ArrayList<>(result.subList(from, Math.min(result.size(), from + limit)));
    }

    @Override
    public synchronized void updateMetadata(long documentId, String title, String description, String subject,
                                            String visibility, Long studyGroupId) {
        Row row = rows.get(documentId);
        if (row == null || DocumentDTO.DELETED.equals(row.status)) throw new NoSuchElementException("Không tìm thấy tài liệu");
        row.title = title;
        row.description = description;
        row.subject = subject;
        row.visibility = visibility;
        row.studyGroupId = studyGroupId;
        row.updatedAt = clock += 1000;
    }

    @Override
    public synchronized boolean softDelete(long documentId, Long actorId) {
        Row row = rows.get(documentId);
        if (row == null || DocumentDTO.DELETED.equals(row.status)) return false;
        row.status = DocumentDTO.DELETED;
        return true;
    }

    @Override
    public synchronized boolean setStatus(long documentId, String status) {
        Row row = rows.get(documentId);
        if (row == null || status.equals(row.status)) return false;
        row.status = status;
        return true;
    }

    @Override
    public synchronized void incrementDownloads(long documentId) {
        Row row = rows.get(documentId);
        if (row != null) row.downloads++;
    }

    @Override
    public synchronized boolean createReport(long documentId, long reporterId, String reason, String detail) {
        for (Report report : reports) {
            if (report.documentId() == documentId && report.reporterId() == reporterId
                    && "OPEN".equals(report.status()[0])) return false;
        }
        reports.add(new Report(documentId, reporterId, reason, detail, new String[]{"OPEN"}));
        return true;
    }

    @Override
    public synchronized int resolveOpenReports(long documentId, String status, String note) {
        int count = 0;
        for (Report report : reports) {
            if (report.documentId() == documentId && "OPEN".equals(report.status()[0])) {
                report.status()[0] = status;
                count++;
            }
        }
        return count;
    }

    @Override
    public synchronized long countOpenReports() {
        return reports.stream().filter(report -> "OPEN".equals(report.status()[0])).count();
    }

    @Override
    public synchronized long countDocuments() {
        return rows.values().stream().filter(row -> DocumentDTO.ACTIVE.equals(row.status)).count();
    }

    public synchronized int downloads(long documentId) {
        Row row = rows.get(documentId);
        return row == null ? 0 : row.downloads;
    }

    public synchronized String status(long documentId) {
        Row row = rows.get(documentId);
        return row == null ? null : row.status;
    }

    private boolean isActiveMember(Long studyGroupId, long viewerId) throws SQLException {
        if (studyGroupId == null) return false;
        StudyGroupDTO group = studyGroups.findById(studyGroupId, viewerId).orElse(null);
        return group != null && group.isMember() && "ACTIVE".equals(group.getStatus());
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private DocumentDTO map(Row row, long viewerId) throws SQLException {
        DocumentDTO document = new DocumentDTO();
        document.setId(row.id);
        document.setUploaderId(row.data.uploaderId());
        document.setTitle(row.title);
        document.setDescription(row.description);
        document.setSubject(row.subject);
        document.setFileKind(row.data.fileKind());
        document.setOriginalName(row.data.originalName());
        document.setExtension(row.data.extension());
        document.setMimeType(row.data.mimeType());
        document.setSizeBytes(row.data.sizeBytes());
        document.setVisibility(row.visibility);
        document.setStudyGroupId(row.studyGroupId == null ? 0 : row.studyGroupId);
        document.setStatus(row.status);
        document.setDownloadCount(row.downloads);
        document.setCreatedAt(row.createdAt);
        document.setUpdatedAt(row.updatedAt);
        UserDTO uploader = users.findById(row.data.uploaderId()).orElse(null);
        document.setUploaderName(uploader == null ? "?" : uploader.getFullName());
        if (row.studyGroupId != null) {
            studyGroups.findById(row.studyGroupId, viewerId).ifPresent(group -> {
                document.setStudyGroupName(group.getName());
                document.setChatGroupId(group.getChatGroupId());
            });
        }
        for (Report report : reports) {
            if (report.documentId() == row.id && report.reporterId() == viewerId && "OPEN".equals(report.status()[0])) {
                document.setReportedByMe(true);
            }
        }
        return document;
    }
}
