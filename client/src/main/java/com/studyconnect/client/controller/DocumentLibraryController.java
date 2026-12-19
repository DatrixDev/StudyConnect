package com.studyconnect.client.controller;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.DocumentClientService;
import com.studyconnect.client.service.StudyGroupClientService;
import com.studyconnect.client.view.document.DocumentEditDialog;
import com.studyconnect.client.view.document.DocumentLibraryPanel;
import com.studyconnect.client.view.document.DocumentPreviewDialog;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.DocumentEventDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;


public class DocumentLibraryController implements DocumentLibraryPanel.Actions, AutoCloseable {
    private static final int MY_GROUPS_LIMIT = 50;

    private final Window owner;
    private final DocumentLibraryPanel view;
    private final DocumentClientService service;
    private final StudyGroupClientService studyGroups;
    private final TCPClient tcpClient;
    private final Timer refreshTimer;
    private final Consumer<ServerEvent<String>> documentListener =
            event -> SwingUtilities.invokeLater(() -> onDocumentEvent(event));

    private volatile boolean closed;
    private volatile boolean cancelRequested;
    private int searchGeneration;
    private int detailGeneration;
    private StudyGroupDTO currentGroup;

    public DocumentLibraryController(Window owner, DocumentLibraryPanel view, DocumentClientService service,
                                     StudyGroupClientService studyGroups, TCPClient tcpClient) {
        this.owner = owner;
        this.view = view;
        this.service = service;
        this.studyGroups = studyGroups;
        this.tcpClient = tcpClient;
        this.refreshTimer = new Timer(500, event -> view.requestRefresh());
        this.refreshTimer.setRepeats(false);
        view.setActions(this);
        boolean available = service.isAvailable();
        view.setAvailable(available);
        view.setLimits(service.maxBytes());
        tcpClient.addServerEventListener(ServerEventType.DOCUMENT_UPDATED, documentListener);
    }


    public void onPageShown() {
        if (closed) return;
        boolean available = service.isAvailable();
        view.setAvailable(available);
        if (!available) return;
        view.setLimits(service.maxBytes());
        view.requestRefresh();
    }


    public void setStudyGroup(StudyGroupDTO group) {
        if (closed || !view.isGroupMode()) return;
        currentGroup = group != null && group.isMember() ? group : null;
        view.setStudyGroup(currentGroup == null ? 0 : currentGroup.getId());
    }



    @Override
    public void search(DocumentCommandDTO query) {
        if (!service.isAvailable()) {
            view.setAvailable(false);
            return;
        }
        int generation = ++searchGeneration;
        int offset = query.getOffset();
        view.setLoading(offset);
        background(() -> service.search(query), response -> {
            if (generation != searchGeneration) return;
            if (!ok(response)) {
                if (view.isGroupMode() && lostAccess(response)) {
                    view.setStudyGroup(0);
                    return;
                }
                view.setError(message(response), offset);
                return;
            }
            view.setDocuments(response.getData(), offset);
        }, error -> {
            if (generation == searchGeneration) view.setError("Không thể tải tài liệu: " + error, offset);
        });
    }


    @Override
    public void select(DocumentDTO document) {
        int generation = ++detailGeneration;
        background(() -> service.get(document.getId()), response -> {
            if (generation != detailGeneration) return;
            if (ok(response) && response.getData() != null) {
                view.replaceDocument(response.getData());
            } else if (lostAccess(response)) {
                view.removeDocument(document.getId());
                view.showInfo("Tài liệu không còn tồn tại hoặc bạn không còn quyền xem.");
            }
        }, error -> { });
    }

    private void onDocumentEvent(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        DocumentEventDTO change;
        try {
            change = JsonUtils.fromJson(event.getData(), DocumentEventDTO.class);
        } catch (RuntimeException exception) {
            return;
        }
        if (change == null) return;
        boolean listed = view.getDocuments().stream().anyMatch(doc -> doc.getId() == change.getDocumentId());
        if (view.isGroupMode() && !listed && change.getStudyGroupId() != view.getStudyGroupId()) return;
        if (DocumentEventDTO.DELETED.equals(change.getChange()) && listed) {
            view.removeDocument(change.getDocumentId());
            return;
        }
        refreshTimer.restart();
    }



    @Override
    public void upload() {
        if (view.isTransferring()) {
            view.showInfo("Đang có một lượt tải lên/tải về. Hãy chờ xong hoặc hủy trước.");
            return;
        }
        loadGroupChoices(choices -> {
            long fixedGroup = view.isGroupMode() ? view.getStudyGroupId() : 0;
            if (view.isGroupMode() && fixedGroup <= 0) return;
            DocumentEditDialog.Upload upload = DocumentEditDialog.showUpload(owner, service.maxBytes(), choices,
                    fixedGroup);
            if (upload != null) startUpload(upload);
        });
    }


    private void startUpload(DocumentEditDialog.Upload upload) {
        File file = upload.file();
        cancelRequested = false;
        view.startTransfer("Đang tải lên: " + file.getName());
        background(() -> service.upload(file, upload.meta(), progress()), document -> {
            view.finishTransfer("Đã tải lên \"" + document.getTitle() + "\".");
            view.requestRefresh();
        }, error -> {
            view.finishTransfer(null);
            if (cancelRequested) {
                view.showInfo("Đã hủy tải lên \"" + file.getName() + "\".");
                return;
            }
            if (view.confirm("Không thể tải lên \"" + file.getName() + "\": " + error + "\n\nThử gửi lại?")) {
                startUpload(upload);
            }
        });
    }

    @Override
    public void edit(DocumentDTO document) {
        loadGroupChoices(choices -> {
            DocumentCommandDTO command = DocumentEditDialog.showEdit(owner, document, choices);
            if (command == null) return;
            background(() -> service.update(command), response -> {
                if (!ok(response)) {
                    view.showError(message(response));
                    if (lostAccess(response)) view.removeDocument(document.getId());
                    return;
                }
                DocumentDTO updated = response.getData();
                if (updated == null) {
                    view.requestRefresh();
                } else if (view.isGroupMode() && updated.getStudyGroupId() != view.getStudyGroupId()) {
                    view.removeDocument(updated.getId());
                } else {
                    view.replaceDocument(updated);
                }
            }, error -> view.showError("Không thể lưu thông tin tài liệu: " + error));
        });
    }


    private void loadGroupChoices(Consumer<List<DocumentEditDialog.GroupChoice>> then) {
        if (view.isGroupMode()) {
            List<DocumentEditDialog.GroupChoice> choices = new ArrayList<>();
            if (currentGroup != null) choices.add(new DocumentEditDialog.GroupChoice(currentGroup.getId(), currentGroup.getName()));
            then.accept(choices);
            return;
        }
        if (studyGroups == null || !studyGroups.isAvailable()) {
            then.accept(List.of());
            return;
        }
        view.startBusy("Đang tải danh sách nhóm học tập...");
        background(() -> studyGroups.search(null, true, null, 0, MY_GROUPS_LIMIT), response -> {
            view.finishTransfer(null);
            List<DocumentEditDialog.GroupChoice> choices = new ArrayList<>();
            if (ok(response) && response.getData() != null) {
                for (StudyGroupDTO group : response.getData()) {
                    if (group.isMember()) choices.add(new DocumentEditDialog.GroupChoice(group.getId(), group.getName()));
                }
            }
            then.accept(choices);
        }, error -> {
            view.finishTransfer(null);
            then.accept(List.of());
        });
    }



    @Override
    public void preview(DocumentDTO document) {
        if (!document.isPreviewable()) {
            view.showInfo(DocumentLibraryPanel.previewNoteText(document));
            return;
        }
        if (view.isTransferring()) return;
        view.startBusy("Đang tải bản xem trước...");
        background(() -> service.preview(document.getId()), preview -> {
            view.finishTransfer(null);
            try {
                DocumentPreviewDialog.open(owner, document, preview.mode(), preview.data());
            } catch (IllegalArgumentException exception) {
                view.showInfo(exception.getMessage());
            }
        }, error -> {
            view.finishTransfer(null);
            view.showError("Không thể xem trước: " + error);
            select(document);
        });
    }

    @Override
    public void download(DocumentDTO document) {
        if (view.isTransferring()) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Lưu tài liệu");
        chooser.setSelectedFile(new File(safeName(document)));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return;
        File target = chooser.getSelectedFile();
        if (target.exists() && !view.confirm("Tệp \"" + target.getName() + "\" đã tồn tại. Ghi đè?")) return;
        Path path = target.toPath();
        cancelRequested = false;
        view.startTransfer("Đang tải về: " + document.getOriginalName());
        background(() -> {
            service.download(document.getId(), path, progress());
            return path;
        }, saved -> view.finishTransfer("Đã lưu vào " + saved), error -> {
            view.finishTransfer(null);
            if (cancelRequested) {
                view.showInfo("Đã hủy tải về. Tệp tạm đã được dọn.");
                return;
            }
            view.showError("Không thể tải về: " + error);
            select(document);
        });
    }

    private static String safeName(DocumentDTO document) {
        try {
            return DocumentFormats.sanitizeFileName(document.getOriginalName());
        } catch (IllegalArgumentException exception) {
            return "tai-lieu-" + document.getId() + (document.getExtension() == null ? "" : "." + document.getExtension());
        }
    }

    @Override
    public void cancelTransfer() {
        cancelRequested = true;
    }


    private FileTransferClient.ProgressListener progress() {
        return (transferred, total) -> {
            if (cancelRequested || closed) throw new CancellationException("Đã hủy");
            int percent = FileTransferClient.percent(transferred, total);
            SwingUtilities.invokeLater(() -> { if (!closed) view.setTransferProgress(percent); });
        };
    }



    @Override
    public void delete(DocumentDTO document) {
        if (!view.confirm("Xóa tài liệu \"" + document.getTitle() + "\"?\n"
                + "Tài liệu sẽ không còn hiển thị với ai. Quản trị viên vẫn có thể khôi phục.")) {
            return;
        }
        background(() -> service.delete(document.getId()), response -> {
            if (!ok(response)) {
                view.showError(message(response));
                if (lostAccess(response)) view.removeDocument(document.getId());
                return;
            }
            view.removeDocument(document.getId());
        }, error -> view.showError("Không thể xóa tài liệu: " + error));
    }

    @Override
    public void report(DocumentDTO document) {
        JComboBox<String> reasons = new JComboBox<>();
        List<String> codes = DocumentCommandDTO.reasons();
        for (String code : codes) reasons.addItem(DocumentCommandDTO.reasonLabel(code));
        JTextArea detail = new JTextArea(4, 30);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(4, 0, 0, 0));
        panel.add(reasons, BorderLayout.NORTH);
        JPanel detailPanel = new JPanel(new BorderLayout(0, 4));
        detailPanel.add(new JLabel("Mô tả thêm (bắt buộc khi chọn \"Khác\", tối đa 1000 ký tự):"), BorderLayout.NORTH);
        detailPanel.add(new JScrollPane(detail), BorderLayout.CENTER);
        panel.add(detailPanel, BorderLayout.CENTER);
        while (true) {
            int choice = JOptionPane.showConfirmDialog(owner, panel, "Báo cáo tài liệu \"" + document.getTitle() + "\"",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            String reason = codes.get(Math.max(0, reasons.getSelectedIndex()));
            String text = detail.getText().trim();
            String error = validateReport(reason, text);
            if (error == null) {
                sendReport(document, reason, text.isEmpty() ? null : text);
                return;
            }
            view.showError(error);
        }
    }

    static String validateReport(String reason, String detail) {
        if (!DocumentCommandDTO.reasons().contains(reason)) return "Hãy chọn lý do báo cáo";
        if (DocumentCommandDTO.REASON_OTHER.equals(reason) && (detail == null || detail.isBlank())) {
            return "Hãy mô tả vấn đề khi chọn lý do \"Khác\"";
        }
        if (detail != null && detail.length() > 1000) return "Mô tả tối đa 1000 ký tự";
        return null;
    }

    private void sendReport(DocumentDTO document, String reason, String detail) {
        background(() -> service.report(document.getId(), reason, detail), response -> {
            if (ok(response) || response.getStatusCode() == StatusCode.CONFLICT) {
                document.setReportedByMe(true);
                view.replaceDocument(document);
                view.showInfo(ok(response) ? "Đã gửi báo cáo. Quản trị viên sẽ xem xét." : message(response));
                return;
            }
            view.showError(message(response));
            if (lostAccess(response)) view.removeDocument(document.getId());
        }, error -> view.showError("Không thể gửi báo cáo: " + error));
    }



    private static boolean lostAccess(Response<?> response) {
        return response != null && (response.getStatusCode() == StatusCode.FORBIDDEN
                || response.getStatusCode() == StatusCode.NOT_FOUND);
    }

    private static boolean ok(Response<?> response) {
        return response != null && response.isSuccess();
    }

    private static String message(Response<?> response) {
        if (response == null) return "Server không trả về phản hồi";
        String text = response.getMessage();
        return text == null || text.isBlank() ? "Đã xảy ra lỗi" : text;
    }

    private <T> void background(Callable<T> task, Consumer<T> onSuccess, Consumer<String> onError) {
        if (closed) return;
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override protected void done() {
                if (closed) return;
                T result;
                try {
                    result = get();
                } catch (Exception exception) {
                    Throwable cause = exception;
                    while (cause.getCause() != null) cause = cause.getCause();
                    String text = cause.getMessage();
                    onError.accept(text == null || text.isBlank() ? cause.getClass().getSimpleName() : text);
                    return;
                }
                onSuccess.accept(result);
            }
        }.execute();
    }


    @Override
    public void close() {
        if (closed) return;
        closed = true;
        cancelRequested = true;
        refreshTimer.stop();
        tcpClient.removeServerEventListener(ServerEventType.DOCUMENT_UPDATED, documentListener);
    }
}
