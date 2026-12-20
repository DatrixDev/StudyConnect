package com.studyconnect.server.service;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.DocumentEventDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;


public class DocumentService {
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 50;
    public static final int MAX_OFFSET = 10_000;
    public static final int MAX_QUERY_LENGTH = 200;
    public static final int MAX_REPORT_DETAIL = 1000;
    public static final int MAX_ADMIN_NOTE = 500;

    private final DocumentDAO dao;
    private final StudyGroupDAO studyGroups;
    private final long maxBytes;
    private volatile DocumentStatsService stats;


    public DocumentService(DocumentDAO dao, StudyGroupDAO studyGroups, long maxBytes) {
        if (dao == null || studyGroups == null) throw new IllegalArgumentException("DAO không được null");
        if (maxBytes <= 0) throw new IllegalArgumentException("Dung lượng tối đa không hợp lệ");
        this.dao = dao;
        this.studyGroups = studyGroups;
        this.maxBytes = maxBytes;
    }

    public long getMaxBytes() {
        return maxBytes;
    }

    public DocumentDAO getDao() {
        return dao;
    }

    /** Bật quota, đếm lượt tải/xem chống tự tăng và bảng xếp hạng (Giai đoạn 3). */
    public void useStats(DocumentStatsService stats) {
        this.stats = stats;
        if (stats != null) {
            stats.setMaxFileBytes(maxBytes);
            stats.setOwnDocuments(DocumentStatsService.fromLibrary(this));
        }
    }

    public DocumentStatsService getStats() {
        return stats;
    }


    public record UploadPlan(long uploaderId, String requestId, String title, String description, String subject,
                             String visibility, Long studyGroupId, String originalName,
                             DocumentFormats.Format format, long sizeBytes) {
    }


    public record Saved(DocumentDTO document, boolean created, String storedName, Change change) {
    }


    public record Change(DocumentEventDTO event, Set<Long> recipients, boolean broadcast) {
    }

    public record Readable(DocumentDTO document, String storedName) {
    }

    private record Target(String visibility, Long studyGroupId) {
    }

    private record Fields(String title, String description, String subject) {
    }



    public UploadPlan prepareUpload(long uploaderId, DocumentCommandDTO meta, String fileName, long length)
            throws SQLException {
        if (meta == null) throw new IllegalArgumentException("Thiếu thông tin tài liệu");
        String requestId = requireRequestId(meta.getRequestId());
        Fields fields = validateFields(meta);
        Target target = requireTarget(uploaderId, meta.getVisibility(), meta.getStudyGroupId());
        String name = DocumentFormats.sanitizeFileName(fileName);
        DocumentFormats.Format format = DocumentFormats.forFileName(name)
                .orElseThrow(() -> new IllegalArgumentException("Định dạng tệp không được hỗ trợ"));
        if (length <= 0) throw new IllegalArgumentException("Tệp không có dữ liệu");
        if (length > maxBytes) {
            throw new IllegalArgumentException("Tệp vượt quá giới hạn " + DocumentFormats.formatSize(maxBytes));
        }
        DocumentStatsService quota = stats;
        if (quota != null) quota.checkUpload(uploaderId, length);
        return new UploadPlan(uploaderId, requestId, fields.title(), fields.description(), fields.subject(),
                target.visibility(), target.studyGroupId(), name, format, length);
    }


    public Saved saveUpload(UploadPlan plan, String storedName, String sha256) throws SQLException {
        requireTarget(plan.uploaderId(), plan.visibility(), plan.studyGroupId() == null ? 0 : plan.studyGroupId());
        // Chống spam: một người không tải lại đúng tệp mình đã chia sẻ (tải lại cùng yêu cầu vẫn được, do Client thử lại).
        Optional<DocumentDTO> duplicate = dao.findOwnDuplicate(plan.uploaderId(), sha256, plan.requestId());
        if (duplicate.isPresent()) {
            throw new IllegalStateException("Bạn đã chia sẻ tệp này trong tài liệu \"" + duplicate.get().getTitle()
                    + "\". Hãy sửa tài liệu cũ thay vì tải lên lại.");
        }
        DocumentDAO.InsertResult result = dao.insert(new DocumentDAO.NewDocument(plan.uploaderId(), plan.requestId(),
                plan.title(), plan.description(), plan.subject(), plan.format().kind(), plan.originalName(),
                plan.format().extension(), plan.format().mimeType(), plan.sizeBytes(), sha256, storedName,
                plan.visibility(), plan.studyGroupId()));
        DocumentDTO document = requireVisible(plan.uploaderId(), result.id(), new HashMap<>());
        Change change = result.created() ? change(document, DocumentEventDTO.CREATED, plan.uploaderId(), null) : null;
        return new Saved(document, result.created(), result.storedName(), change);
    }



    public List<DocumentDTO> search(long viewerId, DocumentCommandDTO command) throws SQLException {
        DocumentCommandDTO query = command == null ? new DocumentCommandDTO() : command;
        String scope = query.getScope() == null || query.getScope().isBlank()
                ? DocumentCommandDTO.SCOPE_ALL : query.getScope();
        if (!Set.of(DocumentCommandDTO.SCOPE_ALL, DocumentCommandDTO.SCOPE_PUBLIC, DocumentCommandDTO.SCOPE_GROUPS,
                DocumentCommandDTO.SCOPE_MINE).contains(scope)) {
            throw new IllegalArgumentException("Phạm vi tìm kiếm không hợp lệ");
        }
        Map<Long, Optional<StudyGroupDTO>> groupCache = new HashMap<>();
        if (query.getStudyGroupId() > 0) {

            requireGroupMember(viewerId, query.getStudyGroupId(), groupCache);
        } else if (query.getStudyGroupId() < 0) {
            throw new IllegalArgumentException("Mã nhóm học tập không hợp lệ");
        }
        String kind = blankToNull(query.getFileKind());
        if (kind != null && !DocumentFormats.isKind(kind)) throw new IllegalArgumentException("Loại tài liệu không hợp lệ");
        String text = limit(blankToNull(query.getQuery()), MAX_QUERY_LENGTH, "Từ khóa");
        String subject = limit(blankToNull(query.getSubject()), DocumentFormats.MAX_SUBJECT_LENGTH, "Môn học");
        int size = query.getLimit() <= 0 ? DEFAULT_PAGE_SIZE : Math.min(query.getLimit(), MAX_PAGE_SIZE);
        if (query.getOffset() < 0 || query.getOffset() > MAX_OFFSET) throw new IllegalArgumentException("Vị trí trang không hợp lệ");
        List<DocumentDTO> documents = dao.search(viewerId, scope, query.getStudyGroupId(), text, subject, kind,
                query.getOffset(), size);
        for (DocumentDTO document : documents) decorate(document, viewerId, groupFor(document, viewerId, groupCache));
        return documents;
    }

    public DocumentDTO get(long viewerId, long documentId) throws SQLException {
        return requireVisible(viewerId, documentId, new HashMap<>());
    }


    public Readable requireReadable(long viewerId, long documentId) throws SQLException {
        DocumentDTO document = requireVisible(viewerId, documentId, new HashMap<>());
        String storedName = dao.findStoredName(documentId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
        return new Readable(document, storedName);
    }

    /** Ghi lượt tải; người tải lên tự tải tài liệu của mình không được tính. */
    public void recordDownload(long userId, DocumentDTO document) {
        if (document == null) return;
        DocumentStatsService counter = stats;
        if (counter != null) {
            counter.recordDownload(userId, document);
            return;
        }
        if (userId == document.getUploaderId()) return;
        try {
            dao.incrementDownloads(document.getId());
        } catch (SQLException ignored) {
            // Lượt tải không được tính không làm hỏng việc tải tệp.
        }
    }

    /** Ghi lượt xem (mở chi tiết hoặc xem trước); chỉ có từ V12. */
    public void recordView(long userId, DocumentDTO document) {
        DocumentStatsService counter = stats;
        if (counter != null) counter.recordView(userId, document);
    }



    public record Updated(DocumentDTO document, Change change) {
    }

    public Updated update(long viewerId, DocumentCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin tài liệu");
        DocumentDTO current = requireVisible(viewerId, command.getDocumentId(), new HashMap<>());
        if (current.getUploaderId() != viewerId) {
            throw new SecurityException("Chỉ người tải lên được sửa thông tin tài liệu");
        }
        if (current.isHidden()) throw new IllegalStateException("Tài liệu đang bị quản trị viên ẩn, không thể sửa");
        Fields fields = validateFields(command);
        Target target = requireTarget(viewerId, command.getVisibility(), command.getStudyGroupId());
        Set<Long> before = recipients(current);
        boolean wasPublic = !current.isGroupDocument();
        dao.updateMetadata(current.getId(), fields.title(), fields.description(), fields.subject(),
                target.visibility(), target.studyGroupId());
        DocumentDTO updated = requireVisible(viewerId, current.getId(), new HashMap<>());
        Change change = change(updated, DocumentEventDTO.UPDATED, viewerId, before);
        if (wasPublic && !change.broadcast()) change = new Change(change.event(), change.recipients(), true);
        return new Updated(updated, change);
    }

    public Change delete(long viewerId, long documentId) throws SQLException {
        Map<Long, Optional<StudyGroupDTO>> cache = new HashMap<>();
        DocumentDTO document = requireVisible(viewerId, documentId, cache);
        if (!document.isCanDelete()) {
            throw new SecurityException("Chỉ người tải lên hoặc quản lý nhóm học tập được xóa tài liệu này");
        }
        if (!dao.softDelete(documentId, viewerId)) throw new NoSuchElementException("Tài liệu đã bị xóa");
        invalidateLeaderboards();
        return change(document, DocumentEventDTO.DELETED, viewerId, null);
    }

    public void report(long viewerId, DocumentCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu thông tin báo cáo");
        DocumentDTO document = requireVisible(viewerId, command.getDocumentId(), new HashMap<>());
        if (document.getUploaderId() == viewerId) {
            throw new IllegalArgumentException("Không thể báo cáo tài liệu của chính mình");
        }
        String reason = command.getReason();
        if (reason == null || !DocumentCommandDTO.reasons().contains(reason)) {
            throw new IllegalArgumentException("Lý do báo cáo không hợp lệ");
        }
        String detail = limit(blankToNull(command.getDetail()), MAX_REPORT_DETAIL, "Mô tả");
        if (DocumentCommandDTO.REASON_OTHER.equals(reason) && detail == null) {
            throw new IllegalArgumentException("Hãy mô tả vấn đề khi chọn lý do \"Khác\"");
        }
        if (!dao.createReport(document.getId(), viewerId, reason, detail)) {
            throw new IllegalStateException("Bạn đã báo cáo tài liệu này, quản trị viên đang xử lý");
        }
    }




    public Change moderate(long documentId, String status, String note) throws SQLException {
        if (!Set.of(DocumentDTO.ACTIVE, DocumentDTO.HIDDEN, DocumentDTO.DELETED).contains(status)) {
            throw new IllegalArgumentException("Trạng thái không hợp lệ");
        }
        String cleanNote = limit(blankToNull(note), MAX_ADMIN_NOTE, "Ghi chú");
        DocumentDTO document = dao.findById(documentId, 0L)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
        if (!dao.setStatus(documentId, status)) throw new IllegalStateException("Tài liệu đã ở trạng thái này");
        invalidateLeaderboards();
        if (!DocumentDTO.ACTIVE.equals(status)) {
            dao.resolveOpenReports(documentId, "RESOLVED", cleanNote == null
                    ? (DocumentDTO.HIDDEN.equals(status) ? "Đã ẩn tài liệu" : "Đã xóa tài liệu") : cleanNote);
        }
        return change(document, DocumentDTO.ACTIVE.equals(status) ? DocumentEventDTO.UPDATED
                : DocumentEventDTO.DELETED, 0L, null);
    }

    public void closeReport(long reportId, boolean dismissed, String note) throws SQLException {
        String cleanNote = limit(blankToNull(note), MAX_ADMIN_NOTE, "Ghi chú");
        if (!dao.resolveReport(reportId, dismissed ? "DISMISSED" : "RESOLVED", cleanNote)) {
            throw new IllegalStateException("Báo cáo đã được xử lý");
        }
    }



    private void invalidateLeaderboards() {
        DocumentStatsService counter = stats;
        if (counter != null) counter.invalidateLeaderboards();
    }

    private DocumentDTO requireVisible(long viewerId, long documentId, Map<Long, Optional<StudyGroupDTO>> cache)
            throws SQLException {
        if (documentId <= 0) throw new IllegalArgumentException("Mã tài liệu không hợp lệ");
        DocumentDTO document = dao.findById(documentId, viewerId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
        if (DocumentDTO.DELETED.equals(document.getStatus())
                || (document.isHidden() && document.getUploaderId() != viewerId)) {
            throw new NoSuchElementException("Không tìm thấy tài liệu");
        }
        StudyGroupDTO group = null;
        if (document.isGroupDocument()) {
            group = groupFor(document, viewerId, cache);
            if (group == null || !group.isMember() || !"ACTIVE".equals(group.getStatus())) {
                throw new NoSuchElementException("Không tìm thấy tài liệu");
            }
        }
        decorate(document, viewerId, group);
        return document;
    }

    private StudyGroupDTO groupFor(DocumentDTO document, long viewerId, Map<Long, Optional<StudyGroupDTO>> cache)
            throws SQLException {
        if (!document.isGroupDocument() || document.getStudyGroupId() <= 0) return null;
        Optional<StudyGroupDTO> group = cache.get(document.getStudyGroupId());
        if (group == null) {
            group = studyGroups.findById(document.getStudyGroupId(), viewerId);
            cache.put(document.getStudyGroupId(), group);
        }
        return group.orElse(null);
    }

    private static void decorate(DocumentDTO document, long viewerId, StudyGroupDTO group) {
        boolean uploader = document.getUploaderId() == viewerId;
        document.setCanEdit(uploader && !document.isHidden());
        document.setCanDelete(uploader || (group != null && group.isMember() && group.isManager()));
        if (group != null) {
            document.setStudyGroupName(group.getName());
            document.setChatGroupId(group.getChatGroupId());
        }
    }

    private void requireGroupMember(long viewerId, long studyGroupId, Map<Long, Optional<StudyGroupDTO>> cache)
            throws SQLException {
        Optional<StudyGroupDTO> group = studyGroups.findById(studyGroupId, viewerId);
        cache.put(studyGroupId, group);
        StudyGroupDTO value = group.orElse(null);
        if (value == null || !"ACTIVE".equals(value.getStatus()) || (value.isPrivate() && !value.isMember())) {
            throw new NoSuchElementException("Không tìm thấy nhóm học tập");
        }
        if (!value.isMember()) throw new SecurityException("Chỉ thành viên nhóm học tập xem được tài liệu của nhóm");
    }

    private Target requireTarget(long userId, String visibility, long studyGroupId) throws SQLException {
        String value = visibility == null || visibility.isBlank() ? DocumentDTO.PUBLIC : visibility;
        if (DocumentDTO.PUBLIC.equals(value)) {
            if (studyGroupId != 0) throw new IllegalArgumentException("Tài liệu công khai không gắn với nhóm học tập");
            return new Target(DocumentDTO.PUBLIC, null);
        }
        if (!DocumentDTO.STUDY_GROUP.equals(value)) throw new IllegalArgumentException("Phạm vi chia sẻ không hợp lệ");
        if (studyGroupId <= 0) throw new IllegalArgumentException("Hãy chọn nhóm học tập để chia sẻ");
        requireGroupMember(userId, studyGroupId, new HashMap<>());
        return new Target(DocumentDTO.STUDY_GROUP, studyGroupId);
    }

    private Change change(DocumentDTO document, String kind, long actorId, Set<Long> previousRecipients)
            throws SQLException {
        DocumentEventDTO event = new DocumentEventDTO(document.getId(),
                document.isGroupDocument() ? document.getStudyGroupId() : 0L, kind, actorId);
        Set<Long> recipients = new LinkedHashSet<>();
        if (previousRecipients != null) recipients.addAll(previousRecipients);
        recipients.addAll(recipients(document));
        return new Change(event, recipients, !document.isGroupDocument());
    }

    private Set<Long> recipients(DocumentDTO document) throws SQLException {
        Set<Long> recipients = new LinkedHashSet<>();

        if (!document.isGroupDocument()) recipients.add(document.getUploaderId());
        if (document.isGroupDocument() && document.getChatGroupId() > 0) {
            for (GroupChatDAO.Membership member : studyGroups.getGroupChatDAO()
                    .findActiveMemberships(document.getChatGroupId())) {
                recipients.add(member.userId());
            }
        }
        return recipients;
    }

    private static Fields validateFields(DocumentCommandDTO command) {
        String title = blankToNull(command.getTitle());
        if (title == null) throw new IllegalArgumentException("Tiêu đề tài liệu không được để trống");
        title = limit(title, DocumentFormats.MAX_TITLE_LENGTH, "Tiêu đề");
        String subject = blankToNull(command.getSubject());
        if (subject == null) throw new IllegalArgumentException("Hãy nhập môn học/chủ đề của tài liệu");
        subject = limit(subject, DocumentFormats.MAX_SUBJECT_LENGTH, "Môn học");
        String description = limit(blankToNull(command.getDescription()), DocumentFormats.MAX_DESCRIPTION_LENGTH,
                "Mô tả");
        return new Fields(title, description, subject);
    }

    private static String requireRequestId(String value) {
        if (value == null) throw new IllegalArgumentException("Thiếu mã yêu cầu tải lên");
        try {
            return UUID.fromString(value.trim()).toString();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Mã yêu cầu tải lên không hợp lệ");
        }
    }

    private static String limit(String value, int max, String label) {
        if (value == null) return null;
        if (value.codePointCount(0, value.length()) > max) {
            throw new IllegalArgumentException(label + " không được dài quá " + max + " ký tự");
        }
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
