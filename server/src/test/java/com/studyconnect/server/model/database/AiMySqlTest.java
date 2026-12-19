package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.model.dao.AiConversationDAO;
import com.studyconnect.server.model.dao.AiConversationStore;
import com.studyconnect.server.model.dao.AiJobDAO;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.UserDAO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kiểm tra SQL của Nexora AI (V13) trên MySQL thật, ghi rồi xóa dữ liệu thử.
 * <pre>
 * mvn test -Dstudyconnect.test.mysql.rbac.url=jdbc:mysql://127.0.0.1:3399/studyconnect
 *          -Dtest=AiMySqlTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfSystemProperty(named = "studyconnect.test.mysql.rbac.url", matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost)[:/].*")
class AiMySqlTest {
    private static final List<Long> users = new ArrayList<>();
    private static final List<Long> documentIds = new ArrayList<>();
    private static final String PREFIX = "ait_" + UUID.randomUUID().toString().substring(0, 8);
    private final AiConversationDAO conversations = new AiConversationDAO();
    private final AiJobDAO jobs = new AiJobDAO();

    @BeforeAll
    static void configure() {
        ServerConfig config = ServerConfig.current().copy();
        config.set("db.url", System.getProperty("studyconnect.test.mysql.rbac.url"));
        config.set("db.username", System.getProperty("studyconnect.test.mysql.rbac.user", "root"));
        config.setDbPassword(null, true);
        DatabaseConnection.configure(config);
        SchemaFeatures.forget();
    }

    @AfterAll
    static void cleanup() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (long id : documentIds) {
                run(connection, "DELETE FROM ai_document_index WHERE source_type = 'document' AND source_id = ?", id);
                run(connection, "DELETE FROM documents WHERE id = ?", id);
            }
            for (long id : users) {
                run(connection, "DELETE FROM ai_jobs WHERE user_id = ?", id);
                run(connection, "DELETE FROM ai_usage WHERE user_id = ?", id);
                run(connection, "DELETE FROM ai_conversations WHERE user_id = ?", id);
                run(connection, "DELETE FROM users WHERE id = ?", id);
            }
        } finally {
            DatabaseConnection.configure(ServerConfig.current());
            SchemaFeatures.forget();
        }
    }

    private static void run(Connection connection, String sql, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
    }

    private static long newUser(String suffix) throws SQLException {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(PREFIX + suffix);
        dto.setEmail(PREFIX + suffix + "@example.invalid");
        dto.setFullName("AI test " + suffix);
        long id = new UserDAO().createUser(dto, "1:AAAA:AAAA").getId();
        users.add(id);
        return id;
    }

    @Test
    void schemaIsDetected() throws SQLException {
        assertTrue(SchemaFeatures.nexoraAi(), "V13 đã áp dụng");
        assertTrue(SchemaStatus.read().version() >= 13);
    }

    @Test
    void conversationsMessagesAndOwnership() throws SQLException {
        long an = newUser("an");
        long binh = newUser("binh");
        AiConversationStore.Conversation conversation = conversations.create(an, "Ôn tập 100% CTDL", null, null, null);
        conversations.create(binh, "Của Bình", null, null, null);
        AiConversationStore.Message question = conversations.addMessage(new AiConversationStore.NewMessage(
                conversation.id(), AiMessageDTO.ROLE_USER, "Ngăn xếp là gì? 🤔", AiMessageDTO.COMPLETED,
                "ai_attachment", 99L, "bai-tap.pdf"));
        AiConversationStore.Message answer = conversations.addMessage(new AiConversationStore.NewMessage(
                conversation.id(), AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING, null, null, null));
        assertEquals("bai-tap.pdf", question.attachmentName());

        long job = jobs.create(new AiJobStore.NewJob(PREFIX + "-c1", an, AiJobStore.KIND_CHAT, conversation.id(),
                answer.id(), null, null));
        conversations.setMessageJob(answer.id(), job);
        jobs.markRunning(job);
        assertEquals(1, jobs.activeForConversation(conversation.id()).size());
        assertTrue(conversations.complete(answer.id(), new AiConversationStore.Completion(AiMessageDTO.COMPLETED,
                "Ngăn xếp là cấu trúc LIFO.", "RAG", "qwen", "[{\"id\":1}]", null, 1234L)));
        assertFalse(conversations.complete(answer.id(), new AiConversationStore.Completion(AiMessageDTO.FAILED,
                "", null, null, null, "muộn", 1L)), "Chỉ hoàn tất một lần");
        jobs.finish(job, "COMPLETED", 1, null, null, 1234L);
        jobs.finish(job, "FAILED", 2, "X", "không ghi đè", 1L);
        AiJobStore.Job stored = jobs.find(job).orElseThrow();
        assertEquals("COMPLETED", stored.status());
        assertNotNull(stored.startedAt());
        assertEquals(1234L, stored.latencyMs());
        assertTrue(jobs.activeForConversation(conversation.id()).isEmpty());

        AiConversationStore.Message done = conversations.findMessage(answer.id()).orElseThrow();
        assertEquals("Ngăn xếp là cấu trúc LIFO.", done.content());
        assertEquals(job, done.jobId());
        assertNotNull(done.completedAt());
        AiConversationStore.Conversation reloaded = conversations.find(conversation.id()).orElseThrow();
        assertEquals(2, reloaded.messageCount());
        assertEquals("Ngăn xếp là cấu trúc LIFO.", reloaded.lastPreview());
        assertEquals(List.of(question.id(), answer.id()),
                conversations.messages(conversation.id(), 10).stream().map(AiConversationStore.Message::id).toList());
        assertEquals(List.of(answer.id()),
                conversations.messages(conversation.id(), 1).stream().map(AiConversationStore.Message::id).toList(),
                "Lấy các tin mới nhất, trả về theo thứ tự thời gian");

        long retryJob = jobs.create(new AiJobStore.NewJob(PREFIX + "-c2", an, AiJobStore.KIND_CHAT, conversation.id(),
                answer.id(), null, null));
        assertTrue(conversations.reset(answer.id(), retryJob));
        assertEquals(AiMessageDTO.PENDING, conversations.findMessage(answer.id()).orElseThrow().status());

        assertEquals(1, conversations.list(an, "100%", 0, 20).size(), "Ký tự % được tìm đúng nghĩa đen");
        assertEquals(0, conversations.list(an, "_%", 0, 20).size());
        assertEquals(1, conversations.list(an, null, 0, 20).size());
        assertFalse(conversations.rename(conversation.id(), binh, "Cướp"));
        assertTrue(conversations.rename(conversation.id(), an, "Ôn thi"));
        assertFalse(conversations.delete(conversation.id(), binh));

        assertTrue(conversations.failPending("Server khởi động lại", System.currentTimeMillis() + 1_000) >= 1);
        assertTrue(jobs.failInterrupted("Server khởi động lại", System.currentTimeMillis() + 1_000) >= 1);
        assertEquals("INTERRUPTED", jobs.find(retryJob).orElseThrow().errorCode());

        assertTrue(conversations.delete(conversation.id(), an));
        assertTrue(conversations.findMessage(question.id()).isEmpty(), "Xóa hội thoại xóa luôn tin nhắn");
        AiJobStore.Job kept = jobs.find(job).orElseThrow();
        assertNull(kept.conversationId(), "Job giữ lại số liệu, bỏ liên kết tới nội dung");
    }

    @Test
    void usageQuotaAndIndexState() throws SQLException {
        long user = newUser("usage");
        LocalDate day = LocalDate.of(2026, 12, 20);
        jobs.recordRequest(user, day, AiJobStore.KIND_CHAT);
        jobs.recordRequest(user, day, AiJobStore.KIND_CHAT);
        jobs.recordRequest(user, day.minusDays(1), AiJobStore.KIND_CHAT);
        jobs.recordOutcome(user, day, AiJobStore.KIND_CHAT, AiJobStore.OUTCOME_SUCCEEDED, 1000);
        jobs.recordOutcome(user, day, AiJobStore.KIND_CHAT, AiJobStore.OUTCOME_FAILED, 3000);
        assertEquals(2, jobs.usageOn(user, day));
        assertEquals(1, jobs.usageOn(user, day.minusDays(1)));
        AiJobStore.UserUsage usage = jobs.usageByUser(day, 500).stream().filter(row -> row.userId() == user)
                .findFirst().orElseThrow();
        assertEquals(2, usage.requests());
        assertEquals(1, usage.succeeded());
        assertEquals(1, usage.failed());

        long uploader = newUser("upl");
        long document = new DocumentDAO().insert(new DocumentDAO.NewDocument(uploader, UUID.randomUUID().toString(),
                PREFIX + " giáo trình", null, "Kiểm thử", "PDF", "gt.pdf", "pdf", "application/pdf", 10,
                PREFIX + UUID.randomUUID().toString().replace("-", ""), UUID.randomUUID() + ".pdf", "PUBLIC", null)).id();
        documentIds.add(document);
        assertTrue(jobs.documentsNeedingIndex(100_000).contains(document));
        jobs.upsertIndex("document", document, AiJobStore.INDEX_PENDING, null, null);
        jobs.upsertIndex("document", document, AiJobStore.INDEX_INDEXING, null, null);
        assertFalse(jobs.documentsNeedingIndex(100_000).contains(document));
        jobs.upsertIndex("document", document, AiJobStore.INDEX_INDEXED,
                new AiJobStore.IndexResult(40, 12, 3, 25_000), null);
        AiJobStore.IndexState state = jobs.indexState("document", document).orElseThrow();
        assertEquals(AiJobStore.INDEX_INDEXED, state.status());
        assertEquals(40, state.chunks());
        assertEquals(1, state.attempts());
        assertNotNull(state.indexedAt());
        jobs.upsertIndex("document", document, AiJobStore.INDEX_FAILED, null, "PDF bị mã hóa");
        AiJobStore.IndexState failed = jobs.indexState("document", document).orElseThrow();
        assertEquals("PDF bị mã hóa", failed.errorMessage());
        assertEquals(40, failed.chunks(), "Giữ số liệu lần nạp thành công trước");
        assertTrue(jobs.documentsNeedingIndex(100_000).contains(document));
        assertTrue(jobs.indexSummary().failed() >= 1);

        long indexJob = jobs.create(new AiJobStore.NewJob(PREFIX + "-i1", uploader, AiJobStore.KIND_INDEX, null, null,
                "document", document));
        jobs.finish(indexJob, "COMPLETED", 1, null, null, 50L);
        assertTrue(jobs.summarySince(0).stream().anyMatch(row -> row.kind().equals(AiJobStore.KIND_INDEX)
                && row.completed() >= 1));
        assertTrue(jobs.recent(500).stream().anyMatch(row -> row.id() == indexJob && row.userName() != null));
    }
}
