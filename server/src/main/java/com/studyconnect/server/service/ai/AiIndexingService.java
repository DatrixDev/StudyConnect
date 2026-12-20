package com.studyconnect.server.service.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.util.AiFormats;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.security.AiRequestGrants;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Đồng bộ tài liệu thư viện với Qdrant qua workflow "Document Ingestion & OCR".
 *
 * <ul>
 *   <li>Tài liệu ACTIVE chưa có chỉ mục: nạp (workflow tải nội dung từ Server bằng grant chỉ đọc được đúng tài liệu
 *       đó, tách chữ/OCR, cắt đoạn, tạo embedding và lưu vào Qdrant).</li>
 *   <li>Tài liệu bị xóa: gỡ vector của tài liệu đó.</li>
 *   <li>Tài liệu bị ẩn hoặc đổi quyền xem: không cần làm gì, vì mỗi câu hỏi đều được Server lọc quyền
 *       ({@code /internal/ai/rag/filter}) trước khi đưa đoạn tài liệu cho model.</li>
 * </ul>
 * Chưa cấu hình URL workflow nạp tài liệu thì dịch vụ không làm gì và không ghi trạng thái giả.
 */
public final class AiIndexingService {
    public static final String SOURCE_DOCUMENT = AiCommandDTO.SOURCE_DOCUMENT;
    static final int BACKFILL_BATCH = 200;

    /** Thông tin tài liệu cần cho việc nạp; tách ra để test không cần MySQL. */
    public interface DocumentLookup {
        Optional<DocumentDTO> find(long documentId) throws SQLException;
    }

    private final AiSettings settings;
    private final AiGateway gateway;
    private final AiJobStore jobs;
    private final AiRequestGrants grants;
    private final DocumentLookup documents;

    public AiIndexingService(AiSettings settings, AiGateway gateway, AiJobStore jobs, AiRequestGrants grants,
                             DocumentLookup documents) {
        this.settings = settings;
        this.gateway = gateway;
        this.jobs = jobs;
        this.grants = grants;
        this.documents = documents;
    }

    public boolean configured() {
        return settings.ingestConfigured();
    }

    /** Gọi sau mọi thay đổi tài liệu (tạo, sửa, ẩn, xóa). Lỗi chỉ ghi log, không ảnh hưởng thao tác của người dùng. */
    public void documentChanged(long documentId) {
        if (!configured() || documentId <= 0) return;
        try {
            Optional<DocumentDTO> document = documents.find(documentId);
            Optional<AiJobStore.IndexState> state = jobs.indexState(SOURCE_DOCUMENT, documentId);
            String current = state.map(AiJobStore.IndexState::status).orElse(null);
            if (document.isEmpty() || DocumentDTO.DELETED.equals(document.get().getStatus())) {
                if (current != null && !AiJobStore.INDEX_REMOVED.equals(current)) enqueue(documentId, null, true);
                return;
            }
            if (DocumentDTO.ACTIVE.equals(document.get().getStatus()) && readable(document.get())
                    && (current == null || AiJobStore.INDEX_FAILED.equals(current)
                    || AiJobStore.INDEX_REMOVED.equals(current))) {
                enqueue(documentId, document.get(), false);
            }
        } catch (SQLException | AiException | RuntimeException exception) {
            System.err.println("[NEXORA] Không đưa được tài liệu #" + documentId + " vào hàng đợi lập chỉ mục: "
                    + exception.getMessage());
        }
    }

    /** Nạp lại tài liệu (người quản trị yêu cầu), kể cả khi đã có chỉ mục. */
    public void reindex(long documentId) throws SQLException, AiException {
        if (!configured()) throw new IllegalStateException("Chưa cấu hình URL workflow nạp tài liệu");
        DocumentDTO document = documents.find(documentId)
                .filter(found -> DocumentDTO.ACTIVE.equals(found.getStatus()))
                .orElseThrow(() -> new IllegalArgumentException("Chỉ nạp được tài liệu đang hiển thị"));
        if (!readable(document)) {
            throw new IllegalArgumentException("Máy AI chưa đọc được định dạng của tệp \"" + document.getOriginalName()
                    + "\", nên không lập chỉ mục tài liệu này");
        }
        enqueue(documentId, document, false);
    }

    /** Đưa các tài liệu ACTIVE chưa có chỉ mục (hoặc lần trước lỗi) vào hàng đợi; trả về số tài liệu đã đưa vào. */
    public int backfill() throws SQLException {
        if (!configured()) throw new IllegalStateException("Chưa cấu hình URL workflow nạp tài liệu");
        List<Long> ids = jobs.documentsNeedingIndex(BACKFILL_BATCH);
        int queued = 0;
        for (long id : ids) {
            Optional<DocumentDTO> document = documents.find(id);
            if (document.isEmpty() || !readable(document.get())) continue;
            try {
                enqueue(id, document.get(), false);
                queued++;
            } catch (AiException busy) {
                break;
            }
        }
        return queued;
    }

    /**
     * Thư viện nhận vài định dạng mà extractor của máy AI không đọc (ví dụ GIF). Không gửi những tệp đó đi để rồi nhận
     * lỗi UNSUPPORTED_FORMAT: danh sách {@link AiFormats} đồng bộ với {@code ai-document-extractor/formats.py}.
     */
    static boolean readable(DocumentDTO document) {
        return AiFormats.forFileName(document.getOriginalName()).isPresent();
    }

    private void enqueue(long documentId, DocumentDTO document, boolean remove) throws SQLException, AiException {
        String correlationId = UUID.randomUUID().toString();
        String kind = remove ? AiJobStore.KIND_REMOVE_INDEX : AiJobStore.KIND_INDEX;
        long ownerId = document == null ? 0 : document.getUploaderId();
        long jobId = jobs.create(new AiJobStore.NewJob(correlationId, null, kind, null, null, SOURCE_DOCUMENT,
                documentId));
        if (!remove) jobs.upsertIndex(SOURCE_DOCUMENT, documentId, AiJobStore.INDEX_PENDING, null, null);

        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("correlationId", correlationId);
        payload.addProperty("action", remove ? "remove" : "index");
        payload.addProperty("sourceType", SOURCE_DOCUMENT);
        payload.addProperty("documentId", documentId);
        String grantToken = null;
        if (!remove) {
            AiRequestGrants.Grant grant = grants.issue(ownerId,
                    new AiRequestGrants.Scope(null, null, documentId, AiRequestGrants.PURPOSE_INDEX),
                    settings.ingestBudget().toMillis());
            grantToken = grant.token();
            payload.addProperty("grantToken", grantToken);
            payload.addProperty("fileName", document.getOriginalName());
            payload.addProperty("mimeType", document.getMimeType());
            payload.addProperty("title", document.getTitle());
            payload.addProperty("subject", document.getSubject());
        }
        IndexJob job = new IndexJob(jobId, documentId, remove, grantToken, payload);
        try {
            gateway.submit(AiGateway.Lane.BACKGROUND, null, correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
            throw busy;
        }
    }

    private final class IndexJob implements AiGateway.Job {
        private final long jobId;
        private final long documentId;
        private final boolean remove;
        private final String grantToken;
        private final JsonObject payload;
        private volatile AiJobStore.IndexResult result;

        IndexJob(long jobId, long documentId, boolean remove, String grantToken, JsonObject payload) {
            this.jobId = jobId;
            this.documentId = documentId;
            this.remove = remove;
            this.grantToken = grantToken;
            this.payload = payload;
        }

        @Override
        public void started() {
            try {
                jobs.markRunning(jobId);
                if (!remove) jobs.upsertIndex(SOURCE_DOCUMENT, documentId, AiJobStore.INDEX_INDEXING, null, null);
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không ghi được trạng thái lập chỉ mục #" + documentId + ": "
                        + exception.getMessage());
            }
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            JsonObject response = call.post(AiGateway.Target.INGEST, settings.ingestUrl(), payload,
                    settings.ingestTimeout());
            if (response.has("success") && !response.get("success").getAsBoolean()) {
                throw new AiException(AiException.Code.REJECTED, HttpAiTransport.workflowMessage(response));
            }
            result = new AiJobStore.IndexResult(intOrNull(response, "chunks"), intOrNull(response, "pages"),
                    intOrNull(response, "ocrPages"), intOrNull(response, "characters"));
        }

        @Override
        public void finished(AiGateway.Outcome outcome) {
            if (grantToken != null) grants.revoke(grantToken);
            String errorCode = outcome.error() == null ? null : outcome.error().code().name();
            String error = outcome.error() == null ? null : outcome.error().getMessage();
            try {
                jobs.finish(jobId, outcome.status().name(), outcome.attempts(), errorCode, error, outcome.latencyMs());
                if (outcome.status() == AiGateway.Status.COMPLETED) {
                    jobs.upsertIndex(SOURCE_DOCUMENT, documentId,
                            remove ? AiJobStore.INDEX_REMOVED : AiJobStore.INDEX_INDEXED, result, null);
                } else if (!remove) {
                    jobs.upsertIndex(SOURCE_DOCUMENT, documentId, AiJobStore.INDEX_FAILED, null,
                            error == null ? "Đã hủy" : error);
                }
            } catch (SQLException exception) {
                System.err.println("[NEXORA] Không lưu được kết quả lập chỉ mục #" + documentId + ": "
                        + exception.getMessage());
            }
        }
    }

    private static Integer intOrNull(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return null;
        try {
            int value = element.getAsInt();
            return value < 0 ? null : value;
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
