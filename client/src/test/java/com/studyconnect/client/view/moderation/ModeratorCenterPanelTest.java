package com.studyconnect.client.view.moderation;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.common.dto.AccessDTO;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ModeratorCenterPanelTest {
    private final List<ModerationCommandDTO> loads = new ArrayList<>();
    private final List<Long> aiLoads = new ArrayList<>();
    private final List<Long> analyses = new ArrayList<>();

    @AfterEach
    void clear() {
        CurrentUser.clear();
    }

    private static void login(String role, String... permissions) {
        AuthResponseDTO session = new AuthResponseDTO();
        session.setToken("token");
        session.setUser(new UserDTO(5, "mod", "Kiểm duyệt", "mod@example.invalid", null, true));
        session.setAccess(new AccessDTO(5, List.of(role), List.of(permissions)));
        CurrentUser.setSession(session);
    }

    private ModeratorCenterPanel panel() {
        ModeratorCenterPanel panel = new ModeratorCenterPanel();
        panel.setActions((ModeratorCenterPanel.Actions) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ModeratorCenterPanel.Actions.class}, (proxy, method, args) -> {
                    if (method.getName().equals("loadAiReviews")) aiLoads.add(((ReportDTO) args[0]).getId());
                    else if (method.getName().equals("analyzeReport")) analyses.add(((ReportDTO) args[0]).getId());
                    else if (method.getName().startsWith("load")) loads.add((ModerationCommandDTO) args[0]);
                    return null;
                }));
        return panel;
    }

    private static ReportDTO report(String type, String status, long ownerId) {
        ReportDTO report = new ReportDTO();
        report.setId(9);
        report.setTargetType(type);
        report.setTargetId(100);
        report.setTargetTitle("Bài viết spam");
        report.setTargetOwnerId(ownerId);
        report.setTargetOwnerName("binh");
        report.setReporterName("an");
        report.setReason("SPAM");
        report.setStatus(status);
        return report;
    }

    @Test
    void buttonsFollowPermissionsAndReportState() {
        login("MODERATOR", "REPORT_VIEW", "REPORT_HANDLE", "CONTENT_MODERATE", "USER_WARN", "USER_RESTRICT",
                "MODERATION_HISTORY_VIEW");
        ModeratorCenterPanel panel = panel();
        panel.selectReportForTest(report("POST", ReportDTO.PENDING, 12));
        assertEquals(List.of("Nhận xử lý", "Ẩn nội dung & đóng", "Xóa nội dung & đóng", "Đã xử lý", "Bỏ qua",
                "Cảnh báo chủ sở hữu", "Hạn chế quyền"), panel.enabledReportButtons());

        panel.selectReportForTest(report("USER", ReportDTO.IN_REVIEW, 12));
        assertFalse(panel.enabledReportButtons().contains("Ẩn nội dung & đóng"), "tài khoản không có nội dung để ẩn");
        assertTrue(panel.enabledReportButtons().contains("Trả về hàng chờ"));

        panel.selectReportForTest(report("POST", ReportDTO.RESOLVED, 12));
        assertEquals(List.of("Mở lại", "Cảnh báo chủ sở hữu", "Hạn chế quyền"), panel.enabledReportButtons());

        panel.selectReportForTest(report("POST", ReportDTO.PENDING, 5));
        assertTrue(panel.enabledReportButtons().isEmpty(), "không tự xử lý báo cáo về mình");
    }

    @Test
    void viewOnlyModeratorCannotAct() {
        login("HELPER", "REPORT_VIEW");
        ModeratorCenterPanel panel = panel();
        panel.applyPermissions();
        panel.selectReportForTest(report("COMMENT", ReportDTO.PENDING, 12));
        assertTrue(panel.enabledReportButtons().isEmpty());
    }

    @Test
    void filtersAreSentToTheServerAndPagesAreShown() {
        login("MODERATOR", "REPORT_VIEW", "MODERATION_HISTORY_VIEW");
        ModeratorCenterPanel panel = panel();
        panel.refreshSelectedTab();
        ModerationCommandDTO first = loads.get(loads.size() - 1);
        assertNull(first.getStatus(), "mặc định là các báo cáo đang mở");
        assertEquals(0, first.getPage());
        assertEquals(30, first.getPageSize());

        ModerationPageDTO page = new ModerationPageDTO();
        page.setReports(List.of(report("POST", ReportDTO.PENDING, 12)));
        page.setPage(0);
        page.setPageSize(30);
        page.setTotal(31);
        assertDoesNotThrow(() -> panel.setReports(page));
        assertEquals(2, page.pageCount());
    }

    private static AiReviewDTO review(long id, String status) {
        AiReviewDTO review = new AiReviewDTO();
        review.setId(id);
        review.setReportId(9);
        review.setStatus(status);
        review.setCreatedAt(1_000 + id);
        review.setRequestedByName("mod");
        if (AiReviewDTO.READY.equals(status)) {
            review.setCategory("SPAM");
            review.setSeverity("HIGH");
            review.setConfidence(82);
            review.setSuggestedAction(AiReviewDTO.ACTION_HIDE);
            review.setSummary("Bài viết quảng cáo lặp lại.");
            review.setExplanation("Ba người báo cáo, nội dung có 4 liên kết.");
            review.setCoverage(AiReviewDTO.COVERAGE_FULL);
            review.setSignals(List.of("3 báo cáo cho nội dung này"));
            review.setModel("qwen-test");
        }
        return review;
    }

    @Test
    void nexoraCardAppearsOnlyWhenServerSupportsIt() {
        login("MODERATOR", "REPORT_VIEW", "REPORT_HANDLE");
        ModeratorCenterPanel panel = panel();
        panel.selectReportForTest(report("POST", ReportDTO.PENDING, 12));
        assertFalse(panel.aiCardVisible(), "Server chưa bật AI_MODERATION");
        assertTrue(aiLoads.isEmpty());

        panel.setAiAvailable(true);
        assertTrue(panel.aiCardVisible());
        assertEquals(List.of(9L), aiLoads, "Tải đề xuất của báo cáo đang chọn");
        assertFalse(panel.aiAnalyzeButton().isEnabled(), "Chờ tải xong mới cho phân tích");

        panel.showAiReviews(9, List.of());
        assertTrue(panel.aiAnalyzeButton().isEnabled());
        assertEquals("Phân tích bằng Nexora", panel.aiAnalyzeButton().getText());
        panel.aiAnalyzeButton().doClick();
        assertEquals(List.of(9L), analyses);
    }

    @Test
    void nexoraSuggestionIsShownWithSignalsAndNoAutomaticAction() {
        login("MODERATOR", "REPORT_VIEW", "REPORT_HANDLE", "CONTENT_MODERATE");
        ModeratorCenterPanel panel = panel();
        panel.setAiAvailable(true);
        panel.selectReportForTest(report("POST", ReportDTO.PENDING, 12));
        List<String> before = panel.enabledReportButtons();

        panel.showAiReview(review(1, AiReviewDTO.PENDING));
        assertFalse(panel.aiAnalyzeButton().isEnabled(), "Đang phân tích thì không yêu cầu chồng");
        assertTrue(panel.aiCardText().contains("Nexora đang đọc"), panel.aiCardText());

        panel.showAiReview(review(1, AiReviewDTO.READY));
        String text = panel.aiCardText();
        assertTrue(text.contains("Nhận định: Spam / quảng cáo"), text);
        assertTrue(text.contains("Tin cậy: 82%"), text);
        assertTrue(text.contains("Bài viết quảng cáo lặp lại."), text);
        assertTrue(text.contains("• 3 báo cáo cho nội dung này"), text);
        assertEquals("Phân tích lại", panel.aiAnalyzeButton().getText());
        assertTrue(panel.aiAnalyzeButton().isEnabled());
        assertEquals(before, panel.enabledReportButtons(), "Đề xuất không tự bấm hay khóa nút xử lý nào");
        assertTrue(analyses.isEmpty());

        AiReviewDTO other = review(2, AiReviewDTO.READY);
        other.setReportId(77);
        panel.showAiReview(other);
        assertTrue(panel.aiCardText().contains("Bài viết quảng cáo lặp lại."), "Đề xuất của báo cáo khác bị bỏ qua");
    }

    @Test
    void analyzeNeedsHandlePermissionAndAnOpenReport() {
        login("HELPER", "REPORT_VIEW");
        ModeratorCenterPanel panel = panel();
        panel.setAiAvailable(true);
        panel.selectReportForTest(report("POST", ReportDTO.PENDING, 12));
        panel.showAiReviews(9, List.of(review(1, AiReviewDTO.READY)));
        assertTrue(panel.aiCardVisible(), "Người chỉ xem vẫn đọc được đề xuất");
        assertFalse(panel.aiAnalyzeButton().isEnabled());

        CurrentUser.clear();
        login("MODERATOR", "REPORT_VIEW", "REPORT_HANDLE");
        panel.selectReportForTest(report("POST", ReportDTO.RESOLVED, 12));
        panel.showAiReviews(9, List.of(review(1, AiReviewDTO.READY)));
        assertFalse(panel.aiAnalyzeButton().isEnabled(), "Báo cáo đã đóng");
        panel.showAiError(9, "Nexora AI đang bận");
        assertEquals("Nexora AI đang bận", panel.aiCardText());
    }

    @Test
    void withoutReportViewNothingIsLoaded() {
        login("USER", "POST_CREATE");
        ModeratorCenterPanel panel = panel();
        panel.refreshSelectedTab();
        assertTrue(loads.isEmpty());
    }
}
