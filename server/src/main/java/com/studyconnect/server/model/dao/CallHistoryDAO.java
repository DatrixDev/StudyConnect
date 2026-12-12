package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.server.model.database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public class CallHistoryDAO {
    private static final String SELECT_FIELDS = """
            SELECT h.call_id, h.caller_id, h.callee_id, h.call_type, h.status,
                   h.started_at, h.answered_at, h.ended_at, h.end_reason,
                   COALESCE(caller.full_name, caller.username) AS caller_name,
                   COALESCE(callee.full_name, callee.username) AS callee_name
            FROM call_history h
            INNER JOIN users caller ON caller.id = h.caller_id
            INNER JOIN users callee ON callee.id = h.callee_id
            """;

    public void insert(CallDTO call) throws SQLException {
        String sql = """
                INSERT INTO call_history (call_id, caller_id, callee_id, call_type, status, started_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, call.getCallId());
            statement.setLong(2, call.getCallerId());
            statement.setLong(3, call.getCalleeId());
            statement.setString(4, call.getType());
            statement.setString(5, call.getStatus());
            statement.setTimestamp(6, new Timestamp(call.getCreatedAt()));
            statement.executeUpdate();
        }
    }

    public void update(CallDTO call) throws SQLException {
        String sql = """
                UPDATE call_history
                SET status = ?, answered_at = ?, ended_at = ?, end_reason = ?
                WHERE call_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, call.getStatus());
            statement.setTimestamp(2, call.getAnsweredAt() > 0 ? new Timestamp(call.getAnsweredAt()) : null);
            statement.setTimestamp(3, call.getEndedAt() > 0 ? new Timestamp(call.getEndedAt()) : null);
            statement.setString(4, call.getEndReason());
            statement.setString(5, call.getCallId());
            statement.executeUpdate();
        }
    }

    public List<CallDTO> findByUser(long userId, int limit) throws SQLException {
        String sql = SELECT_FIELDS + """
                WHERE h.caller_id = ? OR h.callee_id = ?
                ORDER BY h.started_at DESC
                LIMIT ?
                """;
        List<CallDTO> calls = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.setInt(3, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) calls.add(map(result));
            }
        }
        return calls;
    }

    /** type null nghĩa là tất cả loại cuộc gọi. */
    public List<CallDTO> findAllForAdmin(String type, int limit) throws SQLException {
        String sql = SELECT_FIELDS
                + (type == null ? "" : " WHERE h.call_type = ? ")
                + " ORDER BY h.started_at DESC LIMIT ?";
        List<CallDTO> calls = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (type != null) statement.setString(index++, type);
            statement.setInt(index, limit);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) calls.add(map(result));
            }
        }
        return calls;
    }

    /** Đóng các bản ghi còn dang dở từ lần chạy Server trước (Server tắt đột ngột). */
    public int closeUnfinishedCalls() throws SQLException {
        String sql = """
                UPDATE call_history
                SET status = 'ENDED', ended_at = COALESCE(ended_at, CURRENT_TIMESTAMP),
                    end_reason = COALESCE(end_reason, 'SERVER_RESTART')
                WHERE status IN ('RINGING', 'ACCEPTED')
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            return statement.executeUpdate();
        }
    }

    private CallDTO map(ResultSet result) throws SQLException {
        Timestamp startedAt = result.getTimestamp("started_at");
        Timestamp answeredAt = result.getTimestamp("answered_at");
        Timestamp endedAt = result.getTimestamp("ended_at");
        CallDTO call = new CallDTO(
                result.getString("call_id"),
                result.getLong("caller_id"),
                result.getLong("callee_id"),
                result.getString("call_type"),
                result.getString("status"),
                startedAt == null ? 0L : startedAt.getTime()
        );
        call.setAnsweredAt(answeredAt == null ? 0L : answeredAt.getTime());
        call.setEndedAt(endedAt == null ? 0L : endedAt.getTime());
        call.setEndReason(result.getString("end_reason"));
        call.setCallerName(result.getString("caller_name"));
        call.setCalleeName(result.getString("callee_name"));
        return call;
    }
}
