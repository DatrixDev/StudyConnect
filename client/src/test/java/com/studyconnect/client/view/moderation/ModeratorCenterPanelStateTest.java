package com.studyconnect.client.view.moderation;

import com.studyconnect.client.view.StateViews;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Hàng chờ của Moderator Center dùng khung trạng thái chung: đang tải, trống, lỗi có "Thử lại". */
class ModeratorCenterPanelStateTest {

    @Test
    void reportQueueShowsLoadingEmptyAndRetryableError() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ModeratorCenterPanel panel = new ModeratorCenterPanel();

            panel.setReportsLoading();
            StateView state = StateViews.shown(panel);
            assertNotNull(state, "Hàng chờ đang tải phải hiện khung trạng thái");
            assertEquals(StateView.Kind.LOADING, state.kind());

            ModerationPageDTO page = new ModerationPageDTO();
            page.setReports(List.of());
            panel.setReports(page);
            assertEquals(StateView.Kind.EMPTY, state.kind());
            assertEquals("Không có báo cáo nào trong mục này.", state.titleText());

            panel.setReportsError("Mất kết nối tới Server.");
            assertEquals(StateView.Kind.ERROR, state.kind());
            assertTrue(state.detailText().contains("Mất kết nối"));
            JButton retry = state.actionButton();
            assertTrue(retry.isVisible(), "Lỗi tải có nút Thử lại");

            // Chưa gắn controller nên tải lại báo "cần quyền" và không cho thử lại nữa.
            retry.doClick(0);
            assertEquals(StateView.Kind.ERROR, state.kind());
            assertTrue(state.detailText().contains("Cần quyền xem báo cáo"));
            assertFalse(state.actionButton().isVisible(), "Thiếu quyền thì không có nút Thử lại");
        });
    }
}
