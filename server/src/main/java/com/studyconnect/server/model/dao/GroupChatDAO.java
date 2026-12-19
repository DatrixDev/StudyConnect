package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageDeliveryMode;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;


public class GroupChatDAO {
    public static final String ACTIVE = "ACTIVE";
    public static final String LEFT = "LEFT";
    public static final String REMOVED = "REMOVED";

    private static final String MESSAGE_COLUMNS = """
            m.id, m.group_id, m.sender_id, m.client_message_id, m.message_type, m.content, m.created_at,
            sender.full_name AS sender_name, sender.username AS sender_username,
            sender.avatar_url AS sender_avatar_url
            """;

    public record GroupInfo(long id, String name, long ownerId, long createdBy, String status,
                            long createdAt, long updatedAt) {
        public boolean active() {
            return ACTIVE.equals(status);
        }
    }

    public record Membership(long groupId, long userId, String role, String status,
                             long visibleFromMessageId, long lastDeliveredMessageId,
                             long lastReadMessageId, long joinedAt) {
        public boolean active() {
            return ACTIVE.equals(status);
        }

        public boolean manager() {
            return GroupMemberDTO.OWNER.equals(role) || GroupMemberDTO.ADMIN.equals(role);
        }
    }

    public record CreateResult(long groupId, boolean created, long systemMessageId) {
    }

    public record AddResult(List<Long> addedUserIds, long visibleFromMessageId) {
    }



    public Optional<GroupInfo> findGroup(long groupId) throws SQLException {
        String sql = """
                SELECT id, name, owner_id, created_by, status, created_at, updated_at
                  FROM chat_groups WHERE id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapGroup(result)) : Optional.empty();
            }
        }
    }

    
    public CreateResult createGroup(long creatorId, String name, List<Long> memberIds,
                                    String requestId, String systemText) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                CreateResult result = createGroup(connection, creatorId, name, memberIds, requestId, systemText);
                connection.commit();
                return result;
            } catch (SQLIntegrityConstraintViolationException duplicate) {
                connection.rollback();

                Optional<Long> existing = findByCreateRequest(connection, creatorId, requestId);
                if (existing.isPresent()) return new CreateResult(existing.get(), false, 0L);
                throw duplicate;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    
    CreateResult createGroup(Connection connection, long creatorId, String name, List<Long> memberIds,
                             String requestId, String systemText) throws SQLException {
        Optional<Long> existing = findByCreateRequest(connection, creatorId, requestId);
        if (existing.isPresent()) return new CreateResult(existing.get(), false, 0L);
        long groupId;
        String insertGroup = """
                INSERT INTO chat_groups (name, owner_id, created_by, create_request_id, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """;
        try (PreparedStatement statement = connection.prepareStatement(
                insertGroup, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, name);
            statement.setLong(2, creatorId);
            statement.setLong(3, creatorId);
            statement.setString(4, requestId);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID nhóm vừa tạo");
                groupId = keys.getLong(1);
            }
        }
        String insertMember = """
                INSERT INTO chat_group_members (group_id, user_id, role, status, added_by,
                    visible_from_message_id, last_delivered_message_id, last_read_message_id)
                VALUES (?, ?, ?, 'ACTIVE', ?, 0, 0, 0)
                """;
        try (PreparedStatement statement = connection.prepareStatement(insertMember)) {
            statement.setLong(1, groupId);
            statement.setLong(2, creatorId);
            statement.setString(3, GroupMemberDTO.OWNER);
            statement.setLong(4, creatorId);
            statement.addBatch();
            for (Long memberId : memberIds) {
                statement.setLong(1, groupId);
                statement.setLong(2, memberId);
                statement.setString(3, GroupMemberDTO.MEMBER);
                statement.setLong(4, creatorId);
                statement.addBatch();
            }
            statement.executeBatch();
        }
        long systemMessageId = insertMessage(connection, groupId, creatorId,
                UUID.randomUUID().toString(), MessageDTO.TYPE_SYSTEM, systemText);
        return new CreateResult(groupId, true, systemMessageId);
    }

    Optional<Long> findByCreateRequest(Connection connection, long creatorId, String requestId)
            throws SQLException {
        if (requestId == null) return Optional.empty();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM chat_groups WHERE created_by = ? AND create_request_id = ?")) {
            statement.setLong(1, creatorId);
            statement.setString(2, requestId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getLong(1)) : Optional.empty();
            }
        }
    }

    public void rename(long groupId, String name) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE chat_groups SET name = ? WHERE id = ? AND status = 'ACTIVE'")) {
            statement.setString(1, name);
            statement.setLong(2, groupId);
            if (statement.executeUpdate() == 0) throw new java.util.NoSuchElementException("Không tìm thấy nhóm");
        }
    }

    public void disband(long groupId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE chat_groups SET status = 'DISBANDED' WHERE id = ?")) {
            statement.setLong(1, groupId);
            statement.executeUpdate();
        }
    }



    public Optional<Membership> findMembership(long groupId, long userId) throws SQLException {
        String sql = """
                SELECT group_id, user_id, role, status, visible_from_message_id,
                       last_delivered_message_id, last_read_message_id, joined_at
                  FROM chat_group_members WHERE group_id = ? AND user_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, groupId);
            statement.setLong(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapMembership(result)) : Optional.empty();
            }
        }
    }

    
    public List<Membership> findActiveMemberships(long groupId) throws SQLException {
        String sql = """
                SELECT group_id, user_id, role, status, visible_from_message_id,
                       last_delivered_message_id, last_read_message_id, joined_at
                  FROM chat_group_members
                 WHERE group_id = ? AND status = 'ACTIVE'
                 ORDER BY joined_at, user_id
                """;
        List<Membership> memberships = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) memberships.add(mapMembership(result));
            }
        }
        return memberships;
    }

    public List<GroupMemberDTO> findActiveMembers(long groupId) throws SQLException {
        String sql = """
                SELECT cm.user_id, cm.role, cm.joined_at, cm.visible_from_message_id,
                       cm.last_delivered_message_id, cm.last_read_message_id,
                       u.username, u.full_name, u.avatar_url
                  FROM chat_group_members cm
                  JOIN users u ON u.id = cm.user_id
                 WHERE cm.group_id = ? AND cm.status = 'ACTIVE'
                 ORDER BY FIELD(cm.role, 'OWNER', 'ADMIN', 'MEMBER'), cm.joined_at, cm.user_id
                """;
        List<GroupMemberDTO> members = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    GroupMemberDTO member = new GroupMemberDTO();
                    member.setUserId(result.getLong("user_id"));
                    member.setRole(result.getString("role"));
                    member.setJoinedAt(millis(result.getTimestamp("joined_at")));
                    member.setVisibleFromMessageId(result.getLong("visible_from_message_id"));
                    member.setLastDeliveredMessageId(result.getLong("last_delivered_message_id"));
                    member.setLastReadMessageId(result.getLong("last_read_message_id"));
                    member.setUsername(result.getString("username"));
                    member.setFullName(result.getString("full_name"));
                    member.setAvatarUrl(result.getString("avatar_url"));
                    members.add(member);
                }
            }
        }
        return members;
    }

    
    public AddResult addMembers(long groupId, long actorId, Collection<Long> userIds, int maxMembers)
            throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockActiveGroup(connection, groupId);
                Set<Long> active = new LinkedHashSet<>();
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT user_id FROM chat_group_members WHERE group_id = ? AND status = 'ACTIVE'")) {
                    statement.setLong(1, groupId);
                    try (ResultSet result = statement.executeQuery()) {
                        while (result.next()) active.add(result.getLong(1));
                    }
                }
                List<Long> toAdd = new ArrayList<>();
                for (Long userId : userIds) {
                    if (userId != null && !active.contains(userId) && !toAdd.contains(userId)) toAdd.add(userId);
                }
                if (active.size() + toAdd.size() > maxMembers) {
                    throw new IllegalStateException("Nhóm tối đa " + maxMembers + " thành viên (hiện có "
                            + active.size() + ")");
                }
                long watermark = maxMessageId(connection, groupId);
                String upsert = """
                        INSERT INTO chat_group_members (group_id, user_id, role, status, added_by,
                            visible_from_message_id, last_delivered_message_id, last_read_message_id)
                        VALUES (?, ?, 'MEMBER', 'ACTIVE', ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE role = 'MEMBER', status = 'ACTIVE',
                            joined_at = CURRENT_TIMESTAMP, left_at = NULL, added_by = VALUES(added_by),
                            visible_from_message_id = VALUES(visible_from_message_id),
                            last_delivered_message_id = VALUES(last_delivered_message_id),
                            last_read_message_id = VALUES(last_read_message_id)
                        """;
                try (PreparedStatement statement = connection.prepareStatement(upsert)) {
                    for (Long userId : toAdd) {
                        statement.setLong(1, groupId);
                        statement.setLong(2, userId);
                        statement.setLong(3, actorId);
                        statement.setLong(4, watermark);
                        statement.setLong(5, watermark);
                        statement.setLong(6, watermark);
                        statement.addBatch();
                    }
                    if (!toAdd.isEmpty()) statement.executeBatch();
                }
                touchGroup(connection, groupId);
                connection.commit();
                return new AddResult(toAdd, watermark);
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    
    public boolean deactivateMember(long groupId, long userId, String status) throws SQLException {
        if (!LEFT.equals(status) && !REMOVED.equals(status)) {
            throw new IllegalArgumentException("Trạng thái thành viên không hợp lệ");
        }
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE chat_group_members
                        SET status = ?, left_at = CURRENT_TIMESTAMP
                      WHERE group_id = ? AND user_id = ? AND status = 'ACTIVE'
                     """)) {
            statement.setString(1, status);
            statement.setLong(2, groupId);
            statement.setLong(3, userId);
            return statement.executeUpdate() > 0;
        }
    }

    
    public void transferOwnership(long groupId, long fromUserId, long toUserId, String previousOwnerRole)
            throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockActiveGroup(connection, groupId);
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE chat_group_members SET role = 'OWNER' WHERE group_id = ? AND user_id = ? AND status = 'ACTIVE'")) {
                    statement.setLong(1, groupId);
                    statement.setLong(2, toUserId);
                    if (statement.executeUpdate() == 0) {
                        throw new java.util.NoSuchElementException("Người nhận quyền không còn trong nhóm");
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE chat_group_members SET role = ? WHERE group_id = ? AND user_id = ?")) {
                    statement.setString(1, previousOwnerRole);
                    statement.setLong(2, groupId);
                    statement.setLong(3, fromUserId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE chat_groups SET owner_id = ? WHERE id = ?")) {
                    statement.setLong(1, toUserId);
                    statement.setLong(2, groupId);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    
    public boolean setRole(long groupId, long userId, String role) throws SQLException {
        if (!GroupMemberDTO.ADMIN.equals(role) && !GroupMemberDTO.MEMBER.equals(role)) {
            throw new IllegalArgumentException("Vai trò không hợp lệ");
        }
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE chat_group_members SET role = ?
                      WHERE group_id = ? AND user_id = ? AND status = 'ACTIVE' AND role <> 'OWNER'
                     """)) {
            statement.setString(1, role);
            statement.setLong(2, groupId);
            statement.setLong(3, userId);
            return statement.executeUpdate() > 0;
        }
    }



    
    public List<ConversationDTO> findConversations(long userId) throws SQLException {
        String sql = """
                SELECT g.id AS group_id, g.name AS group_name, g.owner_id, g.created_at AS group_created_at,
                       me.role AS my_role,
                       (SELECT COUNT(*) FROM chat_group_members cm
                         WHERE cm.group_id = g.id AND cm.status = 'ACTIVE') AS member_count,
                       (SELECT COUNT(*) FROM chat_group_messages um
                         WHERE um.group_id = g.id
                           AND um.id > GREATEST(me.last_read_message_id, me.visible_from_message_id)
                           AND um.sender_id <> me.user_id
                           AND um.message_type = 'TEXT') AS unread_count,
                       m.id, m.group_id, m.sender_id, m.client_message_id, m.message_type, m.content, m.created_at,
                       sender.full_name AS sender_name, sender.username AS sender_username,
                       sender.avatar_url AS sender_avatar_url
                  FROM chat_group_members me
                  JOIN chat_groups g ON g.id = me.group_id
                  LEFT JOIN chat_group_messages m ON m.id = (
                       SELECT MAX(m2.id) FROM chat_group_messages m2
                        WHERE m2.group_id = g.id AND m2.id > me.visible_from_message_id)
                  LEFT JOIN users sender ON sender.id = m.sender_id
                 WHERE me.user_id = ? AND me.status = 'ACTIVE' AND g.status = 'ACTIVE'
                 ORDER BY COALESCE(m.id, 0) DESC, g.id DESC
                """;
        List<ConversationDTO> conversations = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    ConversationDTO conversation = new ConversationDTO();
                    conversation.setType(ConversationDTO.TYPE_GROUP);
                    conversation.setGroupId(result.getLong("group_id"));
                    conversation.setGroupName(result.getString("group_name"));
                    conversation.setOwnerId(result.getLong("owner_id"));
                    conversation.setCreatedAt(millis(result.getTimestamp("group_created_at")));
                    conversation.setMyRole(result.getString("my_role"));
                    conversation.setMemberCount(result.getInt("member_count"));
                    conversation.setUnreadCount(result.getInt("unread_count"));
                    if (result.getObject("id") != null) conversation.setLastMessage(mapMessage(result));
                    conversations.add(conversation);
                }
            }
        }
        return conversations;
    }



    
    public Optional<MessageDTO> findBySenderAndClientId(long senderId, String clientMessageId) throws SQLException {
        String sql = "SELECT " + MESSAGE_COLUMNS + """
                FROM chat_group_messages m
                JOIN users sender ON sender.id = m.sender_id
                WHERE m.sender_id = ? AND m.client_message_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, senderId);
            statement.setString(2, clientMessageId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapMessage(result)) : Optional.empty();
            }
        }
    }

    
    public SavedMessage saveOrGet(long groupId, long senderId, String clientMessageId,
                                  String messageType, String content) throws SQLException {
        Optional<MessageDTO> existing = findBySenderAndClientId(senderId, clientMessageId);
        if (existing.isPresent()) return new SavedMessage(existing.get(), false);
        try (Connection connection = DatabaseConnection.getConnection()) {
            long id = insertMessage(connection, groupId, senderId, clientMessageId, messageType, content);
            touchGroup(connection, groupId);
            return new SavedMessage(findMessage(connection, id), true);
        } catch (SQLIntegrityConstraintViolationException duplicate) {
            MessageDTO raced = findBySenderAndClientId(senderId, clientMessageId).orElseThrow(() -> duplicate);
            return new SavedMessage(raced, false);
        }
    }

    public record SavedMessage(MessageDTO message, boolean created) {
    }

    
    public MessageDTO insertSystemMessage(long groupId, long actorId, String text) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            long id = insertMessage(connection, groupId, actorId, UUID.randomUUID().toString(),
                    MessageDTO.TYPE_SYSTEM, text);
            touchGroup(connection, groupId);
            return findMessage(connection, id);
        }
    }

    
    public List<MessageDTO> findMessages(long groupId, long visibleFrom, Long beforeId, Long afterId, int limit)
            throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT ").append(MESSAGE_COLUMNS).append("""
                FROM chat_group_messages m
                JOIN users sender ON sender.id = m.sender_id
                WHERE m.group_id = ? AND m.id > ?
                """);
        if (beforeId != null) sql.append(" AND m.id < ? ");
        if (afterId != null) sql.append(" AND m.id > ? ");

        sql.append(afterId != null ? " ORDER BY m.id ASC LIMIT ?" : " ORDER BY m.id DESC LIMIT ?");
        List<MessageDTO> messages = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            statement.setLong(index++, groupId);
            statement.setLong(index++, visibleFrom);
            if (beforeId != null) statement.setLong(index++, beforeId);
            if (afterId != null) statement.setLong(index++, afterId);
            statement.setInt(index, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) messages.add(mapMessage(result));
            }
        }
        if (afterId == null) Collections.reverse(messages);
        return messages;
    }

    public Optional<MessageDTO> findMessage(long messageId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return Optional.of(findMessage(connection, messageId));
        } catch (java.util.NoSuchElementException missing) {
            return Optional.empty();
        }
    }

    public long maxMessageId(long groupId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return maxMessageId(connection, groupId);
        }
    }

    
    public void markDelivered(long groupId, Collection<Long> userIds, long messageId) throws SQLException {
        if (userIds == null || userIds.isEmpty() || messageId <= 0) return;
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        String sql = """
                UPDATE chat_group_members
                   SET last_delivered_message_id = GREATEST(last_delivered_message_id, ?)
                 WHERE group_id = ? AND status = 'ACTIVE' AND user_id IN (%s)
                """.formatted(placeholders);
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setLong(index++, messageId);
            statement.setLong(index++, groupId);
            for (Long userId : userIds) statement.setLong(index++, userId);
            statement.executeUpdate();
        }
    }

    
    public GroupReceiptDTO markRead(long groupId, long userId, long upToMessageId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            long target = Math.min(upToMessageId, maxMessageId(connection, groupId));
            try (PreparedStatement statement = connection.prepareStatement("""
                    UPDATE chat_group_members
                       SET last_read_message_id = GREATEST(last_read_message_id, ?),
                           last_delivered_message_id = GREATEST(last_delivered_message_id, ?)
                     WHERE group_id = ? AND user_id = ? AND status = 'ACTIVE'
                    """)) {
                statement.setLong(1, target);
                statement.setLong(2, target);
                statement.setLong(3, groupId);
                statement.setLong(4, userId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT last_delivered_message_id, last_read_message_id
                      FROM chat_group_members WHERE group_id = ? AND user_id = ?
                    """)) {
                statement.setLong(1, groupId);
                statement.setLong(2, userId);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) throw new java.util.NoSuchElementException("Không còn là thành viên nhóm");
                    return new GroupReceiptDTO(groupId, userId, result.getLong(1), result.getLong(2),
                            System.currentTimeMillis());
                }
            }
        }
    }



    public long countGroups() throws SQLException {
        return count("SELECT COUNT(*) FROM chat_groups WHERE status = 'ACTIVE'");
    }

    public long countMessages() throws SQLException {
        return count("SELECT COUNT(*) FROM chat_group_messages WHERE message_type = 'TEXT'");
    }

    
    public record AdminGroupRow(long id, String name, String ownerName, int activeMembers, int formerMembers,
                                long messageCount, long lastMessageAt, String status, long createdAt) {
    }

    public List<AdminGroupRow> findGroupsForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT g.id, g.name, g.status, g.created_at,
                       COALESCE(NULLIF(TRIM(owner.full_name), ''), owner.username) AS owner_name,
                       (SELECT COUNT(*) FROM chat_group_members m WHERE m.group_id = g.id AND m.status = 'ACTIVE') AS active_members,
                       (SELECT COUNT(*) FROM chat_group_members m WHERE m.group_id = g.id AND m.status <> 'ACTIVE') AS former_members,
                       (SELECT COUNT(*) FROM chat_group_messages x WHERE x.group_id = g.id AND x.message_type = 'TEXT') AS message_count,
                       (SELECT MAX(x.created_at) FROM chat_group_messages x WHERE x.group_id = g.id AND x.message_type = 'TEXT') AS last_message_at
                  FROM chat_groups g
                  JOIN users owner ON owner.id = g.owner_id
                 ORDER BY g.updated_at DESC, g.id DESC LIMIT ?
                """;
        List<AdminGroupRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new AdminGroupRow(result.getLong("id"), result.getString("name"),
                            result.getString("owner_name"), result.getInt("active_members"),
                            result.getInt("former_members"), result.getLong("message_count"),
                            millis(result.getTimestamp("last_message_at")), result.getString("status"),
                            millis(result.getTimestamp("created_at"))));
                }
            }
        }
        return rows;
    }

    
    public record AdminMembershipRow(long userId, String username, String fullName, long groupId, String groupName,
                                     String groupStatus, String role, String status, long joinedAt, long leftAt) {
    }

    public List<AdminMembershipRow> findMembershipsForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT m.user_id, u.username, u.full_name, m.group_id, g.name AS group_name, g.status AS group_status,
                       m.role, m.status, m.joined_at, m.left_at
                  FROM chat_group_members m
                  JOIN users u ON u.id = m.user_id
                  JOIN chat_groups g ON g.id = m.group_id
                 ORDER BY m.joined_at DESC, m.group_id DESC LIMIT ?
                """;
        List<AdminMembershipRow> rows = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new AdminMembershipRow(result.getLong("user_id"), result.getString("username"),
                            result.getString("full_name"), result.getLong("group_id"), result.getString("group_name"),
                            result.getString("group_status"), result.getString("role"), result.getString("status"),
                            millis(result.getTimestamp("joined_at")), millis(result.getTimestamp("left_at"))));
                }
            }
        }
        return rows;
    }

    private long count(String sql) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }



    private void lockActiveGroup(Connection connection, long groupId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status FROM chat_groups WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || !ACTIVE.equals(result.getString(1))) {
                    throw new java.util.NoSuchElementException("Không tìm thấy nhóm hoặc nhóm đã giải tán");
                }
            }
        }
    }

    private void touchGroup(Connection connection, long groupId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE chat_groups SET updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            statement.setLong(1, groupId);
            statement.executeUpdate();
        }
    }

    private long insertMessage(Connection connection, long groupId, long senderId, String clientMessageId,
                               String messageType, String content) throws SQLException {


        boolean text = MessageDTO.TYPE_TEXT.equals(messageType);
        String sql = text ? """
                INSERT INTO chat_group_messages (group_id, sender_id, client_message_id, message_type, content, created_at)
                SELECT ?, ?, ?, ?, ?, ? FROM DUAL
                 WHERE EXISTS (SELECT 1 FROM chat_group_members cm
                                 JOIN chat_groups g ON g.id = cm.group_id
                                WHERE cm.group_id = ? AND cm.user_id = ? AND cm.status = 'ACTIVE'
                                  AND g.status = 'ACTIVE')
                """ : """
                INSERT INTO chat_group_messages (group_id, sender_id, client_message_id, message_type, content, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, groupId);
            statement.setLong(2, senderId);
            statement.setString(3, clientMessageId);
            statement.setString(4, messageType);
            statement.setString(5, content);
            statement.setTimestamp(6, new Timestamp(System.currentTimeMillis()));
            if (text) {
                statement.setLong(7, groupId);
                statement.setLong(8, senderId);
            }
            if (statement.executeUpdate() == 0) {
                throw new SecurityException("Bạn không còn là thành viên của nhóm này");
            }
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Không lấy được ID tin nhắn nhóm");
                return keys.getLong(1);
            }
        }
    }

    private MessageDTO findMessage(Connection connection, long messageId) throws SQLException {
        String sql = "SELECT " + MESSAGE_COLUMNS + """
                FROM chat_group_messages m
                JOIN users sender ON sender.id = m.sender_id
                WHERE m.id = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, messageId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new java.util.NoSuchElementException("Không tìm thấy tin nhắn nhóm");
                return mapMessage(result);
            }
        }
    }

    private long maxMessageId(Connection connection, long groupId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COALESCE(MAX(id), 0) FROM chat_group_messages WHERE group_id = ?")) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    private GroupInfo mapGroup(ResultSet result) throws SQLException {
        return new GroupInfo(
                result.getLong("id"),
                result.getString("name"),
                result.getLong("owner_id"),
                result.getLong("created_by"),
                result.getString("status"),
                millis(result.getTimestamp("created_at")),
                millis(result.getTimestamp("updated_at")));
    }

    private Membership mapMembership(ResultSet result) throws SQLException {
        return new Membership(
                result.getLong("group_id"),
                result.getLong("user_id"),
                result.getString("role"),
                result.getString("status"),
                result.getLong("visible_from_message_id"),
                result.getLong("last_delivered_message_id"),
                result.getLong("last_read_message_id"),
                millis(result.getTimestamp("joined_at")));
    }

    private MessageDTO mapMessage(ResultSet result) throws SQLException {
        String senderName = result.getString("sender_name");
        if (senderName == null || senderName.isBlank()) senderName = result.getString("sender_username");
        MessageDTO message = new MessageDTO(
                result.getLong("id"),
                result.getString("client_message_id"),
                result.getLong("sender_id"),
                senderName,
                result.getString("sender_avatar_url"),
                0L,
                result.getString("content"),
                millis(result.getTimestamp("created_at")),
                MessageStatus.SENT,
                MessageDeliveryMode.SERVER_RELAY,
                0L,
                0L);
        message.setGroupId(result.getLong("group_id"));
        message.setMessageType(result.getString("message_type"));
        return message;
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
