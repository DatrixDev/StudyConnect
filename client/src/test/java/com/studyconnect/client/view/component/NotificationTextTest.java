package com.studyconnect.client.view.component;

import com.studyconnect.common.dto.NotificationDTO;
import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import static com.studyconnect.client.view.StateViews.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationTextTest {

    @Test
    void panelUsesSharedLoadingErrorAndEmptyStates() {
        NotificationPanel panel = new NotificationPanel();
        assertEquals(StateView.Kind.LOADING, shown(panel).kind());

        panel.showError("Mất kết nối");
        StateView error = shown(panel);
        assertEquals(StateView.Kind.ERROR, error.kind());
        assertEquals("Mất kết nối", error.detailText());
        assertFalse(error.actionButton().isVisible(), "Bảng thông báo không có thao tác tải lại riêng");

        panel.setNotifications(null);
        assertTrue(panel.isLoaded());
        assertEquals(StateView.Kind.EMPTY, shown(panel).kind());
        assertEquals("Bạn chưa có thông báo nào.", shown(panel).titleText());
    }

    @Test
    void badgeHiddenWhenNothingUnreadAndCappedAtNinetyNine() {
        assertNull(NotificationBadge.badgeText(0));
        assertNull(NotificationBadge.badgeText(-3));
        assertEquals("1", NotificationBadge.badgeText(1));
        assertEquals("99", NotificationBadge.badgeText(99));
        assertEquals("99+", NotificationBadge.badgeText(100));
    }

    @Test
    void messageStartsWithActorNameAndEscapesHtml() {
        NotificationDTO notification = new NotificationDTO();
        notification.setActorId(5L);
        notification.setActorName("An <b>");
        notification.setContent("đã thích bài viết “A & B”");

        assertEquals(
                "<b>An &lt;b&gt;</b> đã thích bài viết “A &amp; B”",
                NotificationPanel.messageHtml(notification)
        );
    }

    @Test
    void moderationMessageWithoutActorShowsContentOnly() {
        NotificationDTO notification = new NotificationDTO();
        notification.setActorId(null);
        notification.setActorName("Quản trị");
        notification.setContent("Bài viết của bạn đã bị ẩn");

        assertEquals("Bài viết của bạn đã bị ẩn", NotificationPanel.messageHtml(notification));
    }
}
