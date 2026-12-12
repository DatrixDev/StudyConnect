
package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.network.udp.VideoTransport;
import com.studyconnect.client.service.AudioCallService;
import com.studyconnect.client.service.CallService;
import com.studyconnect.client.view.call.CallHistoryDialog;
import com.studyconnect.client.view.call.CameraCapture;
import com.studyconnect.client.view.call.IncomingCallDialog;
import com.studyconnect.client.view.call.VideoCallFrame;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Điều phối cuộc gọi thoại/video: signaling qua TCP (CALL_UPDATED), âm thanh và video qua relay UDP
 * với cổng lấy từ CallDTO. Mọi trạng thái chỉ được đọc/ghi trên EDT; việc mạng và camera chạy ở luồng khác.
 */
public class CallController implements AutoCloseable {
    /**
     * Khi kết nối TCP rớt, Server kết thúc cuộc gọi (DISCONNECTED) nhưng sự kiện đó không tới được Client.
     * ConnectionMonitor chỉ kết nối lại sau ít nhất 1 giây, nên kiểm tra mỗi 0,5 giây không bỏ sót lần rớt nào.
     */
    private static final int CONNECTION_CHECK_MILLIS = 500;
    private static final int MAX_DROPPED_END_ATTEMPTS = 5;

    private final Window parent;
    private final CallService service;
    private final TCPClient tcpClient;
    private final long currentUserId;
    private final Consumer<ServerEvent<String>> callListener = this::onCallUpdated;
    private final Timer connectionWatcher;

    private CallDTO activeCall;
    private boolean dialing;
    private boolean answering;
    private IncomingCallDialog incomingDialog;
    private VideoCallFrame callFrame;
    private CallHistoryDialog historyDialog;
    private AudioCallService audioCallService;
    private VideoTransport videoTransport;
    private CameraCapture camera;
    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private String droppedCallId;
    private int droppedEndAttempts;
    private boolean droppedEndRunning;
    private boolean closed;

    public CallController(
            Window parent,
            CallService service,
            TCPClient tcpClient,
            long currentUserId
    ) {
        this.parent = parent;
        this.service = service;
        this.tcpClient = tcpClient;
        this.currentUserId = currentUserId;

        tcpClient.addServerEventListener(
                ServerEventType.CALL_UPDATED,
                callListener
        );
        // Listener mất kết nối duy nhất của TCPClient thuộc về ConnectionMonitor nên ở đây kiểm tra định kỳ.
        connectionWatcher = new Timer(CONNECTION_CHECK_MILLIS, event -> checkConnection());
        connectionWatcher.start();
    }

    public void startAudioCall(long receiverId) {
        startCall(receiverId, "AUDIO");
    }

    public void startVideoCall(long receiverId) {
        startCall(receiverId, "VIDEO");
    }

    /** Mở cửa sổ lịch sử cuộc gọi (50 cuộc gần nhất), dữ liệu được tải ngoài EDT. */
    public void showCallHistory(Component parentComponent) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showCallHistory(parentComponent));
            return;
        }
        if (closed) return;
        if (historyDialog != null && historyDialog.isDisplayable()) {
            historyDialog.toFront();
            return;
        }

        Window owner = parentComponent == null ? parent
                : parentComponent instanceof Window window ? window
                : SwingUtilities.getWindowAncestor(parentComponent);
        CallHistoryDialog dialog = new CallHistoryDialog(owner, currentUserId);
        historyDialog = dialog;
        dialog.setVisible(true);

        new SwingWorker<Response<List<CallDTO>>, Void>() {
            @Override
            protected Response<List<CallDTO>> doInBackground() throws Exception {
                return service.getCallHistory();
            }

            @Override
            protected void done() {
                if (!dialog.isDisplayable()) return;
                try {
                    Response<List<CallDTO>> response = get();
                    if (response != null && response.isSuccess()) {
                        dialog.showCalls(response.getData());
                    } else {
                        dialog.showError(response == null ? "Server không phản hồi" : response.getMessage());
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    dialog.showError("Yêu cầu bị gián đoạn");
                } catch (ExecutionException exception) {
                    dialog.showError("Không tải được lịch sử cuộc gọi: " + errorMessage(exception.getCause()));
                }
            }
        }.execute();
    }

    private void startCall(long receiverId, String type) {
        if (closed) return;

        if (receiverId <= 0 || receiverId == currentUserId) {
            showError("Người nhận không hợp lệ");
            return;
        }

        if (activeCall != null || dialing) {
            showError("Bạn đang có cuộc gọi khác");
            return;
        }

        dialing = true;
        runRequest(
                () -> service.requestCall(receiverId, type),
                this::showError,
                () -> dialing = false
        );
    }

    private void acceptIncoming(CallDTO call) {
        if (!isActive(call)) return;
        answering = true;
        runRequest(
                () -> service.acceptCall(call.getCallId()),
                error -> {
                    // Chỉ dọn khi cuộc gọi vẫn đang đổ chuông (chưa nhận được ACCEPTED từ sự kiện).
                    if (isActive(call) && "RINGING".equals(activeCall.getStatus())) {
                        clearCall();
                        showError(error);
                    }
                },
                null
        );
    }

    private void declineIncoming(CallDTO call) {
        if (!isActive(call)) return;
        clearCall();
        sendQuietly(() -> service.rejectCall(call.getCallId()));
    }

    /** Cúp máy: dừng media và đóng cửa sổ ngay, rồi báo Server ở nền. */
    private void hangUp(CallDTO call) {
        if (!isActive(call)) return;
        clearCall();
        sendQuietly(() -> service.endCall(call.getCallId()));
    }

    private void onCallUpdated(ServerEvent<String> event) {
        if (closed || event == null
                || event.getData() == null) return;

        try {
            CallDTO call = JsonUtils.fromJson(event.getData(), CallDTO.class);

            SwingUtilities.invokeLater(() -> applyCallUpdate(call));

        } catch (RuntimeException exception) {
            System.err.println("Không thể xử lý CALL_UPDATED: " + exception.getMessage());
        }
    }

    private void applyCallUpdate(CallDTO call) {
        if (closed || call == null
                || call.getCallId() == null
                || call.getStatus() == null) return;

        boolean participant = call.getCallerId() == currentUserId || call.getCalleeId() == currentUserId;
        if (!participant) return;

        if ("RINGING".equals(call.getStatus())) {
            onRinging(call);
            return;
        }

        // Các trạng thái sau chỉ áp dụng cho cuộc gọi đang hiển thị (bỏ qua bản trùng hoặc cuộc đã cúp).
        if (!isActive(call)) return;

        switch (call.getStatus()) {
            case "ACCEPTED" -> onAccepted(call);
            case "REJECTED", "MISSED", "ENDED" -> finishCall(endMessage(call));
            default -> System.out.println("Trạng thái cuộc gọi: " + call.getStatus());
        }
    }

    private void onRinging(CallDTO call) {
        if (activeCall != null) return;

        activeCall = call;
        if (call.getCalleeId() == currentUserId) {
            showIncomingCall(call);
        } else {
            showCallWindow(call);
            callFrame.setCallStatus("Đang đổ chuông...");
        }
    }

    private void onAccepted(CallDTO call) {
        if (call.getCalleeId() == currentUserId && !answering) {
            // Đã nhận máy trên thiết bị khác của cùng tài khoản.
            clearCall();
            return;
        }

        activeCall = call;
        closeIncomingDialog();
        showCallWindow(call);
        callFrame.markConnected();
        startMedia(call);
    }

    private void finishCall(String message) {
        clearCall();
        if (message != null) {
            JOptionPane.showMessageDialog(parent, message, "Cuộc gọi", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void clearCall() {
        stopMedia();
        closeIncomingDialog();
        closeCallWindow();
        activeCall = null;
        answering = false;
        micEnabled = true;
        cameraEnabled = true;
    }

    /** Thông báo khi cuộc gọi kết thúc do đối phương hoặc Server; null nếu không cần báo. */
    private String endMessage(CallDTO call) {
        boolean outgoing = call.getCallerId() == currentUserId;
        String other = otherName(call);
        String reason = call.getEndReason() == null ? "" : call.getEndReason();

        return switch (call.getStatus()) {
            case "REJECTED" -> outgoing ? other + " đã từ chối cuộc gọi" : null;
            case "MISSED" -> outgoing ? other + " không trả lời" : "Bạn đã bỏ lỡ cuộc gọi từ " + other;
            default -> switch (reason) {
                case "CANCELLED" -> outgoing ? other + " đã kết thúc cuộc gọi" : other + " đã hủy cuộc gọi";
                case "HANGUP" -> other + " đã kết thúc cuộc gọi";
                case "DISCONNECTED" -> other + " đã mất kết nối";
                case "MEDIA_TIMEOUT" -> "Cuộc gọi kết thúc vì không nhận được âm thanh/hình ảnh trong 30 giây";
                case "ADMIN" -> "Quản trị viên đã kết thúc cuộc gọi";
                default -> "Cuộc gọi đã kết thúc";
            };
        };
    }

    private void showIncomingCall(CallDTO call) {
        closeIncomingDialog();
        incomingDialog = new IncomingCallDialog(
                parent,
                call,
                otherName(call),
                () -> acceptIncoming(call),
                () -> declineIncoming(call)
        );
        incomingDialog.setVisible(true);
        incomingDialog.toFront();
    }

    private void showCallWindow(CallDTO call) {
        if (callFrame != null) return;

        VideoCallFrame frame = new VideoCallFrame(call, otherName(call), () -> hangUp(call));
        frame.setMicListener(this::toggleMic);
        frame.setMicEnabled(micEnabled);

        if (isVideo(call)) {
            frame.setCameraListener(this::toggleCamera);
            frame.setCameraEnabled(cameraEnabled);
            camera = new CameraCapture(frame::showLocalFrame, frame::showLocalMessage);
            if (cameraEnabled) camera.start();
        }

        callFrame = frame;
        frame.setVisible(true);
    }

    private void closeIncomingDialog() {
        if (incomingDialog != null) {
            incomingDialog.dispose();
            incomingDialog = null;
        }
    }

    private void closeCallWindow() {
        if (callFrame != null) {
            callFrame.dispose();
            callFrame = null;
        }
    }

    private void toggleMic() {
        micEnabled = !micEnabled;
        if (callFrame != null) callFrame.setMicEnabled(micEnabled);
        if (audioCallService != null) audioCallService.setMicEnabled(micEnabled);
    }

    private void toggleCamera() {
        cameraEnabled = !cameraEnabled;
        if (callFrame != null) callFrame.setCameraEnabled(cameraEnabled);
        if (camera != null) {
            if (cameraEnabled) camera.start();
            else camera.stop();
        }
    }

    /** Bật âm thanh (và video) sau khi cuộc gọi được nhận; mở thiết bị và socket ở luồng nền. */
    private void startMedia(CallDTO call) {
        if (audioCallService != null || callFrame == null) return;

        VideoCallFrame frame = callFrame;
        String host = tcpClient.getServerHost();

        AudioCallService audio = new AudioCallService();
        audio.setMicEnabled(micEnabled);
        audioCallService = audio;

        VideoTransport video = null;
        if (isVideo(call)) {
            if (call.getVideoPort() > 0) {
                Supplier<BufferedImage> frames = camera == null ? null : camera::takeFrame;
                video = new VideoTransport(host, call.getVideoPort(), call.getCallId(),
                        frames, frame::showRemoteFrame);
                videoTransport = video;
            } else {
                frame.showRemoteMessage("Máy chủ chưa bật kênh video");
            }
        }

        VideoTransport startedVideo = video;
        Thread starter = new Thread(() -> {
            try {
                audio.start(host, call.getAudioPort(), call.getCallId());
                if (!audio.hasMicrophone()) frame.setMicUnavailable();
                if (!audio.hasSpeaker()) frame.showNotice("Không mở được loa");
            } catch (IOException | RuntimeException exception) {
                frame.showNotice("Không bật được âm thanh: " + errorMessage(exception));
            }

            if (startedVideo != null) {
                try {
                    startedVideo.start();
                } catch (IOException | RuntimeException exception) {
                    System.err.println("Không mở được kênh video: " + exception.getMessage());
                    frame.showRemoteMessage("Không kết nối được kênh video");
                }
            }
        }, "call-media-start");
        starter.setDaemon(true);
        starter.start();
    }

    /** Giải phóng camera, micro, loa và socket UDP; không chặn EDT. */
    private void stopMedia() {
        AudioCallService audio = audioCallService;
        VideoTransport video = videoTransport;
        CameraCapture currentCamera = camera;
        audioCallService = null;
        videoTransport = null;
        camera = null;

        if (currentCamera != null) currentCamera.close();

        if (audio != null || video != null) {
            new Thread(() -> {
                if (video != null) video.close();
                if (audio != null) audio.close();
            }, "call-media-stop").start();
        }
    }

    private void checkConnection() {
        if (closed) return;
        boolean connected = tcpClient.isConnected();
        if (activeCall != null && !connected) {
            droppedCallId = activeCall.getCallId();
            droppedEndAttempts = 0;
            finishCall("Mất kết nối đến máy chủ, cuộc gọi đã kết thúc");
            return;
        }
        if (droppedCallId != null && connected && !droppedEndRunning) endDroppedCall();
    }

    /**
     * Kết nối lại nhanh thì Server có thể chưa thấy mình offline nên vẫn giữ cuộc gọi
     * (đối phương bị treo, mình không gọi được ai). Báo END_CALL khi đã kết nối lại.
     */
    private void endDroppedCall() {
        String callId = droppedCallId;
        droppedEndRunning = true;
        new SwingWorker<Response<CallDTO>, Void>() {
            @Override
            protected Response<CallDTO> doInBackground() throws Exception {
                return service.endCall(callId);
            }

            @Override
            protected void done() {
                droppedEndRunning = false;
                if (!callId.equals(droppedCallId)) return;
                boolean delivered;
                try {
                    // Server trả lỗi (ví dụ cuộc gọi đã kết thúc) cũng là đã nhận được yêu cầu.
                    delivered = get() != null;
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    delivered = false;
                } catch (ExecutionException exception) {
                    delivered = false;
                }
                if (delivered || ++droppedEndAttempts >= MAX_DROPPED_END_ATTEMPTS) droppedCallId = null;
            }
        }.execute();
    }

    private void runRequest(CallOperation operation, Consumer<String> onFailure, Runnable onFinish) {
        if (closed) return;

        new SwingWorker<Response<CallDTO>, Void>() {
            @Override
            protected Response<CallDTO> doInBackground()
                    throws Exception {
                return operation.execute();
            }

            @Override
            protected void done() {
                if (onFinish != null) onFinish.run();
                if (closed) return;

                String error;
                try {
                    Response<CallDTO> response = get();
                    if (response != null && response.isSuccess()) {
                        applyCallUpdate(response.getData());
                        return;
                    }
                    error = response == null ? "Server không phản hồi" : response.getMessage();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    error = "Yêu cầu bị gián đoạn";
                } catch (ExecutionException exception) {
                    error = errorMessage(exception.getCause());
                }
                onFailure.accept(error);
            }
        }.execute();
    }

    /** Gửi yêu cầu không cần chờ kết quả (cúp máy, từ chối): phía Client đã dọn cuộc gọi. */
    private void sendQuietly(CallOperation operation) {
        Thread thread = new Thread(() -> {
            try {
                Response<CallDTO> response = operation.execute();
                if (response != null && !response.isSuccess()) {
                    System.err.println("Cuộc gọi: " + response.getMessage());
                }
            } catch (IOException | RuntimeException exception) {
                System.err.println("Không gửi được yêu cầu cuộc gọi: " + exception.getMessage());
            }
        }, "call-request");
        thread.setDaemon(true);
        thread.start();
    }

    private boolean isActive(CallDTO call) {
        return activeCall != null && activeCall.getCallId().equals(call.getCallId());
    }

    private boolean isVideo(CallDTO call) {
        return "VIDEO".equalsIgnoreCase(call.getType());
    }

    private String otherName(CallDTO call) {
        boolean outgoing = call.getCallerId() == currentUserId;
        String name = outgoing ? call.getCalleeName() : call.getCallerName();
        long otherId = outgoing ? call.getCalleeId() : call.getCallerId();
        return name == null || name.isBlank() ? "Người dùng #" + otherId : name;
    }

    private static String errorMessage(Throwable error) {
        if (error == null) return "Lỗi không xác định";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(
                parent,
                message,
                "Lỗi cuộc gọi",
                JOptionPane.ERROR_MESSAGE
        );
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        connectionWatcher.stop();
        tcpClient.removeServerEventListener(ServerEventType.CALL_UPDATED, callListener);

        CallDTO call = activeCall;
        boolean incomingRinging = call != null
                && "RINGING".equals(call.getStatus())
                && call.getCalleeId() == currentUserId;
        clearCall();
        if (historyDialog != null) {
            historyDialog.dispose();
            historyDialog = null;
        }

        // Báo Server ngay thay vì chờ Server tự phát hiện mất kết nối.
        if (call != null && tcpClient.isConnected()) {
            sendQuietly(incomingRinging
                    ? () -> service.rejectCall(call.getCallId())
                    : () -> service.endCall(call.getCallId()));
        }
    }

    @FunctionalInterface
    private interface CallOperation {
        Response<CallDTO> execute() throws IOException;
    }
}
