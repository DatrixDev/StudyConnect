package com.studyconnect.client.view.document;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.ui.StateView;
import com.studyconnect.common.util.DocumentFormats;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.studyconnect.client.view.StateViews.shown;
import static org.junit.jupiter.api.Assertions.*;


class DocumentLibraryPanelTest {
    private final List<DocumentCommandDTO> searches = new ArrayList<>();

    @TempDir
    Path tempDir;

    private DocumentLibraryPanel panel(boolean groupMode) {
        DocumentLibraryPanel panel = new DocumentLibraryPanel(groupMode);
        panel.setActions((DocumentLibraryPanel.Actions) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{DocumentLibraryPanel.Actions.class}, (proxy, method, args) -> {
                    if ("search".equals(method.getName())) searches.add((DocumentCommandDTO) args[0]);
                    return null;
                }));
        return panel;
    }

    private static DocumentDTO document(long id, String extension, long size) {
        DocumentDTO document = new DocumentDTO();
        document.setId(id);
        document.setTitle("Tài liệu " + id);
        document.setSubject("Lập trình mạng");
        document.setExtension(extension);
        document.setOriginalName("tai-lieu-" + id + "." + extension);
        document.setFileKind(DocumentFormats.forExtension(extension).orElseThrow().kind());
        document.setSizeBytes(size);
        document.setUploaderName("An");
        document.setVisibility(DocumentDTO.PUBLIC);
        document.setStatus(DocumentDTO.ACTIVE);
        return document;
    }

    @Test
    void askNexoraShowsOnlyWhenSupportedAndForVisibleDocuments() {
        DocumentLibraryPanel library = panel(false);
        DocumentDTO hidden = document(2, "pdf", 1000);
        hidden.setStatus(DocumentDTO.HIDDEN);
        library.setDocuments(List.of(document(1, "pdf", 1000), hidden), 0);
        library.documentList().setSelectedIndex(0);
        assertFalse(library.askButton().isVisible(), "Server cũ không có Nexora v3 thì không hiện nút");

        List<DocumentDTO> asked = new ArrayList<>();
        library.setAskNexoraHandler(asked::add);
        assertTrue(library.askButton().isVisible());
        library.askButton().doClick();
        assertEquals(1, asked.size());
        assertEquals(1, asked.get(0).getId());

        library.documentList().setSelectedIndex(1);
        assertFalse(library.askButton().isVisible(), "Tài liệu bị ẩn không hỏi được");
        library.setAskNexoraHandler(null);
        library.documentList().setSelectedIndex(0);
        assertFalse(library.askButton().isVisible());
    }

    @Test
    void queriesFollowMode() {
        DocumentLibraryPanel library = panel(false);
        DocumentCommandDTO all = library.buildQuery(0);
        assertEquals(DocumentCommandDTO.SCOPE_ALL, all.getScope());
        assertEquals(0, all.getStudyGroupId());
        assertEquals(DocumentLibraryPanel.PAGE_SIZE, all.getLimit());

        DocumentLibraryPanel group = panel(true);
        group.requestRefresh();
        assertTrue(searches.isEmpty(), "Chưa có nhóm thì không gửi tìm kiếm");
        group.setStudyGroup(12);
        DocumentCommandDTO query = group.buildQuery(20);
        assertEquals(DocumentCommandDTO.SCOPE_GROUPS, query.getScope());
        assertEquals(12, query.getStudyGroupId());
        assertEquals(20, query.getOffset());
        group.setStudyGroup(0);
        assertTrue(group.getDocuments().isEmpty());
    }

    @Test
    void listAreaUsesSharedStateViewForLoadingEmptyAndError() {
        DocumentLibraryPanel library = panel(false);
        library.setLoading(0);
        assertEquals(StateView.Kind.LOADING, shown(library).kind());

        library.setError("Mất kết nối", 0);
        StateView error = shown(library);
        assertEquals(StateView.Kind.ERROR, error.kind());
        assertEquals("Mất kết nối", error.detailText());
        assertTrue(error.actionButton().isVisible());
        error.actionButton().doClick();
        assertEquals(1, searches.size(), "Thử lại gửi lại tìm kiếm");
        assertEquals(0, searches.get(0).getOffset());

        library.setDocuments(List.of(), 0);
        assertEquals(StateView.Kind.EMPTY, shown(library).kind());
        assertEquals("Chưa có tài liệu nào bạn được xem.", shown(library).titleText());
        library.setDocuments(List.of(document(1, "pdf", 1000)), 0);
        assertNull(shown(library), "Có tài liệu thì hiện danh sách");
        library.setAvailable(false);
        assertEquals(StateView.Kind.INFO, shown(library).kind());

        DocumentLibraryPanel group = panel(true);
        assertEquals(StateView.Kind.INFO, shown(group).kind(), "Chưa chọn nhóm");
        group.setStudyGroup(3);
        group.setDocuments(List.of(), 0);
        assertEquals("Nhóm chưa có tài liệu.", shown(group).titleText());
        assertEquals("Hãy tải lên tài liệu đầu tiên.", shown(group).detailText());
    }

    @Test
    void pagingReplaceAndRemoveKeepListConsistent() {
        DocumentLibraryPanel library = panel(false);
        List<DocumentDTO> page = new ArrayList<>();
        for (int i = 1; i <= DocumentLibraryPanel.PAGE_SIZE; i++) page.add(document(i, "pdf", 1000));
        library.setDocuments(page, 0);
        assertTrue(library.hasMore());
        library.setDocuments(List.of(document(21, "txt", 10), document(5, "pdf", 1000)), 20);
        assertFalse(library.hasMore());
        assertEquals(21, library.getDocuments().size(), "Tài liệu trùng giữa hai trang chỉ hiện một lần");

        DocumentDTO renamed = document(5, "pdf", 1000);
        renamed.setTitle("Đã đổi tên");
        library.replaceDocument(renamed);
        assertEquals("Đã đổi tên", library.getDocuments().get(4).getTitle());

        library.removeDocument(5);
        assertEquals(20, library.getDocuments().size());
        assertTrue(library.getDocuments().stream().noneMatch(doc -> doc.getId() == 5));
    }

    @Test
    void previewNotesAreHonestAboutSupport() {
        assertTrue(DocumentLibraryPanel.previewNoteText(document(1, "pdf", 100)).contains("chưa hỗ trợ xem trước"));
        assertTrue(DocumentLibraryPanel.previewNoteText(document(2, "xlsx", 100)).contains("chưa hỗ trợ xem trước"));
        assertTrue(DocumentLibraryPanel.previewNoteText(document(3, "docx", 100)).contains("chỉ phần chữ"));
        assertTrue(DocumentLibraryPanel.previewNoteText(document(4, "txt", 100)).contains("256"));
        assertTrue(DocumentLibraryPanel.previewNoteText(
                document(5, "png", DocumentFormats.MAX_IMAGE_PREVIEW_BYTES + 1)).contains("tải về"));
        assertFalse(document(1, "pdf", 100).isPreviewable());
        assertTrue(document(4, "md", 100).isPreviewable());

        DocumentDTO groupDoc = document(6, "pdf", 100);
        groupDoc.setVisibility(DocumentDTO.STUDY_GROUP);
        groupDoc.setStudyGroupId(3);
        groupDoc.setStudyGroupName("Giải tích A");
        assertEquals("Nhóm Giải tích A", DocumentLibraryPanel.shareLabel(groupDoc));
        assertEquals("Công khai", DocumentLibraryPanel.shareLabel(document(7, "pdf", 1)));
        assertTrue(DocumentLibraryPanel.metaText(groupDoc).contains("Người tải lên: An"));
        assertEquals("a&lt;b&gt;", DocumentLibraryPanel.escape("a<b>"));
    }

    @Test
    void textPreviewNoteMentionsTruncation() {
        DocumentDTO big = document(1, "txt", 1_000_000);
        assertNotNull(DocumentPreviewDialog.textNote(big, DocumentFormats.PREVIEW_TEXT,
                DocumentFormats.MAX_TEXT_PREVIEW_BYTES));
        assertNull(DocumentPreviewDialog.textNote(document(2, "txt", 100), DocumentFormats.PREVIEW_TEXT, 100));
        assertTrue(DocumentPreviewDialog.textNote(document(3, "pptx", 100), DocumentFormats.PREVIEW_OFFICE_TEXT, 50)
                .contains("phần chữ"));
    }

    @Test
    void editDialogValidationMatchesServerLimits() throws Exception {
        DocumentEditDialog.GroupChoice group = new DocumentEditDialog.GroupChoice(3, "Giải tích A");
        assertNull(DocumentEditDialog.validateFields("Đề cương", "", "Toán", false, null));
        assertNotNull(DocumentEditDialog.validateFields(" ", "", "Toán", false, null));
        assertNotNull(DocumentEditDialog.validateFields("Đề cương", "", "", false, null));
        assertNotNull(DocumentEditDialog.validateFields("x".repeat(DocumentFormats.MAX_TITLE_LENGTH + 1), "", "Toán",
                false, null));
        assertNotNull(DocumentEditDialog.validateFields("Đề cương", "d".repeat(DocumentFormats.MAX_DESCRIPTION_LENGTH + 1),
                "Toán", false, null));
        assertNotNull(DocumentEditDialog.validateFields("Đề cương", "", "Toán", true, null));
        assertNull(DocumentEditDialog.validateFields("Đề cương", "", "Toán", true, group));

        File ok = Files.writeString(tempDir.resolve("de-cuong.pdf"), "%PDF-1.4").toFile();
        File empty = Files.writeString(tempDir.resolve("rong.pdf"), "").toFile();
        File script = Files.writeString(tempDir.resolve("chay.exe"), "MZ").toFile();
        assertNull(DocumentEditDialog.validateFile(ok, 1024));
        assertNotNull(DocumentEditDialog.validateFile(ok, 3));
        assertNotNull(DocumentEditDialog.validateFile(empty, 1024));
        assertNotNull(DocumentEditDialog.validateFile(script, 1024));
        assertNotNull(DocumentEditDialog.validateFile(tempDir.resolve("khong-co.pdf").toFile(), 1024));
    }
}
