package com.studyconnect.client.controller;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.network.udp.GroupAudioSession;
import com.studyconnect.client.network.udp.GroupVideoSession;
import com.studyconnect.client.service.CallService;
import com.studyconnect.client.view.call.CameraCapture;
import com.studyconnect.client.view.call.GroupCallFrame;
import com.studyconnect.client.view.call.IncomingGroupCallDialog;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;


public class GroupCallController implements AutoCloseable {
    private static final int SPEAKER_REFRESH_MILLIS = 300;
    private static final int CONNECTION_CHECK_MILLIS = 500;

    private final Window parent;
    private final CallService service;
    private final TCPClient tcpClient;
    private final long currentUserId;
    private final String currentUserName;
    private final BooleanSupplier otherCallBusy;
    private final Consumer<ServerEvent<String>> updateListener = this::onGroupCallUpdated;
    private final Consumer<ServerEvent<String>> removedListener = this::onGroupRemoved;
    private final Map<String, IncomingGroupCallDialog> invitations = new HashMap<>();
    private final Set<String> declined = new HashSet<>();
    private final Timer speakerTimer;
    private final Timer connectionWatcher;

    private Consumer<GroupCallDTO> callStateListener;
    private GroupCallDTO activeCall;
    private boolean requesting;
    private GroupCallFrame frame;
    private GroupAudioSession audio;
    private GroupVideoSession video;
    private CameraCapture camera;
    private boolean micEnabled = true;
    private boolean cameraEnabled = true;
    private String droppedCallId;
    private boolean closed;

    public GroupCallController(Window parent, CallService service, TCPClient tcpClient, long currentUserId,
                               String currentUserName, BooleanSupplier otherCallBusy) {
        this.parent = parent;
        this.service = service;
        this.tcpClient = tcpClient;
        this.currentUserId = currentUserId;
        this.currentUserName = currentUserName;
        this.otherCallBusy = otherCallBusy == null ? () -> false : otherCallBusy;
        tcpClient.addServerEventListener(ServerEventType.GROUP_CALL_UPDATED, updateListener);
        tcpClient.addServerEventListener(ServerEventType.GROUP_REMOVED, removedListener);
        speakerTimer = new Timer(SPEAKER_REFRESH_MILLIS, event -> refreshSpeakers());
        connectionWatcher = new Timer(CONNECTION_CHECK_MILLIS, event -> checkConnection());
        connectionWatcher.start();
    }

    
    public void setCallStateListener(Consumer<GroupCallDTO> listener) {
        callStateListener = listener;
    }

    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_GROUP_CALL);
    }

    public int maxParticipants() {
        int value = tcpClient.getServerInfo().getMaxGroupCallParticipants();
        return value > 0 ? value : 6;
    }

    public boolean isBusy() {
        return activeCall != null || requesting;
    }

    
    public void startCall(long groupId, String type, boolean canEndForAll) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> startCall(groupId, type, canEndForAll));
            return;
        }
        if (closed) return;
        if (!isAvailable()) {
            showError("Server chưa hỗ trợ cuộc gọi nhóm. Cần cập nhật Server và Client lên cùng phiên bản.");
            return;
        }
        if (groupId <= 0) return;
        if (isBusy() || otherCallBusy.getAsBoolean()) {
            showError("Bạn đang có cuộc gọi khác");
            return;
        }
        requesting = true;
        request(() -> service.startGroupCall(groupId, type), call -> onJoined(call, canEndForAll));
    }

    public void joinCall(String callId, boolean canEndForAll) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> joinCall(callId, canEndForAll));
            return;
        }
        if (closed || callId == null) return;
        if (activeCall != null && callId.equals(activeCall.getCallId())) {
            if (frame != null) frame.toFront();
            return;
        }
        if (isBusy() || otherCallBusy.getAsBoolean()) {
            showError("Bạn đang có cuộc gọi khác");
            return;
        }
        closeInvitation(callId);
        requesting = true;
        request(() -> service.joinGroupCall(callId), call -> onJoined(call, canEndForAll));
    }

    private void request(Callable<Response<GroupCallDTO>> operation, Consumer<GroupCallDTO> onSuccess) {
        new SwingWorker<Response<GroupCallDTO>, Void>() {
            @Override
            protected Response<GroupCallDTO> doInBackground() throws Exception {
                return operation.call();
            }

            @Override
            protected void done() {
                requesting = false;
                if (closed) return;
                try {
                    Response<GroupCallDTO> response = get();
                    if (response != null && response.isSuccess() && response.getData() != null) {
                        onSuccess.accept(response.getData());
                    } else {
                        showError(response == null ? "Server không phản hồi" : response.getMessage());
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    showError("Không kết nối được cuộc gọi nhóm: " + message(exception.getCause()));
                }
            }
        }.execute();
    }

    private void onJoined(GroupCallDTO call, boolean canEndForAll) {
        if (call.getMediaToken() == 0 || !call.isActive()) {
            showError("Server không cấp quyền media cho cuộc gọi này");
            return;
        }
        activeCall = call;
        micEnabled = true;
        cameraEnabled = true;
        boolean canEnd = canEndForAll || call.getStartedBy() == currentUserId;
        GroupCallFrame callFrame = new GroupCallFrame(call, currentUserId, currentUserName, canEnd, this::leaveActive);
        callFrame.setMicListener(this::toggleMic);
        callFrame.setCameraListener(this::toggleCamera);
        callFrame.setEndForAllListener(this::endForAll);
        frame = callFrame;
        callFrame.setVisible(true);
        callFrame.markConnected();
        startMedia(call, callFrame);
        speakerTimer.start();
        notifyState(call);
    }

    private void startMedia(GroupCallDTO call, GroupCallFrame callFrame) {
        String host = tcpClient.getServerHost();
        int maxSenders = Math.max(1, call.getMaxParticipants() - 1);
        GroupAudioSession audioSession = new GroupAudioSession(host, call.getAudioPort(), call.getMediaToken(),
                currentUserId, maxSenders, call.getMediaKey());
        audio = audioSession;
        GroupVideoSession videoSession = null;
        if (call.isVideo()) {
            if (call.getVideoPort() > 0) {
                CameraCapture capture = new CameraCapture(callFrame::showLocalFrame, callFrame::showLocalMessage);
                camera = capture;
                capture.start();
                callFrame.showLocalMessage("Đang mở camera...");

                videoSession = new GroupVideoSession(host, call.getVideoPort(), call.getMediaToken(), currentUserId,
                        maxSenders, capture::takeFrame, callFrame::showRemoteFrame, call.getMediaKey());
                video = videoSession;
            } else {
                callFrame.showNotice("Máy chủ chưa bật kênh video");
            }
        }
        GroupVideoSession startedVideo = videoSession;
        Thread starter = new Thread(() -> {
            try {
                audioSession.start();
                if (!audioSession.hasMicrophone()) callFrame.setMicUnavailable();
                if (!audioSession.hasSpeaker()) callFrame.showNotice("Không mở được loa");
            } catch (IOException | RuntimeException exception) {
                callFrame.showNotice("Không bật được âm thanh: " + message(exception));
            }
            if (startedVideo != null) {
                try {
                    startedVideo.start();
                } catch (IOException | RuntimeException exception) {
                    callFrame.showNotice("Không kết nối được kênh video: " + message(exception));
                }
            }
        }, "group-call-media-start");
        starter.setDaemon(true);
        starter.start();
    }

    private void toggleMic() {
        if (activeCall == null) return;
        micEnabled = !micEnabled;
        if (audio != null) audio.setMicEnabled(micEnabled);
        if (frame != null) frame.setMicEnabled(micEnabled);
        sendMediaState();
    }

    private void toggleCamera() {
        if (activeCall == null) return;
        cameraEnabled = !cameraEnabled;
        if (camera != null) {
            if (cameraEnabled) camera.start();
            else camera.stop();
        }
        if (video != null) video.setSendingEnabled(cameraEnabled);
        if (frame != null) frame.setCameraEnabled(cameraEnabled);
        sendMediaState();
    }

    private void sendMediaState() {
        String callId = activeCall.getCallId();
        boolean mic = micEnabled;
        boolean cam = cameraEnabled;
        quietly(() -> service.setGroupCallMedia(callId, mic, cam));
    }

    
    private void leaveActive() {
        GroupCallDTO call = activeCall;
        if (call == null) return;
        finishLocally(null);
        quietly(() -> service.leaveGroupCall(call.getCallId()));
    }

    private void endForAll() {
        GroupCallDTO call = activeCall;
        if (call == null) return;
        if (frame != null) frame.setBusy(true);
        new SwingWorker<Response<GroupCallDTO>, Void>() {
            @Override
            protected Response<GroupCallDTO> doInBackground() throws Exception {
                return service.endGroupCall(call.getCallId());
            }

            @Override
            protected void done() {
                if (frame != null) frame.setBusy(false);
                try {
                    Response<GroupCallDTO> response = get();
                    if (response != null && response.isSuccess()) {
                        if (activeCall != null && call.getCallId().equals(activeCall.getCallId())) finishLocally(null);
                    } else if (frame != null) {
                        frame.showNotice(response == null ? "Server không phản hồi" : response.getMessage());
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    if (frame != null) frame.showNotice("Không kết thúc được cuộc gọi: " + message(exception.getCause()));
                }
            }
        }.execute();
    }

    private void onGroupCallUpdated(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            GroupCallDTO call = JsonUtils.fromJson(event.getData(), GroupCallDTO.class);
            if (call != null && call.getCallId() != null) SwingUtilities.invokeLater(() -> applyUpdate(call));
        } catch (RuntimeException exception) {
            System.err.println("GROUP_CALL_UPDATED không hợp lệ: " + exception.getMessage());
        }
    }

    void applyUpdate(GroupCallDTO call) {
        if (closed) return;
        notifyState(call);
        GroupCallParticipantDTO me = call.participant(currentUserId);
        if (activeCall != null && call.getCallId().equals(activeCall.getCallId())) {
            if (!call.isActive()) {
                finishLocally(endMessage(call));
                return;
            }
            if (me == null || !me.isJoined()) {

                finishLocally(me != null && GroupCallParticipantDTO.REMOVED.equals(me.getState())
                        ? "Bạn không còn là thành viên nhóm nên đã rời cuộc gọi"
                        : me != null && "MEDIA_TIMEOUT".equals(me.getLeaveReason())
                        ? "Cuộc gọi đã ngắt vì không gửi/nhận được âm thanh trong 30 giây" : null);
                return;
            }
            activeCall = call;
            if (frame != null) frame.updateCall(call);
            for (GroupCallParticipantDTO participant : call.getParticipants()) {
                if (!participant.isJoined()) {
                    if (audio != null) audio.removeSender(participant.getUserId());
                    if (video != null) video.removeSender(participant.getUserId());
                }
            }
            return;
        }

        boolean invited = call.isActive() && me != null && me.isInvited();
        if (!invited) {
            closeInvitation(call.getCallId());
            return;
        }
        if (activeCall != null || requesting || otherCallBusy.getAsBoolean()
                || declined.contains(call.getCallId()) || invitations.containsKey(call.getCallId())) {
            return;
        }
        if (!GroupCallDTO.CHANGE_STARTED.equals(call.getChange())) return;
        IncomingGroupCallDialog dialog = new IncomingGroupCallDialog(parent, call,
                () -> {
                    invitations.remove(call.getCallId());
                    joinCall(call.getCallId(), false);
                },
                () -> {
                    invitations.remove(call.getCallId());
                    declined.add(call.getCallId());
                    quietly(() -> service.declineGroupCall(call.getCallId()));
                });
        invitations.put(call.getCallId(), dialog);
        dialog.setVisible(true);
        dialog.toFront();
    }

    private void onGroupRemoved(ServerEvent<String> event) {
        if (closed || event == null || event.getData() == null) return;
        try {
            GroupChangeEventDTO change = JsonUtils.fromJson(event.getData(), GroupChangeEventDTO.class);
            SwingUtilities.invokeLater(() -> {
                if (activeCall != null && change != null && activeCall.getGroupId() == change.getGroupId()) {
                    finishLocally("Bạn không còn trong nhóm nên cuộc gọi nhóm đã kết thúc");
                }
                if (change != null) {
                    invitations.values().removeIf(dialog -> {
                        boolean sameGroup = dialog.getGroupId() == change.getGroupId();
                        if (sameGroup) dialog.dispose();
                        return sameGroup;
                    });
                }
            });
        } catch (RuntimeException exception) {
            System.err.println("GROUP_REMOVED không hợp lệ: " + exception.getMessage());
        }
    }

    private void refreshSpeakers() {
        if (frame == null || audio == null) return;
        frame.setSpeakers(audio.activeSpeakers(), audio.isLocalSpeaking());
    }

    private void checkConnection() {
        if (closed) return;
        boolean connected = tcpClient.isConnected();
        if (activeCall != null && !connected) {
            droppedCallId = activeCall.getCallId();
            finishLocally("Mất kết nối đến máy chủ, bạn đã rời cuộc gọi nhóm");
            return;
        }
        if (droppedCallId != null && connected) {

            String callId = droppedCallId;
            droppedCallId = null;
            quietly(() -> service.leaveGroupCall(callId));
        }
    }

    private void finishLocally(String message) {
        stopMedia();
        speakerTimer.stop();
        if (frame != null) {
            frame.dispose();
            frame = null;
        }
        activeCall = null;
        if (message != null) {
            JOptionPane.showMessageDialog(parent, message, "Cuộc gọi nhóm", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    
    private void stopMedia() {
        GroupAudioSession currentAudio = audio;
        GroupVideoSession currentVideo = video;
        CameraCapture currentCamera = camera;
        audio = null;
        video = null;
        camera = null;
        if (currentCamera != null) currentCamera.close();
        if (currentAudio != null || currentVideo != null) {
            Thread stopper = new Thread(() -> {
                if (currentVideo != null) currentVideo.close();
                if (currentAudio != null) currentAudio.close();
            }, "group-call-media-stop");
            stopper.start();
        }
    }

    private void closeInvitation(String callId) {
        IncomingGroupCallDialog dialog = invitations.remove(callId);
        if (dialog != null) dialog.dispose();
    }

    private void notifyState(GroupCallDTO call) {
        Consumer<GroupCallDTO> listener = callStateListener;
        if (listener != null) listener.accept(call);
    }

    private String endMessage(GroupCallDTO call) {
        String reason = call.getEndReason() == null ? "" : call.getEndReason();
        return switch (reason) {
            case "ENDED_BY_USER" -> call.getChangedUserId() == currentUserId ? null
                    : "Cuộc gọi nhóm đã được kết thúc cho mọi người";
            case "ADMIN" -> "Quản trị viên đã kết thúc cuộc gọi nhóm";
            case "GROUP_DISBANDED" -> "Nhóm đã giải tán nên cuộc gọi kết thúc";
            case "NO_ANSWER" -> "Không có ai tham gia cuộc gọi nhóm";
            case "ALONE" -> "Cuộc gọi nhóm kết thúc vì chỉ còn mình bạn";
            default -> null;
        };
    }

    private void showError(String error) {
        JOptionPane.showMessageDialog(parent, error, "Cuộc gọi nhóm", JOptionPane.WARNING_MESSAGE);
    }

    private void quietly(Callable<?> operation) {
        Thread thread = new Thread(() -> {
            try {
                operation.call();
            } catch (Exception exception) {
                System.err.println("Không gửi được yêu cầu cuộc gọi nhóm: " + exception.getMessage());
            }
        }, "group-call-request");
        thread.setDaemon(true);
        thread.start();
    }

    private static String message(Throwable error) {
        if (error == null) return "Lỗi không xác định";
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }

    
    @Override
    public void close() {
        if (closed) return;
        GroupCallDTO call = activeCall;
        closed = true;
        tcpClient.removeServerEventListener(ServerEventType.GROUP_CALL_UPDATED, updateListener);
        tcpClient.removeServerEventListener(ServerEventType.GROUP_REMOVED, removedListener);
        connectionWatcher.stop();
        speakerTimer.stop();
        stopMedia();
        if (frame != null) {
            frame.dispose();
            frame = null;
        }
        for (IncomingGroupCallDialog dialog : invitations.values()) dialog.dispose();
        invitations.clear();
        activeCall = null;
        if (call != null && tcpClient.isConnected()) quietly(() -> service.leaveGroupCall(call.getCallId()));
    }
}
