package com.studyconnect.server.network.http;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.service.ai.AiAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Bước lọc quyền RAG và tải tài liệu thư viện cho workflow n8n (Giai đoạn 4). */
class InternalAiRagFilterTest {
    private static final String SECRET = "test-internal-secret";
    private static final byte[] PDF = "%PDF-1.7 giao trinh".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path root;
    private final AiRequestGrants grants = AiRequestGrants.getDefault();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final Map<Long, DocumentDTO> documents = new HashMap<>();
    private final Map<Long, String> storedNames = new HashMap<>();
    private InternalAiHttpServer server;

    /** Người dùng 7 xem được tài liệu 21, 23, tệp bài viết 1 và tệp AI 10 của mình; tài liệu 22 là của người khác. */
    private final AiAccess access = (userId, type, id) -> {
        if (userId != 7) return Optional.empty();
        String key = type + ":" + id;
        return switch (key) {
            case "document:21" -> Optional.of(new AiAccess.Source(type, id, "Giáo trình CTDL", "application/pdf"));
            case "document:23" -> Optional.of(new AiAccess.Source(type, id, "Đề thi 2025", "application/pdf"));
            case "post_attachment:1" -> Optional.of(new AiAccess.Source(type, id, "slide.pdf", "application/pdf"));
            case "ai_attachment:10" -> Optional.of(new AiAccess.Source(type, id, "bai-tap.png", "image/png"));
            default -> Optional.empty();
        };
    };

    @BeforeEach
    void start() throws Exception {
        Path library = Files.createDirectories(root.resolve("library"));
        Files.write(library.resolve("doc-21.pdf"), PDF);
        Files.write(root.resolve("secret.pdf"), PDF);
        documents.put(21L, document(21, "Giáo trình CTDL", DocumentDTO.ACTIVE));
        documents.put(22L, document(22, "Bị ẩn", DocumentDTO.HIDDEN));
        documents.put(24L, document(24, "Tên lưu trữ xấu", DocumentDTO.ACTIVE));
        storedNames.put(21L, "doc-21.pdf");
        storedNames.put(22L, "doc-21.pdf");
        storedNames.put(24L, "../secret.pdf");
        InternalAiHttpServer.AttachmentSource attachments = new InternalAiHttpServer.AttachmentSource() {
            @Override
            public Optional<PostAttachmentDAO.AiDocumentMetadata> postMetadata(long id) {
                return Optional.empty();
            }

            @Override
            public Optional<String> postStoragePath(long id) {
                return Optional.empty();
            }

            @Override
            public Optional<AiAttachmentDAO.AiAttachment> aiAttachment(long id) {
                return Optional.empty();
            }
        };
        InternalAiHttpServer.LibrarySource source = new InternalAiHttpServer.LibrarySource() {
            @Override
            public Optional<DocumentDTO> document(long id) {
                return Optional.ofNullable(documents.get(id));
            }

            @Override
            public Optional<String> storedName(long id) {
                return Optional.ofNullable(storedNames.get(id));
            }
        };
        server = new InternalAiHttpServer("127.0.0.1", 0, SECRET, root, root, 1024 * 1024, grants, attachments,
                access, library, source);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private static DocumentDTO document(long id, String title, String status) {
        return new com.google.gson.Gson().fromJson("{\"id\":" + id + ",\"title\":\"" + title
                + "\",\"originalName\":\"tai-lieu-" + id + ".pdf\",\"mimeType\":\"application/pdf\",\"sizeBytes\":"
                + PDF.length + ",\"status\":\"" + status + "\",\"uploaderId\":5}", DocumentDTO.class);
    }

    private HttpResponse<String> filter(String body, boolean withSecret) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + server.getPort() + "/internal/ai/rag/filter"))
                .timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.ofString(body));
        if (withSecret) builder.header(InternalAiHttpServer.SECRET_HEADER, SECRET);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String candidates(String grant, String... pairs) {
        StringBuilder json = new StringBuilder("{\"grantToken\":\"" + grant + "\",\"candidates\":[");
        for (int i = 0; i < pairs.length; i++) {
            String[] parts = pairs[i].split(":");
            if (i > 0) json.append(',');
            json.append("{\"sourceType\":\"").append(parts[0]).append("\",\"id\":").append(parts[1]).append('}');
        }
        return json.append("]}").toString();
    }

    private static List<String> allowed(HttpResponse<String> response) {
        JsonArray array = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("allowed");
        return array.asList().stream().map(element -> {
            JsonObject item = element.getAsJsonObject();
            return item.get("sourceType").getAsString() + ":" + item.get("id").getAsLong() + ":"
                    + item.get("title").getAsString();
        }).toList();
    }

    @Test
    void filterKeepsOnlySourcesTheAskerMayReadWithinTheGrantScope() throws Exception {
        AiRequestGrants.Grant open = grants.issue(7, AiRequestGrants.Scope.open(), 60_000);
        HttpResponse<String> response = filter(candidates(open.token(), "document:21", "document:22",
                "post_attachment:1", "ai_attachment:10", "document:21", "shell:1", "document:-3"), true);
        assertEquals(200, response.statusCode());
        assertEquals(List.of("document:21:Giáo trình CTDL", "post_attachment:1:slide.pdf"), allowed(response),
                "Bỏ tài liệu không có quyền, trùng, sai loại; tệp AI riêng chỉ dùng khi grant gắn với nó");

        AiRequestGrants.Grant scoped = grants.issue(7,
                new AiRequestGrants.Scope(null, null, 21L, AiRequestGrants.PURPOSE_QUERY), 60_000);
        assertEquals(List.of("document:21:Giáo trình CTDL"),
                allowed(filter(candidates(scoped.token(), "document:21", "document:23"), true)),
                "Hỏi về một tài liệu thì chỉ dùng tài liệu đó");

        AiRequestGrants.Grant index = grants.issue(7,
                new AiRequestGrants.Scope(null, null, 21L, AiRequestGrants.PURPOSE_INDEX), 60_000);
        assertEquals(401, filter(candidates(index.token(), "document:21"), true).statusCode(),
                "Grant nạp tài liệu không dùng để hỏi đáp");
        assertEquals(403, filter(candidates(open.token(), "document:21"), false).statusCode());
        grants.revoke(open.token());
        assertEquals(401, filter(candidates(open.token(), "document:21"), true).statusCode());

        String[] many = new String[51];
        for (int i = 0; i < many.length; i++) many[i] = "document:" + (i + 1);
        assertEquals(400, filter(candidates(scoped.token(), many), true).statusCode());
        assertEquals(400, filter("{nope", true).statusCode());
    }

    private HttpResponse<byte[]> document(String path, String grant) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + server.getPort() + "/internal/ai/documents/" + path))
                .timeout(Duration.ofSeconds(5)).header(InternalAiHttpServer.SECRET_HEADER, SECRET).GET();
        if (grant != null) builder.header(InternalAiHttpServer.GRANT_HEADER, grant);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void libraryDocumentNeedsAGrantForThatDocument() throws Exception {
        AiRequestGrants.Grant grant = grants.issue(5,
                new AiRequestGrants.Scope(null, null, 21L, AiRequestGrants.PURPOSE_INDEX), 60_000);
        HttpResponse<byte[]> metadata = document("21/metadata", grant.token());
        assertEquals(200, metadata.statusCode());
        JsonObject json = JsonParser.parseString(new String(metadata.body(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("Giáo trình CTDL", json.get("title").getAsString());
        assertEquals("tai-lieu-21.pdf", json.get("fileName").getAsString());
        HttpResponse<byte[]> content = document("21/content", grant.token());
        assertEquals(200, content.statusCode());
        assertArrayEquals(PDF, content.body());

        assertEquals(403, document("21/content", null).statusCode());
        assertEquals(403, document("22/content", grant.token()).statusCode(), "Grant của tài liệu khác");
        AiRequestGrants.Grant hidden = grants.issue(5,
                new AiRequestGrants.Scope(null, null, 22L, AiRequestGrants.PURPOSE_INDEX), 60_000);
        assertEquals(404, document("22/content", hidden.token()).statusCode(), "Tài liệu bị ẩn không được nạp");
        AiRequestGrants.Grant traversal = grants.issue(5,
                new AiRequestGrants.Scope(null, null, 24L, AiRequestGrants.PURPOSE_INDEX), 60_000);
        assertEquals(404, document("24/content", traversal.token()).statusCode(), "Không đọc tệp ngoài thư mục");
        assertEquals(400, document("abc/content", grant.token()).statusCode());
    }
}
