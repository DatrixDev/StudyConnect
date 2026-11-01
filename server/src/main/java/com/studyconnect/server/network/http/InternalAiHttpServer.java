package com.studyconnect.server.network.http;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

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
                        "127.0.0.1",8081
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
