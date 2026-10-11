package com.studyconnect.client.controller;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallDecisionDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.Component;
import java.util.function.Consumer;

/** Desktop call signaling controller. Media capture/transport is not included. */
public class CallController implements AutoCloseable {
    private final Component parent;
    private final TCPClient client;
    private final long currentUserId;
    private final Consumer<ServerEvent<String>> listener = this::onCallEvent;
    private volatile String activeCallId;
    private volatile boolean closed;

    public CallController(Component parent, TCPClient client, long currentUserId) {
        this.parent = parent;
        this.client = client;
        this.currentUserId = currentUserId;
        client.addServerEventListener(ServerEventType.CALL_UPDATED, listener);
    }

    public void start(long recipientId, boolean video) {
        if (closed || recipientId <= 0 || recipientId == currentUserId) return;
        if (activeCallId != null) {
            message("Bạn đang có cuộc gọi khác."); return;
        }
        submit(ActionType.REQUEST_CALL,
                new CallRequestDTO(recipientId, video ? "VIDEO" : "AUDIO"),
                call -> activeCallId = call.getCallId());
    }

    private void onCallEvent(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            CallDTO call = JsonUtils.fromJson(event.getData(), CallDTO.class);
            if (call == null || (call.getCallerId() != currentUserId && call.getCalleeId() != currentUserId))
                return;
            SwingUtilities.invokeLater(() -> showCall(call));
        } catch (RuntimeException e) {
            System.err.println("CALL_UPDATED không hợp lệ: " + e.getMessage());
        }
    }

    private void showCall(CallDTO call) {
        if (closed) return;
        String state = call.getStatus();
        if ("RINGING".equals(state) && call.getCalleeId() == currentUserId) {
            if (activeCallId != null && !activeCallId.equals(call.getCallId())) return;
            activeCallId = call.getCallId();
            int answer = JOptionPane.showConfirmDialog(parent,
                    "Cuộc gọi " + ("VIDEO".equals(call.getType()) ? "video" : "thoại")
                            + " từ tài khoản #" + call.getCallerId() + ". Nhận cuộc gọi?",
                    "Cuộc gọi đến", JOptionPane.YES_NO_OPTION);
            submit(answer == JOptionPane.YES_OPTION ? ActionType.ACCEPT_CALL : ActionType.REJECT_CALL,
                    new CallDecisionDTO(call.getCallId()), ignored -> {});
        } else if ("RINGING".equals(state)) {
            activeCallId = call.getCallId();
            message("Đang đổ chuông. Để kết thúc, dùng nút gọi lần nữa.");
        } else if ("ACTIVE".equals(state)) {
            activeCallId = call.getCallId();
            message("Đã kết nối tín hiệu cuộc gọi. Chưa có truyền âm thanh/video.\n"
                    + "Nhấn nút gọi lần nữa để kết thúc.");
        } else if ("REJECTED".equals(state) || "ENDED".equals(state)) {
            activeCallId = null;
            message("REJECTED".equals(state) ? "Cuộc gọi đã bị từ chối." : "Cuộc gọi đã kết thúc.");
        }
    }

    public void startOrEnd(long recipientId, boolean video) {
        String callId = activeCallId;
        if (callId != null) {
            submit(ActionType.END_CALL, new CallDecisionDTO(callId), ignored -> activeCallId = null);
        } else start(recipientId, video);
    }

    private void submit(ActionType action, Object payload, Consumer<CallDTO> success) {
        new SwingWorker<Response<String>, Void>() {
            @Override protected Response<String> doInBackground() throws Exception {
                return client.sendRequest(new Request<>(action, CurrentUser.getToken(), JsonUtils.toJson(payload)));
            }
            @Override protected void done() {
                if (closed) return;
                try {
                    Response<String> result = get();
                    if (result == null || !result.isSuccess()) {
                        message(result == null ? "Không nhận được phản hồi." : result.getMessage());
                        if (action == ActionType.REQUEST_CALL) activeCallId = null;
                        return;
                    }
                    CallDTO call = JsonUtils.fromJson(result.getData(), CallDTO.class);
                    if (call != null) success.accept(call);
                } catch (Exception error) {
                    message("Không thể thực hiện cuộc gọi: " + error.getMessage());
                }
            }
        }.execute();
    }

    private void message(String text) {
        if (!closed) JOptionPane.showMessageDialog(parent, text, "StudyConnect Call", JOptionPane.INFORMATION_MESSAGE);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        client.removeServerEventListener(ServerEventType.CALL_UPDATED, listener);
    }
}
