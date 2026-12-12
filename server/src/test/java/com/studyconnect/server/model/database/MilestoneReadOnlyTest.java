package com.studyconnect.server.model.database;

import com.studyconnect.server.model.dao.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the actual admin/client SQL after V5, without modifying existing records. */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql", matches = "true")
class MilestoneReadOnlyTest {
    @Test
    void adminContentCommunicationAndFileQueriesWorkOnInstalledSchema() throws Exception {
        PostDAO posts = new PostDAO();
        assertNotNull(posts.findAllForAdmin());
        assertNotNull(posts.findLikesForAdmin(10));
        assertNotNull(new CommentDAO().findAllForAdmin(10));
        assertNotNull(new MessageDAO().findAllForAdmin(10));
        assertNotNull(new PostAttachmentDAO().findAllForAdmin());
        assertTrue(posts.countCreatedToday() >= 0);
        assertTrue(posts.countByStatus("VISIBLE") >= 0);
    }

    @Test
    void v5QueriesWorkForExistingUsersWithoutChangingTheirData() throws Exception {
        UserDAO users = new UserDAO();
        FollowDAO follows = new FollowDAO();
        NotificationDAO notifications = new NotificationDAO();
        CallHistoryDAO calls = new CallHistoryDAO();
        assertNotNull(follows.findAllForAdmin(10));
        assertNotNull(calls.findAllForAdmin("AUDIO", 10));
        assertNotNull(calls.findAllForAdmin("VIDEO", 10));
        for (var user : users.findAllForAdmin()) {
            assertNotNull(users.findProfile(user.id(), user.id()));
            assertNotNull(users.findAdminDetail(user.id()));
            assertNotNull(follows.findFollowers(user.id()));
            assertNotNull(follows.findFollowing(user.id()));
            assertTrue(notifications.countUnread(user.id()) >= 0);
            assertNotNull(notifications.findByUser(user.id(), 10));
            assertNotNull(calls.findByUser(user.id(), 10));
            assertNotNull(new PostDAO().findByAuthor(user.id(), user.id()));
        }
    }
}
