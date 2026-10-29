
package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.AudioCallService;
import com.studyconnect.client.service.CallService;
import com.studyconnect.client.view.call.IncomingCallDialog;
import com.studyconnect.client.view.call.VideoCallFrame;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

public class CallController implements AutoCloseable {

    private final Window parent;
    private final CallService service;
    private final TCPClient tcpClient;
    private final long currentUserId;
    private final Consumer<ServerEvent<String>> callListener = this::onCallUpdated;
    private CallDTO activeCall;
    private IncomingCallDialog incomingDialog;
    private VideoCallFrame callFrame;
    private AudioCallService audioCallService;
    private boolean closed;

    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private boolean sharing = false;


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
    }

    public void startAudioCall(long receiverId) {
        startCall(receiverId, "AUDIO");
    }

    public void startVideoCall(long receiverId) {
        startCall(receiverId, "VIDEO");
    }

    private void startCall(long receiverId, String type) {
        if (closed) return;

        if (receiverId <= 0 || receiverId == currentUserId) {
            showError("Người nhận không hợp lệ");
            return;
        }

        if (activeCall != null) {
            showError("Bạn đang có cuộc gọi khác");
            return;
        }

        runRequest(
                () -> service.requestCall(receiverId, type)
        );
    }

    public void acceptCall(String callId) {
        runRequest(() -> service.acceptCall(callId));
    }

    public void rejectCall(String callId) {
        runRequest(() -> service.rejectCall(callId));
    }

    public void endCall(String callId) {
        runRequest(() -> service.endCall(callId));
    }

    private void runRequest(CallOperation operation) {
        if (closed) return;

        new SwingWorker<Response<CallDTO>, Void>() {
            @Override
            protected Response<CallDTO> doInBackground()
                    throws Exception {
                return operation.execute();
            }

            @Override
            protected void done() {
                if (closed) return;

                try {
                    Response<CallDTO> response = get();

                    if (response == null || !response.isSuccess()) {
                        showError(response == null
                                ? "Server không phản hồi"
                                : response.getMessage());
                        return;
                    }

                    if (response.getData() != null) {
                        applyCallUpdate(response.getData());
                    }

                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("Yêu cầu bị gián đoạn");

                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    showError(cause == null ? exception.getMessage() : cause.getMessage());
                }
            }
        }.execute();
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
                || call.getCallId() == null) return;

        boolean participant = call.getCallerId() == currentUserId || call.getCalleeId() == currentUserId;

        if (!participant) return;
        if (activeCall != null && !activeCall.getCallId().equals(call.getCallId())) {
            return;
        }

        String status = call.getStatus();
        if (status == null) return;

        switch (status) {
            case "RINGING" -> {
                boolean isIncoming = call.getCalleeId() == currentUserId;

                if (activeCall != null && activeCall.getCallId().equals(call.getCallId())) {
                    return;
                }

                activeCall = call;
                if (isIncoming) {
                    showIncomingCall(call);
                } else {
                    showCallWindow(call);
                }
            }
            case "ACCEPTED" -> {
                activeCall = call;
                closeIncomingDialog();
                showCallWindow(call);
                if(audioCallService == null) {
                    audioCallService = new AudioCallService();
                    AudioCallService audio = audioCallService;
                    new Thread(() -> {
                        try{
                            audio.start(
                                    tcpClient.getServerHost(), 50000,call.getCallId()
                            );
                            audio.setMicEnabled(micEnabled);
                        } catch (Exception e) {
                            SwingUtilities.invokeLater(() ->
                                    showError("Không thể bật âm thanh: " + e.getMessage())
                            );
                        }
                    }, "audio-call-start").start();
                }
                callFrame.setCallStatus(
                        "VIDEO".equalsIgnoreCase(call.getType())
                                ? "Đang gọi video"
                                : "Đang gọi thoại"
                );
            }

            case "REJECTED", "ENDED" -> {
                if (activeCall == null || !activeCall.getCallId().equals(call.getCallId())) {
                    return;
                }

                stopAudio();
                closeIncomingDialog();
                closeCallWindow();
                activeCall = null;

                String message = status.equals("REJECTED")
                        ? "Cuộc gọi đã bị từ chối"
                        : "Cuộc gọi đã kết thúc";

                JOptionPane.showMessageDialog(
                        parent, message
                );
            }

            default -> System.out.println(
                    "Trạng thái cuộc gọi: " + status
            );
        }
    }

    private void showIncomingCall(CallDTO call) {
        closeIncomingDialog();
        incomingDialog = new IncomingCallDialog(parent, call, () -> acceptCall(call.getCallId()), () -> rejectCall(call.getCallId()));
        incomingDialog.setVisible(true);
    }

    private void toggleMic() {
        micEnabled = !micEnabled;
        callFrame.setMicEnabled(micEnabled);
        if(audioCallService != null) {
            audioCallService.setMicEnabled(micEnabled);
        }
    }

    private void toggleCamera() {
        cameraEnabled = !cameraEnabled;
        callFrame.setCameraEnabled(cameraEnabled);
    }

    private void toggleShare() {
        sharing = !sharing;
        callFrame.setSharing(sharing);
    }

    private void showCallWindow(CallDTO call) {
        if (callFrame != null && callFrame.isDisplayable()) {
            return;
        }

        callFrame = new VideoCallFrame(
                call,
                () -> endCall(call.getCallId())
        );

        callFrame.setMicListener(e -> toggleMic());
        callFrame.setCameraListener(e -> toggleCamera());
        callFrame.setShareListener(e -> toggleShare());

        callFrame.setVisible(true);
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

    private void showError(String message) {
        JOptionPane.showMessageDialog(
                parent,
                message,
                "Lỗi cuộc gọi",
                JOptionPane.ERROR_MESSAGE
        );
    }
    private void stopAudio() {
        AudioCallService audio = audioCallService;
        audioCallService = null;

        if (audio != null) {
            new Thread(audio::close, "audio-call-stop").start();
        }
    }
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        stopAudio();
        tcpClient.removeServerEventListener(ServerEventType.CALL_UPDATED, callListener);
        closeIncomingDialog();
        closeCallWindow();
        activeCall = null;
    }

    @FunctionalInterface
    private interface CallOperation {
        Response<CallDTO> execute() throws IOException;
    }
}
