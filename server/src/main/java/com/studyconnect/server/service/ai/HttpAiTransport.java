package com.studyconnect.server.service.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Gọi webhook n8n bằng HTTP/1.1. Không ghi nội dung câu hỏi hay secret vào log. */
public final class HttpAiTransport implements AiTransport {
    /** Phản hồi lớn hơn mức này bị coi là lỗi (câu trả lời được giới hạn ở workflow và ở Server). */
    static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    private final HttpClient client;
    private final String authHeader;
    private final String authValue;

    public HttpAiTransport(String authHeader, String authValue) {
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.authHeader = authHeader;
        this.authValue = authValue;
    }

    @Override
    public JsonObject post(String url, JsonObject body, Duration timeout, Cancellation cancellation)
            throws AiException {
        if (url == null || url.isBlank()) throw new AiException(AiException.Code.NOT_CONFIGURED, "Chưa cấu hình URL");
        cancellation.throwIfCancelled();
        HttpRequest.Builder builder;
        try {
            builder = HttpRequest.newBuilder(URI.create(url));
        } catch (IllegalArgumentException exception) {
            throw new AiException(AiException.Code.NOT_CONFIGURED, "URL workflow không hợp lệ", exception);
        }
        builder.timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        if (body.has("correlationId")) builder.header("X-Correlation-Id", body.get("correlationId").getAsString());
        if (authValue != null && !authValue.isBlank()) builder.header(authHeader, authValue);

        CompletableFuture<HttpResponse<InputStream>> future =
                client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        Runnable abort = () -> future.cancel(true);
        cancellation.onCancel(abort);
        HttpResponse<InputStream> response;
        try {
            // Chờ thêm một chút so với timeout của request để lỗi timeout đến từ HttpClient (rõ ràng hơn).
            response = future.get(timeout.toMillis() + 2_000, TimeUnit.MILLISECONDS);
        } catch (CancellationException exception) {
            throw new AiException(AiException.Code.CANCELLED, "Đã hủy", exception);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw new AiException(AiException.Code.TIMEOUT, "Quá thời gian chờ workflow", exception);
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiException(AiException.Code.CANCELLED, "Đã hủy", exception);
        } catch (ExecutionException exception) {
            if (cancellation.isCancelled()) throw new AiException(AiException.Code.CANCELLED, "Đã hủy", exception);
            throw classify(exception.getCause());
        } finally {
            cancellation.removeOnCancel(abort);
        }
        if (cancellation.isCancelled()) {
            closeQuietly(response.body());
            throw new AiException(AiException.Code.CANCELLED, "Đã hủy");
        }
        String text;
        try (InputStream input = response.body()) {
            byte[] bytes = input.readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) {
                throw new AiException(AiException.Code.BAD_RESPONSE, "Phản hồi workflow quá lớn");
            }
            text = new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new AiException(AiException.Code.UNAVAILABLE, "Mất kết nối khi đọc phản hồi", exception);
        }
        int status = response.statusCode();
        if (status == 429 || status == 502 || status == 503 || status == 504) {
            throw new AiException(AiException.Code.UNAVAILABLE, "Workflow tạm thời không phục vụ (HTTP " + status + ")");
        }
        if (status == 401 || status == 403) {
            throw new AiException(AiException.Code.UPSTREAM, "Workflow từ chối xác thực của Server (HTTP " + status + ")");
        }
        if (status == 404) {
            throw new AiException(AiException.Code.UPSTREAM, "Không tìm thấy webhook (HTTP 404) — workflow chưa được kích hoạt?");
        }
        JsonObject json = parse(text);
        if (status >= 500) {
            throw new AiException(AiException.Code.UPSTREAM, "Workflow lỗi (HTTP " + status + ")");
        }
        if (status >= 400) {
            throw new AiException(AiException.Code.REJECTED, workflowMessage(json));
        }
        if (json == null) throw new AiException(AiException.Code.BAD_RESPONSE, "Phản hồi workflow không phải JSON object");
        return json;
    }

    private static AiException classify(Throwable cause) {
        if (cause instanceof HttpConnectTimeoutException || cause instanceof ConnectException) {
            return new AiException(AiException.Code.UNAVAILABLE, "Không kết nối được workflow", cause);
        }
        if (cause instanceof HttpTimeoutException) {
            return new AiException(AiException.Code.TIMEOUT, "Quá thời gian chờ workflow", cause);
        }
        if (cause instanceof IOException) {
            return new AiException(AiException.Code.UNAVAILABLE, "Lỗi kết nối workflow: " + cause.getClass().getSimpleName(), cause);
        }
        return new AiException(AiException.Code.UPSTREAM, "Lỗi khi gọi workflow", cause);
    }

    private static JsonObject parse(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            JsonElement element = JsonParser.parseString(text);
            if (element.isJsonArray() && element.getAsJsonArray().size() == 1
                    && element.getAsJsonArray().get(0).isJsonObject()) {
                // "Respond to Webhook" của n8n có thể bọc kết quả trong mảng một phần tử.
                return element.getAsJsonArray().get(0).getAsJsonObject();
            }
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** Thông báo lỗi nghiệp vụ do workflow trả về ({@code error.message}), giới hạn độ dài. */
    public static String workflowMessage(JsonObject json) {
        if (json == null) return "";
        try {
            JsonElement error = json.get("error");
            String message = null;
            if (error != null && error.isJsonObject() && error.getAsJsonObject().has("message")) {
                message = error.getAsJsonObject().get("message").getAsString();
            } else if (json.has("message") && json.get("message").isJsonPrimitive()) {
                message = json.get("message").getAsString();
            }
            if (message == null) return "";
            message = message.strip();
            return message.length() > 300 ? message.substring(0, 300) + "…" : message;
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private static void closeQuietly(InputStream input) {
        try {
            input.close();
        } catch (IOException ignored) {
            // Không cần đọc phản hồi của yêu cầu đã hủy.
        }
    }
}
