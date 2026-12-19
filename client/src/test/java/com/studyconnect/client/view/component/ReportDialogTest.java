package com.studyconnect.client.view.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReportDialogTest {
    @Test
    void reasonsMatchTheServerRules() {
        assertNull(ReportDialog.validate("SPAM", null));
        assertNull(ReportDialog.validate("HARASSMENT", "Nhắn tin quấy rối nhiều lần"));
        assertNotNull(ReportDialog.validate("OTHER", " "), "Khác cần mô tả");
        assertNull(ReportDialog.validate("OTHER", "Nội dung sai chủ đề"));
        assertNotNull(ReportDialog.validate("WRONG_INFO", null), "mã cũ của tài liệu không còn dùng");
        assertNotNull(ReportDialog.validate("SPAM", "x".repeat(ReportDialog.MAX_DETAIL + 1)));
    }

    @Test
    void reportingNeedsAServerThatSupportsModeration() {
        ReportDialog.install(null);
        assertFalse(ReportDialog.isAvailable());
    }
}
