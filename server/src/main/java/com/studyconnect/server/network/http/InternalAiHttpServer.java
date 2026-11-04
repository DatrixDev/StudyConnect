package com.studyconnect.server.network.http;

import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.PostAttachmentDAO;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.SQLException;

public class InternalAiHttpServer {
    private HttpServer server;
    public synchronized void start() throws IOException{
        if(server != null) {
            return;
        }

        String internalSecret = System.getenv("STUDYCONNECT_AI_INTERNAL_SECRET");

        if(internalSecret == null || internalSecret.isBlank()){
            throw new IllegalArgumentException(
                    "Chưa cấu hình STUDYCONNECT_AI_INTERNAL_SECRET"
            );
        }
        server = HttpServer.create(
                new InetSocketAddress(
                        "0.0.0.0", 8081
                ),0
        );
        server.createContext(
                "/internal/ai/health",exchange -> {
                    if(!"GET".equals(exchange.getRequestMethod())){
                        exchange.sendResponseHeaders(405,-1);
                        exchange.close();
                        return;
                    }
                    byte[] response = "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set(
                            "Content-Type",
                            "application/json; charset=UTF-8"
                    );
                    exchange.sendResponseHeaders(200,response.length);
                    try(
                        OutputStream outputStream = exchange.getResponseBody();
                    ) {
                        outputStream.write(response);
                    }
                }

        );
        server.createContext("/internal/ai/auth-check",exchange -> {
            try{
                if(!"GET".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405,-1);;
                    return;
                }
                String providedSecret = exchange.getRequestHeaders().getFirst("X-StudyConnect-Internal-Secret");
                boolean authorized = providedSecret !=null && MessageDigest.isEqual(
                        internalSecret.getBytes(StandardCharsets.UTF_8),
                        providedSecret.getBytes(StandardCharsets.UTF_8)
                );
                if (!authorized) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                byte[] response =  "{\"authorized\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set(
                        "Content-Type",
                        "application/json; charset=UTF-8"
                );
                exchange.sendResponseHeaders(
                        200,response.length
                );
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(response);
                }
            } finally {
                exchange.close();
            }
        });

        server.createContext("/internal/ai/attachments/",exchange -> {
            try{
                if(!"GET".equals(exchange.getRequestMethod())){
                    exchange.sendResponseHeaders(405,-1);
                    return;
                }
                String providedSecret = exchange.getRequestHeaders().getFirst("X-StudyConnect-Internal-Secret");

                boolean authorized = providedSecret != null && MessageDigest.isEqual(
                        internalSecret.getBytes(StandardCharsets.UTF_8),
                        providedSecret.getBytes(StandardCharsets.UTF_8)
                );

                if(!authorized) {
                    exchange.sendResponseHeaders(403,-1);
                    return;
                }

                String path = exchange.getRequestURI().getPath();
                String prefix = "/internal/ai/attachments/";
                if(path.startsWith(prefix) && path.endsWith("/metadata")) {
                    String idText = path.substring(
                            prefix.length(),
                            path.length()  - "/metadata".length()
                    );

                    long id;
                    try {
                        id = Long.parseLong(idText);
                        if(id<=0) {
                            exchange.sendResponseHeaders(400,-1);
                            return;
                        }
                    }
                    catch (NumberFormatException e){
                        exchange.sendResponseHeaders(400,-1);
                        return;
                    }
                    var metadata = new PostAttachmentDAO().findAiDocumentMetadata(id);

                    if(metadata.isEmpty()) {
                        exchange.sendResponseHeaders(404,-1);
                        return;
                    }
                    var doc = metadata.get();

                    String json = JsonUtils.toJson(doc);
                    byte[] response = json.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set(
                            "Content-Type", "application/json; charset=UTF-8"
                    );
                    exchange.sendResponseHeaders(200,response.length);
                    try(OutputStream outputStream = exchange.getResponseBody()) {
                        outputStream.write(response);
                    }
                    return;
                }
                String suffix = "/content";



                if(!path.startsWith(prefix) || !path.endsWith(suffix)) {
                    exchange.sendResponseHeaders(404,-1);
                    return;
                }
                String idText = path.substring(
                        prefix.length(),
                        path.length() - suffix.length()
                );
                long attachmentId;
                try{
                    attachmentId = Long.parseLong(idText);

                }
                catch (NumberFormatException exception) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }
                if(attachmentId <=0) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }

                PostAttachmentDAO dao = new PostAttachmentDAO();

                if (!dao.isVisibleDocument(attachmentId)) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }

                String storagePath  = dao.findActiveStoragePath(attachmentId).orElse(null);

                if(storagePath == null) {
                    exchange.sendResponseHeaders(404,-1);
                    return;
                }

                Path file  = Paths.get(storagePath).toAbsolutePath().normalize();
                Path uploadDirectory = Paths.get("server-data","uploads","posts").toAbsolutePath().normalize();

                if (!file.startsWith(uploadDirectory)
                        || !Files.isRegularFile(file)) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }

                long fileSize = Files.size(file);

                if (fileSize <= 0 || fileSize > 25L * 1024 * 1024) {
                    exchange.sendResponseHeaders(413, -1);
                    return;
                }

                exchange.getResponseHeaders().set(
                        "Content-Type", "application/pdf"
                );

                exchange.getResponseHeaders().set(
                        "Content-Disposition", "attachment"
                );

                exchange.sendResponseHeaders(200, fileSize);
                try (OutputStream output = exchange.getResponseBody()) {
                    Files.copy(file, output);
                }
            }catch (SQLException exception) {
                System.err.println("AI attachment DB error: "
                        + exception.getMessage());
                exchange.sendResponseHeaders(500, -1);

            } catch (IOException exception) {
                System.err.println("AI attachment error: "
                        + exception.getMessage());

            } finally {
                exchange.close();
            }
        });

        server.start();
        System.out.println("AI HTTP Server đang chạy tại cổng 8081");
    }
    public synchronized void stop() {
        if(server!=null) {
            server.stop(0);
            server = null;
        }
    }
}
