package com.studyconnect.server.service;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.server.model.dao.DocumentDAO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Báo cáo tài liệu theo bảng cũ document_reports (V9), dùng khi database chưa áp dụng V11. */
public final class LegacyDocumentReports implements ModerationService.LegacyDocumentReports {
    private final DocumentService documentService;
    private final DocumentDAO documentDAO;

    public LegacyDocumentReports(DocumentService documentService, DocumentDAO documentDAO) {
        this.documentService = documentService;
        this.documentDAO = documentDAO;
    }

    @Override
    public void report(long reporterId, long documentId, String reason, String detail) throws SQLException {
        DocumentCommandDTO command = new DocumentCommandDTO();
        command.setDocumentId(documentId);
        command.setReason(reason);
        command.setDetail(detail);
        documentService.report(reporterId, command);
    }

    @Override
    public List<ReportDTO> list(int limit) throws SQLException {
        List<ReportDTO> rows = new ArrayList<>();
        for (DocumentDAO.AdminReportRow row : documentDAO.findReportsForAdmin(limit)) rows.add(toReport(row));
        return rows;
    }

    @Override
    public void close(long reportId, boolean dismissed, String note) throws SQLException {
        documentService.closeReport(reportId, dismissed, note);
    }

    public static ReportDTO toReport(DocumentDAO.AdminReportRow row) {
        ReportDTO report = new ReportDTO();
        report.setId(row.id());
        report.setTargetType(ReportDTO.TARGET_DOCUMENT);
        report.setTargetId(row.documentId());
        report.setTargetTitle(row.documentTitle());
        report.setTargetStatus(row.documentStatus());
        report.setReporterId(row.reporterId());
        report.setReporterName(row.reporterName());
        report.setReason(ModerationService.fromLegacyReason(row.reason()));
        report.setDetail(row.detail());
        report.setStatus("OPEN".equals(row.status()) ? ReportDTO.PENDING : row.status());
        report.setResolutionNote(row.resolutionNote());
        report.setCreatedAt(row.createdAt());
        report.setResolvedAt(row.resolvedAt());
        return report;
    }
}
