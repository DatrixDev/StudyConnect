package com.studyconnect.server.model.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phát hiện bảng/cột của các migration mới để Server chạy được cả trên database chưa áp dụng chúng.
 * Đã thấy thì nhớ mãi; thiếu bảng/cột thì kiểm tra lại sau mỗi phút; lỗi khác (mất kết nối) không được nhớ.
 */
public final class SchemaFeatures {
    private static final long RECHECK_MILLIS = 60_000L;
    private static final String CONTENT_REPORTS = "SELECT 1 FROM content_reports WHERE 1 = 0";
    private static final String DOCUMENT_STATS = "SELECT (SELECT COUNT(*) FROM document_downloads WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM document_views WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM document_quotas WHERE 1 = 0),"
            + " (SELECT MAX(view_count) FROM documents WHERE 1 = 0)";
    private static final String USER_RESTRICTIONS = "SELECT 1 FROM user_restrictions WHERE 1 = 0";
    private static final String NEXORA_AI = "SELECT (SELECT COUNT(*) FROM ai_conversations WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM ai_messages WHERE 1 = 0), (SELECT COUNT(*) FROM ai_jobs WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM ai_usage WHERE 1 = 0), (SELECT COUNT(*) FROM ai_document_index WHERE 1 = 0)";

    private static final String AI_LEARNING = "SELECT (SELECT COUNT(*) FROM ai_summaries WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM quiz_sets WHERE 1 = 0), (SELECT COUNT(*) FROM quiz_questions WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM quiz_attempts WHERE 1 = 0), (SELECT COUNT(*) FROM quiz_attempt_answers WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM flashcard_decks WHERE 1 = 0), (SELECT COUNT(*) FROM flashcards WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM flashcard_progress WHERE 1 = 0), (SELECT COUNT(*) FROM flashcard_reviews WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM learning_preferences WHERE 1 = 0)";

    private static final String AI_INSIGHT = "SELECT (SELECT COUNT(*) FROM ai_moderation_reviews WHERE 1 = 0),"
            + " (SELECT COUNT(*) FROM ai_security_reports WHERE 1 = 0)";

    private static final Map<String, Boolean> present = new ConcurrentHashMap<>();
    private static final Map<String, Long> recheckAt = new ConcurrentHashMap<>();

    private SchemaFeatures() {
    }

    /** V11: báo cáo vi phạm chung (content_reports). */
    public static boolean contentReports() {
        return has(CONTENT_REPORTS);
    }

    /** V11: hạn chế quyền có thời hạn. */
    public static boolean userRestrictions() {
        return has(USER_RESTRICTIONS);
    }

    /** V12: document_downloads, document_views, document_quotas, documents.view_count. */
    public static boolean documentStats() {
        return has(DOCUMENT_STATS);
    }

    /** V13: ai_conversations, ai_messages, ai_jobs, ai_usage, ai_document_index. */
    public static boolean nexoraAi() {
        return has(NEXORA_AI);
    }

    /** V14: tóm tắt, trắc nghiệm, thẻ ghi nhớ, tùy chọn gợi ý. */
    public static boolean aiLearning() {
        return has(AI_LEARNING);
    }

    /** V15: đề xuất kiểm duyệt của Nexora, báo cáo phân tích bảo mật. */
    public static boolean aiInsight() {
        return has(AI_INSIGHT);
    }

    public static boolean has(String probeSql) {
        if (Boolean.TRUE.equals(present.get(probeSql))) return true;
        long now = System.currentTimeMillis();
        Long next = recheckAt.get(probeSql);
        if (next != null && now < next) return false;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(probeSql);
             ResultSet ignored = statement.executeQuery()) {
            present.put(probeSql, true);
            recheckAt.remove(probeSql);
            return true;
        } catch (SQLException exception) {
            if (isMissingSchema(exception)) recheckAt.put(probeSql, now + RECHECK_MILLIS);
            return false;
        }
    }

    /** 42S02/1146: thiếu bảng; 42S22/1054: thiếu cột. */
    public static boolean isMissingSchema(SQLException exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof SQLException sql) {
                if ("42S02".equals(sql.getSQLState()) || "42S22".equals(sql.getSQLState())
                        || sql.getErrorCode() == 1146 || sql.getErrorCode() == 1054) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Sau khi áp dụng migration lúc Server đang chạy, hoặc trong test. */
    public static void forget() {
        present.clear();
        recheckAt.clear();
    }
}
