package com.studyconnect.server.model.dao;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;


public interface AiConversationStore {
    record Conversation(long id, long userId, String title, String contextType, Long contextId, String contextName,
                        int messageCount, String lastPreview, long createdAt, long updatedAt) {
    }

    record Message(long id, long conversationId, String role, String content, String status, Long jobId,
                   String analysis, String model, String sourcesJson, String attachmentType, Long attachmentId,
                   String attachmentName, String errorMessage, Long latencyMs, long createdAt, Long completedAt) {
    }

    record NewMessage(long conversationId, String role, String content, String status, String attachmentType,
                      Long attachmentId, String attachmentName) {
    }


    record Completion(String status, String content, String analysis, String model, String sourcesJson,
                      String errorMessage, Long latencyMs) {
    }

    Conversation create(long userId, String title, String contextType, Long contextId, String contextName)
            throws SQLException;

    Optional<Conversation> find(long id) throws SQLException;


    List<Conversation> list(long userId, String query, int offset, int limit) throws SQLException;

    boolean rename(long id, long userId, String title) throws SQLException;


    boolean delete(long id, long userId) throws SQLException;

    void setContext(long conversationId, String type, Long id, String name) throws SQLException;


    Message addMessage(NewMessage message) throws SQLException;

    void setMessageJob(long messageId, long jobId) throws SQLException;


    boolean complete(long messageId, Completion completion) throws SQLException;


    boolean reset(long messageId, long jobId) throws SQLException;

    Optional<Message> findMessage(long id) throws SQLException;


    List<Message> messages(long conversationId, int limit) throws SQLException;


    int failPending(String reason, long createdBeforeMillis) throws SQLException;
}
