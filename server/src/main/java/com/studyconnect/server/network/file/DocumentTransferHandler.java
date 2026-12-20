package com.studyconnect.server.network.file;

import com.google.gson.JsonParseException;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.service.DocumentService;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;


public final class DocumentTransferHandler {
    public static final String UPLOAD = "UPLOAD_DOCUMENT";
    public static final String DOWNLOAD = "DOWNLOAD_DOCUMENT";
    public static final String PREVIEW = "PREVIEW_DOCUMENT";


    static final long MAX_OFFICE_XML_BYTES = 32L * 1024 * 1024;
    static final int MAX_OFFICE_ENTRIES = 10_000;
    static final int MAX_OFFICE_TEXT_CHARS = 80_000;
    private static final Pattern STORED_NAME = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.[a-z0-9]{1,10}");
    private static final Pattern SLIDE_ENTRY = Pattern.compile("ppt/slides/slide(\\d+)\\.xml");


    @FunctionalInterface
    public interface TokenVerifier {
        long requireActiveUser(String token) throws SQLException;
    }


    /** Kiểm tra quyền RBAC; ném SecurityException khi thiếu quyền. */
    @FunctionalInterface
    public interface PermissionChecker {
        void require(long userId, com.studyconnect.common.protocol.Permission permission) throws SQLException;
    }

    public static final class Context {
        private final Path directory;
        private final TokenVerifier verifier;
        private final PermissionChecker permissions;
        private final Supplier<DocumentService> serviceFactory;
        private volatile DocumentService service;
        private volatile Consumer<DocumentService.Change> listener;

        public Context(Path directory, TokenVerifier verifier, Supplier<DocumentService> serviceFactory) {
            this(directory, verifier, (userId, permission) -> { }, serviceFactory);
        }

        public Context(Path directory, TokenVerifier verifier, PermissionChecker permissions,
                       Supplier<DocumentService> serviceFactory) {
            this.directory = directory.toAbsolutePath().normalize();
            this.verifier = verifier;
            this.permissions = permissions;
            this.serviceFactory = serviceFactory;
        }

        public Path directory() {
            return directory;
        }

        synchronized DocumentService service() {
            if (service == null) service = serviceFactory.get();
            return service;
        }

        public void setListener(Consumer<DocumentService.Change> listener) {
            this.listener = listener;
        }

        void publish(DocumentService.Change change) {
            Consumer<DocumentService.Change> current = listener;
            if (change == null || current == null) return;
            try {
                current.accept(change);
            } catch (RuntimeException exception) {
                System.err.println("Không thể báo thay đổi tài liệu: " + exception.getMessage());
            }
        }
    }

    private final Context context;
    private final FileTransferServer.Transfer transfer;

    DocumentTransferHandler(Context context, FileTransferServer.Transfer transfer) {
        this.context = context;
        this.transfer = transfer;
    }

    public static boolean handles(String operation) {
        return UPLOAD.equals(operation) || DOWNLOAD.equals(operation) || PREVIEW.equals(operation);
    }


    void handle(String operation, DataInputStream input, DataOutputStream output) throws IOException {
        try {
            switch (operation) {
                case UPLOAD -> upload(input, output);
                case DOWNLOAD -> download(input, output);
                case PREVIEW -> preview(input, output);
                default -> throw new IllegalArgumentException("Thao tác truyền tệp không hợp lệ");
            }
            transfer.complete();
        } catch (SecurityException | IllegalArgumentException | IllegalStateException | NoSuchElementException
                 | SQLException exception) {
            String message = exception instanceof SQLException
                    ? "Không thể truy cập dữ liệu thư viện tài liệu (database chưa sẵn sàng hoặc chưa áp dụng V9)"
                    : exception.getMessage();
            transfer.fail(message);
            sendError(output, message);
        } catch (IOException exception) {
            transfer.fail(exception.getMessage());
            if (!(exception instanceof EOFException)) sendError(output, exception.getMessage());
            throw exception;
        }
    }



    private void upload(DataInputStream input, DataOutputStream output) throws IOException, SQLException {
        long userId = context.verifier.requireActiveUser(input.readUTF());
        context.permissions.require(userId, com.studyconnect.common.protocol.Permission.DOCUMENT_UPLOAD);
        transfer.setUserId(userId);
        DocumentCommandDTO meta;
        try {
            meta = JsonUtils.fromJson(input.readUTF(), DocumentCommandDTO.class);
        } catch (JsonParseException exception) {
            throw new IllegalArgumentException("Thông tin tài liệu không hợp lệ");
        }
        String fileName = input.readUTF();
        input.readUTF(); // MIME của Client: không dùng để quyết định định dạng.
        long length = input.readLong();
        transfer.describe(fileName, length);
        DocumentService service = context.service();

        DocumentService.UploadPlan plan = service.prepareUpload(userId, meta, fileName, length);

        Path directory = context.directory();
        Files.createDirectories(directory);
        String storedName = UUID.randomUUID() + "." + plan.format().extension();
        Path temporary = inside(directory, storedName + ".part");
        Path destination = inside(directory, storedName);
        boolean referenced = false;
        try {
            String sha256 = receive(input, temporary, length);
            verifySignature(temporary, plan.format());
            move(temporary, destination);
            DocumentService.Saved saved = service.saveUpload(plan, storedName, sha256);
            if (saved.created()) {

                referenced = true;
            } else if (!storedName.equals(saved.storedName())) {

                Files.deleteIfExists(destination);
            }

            context.publish(saved.change());
            output.writeBoolean(true);
            output.writeUTF(saved.created() ? "Đã tải tài liệu lên" : "Tài liệu này đã được tải lên trước đó");
            output.writeUTF(JsonUtils.toJson(saved.document()));
            output.flush();
            System.out.println("[FILE] User " + userId + " tải lên tài liệu #" + saved.document().getId()
                    + " (" + length + " bytes)");
        } catch (IOException | SQLException | RuntimeException exception) {
            Files.deleteIfExists(temporary);
            if (!referenced) Files.deleteIfExists(destination);
            throw exception;
        }
    }

    private static String receive(DataInputStream input, Path destination, long length) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IOException("Không hỗ trợ SHA-256", exception);
        }
        try (OutputStream file = new BufferedOutputStream(Files.newOutputStream(destination,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
            byte[] buffer = new byte[8192];
            long remaining = length;
            while (remaining > 0) {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) throw new EOFException("Client đã ngắt kết nối trước khi tải lên xong");
                file.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                remaining -= read;
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }


    static void verifySignature(Path file, DocumentFormats.Format format) throws IOException {
        verifyContent(file, format.extension(), DocumentFormats.KIND_TEXT.equals(format.kind())
                || "csv".equals(format.extension()));
    }

    /**
     * Kiểm nội dung thật của tệp theo phần mở rộng (spec §32): chữ ký tệp, gói Office hợp lệ, không macro/ActiveX,
     * không zip bomb, không đường dẫn lạ trong gói. Dùng cho thư viện tài liệu và tệp đính kèm bài viết.
     *
     * @throws IllegalArgumentException kèm lý do để báo cho người dùng và ghi sự kiện UPLOAD_REJECTED
     */
    static void verifyContent(Path file, String extension, boolean textKind) throws IOException {
        byte[] head = new byte[8192];
        int length;
        try (InputStream input = Files.newInputStream(file)) {
            length = input.readNBytes(head, 0, head.length);
        }
        byte[] start = Arrays.copyOf(head, length);
        boolean valid = switch (extension) {
            case "pdf" -> indexOf(start, "%PDF-".getBytes(StandardCharsets.US_ASCII), 1024) >= 0;
            case "png" -> startsWith(start, new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
            case "jpg", "jpeg" -> startsWith(start, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            case "gif" -> startsWith(start, "GIF87a".getBytes(StandardCharsets.US_ASCII))
                    || startsWith(start, "GIF89a".getBytes(StandardCharsets.US_ASCII));
            case "webp" -> start.length >= 12 && startsWith(start, "RIFF".getBytes(StandardCharsets.US_ASCII))
                    && indexOf(Arrays.copyOfRange(start, 8, 12), "WEBP".getBytes(StandardCharsets.US_ASCII), 1) == 0;
            case "doc", "ppt", "xls" -> startsWith(start, new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                    (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1}) && rejectLegacyMacros(file);
            case "docx", "pptx", "xlsx" -> startsWith(start, new byte[]{'P', 'K', 3, 4})
                    && isOfficePackage(file, extension);
            case "txt", "md", "csv" -> isText(start);
            default -> false;
        };
        if (!valid) {
            throw new IllegalArgumentException(textKind
                    ? "Tệp ." + extension + " phải là văn bản UTF-8 (không phải tệp nhị phân)"
                    : "Nội dung tệp không đúng định dạng ." + extension);
        }
    }

    /** Tổng dung lượng giải nén khai báo tối đa của một gói Office và tỉ lệ nén tối đa của một mục. */
    static final long MAX_OFFICE_UNCOMPRESSED_BYTES = 512L * 1024 * 1024;
    static final long MAX_OFFICE_RATIO = 200;
    private static final byte[] VBA_STREAM = "_VBA_PROJECT".getBytes(StandardCharsets.UTF_16LE);

    /**
     * Tệp Office cũ (OLE2) chứa dự án VBA có stream tên "_VBA_PROJECT" (Word: Macros/VBA, Excel: _VBA_PROJECT_CUR).
     * Tên stream nằm trong thư mục OLE dạng UTF-16LE nên tìm trực tiếp trong tệp (đã giới hạn dung lượng khi nhận).
     */
    private static boolean rejectLegacyMacros(Path file) throws IOException {
        byte[] window = new byte[1 << 16];
        int keep = VBA_STREAM.length - 1;
        try (InputStream input = Files.newInputStream(file)) {
            int filled = 0;
            int read;
            while ((read = input.read(window, filled, window.length - filled)) > 0) {
                int length = filled + read;
                if (indexOf(Arrays.copyOf(window, length), VBA_STREAM, length) >= 0) {
                    throw new IllegalArgumentException("Tệp chứa macro (VBA). Hãy lưu lại ở định dạng không có macro.");
                }
                if (length < keep) break;
                System.arraycopy(window, length - keep, window, 0, keep);
                filled = keep;
            }
        }
        return true;
    }

    private static boolean isOfficePackage(Path file, String extension) {
        String folder = switch (extension) {
            case "docx" -> "word/";
            case "pptx" -> "ppt/";
            default -> "xl/";
        };
        boolean contentTypes = false;
        boolean main = false;
        int count = 0;
        long declared = 0;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                if (++count > MAX_OFFICE_ENTRIES) return false;
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("/") || name.contains("\\") || name.contains("..") || name.indexOf(':') >= 0) {
                    throw new IllegalArgumentException("Tệp Office có đường dẫn bên trong không hợp lệ");
                }
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (lower.endsWith("vbaproject.bin") || lower.endsWith("vbadata.xml")
                        || lower.contains("/activex/")) {
                    throw new IllegalArgumentException("Tệp chứa macro (VBA) hoặc ActiveX. Hãy lưu lại ở định dạng "
                            + "." + extension + " không có macro.");
                }
                long size = entry.getSize();
                long compressed = entry.getCompressedSize();
                if (size > 0) declared += size;
                if (declared > MAX_OFFICE_UNCOMPRESSED_BYTES || (size > 1024 * 1024 && compressed > 0
                        && size / compressed > MAX_OFFICE_RATIO)) {
                    throw new IllegalArgumentException("Tệp nén bất thường (dung lượng sau giải nén quá lớn). "
                            + "Không nhận tệp này.");
                }
                if ("[Content_Types].xml".equals(name)) contentTypes = true;
                if (name.startsWith(folder)) main = true;
            }
        } catch (IOException exception) {
            return false;
        }
        return contentTypes && main;
    }

    private static boolean isText(byte[] start) {
        if (start.length == 0) return false;
        for (byte value : start) if (value == 0) return false;
        return true;
    }



    private void download(DataInputStream input, DataOutputStream output) throws IOException, SQLException {
        long userId = context.verifier.requireActiveUser(input.readUTF());
        context.permissions.require(userId, com.studyconnect.common.protocol.Permission.DOCUMENT_DOWNLOAD);
        transfer.setUserId(userId);
        long documentId = input.readLong();
        DocumentService service = context.service();
        DocumentService.Readable readable = service.requireReadable(userId, documentId);
        Path file = storedFile(readable.storedName());
        long size = Files.size(file);
        transfer.describe(readable.document().getOriginalName(), size);
        output.writeBoolean(true);
        output.writeUTF("Tải tài liệu thành công");
        output.writeLong(size);
        try (InputStream source = new BufferedInputStream(Files.newInputStream(file))) {
            source.transferTo(output);
        }
        output.flush();
        service.recordDownload(userId, readable.document());
    }

    private void preview(DataInputStream input, DataOutputStream output) throws IOException, SQLException {
        long userId = context.verifier.requireActiveUser(input.readUTF());
        context.permissions.require(userId, com.studyconnect.common.protocol.Permission.DOCUMENT_DOWNLOAD);
        transfer.setUserId(userId);
        long documentId = input.readLong();
        DocumentService.Readable readable = context.service().requireReadable(userId, documentId);
        DocumentFormats.Format format = DocumentFormats.forExtension(readable.document().getExtension())
                .orElseThrow(() -> new IllegalArgumentException("Định dạng không hỗ trợ xem trước"));
        Path file = storedFile(readable.storedName());
        byte[] data = switch (format.preview()) {
            case DocumentFormats.PREVIEW_IMAGE -> {
                if (Files.size(file) > DocumentFormats.MAX_IMAGE_PREVIEW_BYTES) {
                    throw new IllegalArgumentException("Ảnh quá lớn để xem trước, hãy tải về");
                }
                yield Files.readAllBytes(file);
            }
            case DocumentFormats.PREVIEW_TEXT -> {
                try (InputStream source = Files.newInputStream(file)) {
                    yield source.readNBytes(DocumentFormats.MAX_TEXT_PREVIEW_BYTES);
                }
            }
            case DocumentFormats.PREVIEW_OFFICE_TEXT -> {
                String text;
                try {
                    text = extractOfficeText(file, format.extension());
                } catch (IOException exception) {
                    throw new IllegalArgumentException("Không xem trước được tài liệu này: "
                            + exception.getMessage() + ". Hãy tải về để mở.");
                }
                yield (text.isBlank() ? "(Tài liệu không có phần chữ để xem trước)" : text)
                        .getBytes(StandardCharsets.UTF_8);
            }
            default -> throw new IllegalArgumentException("Định dạng ." + format.extension()
                    + " chưa hỗ trợ xem trước. Hãy tải về để mở bằng ứng dụng phù hợp.");
        };
        transfer.describe(readable.document().getOriginalName(), data.length);
        output.writeBoolean(true);
        output.writeUTF(format.preview());
        output.writeLong(data.length);
        output.write(data);
        output.flush();
        context.service().recordView(userId, readable.document());
    }


    static String extractOfficeText(Path file, String extension) throws IOException {
        StringBuilder text = new StringBuilder();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> parts = new ArrayList<>();
            if ("docx".equals(extension)) {
                ZipEntry body = zip.getEntry("word/document.xml");
                if (body != null) parts.add(body);
            } else {
                List<int[]> slides = new ArrayList<>();
                Enumeration<? extends ZipEntry> entries = zip.entries();
                int count = 0;
                while (entries.hasMoreElements() && ++count <= MAX_OFFICE_ENTRIES) {
                    Matcher matcher = SLIDE_ENTRY.matcher(entries.nextElement().getName());
                    if (matcher.matches()) {
                        try {
                            slides.add(new int[]{Integer.parseInt(matcher.group(1))});
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                slides.sort((left, right) -> Integer.compare(left[0], right[0]));
                for (int[] slide : slides) parts.add(zip.getEntry("ppt/slides/slide" + slide[0] + ".xml"));
            }
            long budget = MAX_OFFICE_XML_BYTES;
            int slideNumber = 0;
            for (ZipEntry part : parts) {
                if (text.length() >= MAX_OFFICE_TEXT_CHARS || budget <= 0) break;
                if ("pptx".equals(extension)) {
                    slideNumber++;
                    if (!text.isEmpty()) text.append('\n');
                    text.append("— Trang chiếu ").append(slideNumber).append(" —\n");
                }
                LimitedInputStream limited = new LimitedInputStream(zip.getInputStream(part), budget);
                try (limited) {
                    appendXmlText(limited, text);
                }
                budget -= limited.consumed();
            }
        }
        if (text.length() > MAX_OFFICE_TEXT_CHARS) {
            text.setLength(MAX_OFFICE_TEXT_CHARS);
            text.append("\n… (đã cắt bớt — tải về để xem đầy đủ)");
        }
        return text.toString().strip();
    }

    private static void appendXmlText(InputStream input, StringBuilder text) throws IOException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XMLStreamReader reader = null;
        try {
            reader = factory.createXMLStreamReader(input, "UTF-8");
            boolean inText = false;
            while (reader.hasNext() && text.length() < MAX_OFFICE_TEXT_CHARS) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("t".equals(name)) inText = true;
                    else if ("tab".equals(name)) text.append('\t');
                    else if ("br".equals(name)) text.append('\n');
                } else if (event == XMLStreamConstants.CHARACTERS && inText) {
                    text.append(reader.getText());
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String name = reader.getLocalName();
                    if ("t".equals(name)) inText = false;
                    else if ("p".equals(name)) text.append('\n');
                }
            }
        } catch (XMLStreamException exception) {
            if (exception.getCause() instanceof IOException io) throw io;
            throw new IllegalArgumentException("Không đọc được nội dung tài liệu để xem trước");
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                }
            }
        }
    }



    private Path storedFile(String storedName) throws IOException {
        if (storedName == null || !STORED_NAME.matcher(storedName).matches()) {
            throw new IOException("Tên lưu trữ của tài liệu không hợp lệ");
        }
        Path file = inside(context.directory(), storedName);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Tệp của tài liệu không còn trong thư mục lưu trữ của Server");
        }
        return file;
    }

    private static Path inside(Path directory, String name) {
        Path file = directory.resolve(name).normalize();
        if (!file.startsWith(directory) || !file.getParent().equals(directory)) {
            throw new SecurityException("Đường dẫn lưu tệp không hợp lệ");
        }
        return file;
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target);
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) return false;
        for (int index = 0; index < prefix.length; index++) if (data[index] != prefix[index]) return false;
        return true;
    }

    private static int indexOf(byte[] data, byte[] needle, int limit) {
        int end = Math.min(data.length - needle.length, limit);
        outer:
        for (int index = 0; index <= end; index++) {
            for (int offset = 0; offset < needle.length; offset++) {
                if (data[index + offset] != needle[offset]) continue outer;
            }
            return index;
        }
        return -1;
    }

    private static void sendError(DataOutputStream output, String message) {
        try {
            output.writeBoolean(false);
            output.writeUTF(message == null || message.isBlank() ? "Không thể xử lý tài liệu" : message);
            output.writeUTF("");
            output.flush();
        } catch (IOException ignored) {

        }
    }


    private static final class LimitedInputStream extends FilterInputStream {
        private final long limit;
        private long consumed;

        LimitedInputStream(InputStream input, long limit) {
            super(input);
            this.limit = limit;
        }

        long consumed() {
            return consumed;
        }

        @Override
        public int read() throws IOException {
            if (consumed >= limit) throw new IOException("Tài liệu quá lớn để xem trước");
            int value = super.read();
            if (value >= 0) consumed++;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (consumed >= limit) throw new IOException("Tài liệu quá lớn để xem trước");
            int count = super.read(buffer, offset, (int) Math.min(length, limit - consumed));
            if (count > 0) consumed += count;
            return count;
        }
    }
}
