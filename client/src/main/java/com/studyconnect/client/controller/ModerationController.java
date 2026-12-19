package com.studyconnect.client.controller;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.ModerationClientService;
import com.studyconnect.client.view.moderation.ModeratorCenterPanel;
import com.studyconnect.client.view.moderation.RestrictionForm;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ReportDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.protocol.Permission;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Moderator Center: tải hàng chờ, xử lý báo cáo, cảnh báo/hạn chế người dùng qua Server (protocol v3). */
public class ModerationController implements ModeratorCenterPanel.Actions, AutoCloseable {
    private final Component owner;
    private final ModeratorCenterPanel view;
    private final ModerationClientService service;
    private final LongConsumer queueBadge;
    private final Consumer<ServerEvent<String>> queueListener;
    private final TCPClient tcpClient;
    private final Consumer<ServerEvent<String>> reviewListener;
    private volatile boolean closed;

    public ModerationController(Component owner, ModeratorCenterPanel view, ModerationClientService service,
                                TCPClient tcpClient, LongConsumer queueBadge) {
        this.owner = owner;
        this.view = view;
        this.service = service;
        this.tcpClient = tcpClient;
        this.queueBadge = queueBadge;
        view.setActions(this);
        queueListener = event -> {
            Long open = event.getData() == null || event.getData().isBlank()
                    ? null : JsonUtils.fromJson(event.getData(), Long.class);
            SwingUtilities.invokeLater(() -> onQueueChanged(open == null ? 0 : open));
        };
        tcpClient.addServerEventListener(ServerEventType.MODERATION_QUEUE_CHANGED, queueListener);
        reviewListener = event -> {
            AiReviewDTO review = event.getData() == null || event.getData().isBlank()
                    ? null : JsonUtils.fromJson(event.getData(), AiReviewDTO.class);
            if (review != null) SwingUtilities.invokeLater(() -> {
                if (!closed) view.showAiReview(review);
            });
        };
        tcpClient.addServerEventListener(ServerEventType.MODERATION_AI_UPDATED, reviewListener);
        view.setAiAvailable(service.aiAvailable());
    }

    /** Người dùng có được thấy Moderator Center không (Server hỗ trợ và có quyền xem/kiểm duyệt). */
    public static boolean canOpen(ModerationClientService service) {
        return service != null && service.isAvailable()
                && (CurrentUser.has(Permission.REPORT_VIEW) || CurrentUser.has(Permission.CONTENT_MODERATE));
    }

    public void onPageShown() {
        view.setAiAvailable(service.aiAvailable());
        view.applyPermissions();
        view.refreshSelectedTab();
    }

    public void onPermissionsChanged() {
        view.applyPermissions();
    }

    /** Lấy số báo cáo đang mở cho huy hiệu menu khi đăng nhập. */
    public void loadQueueCount() {
        if (!CurrentUser.has(Permission.REPORT_VIEW)) {
            queueBadge.accept(0);
            return;
        }
        ModerationCommandDTO filter = new ModerationCommandDTO();
        filter.setPageSize(1);
        background(() -> service.reports(filter), response -> {
            if (response.isSuccess() && response.getData() != null) {
                queueBadge.accept(response.getData().getTotal());
                view.setSummary(summaryText(response.getData().getTotal()));
            }
        }, error -> { });
    }

    private void onQueueChanged(long open) {
        if (closed) return;
        queueBadge.accept(open);
        view.setSummary(summaryText(open));
        if (view.isShowing() && view.selectedTab() == 0) view.refreshSelectedTab();
    }

    private static String summaryText(long open) {
        return open <= 0 ? "Không có báo cáo nào đang chờ." : open + " báo cáo đang mở";
    }

    // ===== Tải dữ liệu =====

    @Override
    public void loadReports(ModerationCommandDTO filter) {
        view.setReportsLoading();
        background(() -> service.reports(filter), response -> {
            if (!response.isSuccess()) {
                view.setReportsError(message(response));
                return;
            }
            view.setReports(response.getData());
            if (filter.getStatus() == null && response.getData() != null) {
                queueBadge.accept(response.getData().getTotal());
                view.setSummary(summaryText(response.getData().getTotal()));
            }
        }, view::setReportsError);
    }

    @Override
    public void loadRestrictions(ModerationCommandDTO filter) {
        view.setRestrictionsLoading();
        background(() -> service.restrictions(filter), response -> {
            if (response.isSuccess()) view.setRestrictions(response.getData());
            else view.setRestrictionsError(message(response));
        }, view::setRestrictionsError);
    }

    @Override
    public void loadHistory(ModerationCommandDTO filter) {
        view.setHistoryLoading();
        background(() -> service.history(filter), response -> {
            if (response.isSuccess()) view.setHistory(response.getData());
            else view.setHistoryError(message(response));
        }, view::setHistoryError);
    }

    // ===== Thao tác =====

    @Override
    public void updateReport(ReportDTO report, String operation, String contentStatus) {
        String note = null;
        if (!ModerationCommandDTO.CLAIM.equals(operation) && !ModerationCommandDTO.RELEASE.equals(operation)) {
            String question = switch (operation) {
                case ModerationCommandDTO.DISMISS -> "Bỏ qua báo cáo này (không phát hiện vi phạm)?";
                case ModerationCommandDTO.REOPEN -> "Mở lại báo cáo này?";
                default -> contentStatus == null ? "Đánh dấu báo cáo đã xử lý?"
                        : ("HIDDEN".equals(contentStatus) ? "Ẩn " : "Xóa (mềm, có thể khôi phục) ")
                        + ReportDTO.targetLabel(report.getTargetType()).toLowerCase()
                        + " này và đóng mọi báo cáo về nó? Tác giả sẽ nhận thông báo kèm lý do.";
            };
            note = JOptionPane.showInputDialog(owner, question + "\nGhi chú/lý do (không bắt buộc):",
                    "Xử lý báo cáo", JOptionPane.QUESTION_MESSAGE);
            if (note == null) return;
        }
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setReportId(report.getId());
        command.setOperation(operation);
        command.setContentStatus(contentStatus);
        command.setNote(note == null || note.isBlank() ? null : note.trim());
        run(() -> service.updateReport(command));
    }

    @Override
    public void warnOwner(ReportDTO report) {
        String name = report.getTargetOwnerName() == null ? "#" + report.getTargetOwnerId() : report.getTargetOwnerName();
        String note = JOptionPane.showInputDialog(owner, "Nội dung cảnh báo gửi tới " + name + " (bắt buộc):",
                "Cảnh báo người dùng", JOptionPane.WARNING_MESSAGE);
        if (note == null) return;
        if (note.isBlank()) {
            showError("Cần nhập nội dung cảnh báo.");
            return;
        }
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setUserId(report.getTargetOwnerId());
        command.setReportId(report.getId());
        command.setNote(note.trim());
        run(() -> service.warnUser(command));
    }

    @Override
    public void restrictOwner(ReportDTO report) {
        String name = report.getTargetOwnerName() == null ? "#" + report.getTargetOwnerId() : report.getTargetOwnerName();
        RestrictionForm.Result form = RestrictionForm.ask(owner, name, CurrentUser.has(Permission.USER_LOCK));
        if (form == null) return;
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setUserId(report.getTargetOwnerId());
        command.setReportId(report.getId());
        command.setPermission(form.permission());
        command.setDurationMinutes(form.minutes());
        command.setNote(form.reason());
        run(() -> service.restrictUser(command));
    }

    @Override
    public void liftRestriction(RestrictionDTO restriction) {
        String note = JOptionPane.showInputDialog(owner, "Gỡ hạn chế “" + RestrictionDTO.permissionLabel(
                        restriction.getPermission()) + "” của " + restriction.getUserName() + "?\nLý do gỡ (không bắt buộc):",
                "Gỡ hạn chế", JOptionPane.QUESTION_MESSAGE);
        if (note == null) return;
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setRestrictionId(restriction.getId());
        command.setNote(note.isBlank() ? null : note.trim());
        run(() -> service.liftRestriction(command));
    }

    // ===== Nexora gợi ý =====

    @Override
    public void loadAiReviews(ReportDTO report) {
        long reportId = report.getId();
        background(() -> service.reviews(reportId), response -> {
            if (response.isSuccess()) view.showAiReviews(reportId, response.getData());
            else view.showAiError(reportId, message(response));
        }, error -> view.showAiError(reportId, error));
    }

    @Override
    public void analyzeReport(ReportDTO report) {
        long reportId = report.getId();
        background(() -> service.analyze(reportId), response -> {
            if (response.isSuccess() && response.getData() != null) view.showAiReview(response.getData());
            else view.showAiError(reportId, message(response));
        }, error -> view.showAiError(reportId, error));
    }

    private void run(Callable<Response<String>> call) {
        background(call, response -> {
            if (response.isSuccess()) {
                JOptionPane.showMessageDialog(owner, response.getMessage(), "Kiểm duyệt",
                        JOptionPane.INFORMATION_MESSAGE);
            } else {
                showError(message(response));
            }
            view.refreshSelectedTab();
        }, this::showError);
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(owner, message, "Kiểm duyệt", JOptionPane.WARNING_MESSAGE);
    }

    private static String message(Response<?> response) {
        if (response == null) return "Server không phản hồi";
        return response.getMessage() == null || response.getMessage().isBlank()
                ? "Yêu cầu không thành công" : response.getMessage();
    }

    private <T> void background(Callable<Response<T>> call, Consumer<Response<T>> onResponse,
                                Consumer<String> onError) {
        new SwingWorker<Response<T>, Void>() {
            @Override
            protected Response<T> doInBackground() throws Exception {
                return call.call();
            }

            @Override
            protected void done() {
                if (closed) return;
                try {
                    Response<T> response = get();
                    if (response == null) onError.accept("Server không phản hồi");
                    else onResponse.accept(response);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    onError.accept("Không thể kết nối Server: " + cause.getMessage());
                }
            }
        }.execute();
    }

    @Override
    public void close() {
        closed = true;
        tcpClient.removeServerEventListener(ServerEventType.MODERATION_QUEUE_CHANGED, queueListener);
        tcpClient.removeServerEventListener(ServerEventType.MODERATION_AI_UPDATED, reviewListener);
    }
}
