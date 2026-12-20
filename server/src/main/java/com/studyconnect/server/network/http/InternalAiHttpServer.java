package com.studyconnect.server.network.http;

import com.google.gson.JsonSyntaxException;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.AiAttachmentDAO;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.service.ai.AiAccess;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.studyconnect.server.util.ServerConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;





















public class InternalAiHttpServer {
    public static final String SECRET_ENV = "STUDYCONNECT_AI_INTERNAL_SECRET";
    static final String SECRET_HEADER = "X-StudyConnect-Internal-Secret";
    static final String GRANT_HEADER = "X-StudyConnect-AI-Grant";
    private static final int MAX_AUTHORIZE_BODY = 4096;
    static final int MAX_FILTER_BODY = 64 * 1024;
    static final int MAX_FILTER_CANDIDATES = 50;


    public interface AttachmentSource {
        Optional<PostAttachmentDAO.AiDocumentMetadata> postMetadata(long id) throws SQLException;

        Optional<String> postStoragePath(long id) throws SQLException;

        Optional<AiAttachmentDAO.AiAttachment> aiAttachment(long id) throws SQLException;
    }

    private record RagAuthorizeRequest(String sessionToken, String grantToken) {
        String token() {
            return grantToken != null && !grantToken.isBlank() ? grantToken : sessionToken;
        }
    }

    private record RagAuthorizeResponse(boolean authorized, long userId, Long attachmentId, Long aiAttachmentId,
                                        Long documentId, String purpose, boolean openScope) {
    }


    public interface LibrarySource {
        Optional<DocumentDTO> document(long id) throws SQLException;

        Optional<String> storedName(long id) throws SQLException;
    }

    private record FilterCandidate(String sourceType, Long id) {
    }

    private record FilterRequest(String grantToken, List<FilterCandidate> candidates) {
    }

    private record AllowedSource(String sourceType, long id, String title) {
    }

    private record FilterResponse(List<AllowedSource> allowed) {
    }

    private record LibraryMetadata(long documentId, String title, String fileName, String mimeType, long sizeBytes,
                                   String subject) {
    }

    private record AiAttachmentMetadata(long aiAttachmentId, long userId, String fileName, String mimeType,
                                        long sizeBytes, String status) {
    }

    record Target(long id, boolean metadata) {
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException, SQLException;
    }

    private final String bindHost;
    private final int port;
    private final String internalSecret;
    private final Path postDirectory;
    private final Path aiDirectory;
    private final long maxBytes;
    private final AiRequestGrants grants;
    private final AttachmentSource attachments;
    private final AiAccess access;
    private final Path libraryDirectory;
    private final LibrarySource library;
    private HttpServer server;
    private ExecutorService executor;


    public InternalAiHttpServer(ServerConfig config) {
        this(config, null, null);
    }





    public InternalAiHttpServer(ServerConfig config, AiAccess access, LibrarySource library) {
        this(config.getAiHttpBindHost(), config.getAiHttpPort(), System.getenv(SECRET_ENV),
                Paths.get(config.getUploadDirectory()), Paths.get(config.getAiUploadDirectory()),
                Math.max(Math.max(config.getAiMaxPdfMb(), config.getMaxDocumentMb()), config.getMaxLibraryMb())
                        * 1024L * 1024L,
                AiRequestGrants.getDefault(), defaultSource(), access, Paths.get(config.getLibraryDirectory()),
                library);
    }

    public InternalAiHttpServer(String bindHost, int port, String internalSecret, Path postDirectory,
                                Path aiDirectory, long maxBytes, AiRequestGrants grants,
                                AttachmentSource attachments) {
        this(bindHost, port, internalSecret, postDirectory, aiDirectory, maxBytes, grants, attachments, null,
                aiDirectory, null);
    }

    public InternalAiHttpServer(String bindHost, int port, String internalSecret, Path postDirectory,
                                Path aiDirectory, long maxBytes, AiRequestGrants grants,
                                AttachmentSource attachments, AiAccess access, Path libraryDirectory,
                                LibrarySource library) {
        this.access = access;
        this.libraryDirectory = libraryDirectory.toAbsolutePath().normalize();
        this.library = library;
        this.bindHost = bindHost;
        this.port = port;
        this.internalSecret = internalSecret;
        this.postDirectory = postDirectory.toAbsolutePath().normalize();
        this.aiDirectory = aiDirectory.toAbsolutePath().normalize();
        this.maxBytes = maxBytes;
        this.grants = grants;
        this.attachments = attachments;
    }

    private static AttachmentSource defaultSource() {
        PostAttachmentDAO posts = new PostAttachmentDAO();
        AiAttachmentDAO ai = new AiAttachmentDAO();
        return new AttachmentSource() {
            @Override
            public Optional<PostAttachmentDAO.AiDocumentMetadata> postMetadata(long id) throws SQLException {
                return posts.findAiDocumentMetadata(id);
            }

            @Override
            public Optional<String> postStoragePath(long id) throws SQLException {
                return posts.isVisibleDocument(id) ? posts.findActiveStoragePath(id) : Optional.empty();
            }

            @Override
            public Optional<AiAttachmentDAO.AiAttachment> aiAttachment(long id) throws SQLException {
                return ai.findById(id);
            }
        };
    }

    public synchronized void start() throws IOException {
        if (server != null) return;
        if (internalSecret == null || internalSecret.isBlank()) {
            throw new IllegalArgumentException("Chưa cấu hình " + SECRET_ENV);
        }
        HttpServer created = HttpServer.create(new InetSocketAddress(bindHost, port), 0);
        AtomicInteger counter = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "ai-http-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        created.setExecutor(pool);
        created.createContext("/internal/ai/health", this::health);
        created.createContext("/internal/ai/auth-check", exchange -> guarded(exchange, "GET", this::authCheck));
        created.createContext("/internal/ai/rag/authorize", exchange -> guarded(exchange, "POST", this::authorize));
        created.createContext("/internal/ai/rag/filter", exchange -> guarded(exchange, "POST", this::filter));
        created.createContext("/internal/ai/documents/", exchange -> guarded(exchange, "GET", this::libraryDocument));
        created.createContext("/internal/ai/attachments/",
                exchange -> guarded(exchange, "GET", this::postAttachment));
        created.createContext("/internal/ai/ai-attachments/",
                exchange -> guarded(exchange, "GET", this::aiAttachment));
        created.start();
        server = created;
        executor = pool;
        System.out.println("AI HTTP Server đang chạy tại " + describeAddress());
    }

    public synchronized int getPort() {
        return server == null ? port : server.getAddress().getPort();
    }

    public String describeAddress() {
        return bindHost + ":" + getPort();
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void health(HttpExchange exchange) throws IOException {
        try {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            sendJson(exchange, 200, Map.of("status", "ok"));
        } finally {
            exchange.close();
        }
    }

    private void guarded(HttpExchange exchange, String method, Handler handler) {
        try {
            if (!method.equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (!secretMatches(exchange.getRequestHeaders().getFirst(SECRET_HEADER))) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            if (com.studyconnect.server.backup.MaintenanceMode.getDefault().enabled()) {

                exchange.sendResponseHeaders(503, -1);
                return;
            }
            handler.handle(exchange);
        } catch (SQLException exception) {
            System.err.println("[AI HTTP] Lỗi database: " + exception.getMessage());
            sendStatusQuietly(exchange, 500);
        } catch (IOException | RuntimeException exception) {
            System.err.println("[AI HTTP] Lỗi xử lý " + exchange.getRequestURI().getPath() + ": "
                    + exception.getMessage());
            sendStatusQuietly(exchange, 500);
        } finally {
            exchange.close();
        }
    }

    private boolean secretMatches(String provided) {
        return provided != null && MessageDigest.isEqual(internalSecret.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private void authCheck(HttpExchange exchange) throws IOException {
        sendJson(exchange, 200, Map.of("authorized", true));
    }

    private void authorize(HttpExchange exchange) throws IOException {
        String contentLength = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLength != null) {
            try {
                if (Long.parseLong(contentLength) > MAX_AUTHORIZE_BODY) {
                    exchange.sendResponseHeaders(413, -1);
                    return;
                }
            } catch (NumberFormatException exception) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
        }
        byte[] body = exchange.getRequestBody().readNBytes(MAX_AUTHORIZE_BODY + 1);
        if (body.length > MAX_AUTHORIZE_BODY) {
            exchange.sendResponseHeaders(413, -1);
            return;
        }
        RagAuthorizeRequest request;
        try {
            request = JsonUtils.fromJson(new String(body, StandardCharsets.UTF_8), RagAuthorizeRequest.class);
        } catch (JsonSyntaxException exception) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        if (request == null || request.token() == null || request.token().isBlank()) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }

        Optional<AiRequestGrants.Grant> grant = grants.find(request.token());
        if (grant.isEmpty()) {
            sendJson(exchange, 401, new RagAuthorizeResponse(false, 0, null, null, null, null, false));
            return;
        }
        AiRequestGrants.Grant value = grant.get();
        sendJson(exchange, 200, new RagAuthorizeResponse(true, value.userId(), value.attachmentId(),
                value.aiAttachmentId(), value.documentId(), value.purpose(), value.openScope()));
    }


    private void filter(HttpExchange exchange) throws IOException, SQLException {
        if (access == null) {
            exchange.sendResponseHeaders(503, -1);
            return;
        }
        byte[] body = exchange.getRequestBody().readNBytes(MAX_FILTER_BODY + 1);
        if (body.length > MAX_FILTER_BODY) {
            exchange.sendResponseHeaders(413, -1);
            return;
        }
        FilterRequest request;
        try {
            request = JsonUtils.fromJson(new String(body, StandardCharsets.UTF_8), FilterRequest.class);
        } catch (JsonSyntaxException exception) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        if (request == null || request.grantToken() == null || request.candidates() == null
                || request.candidates().size() > MAX_FILTER_CANDIDATES) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        Optional<AiRequestGrants.Grant> found = grants.find(request.grantToken());
        if (found.isEmpty() || !AiRequestGrants.PURPOSE_QUERY.equals(found.get().purpose())) {
            sendJson(exchange, 401, new FilterResponse(List.of()));
            return;
        }
        AiRequestGrants.Grant grant = found.get();
        List<AllowedSource> allowed = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (FilterCandidate candidate : request.candidates()) {
            if (candidate == null || candidate.sourceType() == null || candidate.id() == null || candidate.id() <= 0) {
                continue;
            }
            String type = candidate.sourceType();
            long id = candidate.id();
            if (!seen.add(type + ":" + id) || !withinScope(grant, type, id)) continue;
            Optional<AiAccess.Source> source = access.find(grant.userId(), type, id);
            source.ifPresent(value -> allowed.add(new AllowedSource(type, id, value.name())));
        }
        sendJson(exchange, 200, new FilterResponse(allowed));
    }


    static boolean withinScope(AiRequestGrants.Grant grant, String type, long id) {
        if (grant.openScope()) return !AiCommandDTO.SOURCE_AI_ATTACHMENT.equals(type);
        return switch (type) {
            case AiCommandDTO.SOURCE_POST_ATTACHMENT -> grant.attachmentId() != null && grant.attachmentId() == id;
            case AiCommandDTO.SOURCE_AI_ATTACHMENT -> grant.aiAttachmentId() != null && grant.aiAttachmentId() == id;
            case AiCommandDTO.SOURCE_DOCUMENT -> grant.documentId() != null && grant.documentId() == id;
            default -> false;
        };
    }

    private void libraryDocument(HttpExchange exchange) throws IOException, SQLException {
        Target target = parse(exchange.getRequestURI().getPath(), "/internal/ai/documents/");
        if (target == null) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        Optional<AiRequestGrants.Grant> grant = grants.find(exchange.getRequestHeaders().getFirst(GRANT_HEADER));
        if (grant.isEmpty() || grant.get().documentId() == null || grant.get().documentId() != target.id()) {
            exchange.sendResponseHeaders(403, -1);
            return;
        }
        if (library == null) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        Optional<DocumentDTO> document = library.document(target.id())
                .filter(found -> DocumentDTO.ACTIVE.equals(found.getStatus()));
        if (document.isEmpty()) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        DocumentDTO value = document.get();
        if (target.metadata()) {
            sendJson(exchange, 200, new LibraryMetadata(value.getId(), value.getTitle(), value.getOriginalName(),
                    value.getMimeType(), value.getSizeBytes(), value.getSubject()));
            return;
        }
        Optional<String> storedName = library.storedName(target.id());
        if (storedName.isEmpty() || storedName.get().contains("/") || storedName.get().contains("\\")
                || storedName.get().contains("..")) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        sendFile(exchange, libraryDirectory, libraryDirectory.resolve(storedName.get()).toString(),
                value.getMimeType(), value.getOriginalName());
    }

    private void postAttachment(HttpExchange exchange) throws IOException, SQLException {
        Target target = parse(exchange.getRequestURI().getPath(), "/internal/ai/attachments/");
        if (target == null) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        Optional<PostAttachmentDAO.AiDocumentMetadata> metadata = attachments.postMetadata(target.id());
        if (metadata.isEmpty()) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        if (target.metadata()) {
            sendJson(exchange, 200, metadata.get());
            return;
        }
        Optional<String> storagePath = attachments.postStoragePath(target.id());
        if (storagePath.isEmpty()) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        sendFile(exchange, postDirectory, storagePath.get(), metadata.get().mimeType(), metadata.get().fileName());
    }

    private void aiAttachment(HttpExchange exchange) throws IOException, SQLException {
        Target target = parse(exchange.getRequestURI().getPath(), "/internal/ai/ai-attachments/");
        if (target == null) {
            exchange.sendResponseHeaders(400, -1);
            return;
        }
        Optional<AiRequestGrants.Grant> grant = grants.find(exchange.getRequestHeaders().getFirst(GRANT_HEADER));
        if (grant.isEmpty() || grant.get().aiAttachmentId() == null
                || grant.get().aiAttachmentId() != target.id()) {
            exchange.sendResponseHeaders(403, -1);
            return;
        }
        long ownerId = grant.get().userId();
        Optional<AiAttachmentDAO.AiAttachment> found = attachments.aiAttachment(target.id())
                .filter(attachment -> attachment.userId() == ownerId)
                .filter(attachment -> !"FAILED".equals(attachment.status()));
        if (found.isEmpty()) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        AiAttachmentDAO.AiAttachment attachment = found.get();
        if (target.metadata()) {
            sendJson(exchange, 200, new AiAttachmentMetadata(attachment.id(), attachment.userId(),
                    attachment.originalName(), attachment.mimeType(), attachment.sizeBytes(), attachment.status()));
            return;
        }
        sendFile(exchange, aiDirectory, attachment.storagePath(), attachment.mimeType(), attachment.originalName());
    }


    static Target parse(String path, String prefix) {
        if (path == null || !path.startsWith(prefix)) return null;
        String rest = path.substring(prefix.length());
        boolean metadata;
        if (rest.endsWith("/metadata")) {
            metadata = true;
            rest = rest.substring(0, rest.length() - "/metadata".length());
        } else if (rest.endsWith("/content")) {
            metadata = false;
            rest = rest.substring(0, rest.length() - "/content".length());
        } else {
            return null;
        }
        try {
            long id = Long.parseLong(rest);
            return id > 0 ? new Target(id, metadata) : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void sendFile(HttpExchange exchange, Path directory, String storagePath, String mimeType,
                          String fileName) throws IOException {
        Path file = Paths.get(storagePath).toAbsolutePath().normalize();
        if (!file.startsWith(directory) || !Files.isRegularFile(file)) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        long size = Files.size(file);
        if (size <= 0 || size > maxBytes) {
            exchange.sendResponseHeaders(413, -1);
            return;
        }
        exchange.getResponseHeaders().set("Content-Type",
                mimeType == null || mimeType.isBlank() ? "application/octet-stream" : mimeType);

        exchange.getResponseHeaders().set("Content-Disposition", contentDisposition(fileName));
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, size);
        try (OutputStream output = exchange.getResponseBody()) {
            Files.copy(file, output);
        }
    }


    static String contentDisposition(String fileName) {
        String name = fileName == null ? "" : fileName.replaceAll("[\\r\\n\"\\\\/;]", "_").strip();
        if (name.isEmpty()) return "attachment";
        String ascii = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D')
                .replaceAll("[^\\x20-\\x7E]", "_");
        String encoded = java.net.URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private static void sendStatusQuietly(HttpExchange exchange, int status) {
        try {
            exchange.sendResponseHeaders(status, -1);
        } catch (IOException | RuntimeException ignored) {

        }
    }

    public static void sendJson(HttpExchange exchange, int status, Object data) throws IOException {
        byte[] response = JsonUtils.toJson(data).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, response.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(response);
        }
    }
}
