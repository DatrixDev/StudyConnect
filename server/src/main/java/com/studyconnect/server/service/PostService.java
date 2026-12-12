package com.studyconnect.server.service;

import com.studyconnect.common.dto.CreatePostDTO;
import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.PostLikeDTO;
import com.studyconnect.common.dto.UpdatePostDTO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.model.dao.PostDAO;

import java.sql.SQLException;
import java.util.List;
import java.util.NoSuchElementException;

public class PostService {
    private static final int MIN_TITLE_LENGTH = 3;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_CONTENT_LENGTH = 20_000;
    private static final int MAX_SUBJECT_LENGTH = 100;

    private static final String DEFAULT_SUBJECT = "Khác";

    private final PostDAO postDAO;
    private final PostAttachmentDAO attachmentDAO;

    public PostService() {
        this(new PostDAO(), new PostAttachmentDAO());
    }

    public PostService (PostDAO postDAO, PostAttachmentDAO postAttachmentDAO) {
        if (postDAO == null) {
            throw new IllegalArgumentException("PostDAO không được null.");
        }
        if (postAttachmentDAO == null) {
            throw new IllegalArgumentException(
                    "PostAttachmentDAO không được null."
            );
        }
        this.postDAO = postDAO;
        this.attachmentDAO = postAttachmentDAO;
    }

    public PostDTO createPost(long authorId, CreatePostDTO createPostDTO) throws SQLException {
        validateAuthorId(authorId);

        if (createPostDTO == null) {
            throw new IllegalArgumentException(
                    "Dữ liệu bài viết không được để trống."
            );
        }

        String title = normalize(createPostDTO.getTitle());
        String content = normalize(createPostDTO.getContent());
        String subject = normalize(createPostDTO.getSubject());

        validateTitle(title);
        validateContent(content);

        if (subject.isEmpty()) {
            subject = DEFAULT_SUBJECT;
        }

        validateSubject(subject);

        // cập nhật lại dữ liệu đã chuẩn hóa vào DTO
        createPostDTO.setTitle(title);
        createPostDTO.setContent(content);
        createPostDTO.setSubject(subject);

        PostDTO createdPost =
                postDAO.create(
                        authorId,
                        createPostDTO
                );

        List<Long> attachmentIds =
                createPostDTO.getAttachmentIds();

        if (attachmentIds != null
                && !attachmentIds.isEmpty()) {

            attachmentDAO.attachToPost(
                    createdPost.getId(),
                    authorId,
                    attachmentIds
            );
        }

        createdPost.setAttachments(
                attachmentDAO.findByPostId(
                        createdPost.getId()
                )
        );

        return createdPost;
    }

    public List<PostDTO> getAllPosts() throws SQLException {
        return getAllPosts(0L);
    }

    public List<PostDTO> getAllPosts(long viewerId) throws SQLException {
        return postDAO.findAll(viewerId);
    }

    public PostDTO getPostById(long postId) throws SQLException {
        return getPostById(postId, 0L);
    }

    public PostDTO getPostById(long postId, long viewerId) throws SQLException {
        validatePostId(postId);

        return postDAO.findById(postId, viewerId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết."));
    }

    public List<PostDTO> getPostsBySubject(String subject) throws SQLException {
        return getPostsBySubject(subject, 0L);
    }

    public List<PostDTO> getPostsBySubject(String subject, long viewerId) throws SQLException {
        String normalizedSubject = normalize(subject);

        if (normalizedSubject.isEmpty() || normalizedSubject.equalsIgnoreCase("Tất cả")) {
            return postDAO.findAll(viewerId);
        }

        validateSubject(normalizedSubject);

        return postDAO.findBySubject(normalizedSubject, viewerId);
    }

    public List<PostDTO> getPostsByAuthor(long authorId, long viewerId) throws SQLException {
        validateAuthorId(authorId);
        return postDAO.findByAuthor(authorId, viewerId);
    }

    /** Tác giả hoặc quản trị viên được sửa bài viết đang hiển thị. */
    public PostDTO updatePost(long userId, boolean admin, UpdatePostDTO command) throws SQLException {
        validateAuthorId(userId);
        if (command == null) {
            throw new IllegalArgumentException("Dữ liệu bài viết không được để trống.");
        }
        PostDAO.PostOwnership ownership = requireVisibleOwnership(command.getPostId());
        if (ownership.authorId() != userId && !admin) {
            throw new SecurityException("Bạn không có quyền sửa bài viết này.");
        }

        String title = normalize(command.getTitle());
        String content = normalize(command.getContent());
        String subject = normalize(command.getSubject());
        validateTitle(title);
        validateContent(content);
        if (subject.isEmpty()) subject = DEFAULT_SUBJECT;
        validateSubject(subject);

        if (!postDAO.update(command.getPostId(), title, content, subject)) {
            throw new NoSuchElementException("Bài viết không còn tồn tại.");
        }
        return getPostById(command.getPostId(), userId);
    }

    /** Xóa mềm (DELETED): dữ liệu và tệp vẫn được giữ để quản trị viên có thể khôi phục. */
    public PostDAO.PostOwnership deletePost(long userId, boolean admin, long postId) throws SQLException {
        validateAuthorId(userId);
        PostDAO.PostOwnership ownership = requireVisibleOwnership(postId);
        if (ownership.authorId() != userId && !admin) {
            throw new SecurityException("Bạn không có quyền xóa bài viết này.");
        }
        postDAO.updateStatus(postId, "DELETED");
        return ownership;
    }

    /** Quản trị viên đổi trạng thái VISIBLE/HIDDEN/DELETED; trả về thông tin trước khi đổi. */
    public PostDAO.PostOwnership moderatePost(long postId, String status) throws SQLException {
        validatePostId(postId);
        PostDAO.PostOwnership ownership = postDAO.findOwnership(postId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết."));
        if (!postDAO.updateStatus(postId, status)) {
            throw new NoSuchElementException("Không tìm thấy bài viết.");
        }
        return ownership;
    }

    public PostLikeDTO likePost(long userId, long postId) throws SQLException {
        return setPostLiked(userId, postId, true);
    }

    public PostLikeDTO unlikePost(long userId, long postId) throws SQLException {
        return setPostLiked(userId, postId, false);
    }

    private PostLikeDTO setPostLiked(
            long userId,
            long postId,
            boolean liked
    ) throws SQLException {
        validateAuthorId(userId);
        validatePostId(postId);
        if (!postDAO.isVisible(postId)) {
            throw new NoSuchElementException("Không tìm thấy bài viết.");
        }
        return postDAO.setLiked(postId, userId, liked);
    }

    private PostDAO.PostOwnership requireVisibleOwnership(long postId) throws SQLException {
        validatePostId(postId);
        PostDAO.PostOwnership ownership = postDAO.findOwnership(postId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy bài viết."));
        if (!"VISIBLE".equals(ownership.status())) {
            throw new NoSuchElementException("Bài viết đã bị xóa hoặc ẩn.");
        }
        return ownership;
    }

    /** Tác giả, tiêu đề, trạng thái của bài viết; null nếu không tồn tại. */
    public PostDAO.PostOwnership findOwnership(long postId) throws SQLException {
        validatePostId(postId);
        return postDAO.findOwnership(postId).orElse(null);
    }

    public boolean postExists(long postId) throws SQLException {
        validatePostId(postId);
        return postDAO.isVisible(postId);
    }

    private void validatePostId(long postId) {
        if (postId <= 0) {
            throw new IllegalArgumentException("ID bài viết không hợp lệ.");
        }
    }

    private void validateAuthorId(long authorId) {
        if (authorId <= 0) {
            throw new IllegalArgumentException("Người dùng chưa đăng nhập hoặc không hợp lệ.");
        }
    }

    private void validateTitle(String title) {
        if (title.isEmpty()) {
            throw new IllegalArgumentException("Tiêu đề bài viết không được để trống.");
        }

        if (title.length() < MIN_TITLE_LENGTH) {
            throw new IllegalArgumentException("Tiêu đề phải có ít nhất " + MIN_TITLE_LENGTH + " ký tự.");
        }

        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Tiêu đề không được vượt quá " + MAX_TITLE_LENGTH + " ký tự.");
        }
    }

    private void validateContent(String content) {
        if (content.isEmpty()) {
            throw new IllegalArgumentException("Nội dung bài viết không được để trống.");
        }

        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Nội dung bài viết không được vượt quá " + MAX_CONTENT_LENGTH + " ký tự.");
        }
    }

    private void validateSubject(String subject) {
        if (subject.length() > MAX_SUBJECT_LENGTH) {
            throw new IllegalArgumentException("Chủ đề bài viết không được vượt quá " + MAX_SUBJECT_LENGTH + " ký tự.");
        }
    }

    // chỉ loại bỏ khoảng trắng ở đầu và cuối
    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
