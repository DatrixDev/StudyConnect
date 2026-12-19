package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.NexoraClientService;
import com.studyconnect.client.view.ai.AiAsianPanel;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.io.File;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Trang Nexora AI với lịch sử lưu ở Server: tải danh sách, gửi câu hỏi (kèm tệp nếu có), nhận câu trả lời
 * qua sự kiện AI_JOB_UPDATED. Mọi lệnh mạng chạy ở luồng nền; kết quả cũ (do người dùng đã mở cuộc hội thoại
 * khác) bị bỏ qua.
 */
public class NexoraController implements AiAsianPanel.ServerActions, AutoCloseable {
    static final int PAGE_SIZE = 50;

    private final AiAsianPanel panel;
    private final NexoraClientService service;
    private final TCPClient tcpClient;
    private final Consumer<ServerEvent<String>> jobListener;
    private volatile boolean closed;
    private int listGeneration;
    private int openGeneration;
    private String query = "";
    private AiStatusDTO status;

    public NexoraController(AiAsianPanel panel, NexoraClientService service, TCPClient tcpClient) {
        this.panel = panel;
        this.service = service;
        this.tcpClient = tcpClient;
        jobListener = event -> {
            AiJobEventDTO dto = event == null || event.getData() == null ? null
                    : JsonUtils.fromJson(event.getData(), AiJobEventDTO.class);
            if (dto == null) return;
            SwingUtilities.invokeLater(() -> {
                if (closed) return;
                panel.applyJobEvent(dto);
                if (AiJobEventDTO.COMPLETED.equals(dto.getStatus()) || AiJobEventDTO.FAILED.equals(dto.getStatus())) {
                    loadStatus();
                }
            });
        };
        tcpClient.addServerEventListener(ServerEventType.AI_JOB_UPDATED, jobListener);
    }

    /** Server hỗ trợ lịch sử lưu ở Server: chuyển panel sang chế độ này và tải dữ liệu. */
    public boolean start() {
        if (!service.isAvailable()) return false;
        panel.enableServerHistory(this);
        onPageShown();
        return true;
    }

    /** Gọi mỗi lần mở trang: câu trả lời có thể đã xong trong lúc mất kết nối. */
    public void onPageShown() {
        if (closed || !panel.isServerMode()) return;
        loadStatus();
        reloadList();
        AiConversationDTO active = panel.getActiveServerConversation();
        if (active != null) open(active.getId());
    }

    void loadStatus() {
        background(service::status, response -> {
            if (response.isSuccess() && response.getData() != null) {
                status = response.getData();
                panel.showStatus(status);
            }
        }, error -> { });
    }

    private void reloadList() {
        int generation = ++listGeneration;
        String current = query;
        background(() -> service.list(current, 0, PAGE_SIZE), response -> {
            if (generation != listGeneration) return;
            if (response.isSuccess()) panel.showConversations(response.getData());
            else panel.showError(message(response, "Không thể tải lịch sử trò chuyện."));
        }, panel::showError);
    }

    @Override
    public void search(String query) {
        this.query = query == null ? "" : query;
        reloadList();
    }

    @Override
    public void open(long conversationId) {
        int generation = ++openGeneration;
        background(() -> service.get(conversationId), response -> {
            if (generation != openGeneration) return;
            if (response.isSuccess() && response.getData() != null) panel.showServerConversation(response.getData());
            else {
                panel.showError(message(response, "Không mở được cuộc trò chuyện."));
                reloadList();
            }
        }, panel::showError);
    }

    @Override
    public void rename(long conversationId, String title) {
        background(() -> service.rename(conversationId, title), response -> {
            if (response.isSuccess() && response.getData() != null) {
                AiJobEventDTO event = new AiJobEventDTO();
                event.setConversation(response.getData());
                panel.applyJobEvent(event);
                reloadList();
            } else {
                panel.showError(message(response, "Không đổi được tên cuộc trò chuyện."));
            }
        }, panel::showError);
    }

    @Override
    public void delete(long conversationId) {
        background(() -> service.delete(conversationId), response -> {
            if (response.isSuccess()) panel.conversationRemoved(conversationId);
            else panel.showError(message(response, "Không xóa được cuộc trò chuyện."));
        }, panel::showError);
    }

    @Override
    public void send(Long conversationId, String question, File file, AiAsianPanel.ContextSource source) {
        long maxBytes = status == null || status.getMaxAttachmentMb() <= 0 ? 0
                : status.getMaxAttachmentMb() * 1024L * 1024L;
        background(() -> {
            AiCommandDTO command = new AiCommandDTO();
            command.setConversationId(conversationId);
            command.setMessage(question);
            if (file != null) {
                command.setAttachmentId(service.upload(file, maxBytes));
                command.setSourceType(AiCommandDTO.SOURCE_AI_ATTACHMENT);
            } else if (source != null) {
                command.setAttachmentId(source.id());
                command.setSourceType(source.type());
            }
            return service.send(command);
        }, response -> {
            if (response.isSuccess() && response.getData() != null) {
                panel.questionAccepted(response.getData());
                loadStatus();
            } else {
                panel.questionRejected(message(response, "Nexora AI không nhận câu hỏi."));
            }
        }, panel::questionRejected);
    }

    @Override
    public void cancel(AiMessageDTO message) {
        if (message.getJobId() == null) return;
        background(() -> service.cancel(message.getJobId()), response -> {
            if (response.isSuccess() && response.getData() != null) panel.applyJobEvent(response.getData());
            else if (!response.isSuccess()) {
                panel.showError(message(response, "Không dừng được câu trả lời."));
                open(message.getConversationId());
            }
        }, panel::showError);
    }

    @Override
    public void retry(AiMessageDTO message) {
        background(() -> service.retry(message.getId()), response -> {
            if (response.isSuccess() && response.getData() != null) {
                panel.applyJobEvent(response.getData());
                loadStatus();
            } else {
                panel.showError(message(response, "Không tạo lại được câu trả lời."));
                open(message.getConversationId());
            }
        }, panel::showError);
    }

    private static String message(Response<?> response, String fallback) {
        return response.getMessage() == null || response.getMessage().isBlank() ? fallback : response.getMessage();
    }

    private <T> void background(Callable<Response<T>> call, Consumer<Response<T>> onResponse, Consumer<String> onError) {
        if (closed) return;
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
                    if (response == null) onError.accept("Server không phản hồi.");
                    else onResponse.accept(response);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    onError.accept(cause instanceof IllegalArgumentException
                            ? cause.getMessage() : "Không thể kết nối Server: " + cause.getMessage());
                }
            }
        }.execute();
    }

    List<String> allowedExtensions() {
        return status == null ? List.of() : status.getExtensions();
    }

    @Override
    public void close() {
        closed = true;
        tcpClient.removeServerEventListener(ServerEventType.AI_JOB_UPDATED, jobListener);
    }
}
