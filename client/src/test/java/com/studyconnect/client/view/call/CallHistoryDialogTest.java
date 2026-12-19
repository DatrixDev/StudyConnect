package com.studyconnect.client.view.call;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.ui.StateView;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.util.List;

import static com.studyconnect.client.view.StateViews.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class CallHistoryDialogTest {
    private static final long ME = 1;
    private static final long OTHER = 2;

    @Test
    void showsSharedStateOnlyWhenThereAreNoCalls() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Cần màn hình để tạo JDialog");
        SwingUtilities.invokeAndWait(() -> {
            CallHistoryDialog dialog = new CallHistoryDialog(null, ME);
            try {
                assertEquals(StateView.Kind.LOADING, shown(dialog.getContentPane()).kind());
                dialog.showCalls(List.of());
                assertEquals(StateView.Kind.EMPTY, shown(dialog.getContentPane()).kind());
                assertEquals("Chưa có cuộc gọi nào", shown(dialog.getContentPane()).titleText());

                dialog.showError("Server không phản hồi");
                StateView error = shown(dialog.getContentPane());
                assertEquals(StateView.Kind.ERROR, error.kind());
                assertEquals("Server không phản hồi", error.detailText());
                assertFalse(error.actionButton().isVisible(), "Hộp thoại không có thao tác tải lại riêng");

                dialog.showCalls(List.of(call(ME, OTHER, "AUDIO", "MISSED")));
                assertNull(shown(dialog.getContentPane()), "Có cuộc gọi thì hiện bảng và số lượng");
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void describesTypeDirectionAndOtherParty() {
        CallDTO outgoing = call(ME, OTHER, "VIDEO", "ENDED");
        outgoing.setCallerName("Tôi");
        outgoing.setCalleeName("Lan Anh");
        assertEquals("Video · Gọi đi", CallHistoryDialog.typeText(outgoing, ME));
        assertEquals("Lan Anh", CallHistoryDialog.otherName(outgoing, ME));

        CallDTO incoming = call(OTHER, ME, "AUDIO", "ENDED");
        assertEquals("Thoại · Gọi đến", CallHistoryDialog.typeText(incoming, ME));
        assertEquals("Người dùng #2", CallHistoryDialog.otherName(incoming, ME));
    }

    @Test
    void describesStatusFromCurrentUserPointOfView() {
        assertEquals("Không trả lời", CallHistoryDialog.statusText(call(ME, OTHER, "AUDIO", "MISSED"), ME));
        assertEquals("Cuộc gọi nhỡ", CallHistoryDialog.statusText(call(OTHER, ME, "AUDIO", "MISSED"), ME));
        assertEquals("Bị từ chối", CallHistoryDialog.statusText(call(ME, OTHER, "VIDEO", "REJECTED"), ME));
        assertEquals("Đã từ chối", CallHistoryDialog.statusText(call(OTHER, ME, "VIDEO", "REJECTED"), ME));

        CallDTO cancelled = call(ME, OTHER, "VIDEO", "ENDED");
        cancelled.setEndReason("CANCELLED");
        assertEquals("Đã hủy", CallHistoryDialog.statusText(cancelled, ME));
        assertEquals("Cuộc gọi nhỡ", CallHistoryDialog.statusText(cancelled, OTHER));

        CallDTO answered = call(ME, OTHER, "VIDEO", "ENDED");
        answered.setAnsweredAt(1_000);
        answered.setEndReason("HANGUP");
        assertEquals("Đã kết thúc", CallHistoryDialog.statusText(answered, ME));
    }

    @Test
    void formatsDurationOnlyForAnsweredCalls() {
        CallDTO call = call(ME, OTHER, "AUDIO", "ENDED");
        assertEquals("—", CallHistoryDialog.durationText(call));

        call.setAnsweredAt(10_000);
        call.setEndedAt(10_000 + 75_000);
        assertEquals("01:15", CallHistoryDialog.durationText(call));

        call.setEndedAt(10_000 + 3_723_000);
        assertEquals("1:02:03", CallHistoryDialog.durationText(call));
    }

    private static CallDTO call(long callerId, long calleeId, String type, String status) {
        return new CallDTO("00000000-0000-0000-0000-000000000001", callerId, calleeId, type, status, 1_000);
    }
}
