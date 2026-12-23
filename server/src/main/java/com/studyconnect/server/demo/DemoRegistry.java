package com.studyconnect.server.demo;

import com.studyconnect.server.model.database.DatabaseConnection;
import java.sql.SQLException;
import java.util.*;

public final class DemoRegistry {
    public static final String APPLICATION = "StudyConnect Demo Simulator";
    private DemoRegistry() { }
    public static boolean isDemoDocument(long documentId) {
        try (var db = DatabaseConnection.getConnection()) {
            return DemoSql.scalar(db, """
                    SELECT COUNT(*) FROM documents d JOIN demo_records r
                      ON r.table_name='users' AND JSON_UNQUOTE(JSON_EXTRACT(r.row_key,'$.id'))=CAST(d.uploader_id AS CHAR)
                    WHERE d.id=?
                    """, documentId) > 0;
        } catch (SQLException e) {
            if (e.getErrorCode() == 1146) return false;
            throw new IllegalStateException("Không xác minh được quyền sở hữu tài liệu demo; chưa gửi AI", e);
        }
    }
    public static List<Long> groupRecipients(long senderId, List<Long> recipients) {
        try (var db = DatabaseConnection.getConnection()) {
            Set<Long> demo = new HashSet<>();
            for (var row : DemoSql.rows(db, "SELECT row_key FROM demo_records WHERE table_name='users'"))
                demo.add(com.google.gson.JsonParser.parseString(row.get("row_key").toString()).getAsJsonObject().get("id").getAsLong());
            if (!demo.contains(senderId)) throw new SecurityException("Phiên Simulator không thuộc demo ledger");
            return recipients.stream().filter(demo::contains).toList();
        } catch (SQLException e) {
            if (e.getErrorCode() == 1146) return List.of();
            throw new IllegalStateException("Không xác minh được người nhận demo", e);
        }
    }
}
