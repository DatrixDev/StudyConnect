package com.studyconnect.client.view.moderation;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.common.dto.AccessDTO;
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
                    if (method.getName().startsWith("load")) loads.add((ModerationCommandDTO) args[0]);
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

    @Test
    void withoutReportViewNothingIsLoaded() {
        login("USER", "POST_CREATE");
        ModeratorCenterPanel panel = panel();
        panel.refreshSelectedTab();
        assertTrue(loads.isEmpty());
    }
}
