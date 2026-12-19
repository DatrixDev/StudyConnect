package com.studyconnect.client.view.call;

import com.studyconnect.common.dto.CallDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CallHistoryDialogTest {
    private static final long ME = 1;
    private static final long OTHER = 2;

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
