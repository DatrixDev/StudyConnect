package com.studyconnect.server.service;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.DocumentEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.util.DocumentFormats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


class DocumentServiceTest {
    private DocumentTestFixture f;
    private DocumentService docs;

    @BeforeEach
    void setUp() throws Exception {
        f = new DocumentTestFixture(1, 1024 * 1024);
        docs = f.documents;
    }

    private static List<Long> ids(List<DocumentDTO> documents) {
        return documents.stream().map(DocumentDTO::getId).toList();
    }

    private List<DocumentDTO> search(long user, String scope, long groupId) throws Exception {
        return docs.search(user, DocumentCommandDTO.search(scope, groupId, null, null, null, 0, 20));
    }

    @Test
    void groupDocumentsStayInsideTheGroupAndGuessedIdsLookMissing() throws Exception {
        DocumentService.Saved published = f.upload(f.an, DocumentTestFixture.meta("Đề cương CTDL", "Cấu trúc dữ liệu",
                DocumentDTO.PUBLIC, 0), "de-cuong.pdf", 2048);
        DocumentService.Saved shared = f.upload(f.an, DocumentTestFixture.meta("Đề thi riêng", "Cấu trúc dữ liệu",
                DocumentDTO.STUDY_GROUP, f.privateGroup.getId()), "de-thi.docx", 4096);
        DocumentDTO pub = published.document();
        DocumentDTO priv = shared.document();
        assertEquals(DocumentFormats.KIND_PDF, pub.getFileKind());
        assertEquals(DocumentFormats.PREVIEW_NONE, pub.getPreviewMode(), "PDF không xem trước được, phải tải về");
        assertEquals(DocumentFormats.PREVIEW_OFFICE_TEXT, priv.getPreviewMode());
        assertEquals("Ôn thi CTDL (riêng)", priv.getStudyGroupName());

        assertTrue(published.change().broadcast(), "Tài liệu công khai: báo cho mọi Client v2");
        assertFalse(shared.change().broadcast(), "Tài liệu nhóm: chỉ thành viên nhóm");
        assertEquals(java.util.Set.of(f.an, f.binh, f.chi), shared.change().recipients());
        assertEquals(DocumentEventDTO.CREATED, shared.change().event().getChange());


        assertEquals(List.of(pub.getId()), ids(search(f.dung, DocumentCommandDTO.SCOPE_ALL, 0)));
        assertTrue(search(f.dung, DocumentCommandDTO.SCOPE_GROUPS, 0).isEmpty());
        assertThrows(NoSuchElementException.class, () -> docs.get(f.dung, priv.getId()));
        assertThrows(NoSuchElementException.class, () -> docs.requireReadable(f.dung, priv.getId()));
        assertThrows(NoSuchElementException.class, () -> search(f.dung, DocumentCommandDTO.SCOPE_ALL, f.privateGroup.getId()));
        assertThrows(SecurityException.class, () -> search(f.dung, DocumentCommandDTO.SCOPE_ALL, f.publicGroup.getId()),
                "Nhóm công khai: biết nhóm có tồn tại nhưng tài liệu chỉ dành cho thành viên");
        assertThrows(NoSuchElementException.class, () -> f.uploadToGroup(f.dung, f.privateGroup, "X", "x.pdf"));
        assertThrows(SecurityException.class, () -> f.uploadToGroup(f.dung, f.publicGroup, "X", "x.pdf"));


        assertEquals(List.of(priv.getId(), pub.getId()), ids(search(f.binh, DocumentCommandDTO.SCOPE_ALL, 0)));
        assertEquals(List.of(priv.getId()), ids(search(f.binh, DocumentCommandDTO.SCOPE_GROUPS, 0)));
        assertEquals(List.of(pub.getId()), ids(search(f.binh, DocumentCommandDTO.SCOPE_PUBLIC, 0)));
        assertEquals(List.of(priv.getId()), ids(search(f.binh, DocumentCommandDTO.SCOPE_ALL, f.privateGroup.getId())));
        assertEquals(List.of(priv.getId()), ids(docs.search(f.binh, DocumentCommandDTO.search(DocumentCommandDTO.SCOPE_ALL,
                0, null, null, DocumentFormats.KIND_WORD, 0, 20))));
        assertEquals(List.of(pub.getId()), ids(docs.search(f.binh, DocumentCommandDTO.search(DocumentCommandDTO.SCOPE_ALL,
                0, "cương", "cấu trúc", null, 0, 20))));
        assertEquals(1, docs.search(f.binh, DocumentCommandDTO.search(null, 0, null, null, null, 1, 1)).size(),
                "Phân trang theo offset/limit");
        assertThrows(IllegalArgumentException.class, () -> docs.search(f.binh,
                DocumentCommandDTO.search("EVERYTHING", 0, null, null, null, 0, 20)));
        assertThrows(IllegalArgumentException.class, () -> docs.search(f.binh,
                DocumentCommandDTO.search(null, 0, null, null, "EXE", 0, 20)));
    }

    @Test
    void removalRevokesAccessAndRetriesDoNotDuplicate() throws Exception {
        DocumentCommandDTO meta = DocumentTestFixture.meta("Bài giảng tuần 3", "CTDL", DocumentDTO.STUDY_GROUP,
                f.privateGroup.getId());
        DocumentService.UploadPlan plan = docs.prepareUpload(f.binh, meta, "tuan3.pptx", 5000);
        DocumentService.Saved first = docs.saveUpload(plan, UUID.randomUUID() + ".pptx", "0".repeat(64));
        DocumentService.Saved retry = docs.saveUpload(docs.prepareUpload(f.binh, meta, "tuan3.pptx", 5000),
                UUID.randomUUID() + ".pptx", "0".repeat(64));
        assertTrue(first.created());
        assertFalse(retry.created(), "Gửi lại cùng mã yêu cầu không tạo bản thứ hai");
        assertEquals(first.document().getId(), retry.document().getId());
        assertEquals(first.storedName(), retry.storedName(), "Trả về tệp của bản đã lưu để bỏ tệp vừa nhận");
        assertNull(retry.change(), "Không phát sự kiện lần hai");
        assertEquals(1, search(f.binh, DocumentCommandDTO.SCOPE_MINE, 0).size());

        DocumentService.UploadPlan pending = docs.prepareUpload(f.binh, DocumentTestFixture.meta("Đang tải",
                "CTDL", DocumentDTO.STUDY_GROUP, f.privateGroup.getId()), "dang-tai.txt", 10);
        f.groups.removeMember(f.an, GroupCommandDTO.forUser(f.privateGroup.getChatGroupId(), f.binh));
        long id = first.document().getId();
        assertThrows(NoSuchElementException.class, () -> docs.get(f.binh, id), "Bị xóa khỏi nhóm: mất quyền ngay");
        assertThrows(NoSuchElementException.class, () -> docs.requireReadable(f.binh, id));
        assertTrue(search(f.binh, DocumentCommandDTO.SCOPE_ALL, 0).isEmpty());
        assertThrows(NoSuchElementException.class, () -> docs.saveUpload(pending, UUID.randomUUID() + ".txt",
                "0".repeat(64)), "Quyền được kiểm lại sau khi nhận tệp, trước khi ghi DB");
        assertEquals(1, f.documentDAO.countDocuments());
        assertNotNull(docs.get(f.chi, id), "Thành viên còn lại vẫn xem được");
    }

    @Test
    void editDeleteReportAndModerationFollowRoles() throws Exception {
        DocumentDTO doc = f.uploadToGroup(f.binh, f.privateGroup, "Tóm tắt chương 2", "chuong2.md");
        DocumentDTO ownerDoc = f.uploadToGroup(f.an, f.privateGroup, "Đáp án", "dap-an.txt");
        DocumentDTO asChi = docs.get(f.chi, doc.getId());
        assertFalse(asChi.isCanEdit(), "Quản trị viên nhóm không sửa metadata của người khác");
        assertTrue(asChi.isCanDelete(), "Quản trị viên nhóm được gỡ tài liệu trong nhóm");
        assertTrue(docs.get(f.binh, doc.getId()).isCanEdit());
        assertFalse(docs.get(f.binh, ownerDoc.getId()).isCanDelete(), "Thành viên thường không xóa tài liệu người khác");
        assertThrows(SecurityException.class, () -> docs.delete(f.binh, ownerDoc.getId()));

        DocumentCommandDTO edit = DocumentTestFixture.meta("Tóm tắt chương 2 (bản sửa)", "Cấu trúc dữ liệu",
                DocumentDTO.PUBLIC, 0);
        edit.setDocumentId(doc.getId());
        assertThrows(SecurityException.class, () -> docs.update(f.chi, edit));
        DocumentService.Updated updated = docs.update(f.binh, edit);
        assertEquals("Tóm tắt chương 2 (bản sửa)", updated.document().getTitle());
        assertTrue(updated.change().broadcast(), "Chuyển sang công khai: báo mọi Client");
        assertTrue(updated.change().recipients().contains(f.chi), "Thành viên nhóm cũ cũng làm mới danh sách");
        assertNotNull(docs.get(f.dung, doc.getId()), "Đã công khai: người ngoài xem được");
        DocumentCommandDTO toForeignGroup = DocumentTestFixture.meta("X", "Y", DocumentDTO.STUDY_GROUP,
                f.publicGroup.getId());
        toForeignGroup.setDocumentId(doc.getId());
        assertThrows(SecurityException.class, () -> docs.update(f.binh, toForeignGroup),
                "Không chuyển tài liệu vào nhóm mình không tham gia");

        assertThrows(IllegalArgumentException.class, () -> docs.report(f.dung,
                DocumentCommandDTO.report(doc.getId(), DocumentCommandDTO.REASON_OTHER, " ")));
        docs.report(f.dung, DocumentCommandDTO.report(doc.getId(), DocumentCommandDTO.REASON_WRONG_INFO, "Sai môn"));
        assertThrows(IllegalStateException.class, () -> docs.report(f.dung,
                DocumentCommandDTO.report(doc.getId(), DocumentCommandDTO.REASON_SPAM, null)));
        assertThrows(IllegalArgumentException.class, () -> docs.report(f.binh,
                DocumentCommandDTO.report(doc.getId(), DocumentCommandDTO.REASON_SPAM, null)));
        assertTrue(docs.get(f.dung, doc.getId()).isReportedByMe());
        assertEquals(1, f.documentDAO.countOpenReports());

        docs.moderate(doc.getId(), DocumentDTO.HIDDEN, null);
        assertEquals(0, f.documentDAO.countOpenReports(), "Ẩn tài liệu đóng các báo cáo đang mở");
        assertThrows(NoSuchElementException.class, () -> docs.get(f.dung, doc.getId()));
        DocumentDTO hiddenForUploader = docs.get(f.binh, doc.getId());
        assertFalse(hiddenForUploader.isCanEdit(), "Đang bị ẩn: không sửa được");
        assertThrows(IllegalStateException.class, () -> docs.update(f.binh, edit));
        assertEquals(List.of(doc.getId()), ids(search(f.binh, DocumentCommandDTO.SCOPE_MINE, 0)));
        assertFalse(ids(search(f.binh, DocumentCommandDTO.SCOPE_ALL, 0)).contains(doc.getId()));
        assertThrows(IllegalStateException.class, () -> docs.moderate(doc.getId(), DocumentDTO.HIDDEN, null));
        docs.moderate(doc.getId(), DocumentDTO.ACTIVE, null);
        assertNotNull(docs.get(f.dung, doc.getId()), "Khôi phục: hiển thị lại");

        DocumentService.Change deleted = docs.delete(f.binh, doc.getId());
        assertEquals(DocumentEventDTO.DELETED, deleted.event().getChange());
        assertEquals(DocumentDTO.DELETED, f.documentDAO.status(doc.getId()), "Xóa mềm: dòng vẫn còn");
        assertThrows(NoSuchElementException.class, () -> docs.get(f.binh, doc.getId()));
        assertThrows(NoSuchElementException.class, () -> docs.delete(f.binh, doc.getId()));
        docs.delete(f.chi, ownerDoc.getId());
        assertThrows(NoSuchElementException.class, () -> docs.get(f.an, ownerDoc.getId()));
    }

    @Test
    void validatesMetadataFileNamesAndSizeBeforeReceivingBytes() throws Exception {
        DocumentCommandDTO ok = DocumentTestFixture.meta("Tài liệu", "Toán", DocumentDTO.PUBLIC, 0);
        assertEquals("passwd.pdf", docs.prepareUpload(f.an, ok, "../../etc/passwd.pdf", 10).originalName());
        assertEquals("bai tap.docx", docs.prepareUpload(f.an, ok, "C:\\Users\\x\\bai\u0000 tap.docx", 10).originalName());
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "virus.exe", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "khong-duoi", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "CON.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, ".pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "a.pdf", 0));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "a.pdf", 1024 * 1024 + 1));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, ok, "x".repeat(300) + ".pdf", 10));

        DocumentCommandDTO badRequest = DocumentTestFixture.meta("Tài liệu", "Toán", DocumentDTO.PUBLIC, 0);
        badRequest.setRequestId("1");
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an, badRequest, "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta(" ", "Toán", DocumentDTO.PUBLIC, 0), "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta("A", " ", DocumentDTO.PUBLIC, 0), "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta("t".repeat(201), "Toán", DocumentDTO.PUBLIC, 0), "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta("A", "Toán", DocumentDTO.PUBLIC, f.publicGroup.getId()), "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta("A", "Toán", DocumentDTO.STUDY_GROUP, 0), "a.pdf", 10));
        assertThrows(IllegalArgumentException.class, () -> docs.prepareUpload(f.an,
                DocumentTestFixture.meta("A", "Toán", "FRIENDS", 0), "a.pdf", 10));
    }
}
