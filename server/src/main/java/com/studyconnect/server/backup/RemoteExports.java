package com.studyconnect.server.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Sao lưu các thành phần ở máy AI qua API chính thức: snapshot collection Qdrant và danh sách workflow n8n. Khóa API
 * chỉ đi trong header, không ghi vào log hay bản sao lưu. Credential của n8n không xuất ra (API công khai của n8n
 * không trả dữ liệu credential).
 */
public interface RemoteExports {

    /** Ghi snapshot collection Qdrant vào {@code out}; trả về mô tả ngắn (tên snapshot, kích thước). */
    String qdrantSnapshot(BackupSettings settings, OutputStream out) throws IOException, InterruptedException;

    /** Ghi mảng JSON các workflow n8n vào {@code out}; trả về mô tả ngắn (số workflow). */
    String n8nWorkflows(BackupSettings settings, OutputStream out) throws IOException, InterruptedException;

    static RemoteExports http() {
        return new Http();
    }

    final class Http implements RemoteExports {
        private static final int MAX_N8N_PAGES = 100;
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        @Override
        public String qdrantSnapshot(BackupSettings settings, OutputStream out) throws IOException, InterruptedException {
            String collection = URLEncoder.encode(settings.qdrantCollection(), StandardCharsets.UTF_8);
            String base = settings.qdrantUrl() + "/collections/" + collection + "/snapshots";
            HttpResponse<String> created = client.send(qdrant(settings, base + "?wait=true")
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            requireOk(created.statusCode(), "tạo snapshot Qdrant", created.body());
            JsonObject result = JsonParser.parseString(created.body()).getAsJsonObject().getAsJsonObject("result");
            if (result == null || !result.has("name")) throw new IOException("Qdrant không trả tên snapshot");
            String name = result.get("name").getAsString();
            String encodedName = URLEncoder.encode(name, StandardCharsets.UTF_8);
            long bytes = 0;
            try {
                HttpResponse<InputStream> download = client.send(qdrant(settings, base + "/" + encodedName).GET()
                        .build(), HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream body = download.body()) {
                    if (download.statusCode() / 100 != 2) {
                        throw new IOException("Tải snapshot Qdrant thất bại (HTTP " + download.statusCode() + ")");
                    }
                    bytes = body.transferTo(out);
                }
            } finally {
                // Snapshot tạm do chính lần sao lưu này tạo; xóa để không chiếm đĩa máy AI. Không đụng tới dữ liệu vector.
                try {
                    client.send(qdrant(settings, base + "/" + encodedName).DELETE().build(),
                            HttpResponse.BodyHandlers.discarding());
                } catch (IOException ignored) {
                    // Không xóa được snapshot tạm thì chỉ tốn đĩa máy AI; bản sao lưu vẫn đúng.
                }
            }
            return "Snapshot " + name + " (" + bytes + " byte) của collection " + settings.qdrantCollection();
        }

        @Override
        public String n8nWorkflows(BackupSettings settings, OutputStream out) throws IOException, InterruptedException {
            JsonArray all = new JsonArray();
            String cursor = null;
            for (int page = 0; page < MAX_N8N_PAGES; page++) {
                String url = settings.n8nApiUrl() + "/api/v1/workflows?limit=100"
                        + (cursor == null ? "" : "&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8));
                HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url))
                        .timeout(settings.remoteTimeout())
                        .header("X-N8N-API-KEY", settings.n8nApiKey())
                        .header("Accept", "application/json")
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
                requireOk(response.statusCode(), "đọc workflow n8n", response.body());
                JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
                JsonArray data = body.getAsJsonArray("data");
                if (data != null) all.addAll(data);
                JsonElement next = body.get("nextCursor");
                cursor = next == null || next.isJsonNull() ? null : next.getAsString();
                if (cursor == null || cursor.isBlank()) break;
            }
            out.write(all.toString().getBytes(StandardCharsets.UTF_8));
            return all.size() + " workflow";
        }

        private static HttpRequest.Builder qdrant(BackupSettings settings, String url) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(settings.remoteTimeout());
            if (!settings.qdrantApiKey().isEmpty()) builder.header("api-key", settings.qdrantApiKey());
            return builder;
        }

        private static void requireOk(int status, String action, String body) throws IOException {
            if (status / 100 == 2) return;
            String snippet = body == null ? "" : body.replaceAll("\\s+", " ");
            if (snippet.length() > 160) snippet = snippet.substring(0, 157) + "...";
            throw new IOException("Không " + action + " được (HTTP " + status + ")" + (snippet.isEmpty() ? "" : ": "
                    + snippet));
        }
    }
}
