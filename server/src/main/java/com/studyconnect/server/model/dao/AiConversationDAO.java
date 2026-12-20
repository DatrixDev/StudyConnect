package com.studyconnect.server.model.dao;

import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Hội thoại Nexora AI trong MySQL (bảng ai_conversations, ai_messages của V13). */
public class AiConversationDAO implements AiConversationStore {
    static final int PREVIEW_LENGTH = 200;

    private static final String CONVERSATION_COLUMNS = "SELECT id, user_id, title, context_type, context_id,"
            + " context_name, message_count, last_preview, created_at, updated_at FROM ai_conversations";
    private static final String MESSAGE_COLUMNS = "SELECT id, conversation_id, role, content, status, job_id, analysis,"
            + " model, sources_json, attachment_type, attachment_id, attachment_name, error_message, latency_ms,"
            + " created_at, completed_at FROM ai_messages";

    @Override
    public Conversation create(long userId, String title, String contextType, Long contextId, String contextName)
            throws SQLException {
        String sql = "INSERT INTO ai_conversations (user_id, title, context_type, context_id, context_name)"
                + " VALUES (?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, title);
            statement.setString(3, contextType);
            setLong(statement, 4, contextId);
            statement.setString(5, contextName);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không tạo được cuộc hội thoại");
                return find(connection, keys.getLong(1)).orElseThrow();
            }
        }
    }

    @Override
    public Optional<Conversation> find(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return find(connection, id);
        }
    }

    private Optional<Conversation> find(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(CONVERSATION_COLUMNS + " WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(conversation(result)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Conversation> list(long userId, String query, int offset, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(CONVERSATION_COLUMNS).append(" WHERE user_id = ?");
        boolean filter = query != null && !query.isBlank();
        if (filter) sql.append(" AND title LIKE ?");
        sql.append(" ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?");
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            statement.setLong(index++, userId);
            if (filter) statement.setString(index++, "%" + escapeLike(query.trim()) + "%");
            statement.setInt(index++, limit);
            statement.setInt(index, Math.max(0, offset));
            List<Conversation> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(conversation(rows));
            }
            return result;
        }
    }

    @Override
    public boolean rename(long id, long userId, String title) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE ai_conversations SET title = ? WHERE id = ? AND user_id = ?")) {
            statement.setString(1, title);
            statement.setLong(2, id);
            statement.setLong(3, userId);
            return statement.executeUpdate() > 0 || exists(connection, id, userId);
        }
    }

    private static boolean exists(Connection connection, long id, long userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM ai_conversations WHERE id = ? AND user_id = ?")) {
            statement.setLong(1, id);
            statement.setLong(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    @Override
    public boolean delete(long id, long userId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM ai_conversations WHERE id = ? AND user_id = ?")) {
            statement.setLong(1, id);
            statement.setLong(2, userId);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public void setContext(long conversationId, String type, Long id, String name) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE ai_conversations SET context_type = ?, context_id = ?, context_name = ? WHERE id = ?")) {
            statement.setString(1, type);
            setLong(statement, 2, id);
            statement.setString(3, name);
            statement.setLong(4, conversationId);
            statement.executeUpdate();
        }
    }

    @Override
    public Message addMessage(NewMessage message) throws SQLException {
        String insert = "INSERT INTO ai_messages (conversation_id, role, content, status, attachment_type,"
                + " attachment_id, attachment_name) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                long id;
                try (PreparedStatement statement = connection.prepareStatement(insert, Statement.RETURN_GENERATED_KEYS)) {
                    statement.setLong(1, message.conversationId());
                    statement.setString(2, message.role());
                    statement.setString(3, message.content());
                    statement.setString(4, message.status());
                    statement.setString(5, message.attachmentType());
                    setLong(statement, 6, message.attachmentId());
                    statement.setString(7, message.attachmentName());
                    statement.executeUpdate();
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("Không lưu được tin nhắn AI");
                        id = keys.getLong(1);
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE ai_conversations SET message_count = message_count + 1,"
                                + " last_preview = COALESCE(?, last_preview), updated_at = CURRENT_TIMESTAMP(3)"
                                + " WHERE id = ?")) {
                    statement.setString(1, preview(message.content()));
                    statement.setLong(2, message.conversationId());
                    statement.executeUpdate();
                }
                connection.commit();
                return findMessage(connection, id).orElseThrow();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    @Override
    public void setMessageJob(long messageId, long jobId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE ai_messages SET job_id = ? WHERE id = ?")) {
            statement.setLong(1, jobId);
            statement.setLong(2, messageId);
            statement.executeUpdate();
        }
    }

    @Override
    public boolean complete(long messageId, Completion completion) throws SQLException {
        String sql = "UPDATE ai_messages SET status = ?, content = ?, analysis = ?, model = ?, sources_json = ?,"
                + " error_message = ?, latency_ms = ?, completed_at = CURRENT_TIMESTAMP(3)"
                + " WHERE id = ? AND status = 'PENDING'";
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setString(1, completion.status());
                    statement.setString(2, completion.content() == null ? "" : completion.content());
                    statement.setString(3, completion.analysis());
                    statement.setString(4, completion.model());
                    statement.setString(5, completion.sourcesJson());
                    statement.setString(6, completion.errorMessage());
                    if (completion.latencyMs() == null) statement.setNull(7, Types.INTEGER);
                    else statement.setLong(7, Math.min(completion.latencyMs(), 4_000_000_000L));
                    statement.setLong(8, messageId);
                    changed = statement.executeUpdate();
                }
                if (changed > 0 && completion.content() != null && !completion.content().isBlank()) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "UPDATE ai_conversations c JOIN ai_messages m ON m.conversation_id = c.id"
                                    + " SET c.last_preview = ?, c.updated_at = CURRENT_TIMESTAMP(3) WHERE m.id = ?")) {
                        statement.setString(1, preview(completion.content()));
                        statement.setLong(2, messageId);
                        statement.executeUpdate();
                    }
                }
                connection.commit();
                return changed > 0;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    @Override
    public boolean reset(long messageId, long jobId) throws SQLException {
        String sql = "UPDATE ai_messages SET status = 'PENDING', content = '', job_id = ?, analysis = NULL,"
                + " model = NULL, sources_json = NULL, error_message = NULL, latency_ms = NULL, completed_at = NULL"
                + " WHERE id = ? AND status <> 'PENDING'";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, jobId);
            statement.setLong(2, messageId);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public Optional<Message> findMessage(long id) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return findMessage(connection, id);
        }
    }

    private Optional<Message> findMessage(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(MESSAGE_COLUMNS + " WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(message(result)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Message> messages(long conversationId, int limit) throws SQLException {
        String sql = MESSAGE_COLUMNS + " WHERE conversation_id = ? ORDER BY id DESC LIMIT ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, conversationId);
            statement.setInt(2, limit);
            List<Message> result = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(message(rows));
            }
            Collections.reverse(result);
            return result;
        }
    }

    @Override
    public int failPending(String reason, long createdBeforeMillis) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE ai_messages SET status = 'FAILED', error_message = ?, completed_at = CURRENT_TIMESTAMP(3)"
                             + " WHERE status = 'PENDING' AND created_at < "
                             + com.studyconnect.server.model.database.DatabaseTime.MOMENT)) {
            statement.setString(1, reason);
            statement.setLong(2, com.studyconnect.server.model.database.DatabaseTime.agoMicros(createdBeforeMillis));
            return statement.executeUpdate();
        }
    }

    static String preview(String content) {
        if (content == null) return null;
        String single = content.replaceAll("\\s+", " ").strip();
        if (single.isEmpty()) return null;
        return single.length() > PREVIEW_LENGTH ? single.substring(0, PREVIEW_LENGTH - 1) + "…" : single;
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static void setLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) statement.setNull(index, Types.BIGINT);
        else statement.setLong(index, value);
    }

    private static Long longOrNull(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0 : timestamp.getTime();
    }

    private static Conversation conversation(ResultSet result) throws SQLException {
        return new Conversation(result.getLong("id"), result.getLong("user_id"), result.getString("title"),
                result.getString("context_type"), longOrNull(result, "context_id"), result.getString("context_name"),
                result.getInt("message_count"), result.getString("last_preview"),
                millis(result.getTimestamp("created_at")), millis(result.getTimestamp("updated_at")));
    }

    private static Message message(ResultSet result) throws SQLException {
        Timestamp completed = result.getTimestamp("completed_at");
        return new Message(result.getLong("id"), result.getLong("conversation_id"), result.getString("role"),
                result.getString("content"), result.getString("status"), longOrNull(result, "job_id"),
                result.getString("analysis"), result.getString("model"), result.getString("sources_json"),
                result.getString("attachment_type"), longOrNull(result, "attachment_id"),
                result.getString("attachment_name"), result.getString("error_message"),
                longOrNull(result, "latency_ms"), millis(result.getTimestamp("created_at")),
                completed == null ? null : completed.getTime());
    }
}
