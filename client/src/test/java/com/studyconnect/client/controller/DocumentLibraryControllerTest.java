package com.studyconnect.client.controller;

import com.studyconnect.common.dto.DocumentCommandDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;


class DocumentLibraryControllerTest {
    @Test
    void reportValidation() {
        assertNull(DocumentLibraryController.validateReport(DocumentCommandDTO.REASON_SPAM, ""));
        assertNull(DocumentLibraryController.validateReport(DocumentCommandDTO.REASON_OTHER, "Sai chương"));
        assertNotNull(DocumentLibraryController.validateReport(DocumentCommandDTO.REASON_OTHER, " "));
        assertNotNull(DocumentLibraryController.validateReport("UNKNOWN", "x"));
        assertNotNull(DocumentLibraryController.validateReport(DocumentCommandDTO.REASON_COPYRIGHT, "x".repeat(1001)));
    }
}
