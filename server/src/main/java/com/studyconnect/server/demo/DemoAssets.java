package com.studyconnect.server.demo;

import com.google.gson.*;
import com.studyconnect.common.ui.DesignTokens;
import javax.imageio.ImageIO;
import javax.net.ssl.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;

final class DemoAssets {
    record Asset(Path file, String extension, String mime, String source, String license, String author) { }
    private final DemoConfig config;
    private final Path cache;
    private final Map<String, Asset> memory = new HashMap<>();
    DemoAssets(DemoConfig config) throws IOException {
        this.config = config;
        cache = config.home.resolve("cache");
        Files.createDirectories(cache);
    }
    static String sha(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) >= 0;) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    static boolean publicAddress(InetAddress address) {
        byte[] b = address.getAddress();
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        if (b.length == 16) return (b[0] & 0xe0) == 0x20;
        int a = b[0] & 255, second = b[1] & 255;
        return a != 0 && a != 10 && a != 127 && a < 224 && !(a == 100 && second >= 64 && second <= 127)
                && !(a == 169 && second == 254) && !(a == 172 && second >= 16 && second <= 31)
                && !(a == 192 && (second == 168 || second == 0)) && !(a == 198 && (second == 18 || second == 19));
    }
    static void validateUrl(URI uri) {
        if (!"https".equals(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !Set.of("commons.wikimedia.org", "upload.wikimedia.org", "thumb.wikimedia.org", "raw.githubusercontent.com").contains(uri.getHost()))
            throw new IllegalArgumentException("Nguồn tải không nằm trong danh sách HTTPS cho phép");
    }
    record Download(byte[] bytes, String mime) { }
    static Download fetch(URI uri, int limit, int redirects) throws Exception {
        validateUrl(uri);
        if (redirects > 3) throw new IOException("Quá nhiều redirect");
        InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
        for (InetAddress address : addresses) if (!publicAddress(address)) throw new IOException("Địa chỉ nguồn bị chặn");
        if (addresses.length == 0) throw new IOException("Không có địa chỉ nguồn");
        Socket transport = null;
        IOException lastFailure = null;
        for (int i = 0; i < Math.min(2, addresses.length); i++) {
            Socket candidate = new Socket();
            try {
                candidate.connect(new InetSocketAddress(addresses[i], 443), 8000);
                transport = candidate;
                break;
            } catch (IOException e) { candidate.close(); lastFailure = e; }
        }
        if (transport == null) throw new IOException("Không kết nối được nguồn HTTPS", lastFailure);
        try {
            transport.setSoTimeout(15000);
            try (SSLSocket socket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(transport, uri.getHost(), 443, true)) {
                SSLParameters ssl = socket.getSSLParameters();
                ssl.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setServerNames(List.of(new SNIHostName(uri.getHost())));
                socket.setSSLParameters(ssl);
                socket.startHandshake();
                String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
                if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
                socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: " + uri.getHost()
                        + "\r\nUser-Agent: StudyConnectDemo/1.0 (https://github.com/DatrixDev/StudyConnect; educational demo)"
                        + "\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                InputStream input = new BufferedInputStream(socket.getInputStream());
                String status = line(input);
                Map<String, String> headers = new HashMap<>();
                for (int count = 0; ; count++) {
                    String h = line(input);
                    if (h.isEmpty()) break;
                    if (count > 80 || !h.contains(":")) throw new IOException("HTTP header không hợp lệ");
                    headers.put(h.substring(0, h.indexOf(':')).toLowerCase(Locale.ROOT), h.substring(h.indexOf(':') + 1).trim());
                }
                int code = Integer.parseInt(status.split(" ")[1]);
                if (code >= 300 && code < 400) return fetch(uri.resolve(headers.get("location")), limit, redirects + 1);
                if (code != 200) throw new IOException("Nguồn trả HTTP " + code);
                long expected = Long.parseLong(headers.getOrDefault("content-length", "-1"));
                if (expected > limit) throw new IOException("Tệp nguồn vượt giới hạn");
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                long deadline = System.nanoTime() + 30_000_000_000L;
                if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding"))) {
                    while (true) {
                        int length = Integer.parseInt(line(input).split(";", 2)[0].trim(), 16);
                        if (length == 0) break;
                        if (length < 0 || length > limit - body.size()) throw new IOException("Tệp nguồn quá lớn");
                        copy(input, body, length, deadline);
                        if (!line(input).isEmpty()) throw new IOException("Chunk không hợp lệ");
                    }
                } else if (expected >= 0) copy(input, body, expected, deadline);
                else {
                    for (int b; (b = input.read()) != -1;) {
                        if (body.size() >= limit || System.nanoTime() > deadline) throw new IOException("Giới hạn tải nguồn");
                        body.write(b);
                    }
                }
                return new Download(body.toByteArray(), headers.getOrDefault("content-type", "").split(";", 2)[0]);
            }
        } finally { transport.close(); }
    }
    private static void copy(InputStream input, OutputStream output, long length, long deadline) throws IOException {
        byte[] bytes = new byte[8192];
        while (length > 0) {
            if (System.nanoTime() > deadline) throw new IOException("Timeout tải nguồn");
            int n = input.read(bytes, 0, (int) Math.min(length, bytes.length));
            if (n < 0) throw new EOFException();
            output.write(bytes, 0, n);
            length -= n;
        }
    }
    private static String line(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int b; (b = input.read()) != -1;) {
            if (b == '\n') return out.toString(StandardCharsets.US_ASCII).replace("\r", "");
            if (out.size() > 8192) throw new IOException("HTTP line quá dài");
            out.write(b);
        }
        throw new EOFException();
    }
    private Asset commons(DemoContent.Topic topic, boolean pdf) throws Exception {
        String search = URLEncoder.encode(resourceQuery(topic, pdf) + (pdf ? " filetype:pdf" : " filetype:bitmap -people -portrait"), StandardCharsets.UTF_8);
        URI uri = URI.create("https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search"
                + "&gsrnamespace=6&gsrlimit=4&gsrsearch=" + search
                + "&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&iiurlwidth=900");
        JsonObject query = JsonParser.parseString(new String(fetch(uri, 1024 * 1024, 0).bytes(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("query");
        if (query == null || !query.has("pages")) throw new IOException("Không có tài nguyên phù hợp");
        for (JsonElement page : query.getAsJsonObject("pages").asMap().values()) {
            JsonObject p = page.getAsJsonObject();
            if (!p.has("imageinfo")) continue;
            JsonObject info = p.getAsJsonArray("imageinfo").get(0).getAsJsonObject();
            JsonObject metadata = info.getAsJsonObject("extmetadata");
            if (metadata == null) continue;
            String description = p.get("title").getAsString() + " " + metadata(metadata, "ObjectName") + " "
                    + metadata(metadata, "ImageDescription") + " " + metadata(metadata, "Categories");
            if (!matchesTopic(topic, description, pdf)) continue;
            String license = metadata(metadata, "LicenseShortName");
            if (!(license.startsWith("CC BY ") || license.startsWith("CC BY-SA ")
                    || license.equals("CC0") || license.equals("Public domain"))) continue;
            if (metadata(metadata, "Artist").length() > 800 || info.get("descriptionurl").getAsString().length() > 500) continue;
            String mime = info.get("mime").getAsString();
            if (pdf ? !mime.equals("application/pdf") : !Set.of("image/png", "image/jpeg").contains(mime)) continue;
            int limit = (int) Math.min(pdf ? 20L * 1024 * 1024 : 5L * 1024 * 1024,
                    (pdf ? config.server.getMaxLibraryMb() : config.server.getMaxImageMb()) * 1024L * 1024);
            if (info.get("size").getAsLong() > limit && pdf) continue;
            if (!pdf && info.get("width").getAsLong() * info.get("height").getAsLong() > 30_000_000) continue;
            String url = !pdf && info.has("thumburl") ? info.get("thumburl").getAsString() : info.get("url").getAsString();
            try {
                Download data = fetch(URI.create(url), limit, 0);
                if (!data.mime().equals(mime)) continue;
                validate(data.bytes(), mime);
                String extension = pdf ? "pdf" : mime.equals("image/png") ? "png" : "jpg";
                return store(data.bytes(), extension, mime, info.get("descriptionurl").getAsString(),
                        license + " " + metadata(metadata, "LicenseUrl"), metadata(metadata, "Artist"));
            } catch (IOException | IllegalArgumentException ignored) { }
        }
        throw new IOException("Không có tài nguyên có giấy phép/định dạng phù hợp");
    }
    static String resourceQuery(DemoContent.Topic topic, boolean pdf) {
        if (!pdf) return topic.query();
        String[] queries = {"Java programming", "Think Python", "C programming", "TCP UDP", "SQL database", "database design",
                "Bresenham", "operating systems", "software testing", "machine learning", "Arduino robotics", "Raspberry Pi",
                "Japanese N4", "English grammar", "study skills", "study skills", "software project management", "university students",
                "Docker continuous integration", "open educational resources", "semaphore mutex", "Japanese beginner", "data structures algorithms",
                "socket programming", "Arduino"};
        return queries[DemoContent.TOPICS.indexOf(topic)];
    }
    static boolean matchesTopic(DemoContent.Topic topic, String description, boolean pdf) {
        String text = description.toLowerCase(Locale.ROOT).replace('_', ' ');
        int index = DemoContent.TOPICS.indexOf(topic);
        if (!pdf) {
            String[] anchors = {"java", "python", "c++", "network", "sql", "database", "bresenham", "linux", "software", "machine learning",
                    "arduino", "raspberry", "japanese", "english", "study", "study", "computer", "university", "docker", "book",
                    "operating", "japanese", "tree", "network", "arduino"};
            return text.contains(anchors[index]);
        }
        return switch (index) {
            case 0 -> text.contains("java") && text.contains("programming");
            case 1 -> text.contains("python") && (text.contains("think python") || text.contains("programming"));
            case 2 -> text.contains("c++") || text.contains("c programming");
            case 3, 23 -> text.contains("tcp") || text.contains("udp") || text.contains("socket programming");
            case 4 -> text.contains("sql") || text.contains("mysql");
            case 5 -> text.contains("database");
            case 6 -> text.contains("bresenham") || text.contains("computer graphics") || text.contains("midpoint");
            case 7, 20 -> text.contains("operating system") || text.contains("semaphore") || text.contains("mutex") || text.contains("deadlock");
            case 8 -> text.contains("software testing");
            case 9 -> text.contains("machine learning");
            case 10, 24 -> text.contains("arduino") || text.contains("robotics") || text.contains("esp32");
            case 11 -> text.contains("raspberry pi");
            case 12 -> text.contains("japanese") && text.contains("n4");
            case 13 -> text.contains("english grammar") || text.contains("english language");
            case 14, 15 -> text.contains("study skills") || text.contains("exam preparation");
            case 16 -> text.contains("software project") || text.contains("project management");
            case 17 -> text.contains("student") && text.contains("university");
            case 18 -> text.contains("docker") || text.contains("continuous integration");
            case 19 -> text.contains("open educational") || text.contains("open education");
            case 21 -> text.contains("japanese") && (text.contains("beginner") || text.contains("n5"));
            case 22 -> text.contains("data structure") || text.contains("algorithm");
            default -> false;
        };
    }
    private static String metadata(JsonObject meta, String key) {
        return meta.has(key) ? meta.getAsJsonObject(key).get("value").getAsString() : "";
    }
    static void validate(byte[] bytes, String mime) throws IOException {
        if (mime.equals("application/pdf")) {
            if (bytes.length < 100 || !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")
                    || !new String(bytes, Math.max(0, bytes.length - 1024), Math.min(1024, bytes.length),
                    StandardCharsets.ISO_8859_1).contains("%%EOF")) throw new IOException("PDF không hợp lệ");
        } else if (mime.startsWith("image/")) {
            try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw new IOException("Ảnh không hợp lệ");
                var reader = readers.next();
                try {
                    reader.setInput(stream);
                    long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                    if (pixels <= 0 || pixels > 30_000_000) throw new IOException("Ảnh quá lớn");
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!(mime.equals("image/png") && format.equals("png"))
                            && !(mime.equals("image/jpeg") && (format.equals("jpeg") || format.equals("jpg"))))
                        throw new IOException("MIME không khớp nội dung ảnh");
                    if (reader.read(0) == null) throw new IOException("Không đọc được ảnh");
                } finally { reader.dispose(); }
            }
        } else if (mime.equals("text/plain")) {
            String s = new String(bytes, StandardCharsets.UTF_8);
            if (s.length() < 100 || s.indexOf('\0') >= 0 || s.contains("\ufffd")) throw new IOException("Text không hợp lệ");
        } else throw new IOException("MIME bị chặn");
    }
    private Asset store(byte[] bytes, String ext, String mime, String source, String license, String author) throws Exception {
        validate(bytes, mime);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path file = cache.resolve(hash + "." + ext);
        if (!Files.exists(file)) {
            long size = 0;
            try (var paths = Files.walk(cache)) { for (Path p : paths.filter(Files::isRegularFile).toList()) size += Files.size(p); }
            if (size + bytes.length > config.storageBytes()) throw new IOException("Cache vượt quota demo");
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        }
        if (!sha(file).equals(hash)) throw new IOException("Cache checksum không khớp");
        return new Asset(file, ext, mime, source, license, author);
    }
    Asset image(DemoContent.Topic topic) throws Exception {
        return asset(topic, false, DemoContent.TOPICS.indexOf(topic));
    }
    Asset document(DemoContent.Topic topic, int index) throws Exception { return asset(topic, true, index); }
    Asset originalDocument(DemoContent.Topic topic, int index) throws Exception {
        return store(DemoContent.document(topic, index), "txt", "text/plain", "StudyConnect original learning notes", "CC BY 4.0", "StudyConnect demo");
    }
    private Asset asset(DemoContent.Topic topic, boolean pdf, int index) throws Exception {
        String key = (pdf ? "doc-" : "image-") + index;
        if (memory.containsKey(key)) return memory.get(key);
        Asset result = null;
        Path meta = cache.resolve(key + ".json");
        if (Files.exists(meta)) {
            JsonObject object = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
            Path file = cache.resolve(object.get("file").getAsString()).normalize();
            if (!file.getParent().equals(cache) || !Files.isRegularFile(file) || Files.isSymbolicLink(file))
                throw new IOException("Cache không hợp lệ");
            if (!sha(file).equals(object.get("sha").getAsString())) throw new IOException("Cache đã thay đổi");
            result = new Asset(file, object.get("extension").getAsString(), object.get("mime").getAsString(),
                    object.get("source").getAsString(), object.get("license").getAsString(), object.get("author").getAsString());
            if (!Set.of("png", "jpg", "pdf", "txt").contains(result.extension())) throw new IOException("Cache extension không an toàn");
            validate(Files.readAllBytes(file), result.mime());
        }
        if (result == null && config.onlineAssets()) try { result = commons(topic, pdf); }
        catch (Exception e) { System.out.println("Nguồn mở chưa khả dụng: " + topic.subject() + " (" + e.getClass().getSimpleName() + "); dùng nội dung nguyên bản."); }
        if (result == null) result = pdf
                ? store(DemoContent.document(topic, index), "txt", "text/plain", "StudyConnect original learning notes", "CC BY 4.0", "StudyConnect demo")
                : diagram(topic.subject(), index, false);
        JsonObject object = new JsonObject();
        object.addProperty("file", result.file().getFileName().toString());
        object.addProperty("sha", sha(result.file()));
        object.addProperty("extension", result.extension()); object.addProperty("mime", result.mime());
        object.addProperty("source", result.source()); object.addProperty("license", result.license()); object.addProperty("author", result.author());
        Files.writeString(meta, object.toString());
        memory.put(key, result);
        return result;
    }
    Asset avatar(int index) throws Exception { return diagram(DemoContent.PEOPLE[index][1], index, true); }
    private Asset diagram(String title, int index, boolean avatar) throws Exception {
        BufferedImage image = new BufferedImage(avatar ? 256 : 900, avatar ? 256 : 550, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.getHSBColor((index * 0.137f) % 1f, .35f, .96f));
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setColor(DesignTokens.fixed(DesignTokens.Token.TEXT, DesignTokens.Mode.LIGHT));
            if (avatar) {
                g.fillOval(85, 40, 86, 86); g.fillRoundRect(45, 130, 166, 130, 75, 75);
                g.setColor(DesignTokens.fixed(DesignTokens.Token.SURFACE, DesignTokens.Mode.LIGHT)); g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
                g.drawString("DEMO " + (index + 1), 80, 230);
            } else {
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28)); g.drawString(title, 40, 65);
                String[] labels = {"Câu hỏi", "Thực hành", "Kiểm tra"};
                for (int i = 0; i < 3; i++) {
                    int x = 40 + i * 285;
                    g.drawRoundRect(x, 160, 240, 140, 22, 22); g.drawString(labels[i], x + 25, 240);
                    if (i < 2) { g.drawLine(x + 240, 230, x + 280, 230); g.drawLine(x + 270, 220, x + 280, 230); }
                }
                g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 20));
                g.drawString("Sơ đồ tự học — minh họa nguyên bản StudyConnect", 40, 390);
                g.drawString("Đọc ghi chú • Làm bài tập • Trao đổi cùng nhóm", 40, 435);
            }
        } finally { g.dispose(); }
        ByteArrayOutputStream out = new ByteArrayOutputStream(); ImageIO.write(image, "png", out);
        return store(out.toByteArray(), "png", "image/png", "StudyConnect Java2D illustration", "CC0", "StudyConnect demo");
    }
}
