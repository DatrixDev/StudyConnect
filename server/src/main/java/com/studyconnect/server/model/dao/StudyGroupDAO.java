package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;


public class StudyGroupDAO {
    private final GroupChatDAO groupChatDAO;

    public StudyGroupDAO(GroupChatDAO groupChatDAO) {
        this.groupChatDAO = groupChatDAO;
    }

    public GroupChatDAO getGroupChatDAO() {
        return groupChatDAO;
    }

    public record CreateResult(long studyGroupId, long chatGroupId, boolean created, long systemMessageId) {
    }

    public record SavedPost(StudyGroupPostDTO post, boolean created) {
    }

    private static final String GROUP_COLUMNS = """
            SELECT s.id, s.chat_group_id, g.name, s.description, s.subject, s.group_type, s.visibility,
                   s.join_policy, g.owner_id, s.created_by, s.created_at, s.updated_at, g.status AS chat_status,
                   COALESCE(NULLIF(TRIM(owner.full_name), ''), owner.username) AS owner_name,
                   (SELECT COUNT(*) FROM chat_group_members cm
                     WHERE cm.group_id = g.id AND cm.status = 'ACTIVE') AS member_count,
                   me.role AS my_role
              FROM study_groups s
              JOIN chat_groups g ON g.id = s.chat_group_id
              JOIN users owner ON owner.id = g.owner_id
              LEFT JOIN chat_group_members me
                     ON me.group_id = g.id AND me.user_id = ? AND me.status = 'ACTIVE'
            """;




    public CreateResult create(long creatorId, String name, String requestId, String systemText,
                               String description, String subject, String groupType,
                               String visibility, String joinPolicy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                GroupChatDAO.CreateResult chat = groupChatDAO.createGroup(connection, creatorId, name, List.of(),
                        requestId, systemText);
                if (!chat.created()) {
                    connection.commit();
                    return existingForRequest(connection, chat.groupId());
                }
                long id = insertStudyGroup(connection, chat.groupId(), creatorId, description, subject, groupType,
                        visibility, joinPolicy);
                connection.commit();
                return new CreateResult(id, chat.groupId(), true, chat.systemMessageId());
            } catch (SQLIntegrityConstraintViolationException duplicate) {
                connection.rollback();
                Optional<Long> chatId = groupChatDAO.findByCreateRequest(connection, creatorId, requestId);
                if (chatId.isPresent()) return existingForRequest(connection, chatId.get());
                throw duplicate;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    private CreateResult existingForRequest(Connection connection, long chatGroupId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM study_groups WHERE chat_group_id = ?")) {
            statement.setLong(1, chatGroupId);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) return new CreateResult(result.getLong(1), chatGroupId, false, 0L);
            }
        }
        throw new IllegalStateException("Mã yêu cầu đã được dùng cho một nhóm chat khác");
    }


    public CreateResult link(long chatGroupId, long creatorId, String description, String subject,
                             String groupType, String visibility, String joinPolicy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            long id = insertStudyGroup(connection, chatGroupId, creatorId, description, subject, groupType,
                    visibility, joinPolicy);
            return new CreateResult(id, chatGroupId, true, 0L);
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            throw new IllegalStateException("Nhóm chat này đã là một nhóm học tập");
        }
    }

    private long insertStudyGroup(Connection connection, long chatGroupId, long creatorId, String description,
                                  String subject, String groupType, String visibility, String joinPolicy)
            throws SQLException {
        String sql = """
                INSERT INTO study_groups (chat_group_id, description, subject, group_type, visibility,
                    join_policy, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, chatGroupId);
            setNullableString(statement, 2, description);
            statement.setString(3, subject);
            statement.setString(4, groupType);
            statement.setString(5, visibility);
            statement.setString(6, joinPolicy);
            statement.setLong(7, creatorId);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID nhóm học tập vừa tạo");
                return keys.getLong(1);
            }
        }
    }


    public Optional<StudyGroupDTO> findById(long studyGroupId, long viewerId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(GROUP_COLUMNS + " WHERE s.id = ?")) {
            statement.setLong(1, viewerId);
            statement.setLong(2, studyGroupId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapGroup(result)) : Optional.empty();
            }
        }
    }

    public Optional<Long> findIdByChatGroup(long chatGroupId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id FROM study_groups WHERE chat_group_id = ?")) {
            statement.setLong(1, chatGroupId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getLong(1)) : Optional.empty();
            }
        }
    }


    public List<StudyGroupDTO> search(long viewerId, String query, boolean mineOnly, String groupType,
                                      int offset, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(GROUP_COLUMNS).append("""
                 WHERE g.status = 'ACTIVE'
                   AND (s.visibility = 'PUBLIC' OR me.user_id IS NOT NULL)
                """);
        List<Object> parameters = new ArrayList<>();
        parameters.add(viewerId);
        if (mineOnly) sql.append(" AND me.user_id IS NOT NULL");
        if (groupType != null) {
            sql.append(" AND s.group_type = ?");
            parameters.add(groupType);
        }
        if (query != null && !query.isBlank()) {
            sql.append(" AND (g.name LIKE ? OR s.subject LIKE ? OR s.description LIKE ?)");
            String pattern = "%" + escapeLike(query.trim()) + "%";
            parameters.add(pattern);
            parameters.add(pattern);
            parameters.add(pattern);
        }
        sql.append(" ORDER BY (me.user_id IS NOT NULL) DESC, s.updated_at DESC, s.id DESC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        List<StudyGroupDTO> groups = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            bind(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) groups.add(mapGroup(result));
            }
        }
        return groups;
    }

    public void update(long studyGroupId, String description, String subject, String groupType,
                       String visibility, String joinPolicy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE study_groups
                        SET description = ?, subject = ?, group_type = ?, visibility = ?, join_policy = ?
                      WHERE id = ?
                     """)) {
            setNullableString(statement, 1, description);
            statement.setString(2, subject);
            statement.setString(3, groupType);
            statement.setString(4, visibility);
            statement.setString(5, joinPolicy);
            statement.setLong(6, studyGroupId);
            statement.executeUpdate();
        }
    }



    private static final String REQUEST_COLUMNS = """
            SELECT r.id, r.study_group_id, r.user_id, r.kind, r.status, r.message, r.created_by, r.created_at,
                   r.decided_by, r.decided_at, g.name AS group_name, s.subject,
                   COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS user_name, u.avatar_url,
                   COALESCE(NULLIF(TRIM(c.full_name), ''), c.username) AS creator_name
              FROM study_group_requests r
              JOIN study_groups s ON s.id = r.study_group_id
              JOIN chat_groups g ON g.id = s.chat_group_id
              JOIN users u ON u.id = r.user_id
              JOIN users c ON c.id = r.created_by
            """;

    public Optional<StudyGroupRequestDTO> findPending(long studyGroupId, long userId) throws SQLException {
        return findOneRequest(REQUEST_COLUMNS + " WHERE r.study_group_id = ? AND r.user_id = ? AND r.status = 'PENDING'",
                studyGroupId, userId);
    }

    public Optional<StudyGroupRequestDTO> findRequest(long requestId) throws SQLException {
        return findOneRequest(REQUEST_COLUMNS + " WHERE r.id = ?", requestId);
    }


    public StudyGroupRequestDTO createRequest(long studyGroupId, long userId, String kind, long createdBy,
                                              String message) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO study_group_requests (study_group_id, user_id, kind, status, message, created_by)
                     VALUES (?, ?, ?, 'PENDING', ?, ?)
                     """, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, studyGroupId);
            statement.setLong(2, userId);
            statement.setString(3, kind);
            setNullableString(statement, 4, message);
            statement.setLong(5, createdBy);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID yêu cầu");
                return findRequest(keys.getLong(1)).orElseThrow();
            }
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            return findPending(studyGroupId, userId).orElseThrow(() -> duplicate);
        }
    }


    public boolean decide(long requestId, String status, long decidedBy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE study_group_requests
                        SET status = ?, decided_by = ?, decided_at = CURRENT_TIMESTAMP
                      WHERE id = ? AND status = 'PENDING'
                     """)) {
            statement.setString(1, status);
            statement.setLong(2, decidedBy);
            statement.setLong(3, requestId);
            return statement.executeUpdate() > 0;
        }
    }


    public void reopen(long requestId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE study_group_requests
                        SET status = 'PENDING', decided_by = NULL, decided_at = NULL
                      WHERE id = ?
                     """)) {
            statement.setLong(1, requestId);
            statement.executeUpdate();
        } catch (SQLIntegrityConstraintViolationException alreadyPending) {

        }
    }


    public void resolvePending(long studyGroupId, Collection<Long> userIds, long actorId) throws SQLException {
        if (userIds.isEmpty()) return;
        String placeholders = userIds.stream().map(id -> "?").collect(Collectors.joining(","));
        String sql = "UPDATE study_group_requests SET status = 'APPROVED', decided_by = ?, "
                + "decided_at = CURRENT_TIMESTAMP WHERE study_group_id = ? AND status = 'PENDING' "
                + "AND user_id IN (" + placeholders + ")";
        List<Object> parameters = new ArrayList<>();
        parameters.add(actorId);
        parameters.add(studyGroupId);
        parameters.addAll(userIds);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            statement.executeUpdate();
        }
    }


    public List<Long> cancelPending(long studyGroupId, String kind, long actorId) throws SQLException {
        List<Long> userIds = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT user_id FROM study_group_requests
                     WHERE study_group_id = ? AND kind = ? AND status = 'PENDING'
                    """)) {
                statement.setLong(1, studyGroupId);
                statement.setString(2, kind);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) userIds.add(result.getLong(1));
                }
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    UPDATE study_group_requests
                       SET status = 'CANCELLED', decided_by = ?, decided_at = CURRENT_TIMESTAMP
                     WHERE study_group_id = ? AND kind = ? AND status = 'PENDING'
                    """)) {
                statement.setLong(1, actorId);
                statement.setLong(2, studyGroupId);
                statement.setString(3, kind);
                statement.executeUpdate();
            }
        }
        return userIds;
    }

    public List<StudyGroupRequestDTO> findPendingForGroup(long studyGroupId, int limit) throws SQLException {
        return findRequests(REQUEST_COLUMNS + """
                 WHERE r.study_group_id = ? AND r.status = 'PENDING'
                 ORDER BY r.created_at, r.id LIMIT ?
                """, studyGroupId, limit);
    }


    public List<StudyGroupRequestDTO> findPendingForUser(long userId, int limit) throws SQLException {
        return findRequests(REQUEST_COLUMNS + """
                 WHERE r.user_id = ? AND r.status = 'PENDING' AND g.status = 'ACTIVE'
                 ORDER BY r.created_at DESC, r.id DESC LIMIT ?
                """, userId, limit);
    }

    public int countPendingRequests(long studyGroupId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM study_group_requests
                      WHERE study_group_id = ? AND kind = 'REQUEST' AND status = 'PENDING'
                     """)) {
            statement.setLong(1, studyGroupId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    private Optional<StudyGroupRequestDTO> findOneRequest(String sql, Object... parameters) throws SQLException {
        List<StudyGroupRequestDTO> requests = findRequests(sql, parameters);
        return requests.isEmpty() ? Optional.empty() : Optional.of(requests.get(0));
    }

    private List<StudyGroupRequestDTO> findRequests(String sql, Object... parameters) throws SQLException {
        List<StudyGroupRequestDTO> requests = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, List.of(parameters));
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) requests.add(mapRequest(result));
            }
        }
        return requests;
    }



    private static final String POST_COLUMNS = """
            SELECT p.id, p.study_group_id, p.author_id, p.parent_id, p.content, p.status, p.created_at,
                   COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS author_name, u.avatar_url,
                   (SELECT COUNT(*) FROM study_group_posts r
                     WHERE r.parent_id = p.id AND r.status = 'ACTIVE') AS reply_count
              FROM study_group_posts p
              JOIN users u ON u.id = p.author_id
            """;


    public SavedPost insertPost(long studyGroupId, long authorId, long parentId, String requestId, String content)
            throws SQLException {
        Optional<StudyGroupPostDTO> existing = findPostByRequest(authorId, requestId);
        if (existing.isPresent()) return new SavedPost(existing.get(), false);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO study_group_posts (study_group_id, author_id, parent_id, client_request_id, content)
                     VALUES (?, ?, ?, ?, ?)
                     """, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, studyGroupId);
            statement.setLong(2, authorId);
            if (parentId > 0) statement.setLong(3, parentId);
            else statement.setNull(3, Types.BIGINT);
            statement.setString(4, requestId);
            statement.setString(5, content);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID bài viết");
                return new SavedPost(findPost(keys.getLong(1)).orElseThrow(), true);
            }
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            return new SavedPost(findPostByRequest(authorId, requestId).orElseThrow(() -> duplicate), false);
        }
    }

    private Optional<StudyGroupPostDTO> findPostByRequest(long authorId, String requestId) throws SQLException {
        List<StudyGroupPostDTO> posts = findPosts(POST_COLUMNS
                + " WHERE p.author_id = ? AND p.client_request_id = ?", authorId, requestId);
        return posts.isEmpty() ? Optional.empty() : Optional.of(posts.get(0));
    }


    public Optional<StudyGroupPostDTO> findPost(long postId) throws SQLException {
        List<StudyGroupPostDTO> posts = findPosts(POST_COLUMNS + " WHERE p.id = ? AND p.status = 'ACTIVE'", postId);
        return posts.isEmpty() ? Optional.empty() : Optional.of(posts.get(0));
    }

    public List<StudyGroupPostDTO> findTopPosts(long studyGroupId, Long beforeId, int limit) throws SQLException {
        if (beforeId != null && beforeId > 0) {
            return findPosts(POST_COLUMNS + """
                     WHERE p.study_group_id = ? AND p.parent_id IS NULL AND p.status = 'ACTIVE' AND p.id < ?
                     ORDER BY p.id DESC LIMIT ?
                    """, studyGroupId, beforeId, limit);
        }
        return findPosts(POST_COLUMNS + """
                 WHERE p.study_group_id = ? AND p.parent_id IS NULL AND p.status = 'ACTIVE'
                 ORDER BY p.id DESC LIMIT ?
                """, studyGroupId, limit);
    }


    public List<StudyGroupPostDTO> findReplies(Collection<Long> parentIds, int maxTotal) throws SQLException {
        if (parentIds.isEmpty()) return List.of();
        String placeholders = parentIds.stream().map(id -> "?").collect(Collectors.joining(","));
        List<Object> parameters = new ArrayList<>(parentIds);
        parameters.add(maxTotal);
        return findPosts(POST_COLUMNS + " WHERE p.parent_id IN (" + placeholders
                + ") AND p.status = 'ACTIVE' ORDER BY p.id LIMIT ?", parameters.toArray());
    }

    public boolean softDeletePost(long postId, long deletedBy) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE study_group_posts SET status = 'DELETED', deleted_by = ?
                      WHERE id = ? AND status = 'ACTIVE'
                     """)) {
            statement.setLong(1, deletedBy);
            statement.setLong(2, postId);
            return statement.executeUpdate() > 0;
        }
    }

    private List<StudyGroupPostDTO> findPosts(String sql, Object... parameters) throws SQLException {
        List<StudyGroupPostDTO> posts = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, List.of(parameters));
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) posts.add(mapPost(result));
            }
        }
        return posts;
    }



    public record AdminRow(long id, long chatGroupId, String name, String subject, String groupType,
                           String visibility, String joinPolicy, String ownerName, int memberCount,
                           int postCount, int pendingRequests, String status, long createdAt) {
    }


    public List<AdminRow> findForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT s.id, s.chat_group_id, g.name, s.subject, s.group_type, s.visibility, s.join_policy,
                       COALESCE(NULLIF(TRIM(owner.full_name), ''), owner.username) AS owner_name, g.status,
                       s.created_at,
                       (SELECT COUNT(*) FROM chat_group_members cm
                         WHERE cm.group_id = g.id AND cm.status = 'ACTIVE') AS member_count,
                       (SELECT COUNT(*) FROM study_group_posts p
                         WHERE p.study_group_id = s.id AND p.status = 'ACTIVE') AS post_count,
                       (SELECT COUNT(*) FROM study_group_requests r
                         WHERE r.study_group_id = s.id AND r.status = 'PENDING') AS pending_count
                  FROM study_groups s
                  JOIN chat_groups g ON g.id = s.chat_group_id
                  JOIN users owner ON owner.id = g.owner_id
                 ORDER BY s.id DESC LIMIT ?
                """;
        List<AdminRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new AdminRow(result.getLong("id"), result.getLong("chat_group_id"),
                            result.getString("name"), result.getString("subject"), result.getString("group_type"),
                            result.getString("visibility"), result.getString("join_policy"),
                            result.getString("owner_name"), result.getInt("member_count"),
                            result.getInt("post_count"), result.getInt("pending_count"),
                            result.getString("status"), millis(result.getTimestamp("created_at"))));
                }
            }
        }
        return rows;
    }


    public record AdminPostRow(long id, long studyGroupId, String groupName, String visibility, long authorId,
                               String authorName, long parentId, int contentLength, String status, long createdAt) {
    }

    public List<AdminPostRow> findPostsForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT p.id, p.study_group_id, g.name AS group_name, s.visibility, p.author_id,
                       COALESCE(NULLIF(TRIM(u.full_name), ''), u.username) AS author_name, p.parent_id,
                       CHAR_LENGTH(p.content) AS content_length, p.status, p.created_at
                  FROM study_group_posts p
                  JOIN study_groups s ON s.id = p.study_group_id
                  JOIN chat_groups g ON g.id = s.chat_group_id
                  JOIN users u ON u.id = p.author_id
                 ORDER BY p.id DESC LIMIT ?
                """;
        List<AdminPostRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new AdminPostRow(result.getLong("id"), result.getLong("study_group_id"),
                            result.getString("group_name"), result.getString("visibility"), result.getLong("author_id"),
                            result.getString("author_name"), result.getLong("parent_id"),
                            result.getInt("content_length"), result.getString("status"),
                            millis(result.getTimestamp("created_at"))));
                }
            }
        }
        return rows;
    }

    public long countStudyGroups() throws SQLException {
        return count("SELECT COUNT(*) FROM study_groups");
    }

    public long countPosts() throws SQLException {
        return count("SELECT COUNT(*) FROM study_group_posts WHERE status = 'ACTIVE'");
    }

    private long count(String sql) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }



    private static StudyGroupDTO mapGroup(ResultSet result) throws SQLException {
        StudyGroupDTO group = new StudyGroupDTO();
        group.setId(result.getLong("id"));
        group.setChatGroupId(result.getLong("chat_group_id"));
        group.setName(result.getString("name"));
        group.setDescription(result.getString("description"));
        group.setSubject(result.getString("subject"));
        group.setGroupType(result.getString("group_type"));
        group.setVisibility(result.getString("visibility"));
        group.setJoinPolicy(result.getString("join_policy"));
        group.setOwnerId(result.getLong("owner_id"));
        group.setOwnerName(result.getString("owner_name"));
        group.setCreatedBy(result.getLong("created_by"));
        group.setCreatedAt(millis(result.getTimestamp("created_at")));
        group.setUpdatedAt(millis(result.getTimestamp("updated_at")));
        group.setStatus(result.getString("chat_status"));
        group.setMemberCount(result.getInt("member_count"));
        group.setMyRole(result.getString("my_role"));
        return group;
    }

    private static StudyGroupRequestDTO mapRequest(ResultSet result) throws SQLException {
        StudyGroupRequestDTO request = new StudyGroupRequestDTO();
        request.setId(result.getLong("id"));
        request.setStudyGroupId(result.getLong("study_group_id"));
        request.setUserId(result.getLong("user_id"));
        request.setKind(result.getString("kind"));
        request.setStatus(result.getString("status"));
        request.setMessage(result.getString("message"));
        request.setCreatedBy(result.getLong("created_by"));
        request.setCreatedAt(millis(result.getTimestamp("created_at")));
        request.setDecidedBy(result.getLong("decided_by"));
        request.setDecidedAt(millis(result.getTimestamp("decided_at")));
        request.setGroupName(result.getString("group_name"));
        request.setSubject(result.getString("subject"));
        request.setUserName(result.getString("user_name"));
        request.setUserAvatarUrl(result.getString("avatar_url"));
        request.setCreatedByName(result.getString("creator_name"));
        return request;
    }

    private static StudyGroupPostDTO mapPost(ResultSet result) throws SQLException {
        StudyGroupPostDTO post = new StudyGroupPostDTO();
        post.setId(result.getLong("id"));
        post.setStudyGroupId(result.getLong("study_group_id"));
        post.setAuthorId(result.getLong("author_id"));
        post.setParentId(result.getLong("parent_id"));
        post.setContent(result.getString("content"));
        post.setCreatedAt(millis(result.getTimestamp("created_at")));
        post.setAuthorName(result.getString("author_name"));
        post.setAuthorAvatarUrl(result.getString("avatar_url"));
        post.setReplyCount(result.getInt("reply_count"));
        return post;
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static void bind(PreparedStatement statement, List<?> parameters) throws SQLException {
        for (int index = 0; index < parameters.size(); index++) {
            Object value = parameters.get(index);
            if (value instanceof Long number) statement.setLong(index + 1, number);
            else if (value instanceof Integer number) statement.setInt(index + 1, number);
            else statement.setString(index + 1, value == null ? null : value.toString());
        }
    }

    private static void setNullableString(PreparedStatement statement, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) statement.setNull(index, Types.VARCHAR);
        else statement.setString(index, value);
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
