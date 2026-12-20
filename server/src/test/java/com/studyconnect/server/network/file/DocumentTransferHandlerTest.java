package com.studyconnect.server.network.file;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.service.DocumentService;
import com.studyconnect.server.service.DocumentTestFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;


class DocumentTransferHandlerTest {
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    @TempDir
    Path root;

    private DocumentTestFixture f;
    private DocumentTransferHandler.Context context;
    private final List<DocumentService.Change> published = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        f = new DocumentTestFixture(601, 64 * 1024);
        Map<String, Long> tokens = Map.of("tok-an", f.an, "tok-binh", f.binh, "tok-dung", f.dung);
        context = new DocumentTransferHandler.Context(root.resolve("library"), token -> {
            Long user = tokens.get(token);
            if (user == null) throw new SecurityException("Phiên đăng nhập không hợp lệ");
            return user;
        }, () -> f.documents);
        context.setListener(published::add);
    }

    private record Reply(boolean ok, String message, String json, byte[] data, FileTransferServer.Transfer transfer) {
    }

    private byte[] uploadRequest(String token, DocumentCommandDTO meta, String name, byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeUTF(token);
        out.writeUTF(JsonUtils.toJson(meta));
        out.writeUTF(name);
        out.writeUTF("application/octet-stream");
        out.writeLong(content.length);
        out.write(content);
        return bytes.toByteArray();
    }

    private static byte[] idRequest(String token, long id) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeUTF(token);
        out.writeLong(id);
        return bytes.toByteArray();
    }

    private Reply run(String operation, byte[] request, boolean upload) throws IOException {
        FileTransferServer.Transfer transfer = new FileTransferServer.Transfer("127.0.0.1");
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        new DocumentTransferHandler(context, transfer).handle(operation,
                new DataInputStream(new ByteArrayInputStream(request)), new DataOutputStream(response));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(response.toByteArray()));
        boolean ok = in.readBoolean();
        String message = in.readUTF();
        if (!ok || upload) return new Reply(ok, message, in.readUTF(), null, transfer);
        byte[] data = new byte[(int) in.readLong()];
        in.readFully(data);
        return new Reply(true, message, null, data, transfer);
    }

    private DocumentDTO upload(String token, DocumentCommandDTO meta, String name, byte[] content) throws IOException {
        Reply reply = run(DocumentTransferHandler.UPLOAD, uploadRequest(token, meta, name, content), true);
        assertTrue(reply.ok(), reply.message());
        return JsonUtils.fromJson(reply.json(), DocumentDTO.class);
    }

    private List<Path> storedFiles() throws IOException {
        Path library = root.resolve("library");
        if (!Files.isDirectory(library)) return List.of();
        try (Stream<Path> files = Files.list(library)) {
            return files.toList();
        }
    }

    private static byte[] officeZip(String folder, Map<String, String> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(folder + entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void sameFileFromTheSameUserIsRejectedAndLeavesNothingOnDisk() throws Exception {
        DocumentDTO first = upload("tok-an", DocumentTestFixture.meta("Đề cương", "CTDL", DocumentDTO.PUBLIC, 0),
                "de-cuong.pdf", PDF);
        Reply again = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an",
                DocumentTestFixture.meta("Đề cương bản 2", "CTDL", DocumentDTO.PUBLIC, 0), "ban-2.pdf", PDF), true);
        assertFalse(again.ok());
        assertTrue(again.message().contains("Bạn đã chia sẻ tệp này"), again.message());
        assertTrue(again.message().contains(first.getTitle()), "Chỉ ra tài liệu cũ để sửa");
        assertEquals(1, storedFiles().size(), "Bản bị từ chối không để lại tệp trên đĩa");

        DocumentDTO other = upload("tok-dung", DocumentTestFixture.meta("Đề cương (Dũng)", "CTDL", DocumentDTO.PUBLIC, 0),
                "de-cuong.pdf", PDF);
        assertNotEquals(first.getId(), other.getId(), "Người khác tải cùng tệp vẫn được");
        assertEquals(2, storedFiles().size());
    }

    @Test
    void uploadsDownloadsAndRetriesWithoutDuplicates() throws Exception {
        DocumentCommandDTO meta = DocumentTestFixture.meta("Đề cương", "CTDL", DocumentDTO.PUBLIC, 0);
        DocumentDTO doc = upload("tok-an", meta, "../de-cuong.pdf", PDF);
        assertEquals("de-cuong.pdf", doc.getOriginalName());
        assertEquals(PDF.length, doc.getSizeBytes());
        assertEquals(DocumentFormats.KIND_PDF, doc.getFileKind());
        List<Path> files = storedFiles();
        assertEquals(1, files.size());
        assertTrue(files.get(0).getFileName().toString().matches("[0-9a-f-]{36}\\.pdf"), "Lưu bằng tên UUID");
        assertEquals(1, published.size(), "Báo TCP Server để gửi DOCUMENT_UPDATED");

        Reply retry = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an", meta, "de-cuong.pdf", PDF), true);
        assertTrue(retry.ok());
        assertEquals(doc.getId(), JsonUtils.fromJson(retry.json(), DocumentDTO.class).getId());
        assertEquals(1, storedFiles().size(), "Gửi lại: bỏ tệp vừa nhận, không tạo bản thứ hai");
        assertEquals(1, published.size());

        Reply download = run(DocumentTransferHandler.DOWNLOAD, idRequest("tok-dung", doc.getId()), false);
        assertArrayEquals(PDF, download.data());
        assertEquals("COMPLETED", download.transfer().snapshot().status());
        assertEquals(1, f.documentDAO.downloads(doc.getId()));

        Reply preview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-dung", doc.getId()), false);
        assertFalse(preview.ok());
        assertTrue(preview.message().contains("chưa hỗ trợ xem trước"), preview.message());

        Reply anonymous = run(DocumentTransferHandler.DOWNLOAD, idRequest("guess", doc.getId()), false);
        assertFalse(anonymous.ok());
        assertEquals("FAILED", anonymous.transfer().snapshot().status());
    }

    @Test
    void rejectsWrongContentForeignGroupsAndOversizeWithoutLeavingFiles() throws Exception {
        Reply fake = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an",
                DocumentTestFixture.meta("Giả PDF", "CTDL", DocumentDTO.PUBLIC, 0), "virus.pdf",
                "MZ\u0090 not a pdf".getBytes(StandardCharsets.ISO_8859_1)), true);
        assertFalse(fake.ok());
        assertTrue(fake.message().contains("không đúng định dạng .pdf"), fake.message());
        Reply binaryText = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an",
                DocumentTestFixture.meta("Nhị phân", "CTDL", DocumentDTO.PUBLIC, 0), "a.txt", new byte[]{1, 0, 2}), true);
        assertFalse(binaryText.ok());
        Reply zipAsDocx = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an",
                DocumentTestFixture.meta("Zip đổi tên", "CTDL", DocumentDTO.PUBLIC, 0), "a.docx",
                officeZip("other/", Map.of("x.txt", "x"))), true);
        assertFalse(zipAsDocx.ok(), "Gói ZIP không phải Word bị từ chối");
        Reply outsider = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-dung",
                DocumentTestFixture.meta("Lén", "CTDL", DocumentDTO.STUDY_GROUP, f.privateGroup.getId()), "a.pdf", PDF), true);
        assertFalse(outsider.ok());
        Reply oversize = run(DocumentTransferHandler.UPLOAD, uploadRequest("tok-an",
                DocumentTestFixture.meta("Lớn", "CTDL", DocumentDTO.PUBLIC, 0), "big.txt", new byte[64 * 1024 + 1]), true);
        assertFalse(oversize.ok());
        assertTrue(storedFiles().isEmpty(), "Không còn tệp .part hay tệp lưu dở");
        assertTrue(published.isEmpty());
        assertEquals(0, f.documentDAO.countDocuments());
    }

    @Test
    void previewsTextImagesAndOfficeTextOnlyForMembers() throws Exception {
        DocumentDTO text = upload("tok-binh", DocumentTestFixture.meta("Ghi chú", "CTDL", DocumentDTO.STUDY_GROUP,
                f.privateGroup.getId()), "ghi-chu.md", "# Ôn tập\nCây AVL".getBytes(StandardCharsets.UTF_8));
        Reply textPreview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-an", text.getId()), false);
        assertEquals(DocumentFormats.PREVIEW_TEXT, textPreview.message());
        assertEquals("# Ôn tập\nCây AVL", new String(textPreview.data(), StandardCharsets.UTF_8));
        Reply foreign = run(DocumentTransferHandler.PREVIEW, idRequest("tok-dung", text.getId()), false);
        assertFalse(foreign.ok());
        assertEquals("Không tìm thấy tài liệu", foreign.message(), "Đoán ID tài liệu nhóm riêng tư");
        assertFalse(run(DocumentTransferHandler.DOWNLOAD, idRequest("tok-dung", text.getId()), false).ok());

        DocumentDTO image = upload("tok-an", DocumentTestFixture.meta("Sơ đồ", "CTDL", DocumentDTO.PUBLIC, 0),
                "so-do.png", PNG);
        Reply imagePreview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-dung", image.getId()), false);
        assertEquals(DocumentFormats.PREVIEW_IMAGE, imagePreview.message());
        assertArrayEquals(PNG, imagePreview.data());

        byte[] docx = officeZip("word/", Map.of("document.xml",
                "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>Xin chào</w:t></w:r></w:p>"
                        + "<w:p><w:r><w:t>Cấu trúc &amp; giải thuật</w:t></w:r></w:p></w:body></w:document>"));
        DocumentDTO word = upload("tok-an", DocumentTestFixture.meta("Word", "CTDL", DocumentDTO.PUBLIC, 0), "bai.docx", docx);
        Reply wordPreview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-binh", word.getId()), false);
        assertEquals(DocumentFormats.PREVIEW_OFFICE_TEXT, wordPreview.message());
        assertEquals("Xin chào\nCấu trúc & giải thuật", new String(wordPreview.data(), StandardCharsets.UTF_8));

        byte[] pptx = officeZip("ppt/", Map.of("slides/slide2.xml", "<p:sld xmlns:p=\"p\" xmlns:a=\"a\"><a:p><a:r><a:t>Hai</a:t></a:r></a:p></p:sld>",
                "slides/slide1.xml", "<p:sld xmlns:p=\"p\" xmlns:a=\"a\"><a:p><a:r><a:t>Một</a:t></a:r></a:p></p:sld>"));
        DocumentDTO slides = upload("tok-an", DocumentTestFixture.meta("Slide", "CTDL", DocumentDTO.PUBLIC, 0), "s.pptx", pptx);
        Reply slidePreview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-an", slides.getId()), false);
        assertTrue(slidePreview.ok(), slidePreview.message());
        String slideText = new String(slidePreview.data(), StandardCharsets.UTF_8);
        assertTrue(slideText.indexOf("Một") < slideText.indexOf("Hai"), slideText);
        assertTrue(slideText.contains("Trang chiếu 2"));
    }

    @Test
    void officePreviewNeverResolvesExternalEntities() throws Exception {
        Path secret = root.resolve("secret.txt");
        Files.writeString(secret, "MAT-KHAU-BI-MAT");
        byte[] docx = officeZip("word/", Map.of("document.xml",
                "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY s SYSTEM \"" + secret.toUri() + "\">]>"
                        + "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>&s;</w:t></w:r></w:p></w:body></w:document>"));
        DocumentDTO word = upload("tok-an", DocumentTestFixture.meta("XXE", "CTDL", DocumentDTO.PUBLIC, 0), "x.docx", docx);
        Reply preview = run(DocumentTransferHandler.PREVIEW, idRequest("tok-an", word.getId()), false);
        String shown = preview.ok() ? new String(preview.data(), StandardCharsets.UTF_8) : preview.message();
        assertFalse(shown.contains("MAT-KHAU-BI-MAT"), shown);
    }

    @Test
    void committedUploadSurvivesLostAcknowledgement() throws Exception {
        FileTransferServer.Transfer transfer = new FileTransferServer.Transfer("127.0.0.1");
        OutputStream broken = new OutputStream() {
            @Override public void write(int value) throws IOException {
                throw new IOException("Client đã đóng kết nối");
            }
        };
        byte[] request = uploadRequest("tok-an", DocumentTestFixture.meta("Mất phản hồi", "CTDL", DocumentDTO.PUBLIC, 0),
                "mat.txt", "nội dung đã lưu".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> new DocumentTransferHandler(context, transfer).handle(
                DocumentTransferHandler.UPLOAD, new DataInputStream(new ByteArrayInputStream(request)),
                new DataOutputStream(broken)));
        assertEquals("FAILED", transfer.snapshot().status());
        assertEquals(1, f.documentDAO.countDocuments(), "Metadata đã ghi");
        assertEquals(1, published.size(), "Vẫn báo thành viên dù người tải lên mất phản hồi");
        List<Path> files = storedFiles();
        assertEquals(1, files.size(), "Tệp đã được DB tham chiếu không bị xóa khi chỉ lỗi gửi phản hồi");
        assertEquals("nội dung đã lưu", Files.readString(files.get(0)));
    }

    private static Path write(Path directory, String name, byte[] data) throws IOException {
        Path file = directory.resolve(name);
        Files.write(file, data);
        return file;
    }

    private static String rejection(Path file, String extension) {
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> DocumentTransferHandler.verifyContent(file, extension, false));
        return rejected.getMessage();
    }

    @Test
    void uploadInspectionRejectsMacrosZipBombsAndFakeExtensions() throws Exception {
        Path dir = Files.createDirectories(root.resolve("inspect"));
        Path clean = write(dir, "sach.docx", officeZip("word/", Map.of("document.xml", "<w:document/>")));
        DocumentTransferHandler.verifyContent(clean, "docx", false);

        Path macro = write(dir, "macro.docx", officeZip("word/", Map.of("document.xml", "<w:document/>",
                "vbaProject.bin", "Attribute VB_Name")));
        assertTrue(rejection(macro, "docx").contains("macro"));
        Path activeX = write(dir, "activex.xlsx", officeZip("xl/", Map.of("workbook.xml", "<workbook/>",
                "activeX/activeX1.xml", "<ax/>")));
        assertTrue(rejection(activeX, "xlsx").contains("ActiveX"));

        Path bomb = write(dir, "bomb.docx", officeZip("word/", Map.of("document.xml", "a".repeat(4 * 1024 * 1024))));
        assertTrue(rejection(bomb, "docx").contains("giải nén"));

        Path traversal = write(dir, "traversal.pptx", officeZip("ppt/", Map.of("../../evil.xml", "<x/>")));
        assertTrue(rejection(traversal, "pptx").contains("đường dẫn"));

        byte[] ole = new byte[4096];
        System.arraycopy(new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
                (byte) 0xE1}, 0, ole, 0, 8);
        Path legacy = write(dir, "cu.doc", ole.clone());
        DocumentTransferHandler.verifyContent(legacy, "doc", false);
        byte[] name = "_VBA_PROJECT".getBytes(StandardCharsets.UTF_16LE);
        System.arraycopy(name, 0, ole, 3000, name.length);
        assertTrue(rejection(write(dir, "macro.doc", ole), "doc").contains("macro"));

        Path fakePng = write(dir, "anh.png", "MZ\u0090 không phải ảnh".getBytes(StandardCharsets.UTF_8));
        assertTrue(rejection(fakePng, "png").contains(".png"));
        byte[] webp = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        DocumentTransferHandler.verifyContent(write(dir, "anh.webp", webp), "webp", false);
        assertThrows(IllegalArgumentException.class, () -> DocumentTransferHandler.verifyContent(
                write(dir, "ghi-chu.txt", new byte[]{'a', 0, 'b'}), "txt", true));
    }
}
