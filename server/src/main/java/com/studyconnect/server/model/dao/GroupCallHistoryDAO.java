package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


public class GroupCallHistoryDAO {


    public void insert(GroupCallDTO call) throws SQLException {
        String callSql = """
                INSERT INTO group_calls (call_id, group_id, started_by, call_type, status,
                                         max_participants, peak_participants, started_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(callSql)) {
                    statement.setString(1, call.getCallId());
                    statement.setLong(2, call.getGroupId());
                    statement.setLong(3, call.getStartedBy());
                    statement.setString(4, call.getType());
                    statement.setString(5, call.getStatus());
                    statement.setInt(6, call.getMaxParticipants());
                    statement.setInt(7, Math.max(1, call.getPeakParticipants()));
                    statement.setTimestamp(8, new Timestamp(call.getStartedAt()));
                    statement.executeUpdate();
                }
                upsertParticipants(connection, call.getCallId(), call.getParticipants());
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }


    public void update(GroupCallDTO call, List<GroupCallParticipantDTO> changed) throws SQLException {
        String sql = """
                UPDATE group_calls
                SET status = ?, peak_participants = GREATEST(peak_participants, ?), ended_at = ?, end_reason = ?
                WHERE call_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setString(1, call.getStatus());
                    statement.setInt(2, Math.max(1, call.getPeakParticipants()));
                    statement.setTimestamp(3, call.getEndedAt() > 0 ? new Timestamp(call.getEndedAt()) : null);
                    statement.setString(4, call.getEndReason());
                    statement.setString(5, call.getCallId());
                    statement.executeUpdate();
                }
                upsertParticipants(connection, call.getCallId(), changed);
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private static void upsertParticipants(Connection connection, String callId,
                                           List<GroupCallParticipantDTO> participants) throws SQLException {
        if (participants == null || participants.isEmpty()) return;
        String sql = """
                INSERT INTO group_call_participants (call_id, user_id, result, joined_at, left_at,
                                                     duration_seconds, leave_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE result = VALUES(result),
                                        joined_at = COALESCE(joined_at, VALUES(joined_at)),
                                        left_at = VALUES(left_at),
                                        duration_seconds = VALUES(duration_seconds),
                                        leave_reason = VALUES(leave_reason)
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (GroupCallParticipantDTO participant : participants) {
                statement.setString(1, callId);
                statement.setLong(2, participant.getUserId());
                statement.setString(3, participant.getState());
                statement.setTimestamp(4, participant.getJoinedAt() > 0 ? new Timestamp(participant.getJoinedAt()) : null);
                statement.setTimestamp(5, participant.getLeftAt() > 0 ? new Timestamp(participant.getLeftAt()) : null);
                statement.setLong(6, Math.max(0, participant.getDurationSeconds()));
                statement.setString(7, participant.getLeaveReason());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }


    public List<GroupCallDTO> findByGroupForUser(long groupId, long userId, int limit) throws SQLException {
        String sql = """
                SELECT c.call_id, c.group_id, g.name AS group_name, c.started_by,
                       COALESCE(u.full_name, u.username) AS started_by_name, c.call_type, c.status,
                       c.max_participants, c.peak_participants, c.started_at, c.ended_at, c.end_reason
                FROM group_calls c
                INNER JOIN chat_groups g ON g.id = c.group_id
                INNER JOIN group_call_participants me ON me.call_id = c.call_id AND me.user_id = ?
                LEFT JOIN users u ON u.id = c.started_by
                WHERE c.group_id = ?
                ORDER BY c.started_at DESC, c.id DESC
                LIMIT ?
                """;
        Map<String, GroupCallDTO> calls = new LinkedHashMap<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, userId);
                statement.setLong(2, groupId);
                statement.setInt(3, limit);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        GroupCallDTO call = mapCall(result);
                        calls.put(call.getCallId(), call);
                    }
                }
            }
            loadParticipants(connection, calls);
        }
        return new ArrayList<>(calls.values());
    }


    public List<GroupCallDTO> findRecentForAdmin(int limit) throws SQLException {
        String sql = """
                SELECT c.call_id, c.group_id, g.name AS group_name, c.started_by,
                       COALESCE(u.full_name, u.username) AS started_by_name, c.call_type, c.status,
                       c.max_participants, c.peak_participants, c.started_at, c.ended_at, c.end_reason
                FROM group_calls c
                INNER JOIN chat_groups g ON g.id = c.group_id
                LEFT JOIN users u ON u.id = c.started_by
                ORDER BY c.started_at DESC, c.id DESC
                LIMIT ?
                """;
        Map<String, GroupCallDTO> calls = new LinkedHashMap<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setInt(1, limit);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        GroupCallDTO call = mapCall(result);
                        calls.put(call.getCallId(), call);
                    }
                }
            }
            loadParticipants(connection, calls);
        }
        return new ArrayList<>(calls.values());
    }


    public int closeUnfinishedCalls() throws SQLException {
        String participants = """
                UPDATE group_call_participants p
                INNER JOIN group_calls c ON c.call_id = p.call_id
                SET p.result = CASE WHEN p.result = 'JOINED' THEN 'LEFT'
                                    WHEN p.result = 'INVITED' THEN 'MISSED' ELSE p.result END,
                    p.left_at = CASE WHEN p.result = 'JOINED' THEN COALESCE(p.left_at, CURRENT_TIMESTAMP)
                                     ELSE p.left_at END,
                    p.leave_reason = CASE WHEN p.result = 'JOINED' THEN COALESCE(p.leave_reason, 'SERVER_RESTART')
                                          ELSE p.leave_reason END
                WHERE c.status = 'ACTIVE'
                """;
        String calls = """
                UPDATE group_calls
                SET status = 'ENDED', ended_at = COALESCE(ended_at, CURRENT_TIMESTAMP),
                    end_reason = COALESCE(end_reason, 'SERVER_RESTART')
                WHERE status = 'ACTIVE'
                """;
        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement first = connection.prepareStatement(participants);
                 PreparedStatement second = connection.prepareStatement(calls)) {
                first.executeUpdate();
                int closed = second.executeUpdate();
                connection.commit();
                return closed;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    public int countCalls() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM group_calls");
             ResultSet result = statement.executeQuery()) {
            return result.next() ? result.getInt(1) : 0;
        }
    }

    private static void loadParticipants(Connection connection, Map<String, GroupCallDTO> calls) throws SQLException {
        if (calls.isEmpty()) return;
        StringBuilder sql = new StringBuilder("""
                SELECT p.call_id, p.user_id, COALESCE(u.full_name, u.username) AS display_name, u.avatar_url,
                       p.result, p.joined_at, p.left_at, p.duration_seconds, p.leave_reason
                FROM group_call_participants p
                INNER JOIN users u ON u.id = p.user_id
                WHERE p.call_id IN (""");
        for (int index = 0; index < calls.size(); index++) sql.append(index == 0 ? "?" : ", ?");
        sql.append(") ORDER BY p.joined_at IS NULL, p.joined_at, p.user_id");
        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            for (String callId : calls.keySet()) statement.setString(index++, callId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    GroupCallParticipantDTO participant = new GroupCallParticipantDTO(result.getLong("user_id"),
                            result.getString("display_name"), result.getString("result"));
                    participant.setAvatarUrl(result.getString("avatar_url"));
                    participant.setJoinedAt(millis(result.getTimestamp("joined_at")));
                    participant.setLeftAt(millis(result.getTimestamp("left_at")));
                    participant.setDurationSeconds(result.getLong("duration_seconds"));
                    participant.setLeaveReason(result.getString("leave_reason"));
                    calls.get(result.getString("call_id")).getParticipants().add(participant);
                }
            }
        }
    }

    private static GroupCallDTO mapCall(ResultSet result) throws SQLException {
        GroupCallDTO call = new GroupCallDTO();
        call.setCallId(result.getString("call_id"));
        call.setGroupId(result.getLong("group_id"));
        call.setGroupName(result.getString("group_name"));
        call.setStartedBy(result.getLong("started_by"));
        call.setStartedByName(result.getString("started_by_name"));
        call.setType(result.getString("call_type"));
        call.setStatus(result.getString("status"));
        call.setMaxParticipants(result.getInt("max_participants"));
        call.setPeakParticipants(result.getInt("peak_participants"));
        call.setStartedAt(millis(result.getTimestamp("started_at")));
        call.setEndedAt(millis(result.getTimestamp("ended_at")));
        call.setEndReason(result.getString("end_reason"));
        return call;
    }

    private static long millis(Timestamp timestamp) {
        return timestamp == null ? 0L : timestamp.getTime();
    }
}
