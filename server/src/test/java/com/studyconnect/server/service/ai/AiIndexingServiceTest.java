package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.InMemoryAiJobStore;
import com.studyconnect.server.security.AiRequestGrants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiIndexingServiceTest {
    private final FakeAiTransport transport = new FakeAiTransport();
    private final InMemoryAiJobStore jobs = new InMemoryAiJobStore();
    private final Map<Long, DocumentDTO> documents = new HashMap<>();
    private AiGateway gateway;

    @AfterEach
    void tearDown() {
        if (gateway != null) gateway.shutdown();
    }

    private AiIndexingService service(String ingestUrl) {
        AiSettings settings = AiSettings.forTests("http://n8n.test/chat", ingestUrl);
        gateway = new AiGateway(settings, transport);
        return new AiIndexingService(settings, gateway, jobs, AiRequestGrants.getDefault(),
                id -> Optional.ofNullable(documents.get(id)));
    }

    private DocumentDTO document(long id, String status) {
        DocumentDTO document = new com.google.gson.Gson().fromJson("{\"id\":" + id + ",\"title\":\"Đề thi " + id
                + "\",\"originalName\":\"de-thi-" + id + ".pdf\",\"mimeType\":\"application/pdf\",\"uploaderId\":5,"
                + "\"status\":\"" + status + "\",\"subject\":\"Toán\"}", DocumentDTO.class);
        documents.put(id, document);
        return document;
    }

    private AiJobStore.IndexState awaitIndex(long id, String status) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            Optional<AiJobStore.IndexState> state = jobs.indexState("document", id);
            if (state.isPresent() && status.equals(state.get().status())) return state.get();
            Thread.sleep(20);
        }
        throw new AssertionError("Tài liệu #" + id + " không về trạng thái " + status + ": " + jobs.indexState("document", id));
    }

    @Test
    void indexesNewDocumentsAndRemovesDeletedOnes() throws Exception {
        AiIndexingService service = service("http://n8n.test/ingest");
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", true);
            json.addProperty("chunks", 42);
            json.addProperty("pages", 12);
            json.addProperty("ocrPages", 3);
            json.addProperty("characters", 25000);
            return json;
        });
        document(7, DocumentDTO.ACTIVE);
        service.documentChanged(7);
        AiJobStore.IndexState indexed = awaitIndex(7, AiJobStore.INDEX_INDEXED);
        assertEquals(42, indexed.chunks());
        assertEquals(3, indexed.ocrPages());
        JsonObject payload = transport.bodies().get(0);
        assertEquals("index", payload.get("action").getAsString());
        assertEquals(7, payload.get("documentId").getAsLong());
        assertEquals("de-thi-7.pdf", payload.get("fileName").getAsString());
        String grant = payload.get("grantToken").getAsString();
        assertTrue(AiRequestGrants.getDefault().find(grant).isEmpty(), "Grant nạp tài liệu bị thu hồi khi xong");
        assertEquals("http://n8n.test/ingest", transport.urls().get(0));

        service.documentChanged(7);
        Thread.sleep(100);
        assertEquals(1, transport.bodies().size(), "Đã có chỉ mục thì không nạp lại khi sửa thông tin");

        document(7, DocumentDTO.HIDDEN);
        service.documentChanged(7);
        Thread.sleep(100);
        assertEquals(1, transport.bodies().size(), "Ẩn tài liệu không cần gỡ: Server lọc quyền mỗi câu hỏi");

        document(7, DocumentDTO.DELETED);
        service.documentChanged(7);
        awaitIndex(7, AiJobStore.INDEX_REMOVED);
        JsonObject remove = transport.bodies().get(1);
        assertEquals("remove", remove.get("action").getAsString());
        assertFalse(remove.has("grantToken"), "Gỡ chỉ mục không cần đọc tệp");
        List<String> kinds = jobs.all().stream().map(AiJobStore.Job::kind).toList();
        assertEquals(List.of(AiJobStore.KIND_INDEX, AiJobStore.KIND_REMOVE_INDEX), kinds);
    }

    @Test
    void failedIndexingIsRecordedAndBackfillRetriesIt() throws Exception {
        AiIndexingService service = service("http://n8n.test/ingest");
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", false);
            JsonObject error = new JsonObject();
            error.addProperty("message", "PDF bị mã hóa");
            json.add("error", error);
            return json;
        });
        document(8, DocumentDTO.ACTIVE);
        document(9, DocumentDTO.ACTIVE);
        service.documentChanged(8);
        AiJobStore.IndexState failed = awaitIndex(8, AiJobStore.INDEX_FAILED);
        assertEquals("PDF bị mã hóa", failed.errorMessage());

        jobs.setActiveDocuments(List.of(8L, 9L));
        assertEquals(2, service.backfill(), "Tài liệu lỗi và tài liệu chưa nạp đều được đưa vào hàng đợi");
        awaitIndex(8, AiJobStore.INDEX_INDEXED);
        awaitIndex(9, AiJobStore.INDEX_INDEXED);
        assertEquals(2, jobs.indexState("document", 8).orElseThrow().attempts());
    }

    @Test
    void formatsTheExtractorCannotReadAreNeverSent() throws Exception {
        AiIndexingService service = service("http://n8n.test/ingest");
        DocumentDTO gif = document(11, DocumentDTO.ACTIVE);
        gif.setOriginalName("so-do.gif");
        gif.setMimeType("image/gif");
        document(12, DocumentDTO.ACTIVE);
        transport.then(body -> {
            JsonObject json = new JsonObject();
            json.addProperty("success", true);
            json.addProperty("chunks", 1);
            return json;
        });

        service.documentChanged(11);
        Thread.sleep(100);
        assertTrue(transport.bodies().isEmpty(), "Tệp GIF không được gửi tới máy AI");
        assertTrue(jobs.indexState("document", 11).isEmpty(), "Không ghi trạng thái lỗi giả");
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> service.reindex(11));
        assertTrue(refused.getMessage().contains("so-do.gif"), refused.getMessage());

        jobs.setActiveDocuments(List.of(11L, 12L));
        assertEquals(1, service.backfill(), "Nạp bù bỏ qua tệp không đọc được");
        awaitIndex(12, AiJobStore.INDEX_INDEXED);
        assertEquals(1, transport.bodies().size());
        assertEquals(12, transport.bodies().get(0).get("documentId").getAsLong());
    }

    @Test
    void doesNothingWhenIngestionIsNotConfigured() throws Exception {
        AiIndexingService service = service("");
        document(10, DocumentDTO.ACTIVE);
        service.documentChanged(10);
        Thread.sleep(50);
        assertTrue(jobs.all().isEmpty(), "Không ghi trạng thái giả khi chưa cấu hình");
        assertTrue(jobs.indexState("document", 10).isEmpty());
        assertThrows(IllegalStateException.class, service::backfill);
    }
}
