package com.studyconnect.server.service;

import com.studyconnect.common.dto.CommentDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.server.model.dao.CommentDAO;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.PostDAO;
import com.studyconnect.server.model.dao.UserDAO;

import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Tra cứu nội dung được báo cáo theo quyền xem của người báo cáo, và đổi trạng thái qua {@link StatusChanger}
 * (RequestRouter: phát sự kiện tới Client và báo tác giả; GUI khi Server dừng: ghi thẳng database).
 */
public class ModerationContentGateway implements ModerationService.ContentGateway {

    @FunctionalInterface
    public interface StatusChanger {
        void change(String type, long id, String status, String note) throws SQLException;
    }

    private final PostDAO postDAO;
    private final CommentDAO commentDAO;
    private final DocumentDAO documentDAO;
    private final DocumentService documentService;
    private final UserDAO userDAO;
    private final StatusChanger changer;

    public ModerationContentGateway(PostDAO postDAO, CommentDAO commentDAO, DocumentDAO documentDAO,
                                    DocumentService documentService, UserDAO userDAO, StatusChanger changer) {
        this.postDAO = Objects.requireNonNull(postDAO, "postDAO");
        this.commentDAO = Objects.requireNonNull(commentDAO, "commentDAO");
        this.documentDAO = documentDAO;
        this.documentService = documentService;
        this.userDAO = Objects.requireNonNull(userDAO, "userDAO");
        this.changer = Objects.requireNonNull(changer, "changer");
    }

    @Override
    public ModerationService.Target find(String type, long id, long viewerId) throws SQLException {
        if (id <= 0) throw new NoSuchElementException("Không tìm thấy nội dung");
        return switch (type) {
            case ReportDTO.TARGET_POST -> {
                PostDAO.PostOwnership post = postDAO.findOwnership(id)
                        .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết"));
                if (viewerId > 0 && !"VISIBLE".equals(post.status())) {
                    throw new NoSuchElementException("Không tìm thấy bài viết");
                }
                yield new ModerationService.Target(type, id, post.authorId(), post.title(), post.status());
            }
            case ReportDTO.TARGET_COMMENT -> {
                CommentDAO.CommentOwnership comment = commentDAO.findOwnership(id)
                        .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bình luận"));
                if (viewerId > 0 && (!"VISIBLE".equals(comment.status()) || !postDAO.isVisible(comment.postId()))) {
                    throw new NoSuchElementException("Không tìm thấy bình luận");
                }
                String title = commentDAO.findById(id).map(CommentDTO::getContent).orElse("Bình luận #" + id);
                yield new ModerationService.Target(type, id, comment.authorId(), shorten(title),
                        comment.status());
            }
            case ReportDTO.TARGET_DOCUMENT -> {
                DocumentDTO document;
                if (viewerId > 0) {
                    if (documentService == null) throw new IllegalStateException("Server chưa bật thư viện tài liệu");
                    document = documentService.get(viewerId, id);
                } else {
                    if (documentDAO == null) throw new IllegalStateException("Server chưa bật thư viện tài liệu");
                    document = documentDAO.findById(id, 0L)
                            .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
                }
                yield new ModerationService.Target(type, id, document.getUploaderId(), document.getTitle(),
                        document.getStatus());
            }
            case ReportDTO.TARGET_USER -> {
                UserDTO user = userDAO.findById(id).orElseThrow(() -> new NoSuchElementException("Không tìm thấy người dùng"));
                boolean active = userDAO.isActive(id);
                if (viewerId > 0 && !active) throw new NoSuchElementException("Không tìm thấy người dùng");
                yield new ModerationService.Target(type, id, id, "@" + user.getUsername(), active ? "ACTIVE" : "LOCKED");
            }
            default -> throw new IllegalArgumentException("Loại nội dung không hợp lệ");
        };
    }

    @Override
    public void setStatus(String type, long id, String status, String note) throws SQLException {
        if (ReportDTO.TARGET_USER.equals(type)) {
            throw new IllegalArgumentException("Không đổi trạng thái tài khoản ở đây");
        }
        changer.change(type, id, status, note);
    }

    private static String shorten(String value) {
        if (value == null) return "";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() <= 80 ? text : text.substring(0, 79) + "…";
    }
}
