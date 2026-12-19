package com.studyconnect.server.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.server.util.ServerConfig;
import com.mysql.cj.conf.PropertyDefinitions;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class  NexoraRagService {
    private final HttpClient httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3))
            .build();
    /**
     * Một câu hỏi gửi tới workflow n8n.
     *
     * @param grantToken     mã ủy quyền ngắn hạn (AiRequestGrants), KHÔNG phải session token đăng nhập
     * @param attachmentId   tệp đính kèm bài viết, hoặc null
     * @param aiAttachmentId tệp người dùng tải lên cho AI, hoặc null
     * @param sourceType     "post_attachment", "ai_attachment" hoặc null
     */
    public record Query(String question, String grantToken, Long attachmentId, Long aiAttachmentId,
                        String sourceType) {
    }

    public String ask(Query query) throws IOException {
        ServerConfig config = ServerConfig.current();
        String url = config.getAiRagUrl();
        String question = query.question();

        JsonObject payload = new JsonObject();
        payload.addProperty("question", question);
        // Workflow hiện tại đọc trường "sessionToken" rồi gọi /internal/ai/rag/authorize; trường này giờ chứa
        // grant token ngắn hạn. "grantToken" là tên mới cho workflow cập nhật sau.
        payload.addProperty("sessionToken", query.grantToken());
        payload.addProperty("grantToken", query.grantToken());
        if (query.attachmentId() != null) {
            payload.addProperty("attachmentId", query.attachmentId());
        }
        if (query.aiAttachmentId() != null) {
            payload.addProperty("aiAttachmentId", query.aiAttachmentId());
        }
        if (query.sourceType() != null) {
            payload.addProperty("sourceType", query.sourceType());
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(config.getAiRagTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()));

        String auth = System.getenv("NEXORA_RAG_AUTH_VALUE");

        if(auth == null || auth.isBlank()) {
            auth = System.getenv("STUDYCONNECT_AI_INTERNAL_SECRET");
        }
        if(auth !=null && !auth.isBlank()) {
            String headerName = System.getenv().getOrDefault(
                    "NEXORA_RAG_AUTH_HEADER", "X-StudyConnect-Secret");
            builder.header(headerName, auth);

        }
        long started = System.nanoTime();
        System.out.println("[NEXORA][N8N] POST " + url
                + " questionLength=" + question.length());
        try {
            HttpResponse<String> response = httpClient.send(
                    builder.build(),
                    HttpResponse.BodyHandlers.ofString());

            System.out.println("[NEXORA][N8N] HTTP "
                    + response.statusCode()
                    + " elapsedMs="
                    + ((System.nanoTime() - started) / 1_000_000));

            if (response.statusCode() != 200) {
                throw new IOException(
                        "NEXORA workflow trả về HTTP " + response.statusCode());
            }

            JsonObject body = JsonParser.parseString(
                    response.body()).getAsJsonObject();

            if (body.has("success") && !body.get("success").getAsBoolean()) {
                throw new IOException("NEXORA workflow báo lỗi");
            }

            if (!body.has("answer") || body.get("answer").isJsonNull()
                    || body.get("answer").getAsString().isBlank()) {
                throw new IOException("NEXORA workflow không trả về answer");
            }

            String answer = body.get("answer").getAsString();

            System.out.println("[NEXORA][N8N] Answer received length="
                    + answer.length());

            return answer;

        } catch (IOException e) {
            System.err.println("[NEXORA][N8N] ERROR "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Yêu cầu AI bị gián đoạn", e);

        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Phản hồi AI không hợp lệ", e);
        }
    }
}