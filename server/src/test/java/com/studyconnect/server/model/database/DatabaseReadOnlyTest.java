package com.studyconnect.server.model.database;

import com.studyconnect.server.model.dao.UserDAO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "studyconnect.test.mysql", matches = "true")
class DatabaseReadOnlyTest {
    @Test
    void connectsAndInspectsRequiredSchemaWithoutChangingData() throws Exception {
        Map<String, List<String>> required = Map.of(
                "users", List.of("id", "username", "password_hash", "role", "status", "last_seen"),
                "posts", List.of("id", "author_id", "title", "content", "status"),
                "comments", List.of("id", "post_id", "author_id", "parent_comment_id", "status"),
                "messages", List.of("id", "client_message_id", "sender_id", "receiver_id", "status", "delivery_mode"),
                "post_attachments", List.of("id", "post_id", "uploader_id", "storage_path", "status"),
                "post_likes", List.of("post_id", "user_id"));
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setReadOnly(true);
            assertTrue(connection.isValid(3));
            for (Map.Entry<String, List<String>> table : required.entrySet()) {
                Set<String> columns = new HashSet<>();
                try (ResultSet result = connection.getMetaData().getColumns(connection.getCatalog(), null, table.getKey(), "%")) {
                    while (result.next()) columns.add(result.getString("COLUMN_NAME"));
                }
                assertTrue(columns.containsAll(table.getValue()), "Thiếu cột trong bảng " + table.getKey());
            }
        }
    }

    @Test
    void messageIdAndLikesHaveUniqueIndexes() throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setReadOnly(true);
            assertUniqueColumns(connection, "messages", Set.of("client_message_id"));
            assertUniqueColumns(connection, "post_likes", Set.of("post_id", "user_id"));
        }
    }

    @Test
    void readsAdminUsersAndAccountStateThroughExistingDao() throws Exception {
        UserDAO users = new UserDAO();
        assertTrue(users.countAll() >= 0);
        for (var user : users.findAllForAdmin()) {
            assertTrue(user.id() > 0);
            assertEquals("ACTIVE".equals(user.status()), users.isActive(user.id()));
        }
        assertFalse(users.isActive(0));
    }

    private void assertUniqueColumns(Connection connection, String table, Set<String> expected) throws SQLException {
        Map<String, Set<String>> indexes = new HashMap<>();
        try (ResultSet result = connection.getMetaData().getIndexInfo(connection.getCatalog(), null, table, true, false)) {
            while (result.next()) {
                String column = result.getString("COLUMN_NAME");
                if (column != null) indexes.computeIfAbsent(result.getString("INDEX_NAME"), ignored -> new HashSet<>()).add(column);
            }
        }
        assertTrue(indexes.containsValue(expected), "Thiếu unique index " + table + " " + expected);
    }
}
