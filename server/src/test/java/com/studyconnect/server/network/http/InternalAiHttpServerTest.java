package com.studyconnect.server.network.http;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.security.AiRequestGrants;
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
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class InternalAiHttpServerTest {
    private static final String SECRET = "test-internal-secret";
    private static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path root;
    private final AiRequestGrants grants = AiRequestGrants.getDefault();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private InternalAiHttpServer server;
    private Map<Long, AiAttachmentDAO.AiAttachment> aiFiles;
    private Map<Long, String> postPaths;

    @BeforeEach
    void start() throws Exception {
        Path posts = Files.createDirectories(root.resolve("posts"));
        Path ai = Files.createDirectories(root.resolve("ai"));
        Path outside = Files.write(root.resolve("secret.pdf"), PDF);
        Files.write(posts.resolve("p1.pdf"), PDF);
        Files.write(ai.resolve("a1.pdf"), PDF);
        postPaths = Map.of(1L, posts.resolve("p1.pdf").toString(), 2L, outside.toString());
        aiFiles = Map.of(
                10L, new AiAttachmentDAO.AiAttachment(10, 7, "bai-giang.pdf", "application/pdf", PDF.length,
                        ai.resolve("a1.pdf").toString(), "UPLOADED"),
                11L, new AiAttachmentDAO.AiAttachment(11, 8, "cua-nguoi-khac.pdf", "application/pdf", PDF.length,
                        ai.resolve("a1.pdf").toString(), "UPLOADED"),
                12L, new AiAttachmentDAO.AiAttachment(12, 7, "ngoai-thu-muc.pdf", "application/pdf", PDF.length,
                        outside.toString(), "UPLOADED"));
        InternalAiHttpServer.AttachmentSource source = new InternalAiHttpServer.AttachmentSource() {
            @Override
            public Optional<PostAttachmentDAO.AiDocumentMetadata> postMetadata(long id) {
                return postPaths.containsKey(id) ? Optional.of(new PostAttachmentDAO.AiDocumentMetadata(id, 1, 7,
                        "p" + id + ".pdf", "application/pdf", PDF.length, "VISIBLE")) : Optional.empty();
            }

            @Override
            public Optional<String> postStoragePath(long id) {
                return Optional.ofNullable(postPaths.get(id));
            }

            @Override
            public Optional<AiAttachmentDAO.AiAttachment> aiAttachment(long id) {
                return Optional.ofNullable(aiFiles.get(id));
            }
        };
        server = new InternalAiHttpServer("127.0.0.1", 0, SECRET, posts, ai, 1024 * 1024, grants, source);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<byte[]> get(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + path))
                .timeout(Duration.ofSeconds(5)).GET();
        headers.forEach(builder::header);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> authorize(String body, boolean withSecret) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + server.getPort() + "/internal/ai/rag/authorize"))
                .timeout(Duration.ofSeconds(5)).POST(HttpRequest.BodyPublishers.ofString(body));
        if (withSecret) builder.header(InternalAiHttpServer.SECRET_HEADER, SECRET);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void healthIsOpenButEverythingElseNeedsTheSecret() throws Exception {
        assertEquals(200, get("/internal/ai/health", Map.of()).statusCode());
        assertEquals(403, get("/internal/ai/auth-check", Map.of()).statusCode());
        assertEquals(403, get("/internal/ai/auth-check", Map.of(InternalAiHttpServer.SECRET_HEADER, "wrong")).statusCode());
        assertEquals(200, get("/internal/ai/auth-check", Map.of(InternalAiHttpServer.SECRET_HEADER, SECRET)).statusCode());
        assertEquals(403, authorize("{\"sessionToken\":\"x\"}", false).statusCode());
    }

    @Test
    void authorizeAcceptsOnlyLiveGrants() throws Exception {
        AiRequestGrants.Grant grant = grants.issue(7, null, 10L, 60_000);
        HttpResponse<String> ok = authorize("{\"sessionToken\":\"" + grant.token() + "\"}", true);
        assertEquals(200, ok.statusCode());
        JsonObject body = JsonParser.parseString(ok.body()).getAsJsonObject();
        assertTrue(body.get("authorized").getAsBoolean());
        assertEquals(7, body.get("userId").getAsLong());
        assertEquals(10, body.get("aiAttachmentId").getAsLong());

        assertEquals(401, authorize("{\"sessionToken\":\"0f5d7a42-7c0e-4bb4-9a1f-session\"}", true).statusCode(),
                "Session token đăng nhập không được chấp nhận");
        grants.revoke(grant.token());
        assertEquals(401, authorize("{\"grantToken\":\"" + grant.token() + "\"}", true).statusCode());
        assertEquals(400, authorize("{bad json", true).statusCode());
        assertEquals(400, authorize("{}", true).statusCode());
    }

    @Test
    void privateAiFilesNeedTheMatchingGrant() throws Exception {
        Map<String, String> secretOnly = Map.of(InternalAiHttpServer.SECRET_HEADER, SECRET);
        assertEquals(403, get("/internal/ai/ai-attachments/10/content", secretOnly).statusCode());

        AiRequestGrants.Grant grant = grants.issue(7, null, 10L, 60_000);
        Map<String, String> withGrant = Map.of(InternalAiHttpServer.SECRET_HEADER, SECRET,
                InternalAiHttpServer.GRANT_HEADER, grant.token());
        HttpResponse<byte[]> content = get("/internal/ai/ai-attachments/10/content", withGrant);
        assertEquals(200, content.statusCode());
        assertArrayEquals(PDF, content.body());
        assertEquals("application/pdf", content.headers().firstValue("Content-Type").orElse(""));
        assertTrue(content.headers().firstValue("Content-Disposition").orElse("").contains("filename=\"bai-giang.pdf\""));
        HttpResponse<byte[]> metadata = get("/internal/ai/ai-attachments/10/metadata", withGrant);
        assertEquals(200, metadata.statusCode());
        assertTrue(new String(metadata.body(), StandardCharsets.UTF_8).contains("bai-giang.pdf"));
        assertEquals(403, get("/internal/ai/ai-attachments/11/content", withGrant).statusCode(),
                "Grant chỉ mở đúng tệp của câu hỏi");

        AiRequestGrants.Grant foreign = grants.issue(7, null, 11L, 60_000);
        assertEquals(404, get("/internal/ai/ai-attachments/11/content", Map.of(InternalAiHttpServer.SECRET_HEADER,
                SECRET, InternalAiHttpServer.GRANT_HEADER, foreign.token())).statusCode(), "Tệp của người khác");
        AiRequestGrants.Grant outside = grants.issue(7, null, 12L, 60_000);
        assertEquals(404, get("/internal/ai/ai-attachments/12/content", Map.of(InternalAiHttpServer.SECRET_HEADER,
                SECRET, InternalAiHttpServer.GRANT_HEADER, outside.token())).statusCode(), "Ngoài thư mục AI");
        grants.revoke(grant.token());
        grants.revoke(foreign.token());
        grants.revoke(outside.token());
        assertEquals(403, get("/internal/ai/ai-attachments/10/content", withGrant).statusCode(), "Grant đã thu hồi");
    }

    @Test
    void postAttachmentsAreServedFromTheConfiguredFolderOnly() throws Exception {
        Map<String, String> secretOnly = Map.of(InternalAiHttpServer.SECRET_HEADER, SECRET);
        HttpResponse<byte[]> content = get("/internal/ai/attachments/1/content", secretOnly);
        assertEquals(200, content.statusCode());
        assertArrayEquals(PDF, content.body());
        assertEquals(200, get("/internal/ai/attachments/1/metadata", secretOnly).statusCode());
        assertEquals(404, get("/internal/ai/attachments/2/content", secretOnly).statusCode());
        assertEquals(404, get("/internal/ai/attachments/3/content", secretOnly).statusCode());
        assertEquals(400, get("/internal/ai/attachments/abc/content", secretOnly).statusCode());
        assertEquals(400, get("/internal/ai/attachments/1/other", secretOnly).statusCode());
    }

    @Test
    void contentDispositionKeepsTheExtensionAndCannotInjectHeaders() {
        assertEquals("attachment; filename=\"Bai giang Dao ham.pdf\"; filename*=UTF-8''B%C3%A0i%20gi%E1%BA%A3ng%20%C4%90%E1%BA%A1o%20h%C3%A0m.pdf",
                InternalAiHttpServer.contentDisposition("Bài giảng Đạo hàm.pdf"));
        String injected = InternalAiHttpServer.contentDisposition("a\r\nSet-Cookie: x=1\";.pdf");
        assertFalse(injected.contains("\r") || injected.contains("\n"));
        assertTrue(injected.startsWith("attachment; filename=\"a__Set-Cookie: x=1__.pdf\""), injected);
        assertEquals("attachment", InternalAiHttpServer.contentDisposition(null));
        assertEquals("attachment", InternalAiHttpServer.contentDisposition("  "));
    }

    @Test
    void parsesPaths() {
        assertEquals(new InternalAiHttpServer.Target(5, true), InternalAiHttpServer.parse("/p/5/metadata", "/p/"));
        assertEquals(new InternalAiHttpServer.Target(5, false), InternalAiHttpServer.parse("/p/5/content", "/p/"));
        assertNull(InternalAiHttpServer.parse("/p/0/content", "/p/"));
        assertNull(InternalAiHttpServer.parse("/p/-1/content", "/p/"));
        assertNull(InternalAiHttpServer.parse("/p/../1/content", "/p/"));
        assertNull(InternalAiHttpServer.parse("/q/1/content", "/p/"));
    }
}
