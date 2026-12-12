package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.PostDTO;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Danh sách bài viết đang hiển thị (mới nhất trước), không phụ thuộc Swing.
 * Vị trí trả về của upsert/remove trùng với vị trí PostCard trong khung hiển thị.
 */
public final class PostFeed {
    public static final Comparator<PostDTO> NEWEST_FIRST = Comparator
            .comparingLong(PostDTO::getCreatedAt).reversed()
            .thenComparing(Comparator.comparingLong(PostDTO::getId).reversed());

    private final List<PostDTO> posts = new ArrayList<>();

    public void setAll(List<PostDTO> source) {
        posts.clear();
        if (source == null) {
            return;
        }
        Set<Long> seen = new HashSet<>();
        for (PostDTO post : source) {
            if (post != null && post.getId() > 0 && seen.add(post.getId())) {
                posts.add(post);
            }
        }
        posts.sort(NEWEST_FIRST);
    }

    public List<PostDTO> getPosts() {
        return new ArrayList<>(posts);
    }

    public int size() {
        return posts.size();
    }

    public boolean isEmpty() {
        return posts.isEmpty();
    }

    public void clear() {
        posts.clear();
    }

    public boolean contains(long postId) {
        return indexOf(postId) >= 0;
    }

    public int indexOf(long postId) {
        for (int index = 0; index < posts.size(); index++) {
            if (posts.get(index).getId() == postId) {
                return index;
            }
        }
        return -1;
    }

    public PostDTO get(long postId) {
        int index = indexOf(postId);
        return index < 0 ? null : posts.get(index);
    }

    /** Thêm mới hoặc thay thế bài viết; trả về vị trí của bài viết sau khi sắp xếp. */
    public int upsert(PostDTO post) {
        if (post == null || post.getId() <= 0) {
            return -1;
        }
        int existing = indexOf(post.getId());
        if (existing >= 0) {
            posts.remove(existing);
        }
        int index = 0;
        while (index < posts.size() && NEWEST_FIRST.compare(posts.get(index), post) < 0) {
            index++;
        }
        posts.add(index, post);
        return index;
    }

    /** Gỡ bài viết; trả về vị trí cũ hoặc -1 nếu không có. */
    public int remove(long postId) {
        int index = indexOf(postId);
        if (index >= 0) {
            posts.remove(index);
        }
        return index;
    }

    /**
     * POST_UPDATED gửi bài viết theo góc nhìn của người sửa: lấy nội dung mới
     * nhưng giữ trạng thái "đã thích" của người đang xem nếu đã biết.
     */
    public static PostDTO mergeUpdate(PostDTO existing, PostDTO update) {
        if (update == null) {
            return existing;
        }
        PostDTO merged = new PostDTO(
                update.getId(),
                update.getAuthorId(),
                update.getAuthorName(),
                update.getAuthorAvatarUrl(),
                update.getTitle(),
                update.getContent(),
                update.getSubject(),
                update.getCreatedAt(),
                Math.max(0, update.getLikeCount()),
                Math.max(0, update.getCommentCount())
        );
        merged.setAttachments(update.getAttachments());
        merged.setUpdatedAt(update.getUpdatedAt());
        merged.setLikedByCurrentUser(existing == null
                ? update.isLikedByCurrentUser()
                : existing.isLikedByCurrentUser());
        if (existing != null) {
            if (merged.getCreatedAt() <= 0) {
                merged.setCreatedAt(existing.getCreatedAt());
            }
            if (merged.getAttachments().isEmpty()
                    && existing.getAttachments() != null
                    && !existing.getAttachments().isEmpty()) {
                merged.setAttachments(existing.getAttachments());
            }
        }
        return merged;
    }
}
