package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.PostDTO;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostFeedTest {

    private static PostDTO post(long id, long createdAt) {
        return new PostDTO(id, 1, "Tác giả", null, "Bài " + id, "Nội dung", "AI", createdAt, 0, 0);
    }

    private static List<Long> ids(PostFeed feed) {
        return feed.getPosts().stream().map(PostDTO::getId).toList();
    }

    @Test
    void setAllSortsNewestFirstAndSkipsDuplicatesAndInvalid() {
        PostFeed feed = new PostFeed();
        feed.setAll(Arrays.asList(post(1, 100), post(2, 300), null, post(0, 999), post(3, 200), post(2, 300)));

        assertEquals(List.of(2L, 3L, 1L), ids(feed));
    }

    @Test
    void upsertInsertsAtSortedPositionAndReturnsIndex() {
        PostFeed feed = new PostFeed();
        feed.setAll(List.of(post(1, 100), post(2, 300)));

        assertEquals(0, feed.upsert(post(5, 500)));
        assertEquals(2, feed.upsert(post(4, 200)));
        assertEquals(List.of(5L, 2L, 4L, 1L), ids(feed));
    }

    @Test
    void upsertReplacesExistingPostWithoutDuplicating() {
        PostFeed feed = new PostFeed();
        feed.setAll(List.of(post(1, 100), post(2, 300)));

        PostDTO edited = post(1, 100);
        edited.setTitle("Đã sửa");
        assertEquals(1, feed.upsert(edited));

        assertEquals(2, feed.size());
        assertSame(edited, feed.get(1));
    }

    @Test
    void removeReturnsOldIndexOrMinusOne() {
        PostFeed feed = new PostFeed();
        feed.setAll(List.of(post(1, 100), post(2, 300), post(3, 200)));

        assertEquals(1, feed.remove(3));
        assertEquals(-1, feed.remove(3));
        assertFalse(feed.contains(3));
        assertEquals(List.of(2L, 1L), ids(feed));
        assertNull(feed.get(3));
    }

    @Test
    void sameTimestampOrdersByNewerId() {
        PostFeed feed = new PostFeed();
        feed.setAll(List.of(post(1, 100), post(2, 100)));
        assertEquals(List.of(2L, 1L), ids(feed));
    }

    @Test
    void mergeUpdateKeepsViewerLikeStateAndMissingFields() {
        PostDTO existing = post(8, 100);
        existing.setLikedByCurrentUser(true);
        PostAttachmentDTO attachment = new PostAttachmentDTO();
        attachment.setId(3);
        existing.setAttachments(List.of(attachment));

        PostDTO update = post(8, 0);
        update.setTitle("Tiêu đề mới");
        update.setLikeCount(4);
        update.setLikedByCurrentUser(false);

        PostDTO merged = PostFeed.mergeUpdate(existing, update);

        assertEquals("Tiêu đề mới", merged.getTitle());
        assertEquals(4, merged.getLikeCount());
        assertTrue(merged.isLikedByCurrentUser());
        assertEquals(100, merged.getCreatedAt());
        assertEquals(1, merged.getAttachments().size());
    }

    @Test
    void mergeUpdateWithoutExistingUsesUpdate() {
        PostDTO update = post(9, 50);
        update.setLikedByCurrentUser(true);
        PostDTO merged = PostFeed.mergeUpdate(null, update);
        assertTrue(merged.isLikedByCurrentUser());
        assertEquals(50, merged.getCreatedAt());
    }
}
