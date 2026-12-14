
package com.studyconnect.client.service;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallDecisionDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.common.dto.GroupCallCommandDTO;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CallService {

    private final TCPClient tcpClient;
    private final String authToken;

    public CallService(TCPClient tcpClient, String authToken) {
        if (tcpClient == null) {
            throw new IllegalArgumentException("TCPClient không được null");
        }
        if (authToken == null || authToken.isBlank()) {
            throw new IllegalArgumentException("Token không hợp lệ");
        }

        this.tcpClient = tcpClient;
        this.authToken = authToken;
    }

    public Response<CallDTO> requestCall(long receiverId, String type)
            throws IOException {
        return send(
                ActionType.REQUEST_CALL,
                new CallRequestDTO(receiverId, type)
        );
    }

    public Response<CallDTO> acceptCall(String callId)
            throws IOException {
        return send(
                ActionType.ACCEPT_CALL,
                new CallDecisionDTO(callId)
        );
    }

    public Response<CallDTO> rejectCall(String callId)
            throws IOException {
        return send(
                ActionType.REJECT_CALL,
                new CallDecisionDTO(callId)
        );
    }

    public Response<CallDTO> endCall(String callId)
            throws IOException {
        return send(
                ActionType.END_CALL,
                new CallDecisionDTO(callId)
        );
    }

    
    public Response<List<CallDTO>> getCallHistory() throws IOException {
        Response<String> raw = sendRaw(ActionType.GET_CALL_HISTORY, "");
        List<CallDTO> calls = new ArrayList<>();
        if (raw != null && hasData(raw)) {
            CallDTO[] values = JsonUtils.fromJson(raw.getData(), CallDTO[].class);
            if (values != null) calls.addAll(Arrays.asList(values));
        }
        return copy(raw, calls);
    }




    public Response<GroupCallDTO> startGroupCall(long groupId, String type) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_START, GroupCallCommandDTO.start(groupId, type));
    }

    public Response<GroupCallDTO> joinGroupCall(String callId) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_JOIN, GroupCallCommandDTO.forCall(callId));
    }

    public Response<GroupCallDTO> declineGroupCall(String callId) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_DECLINE, GroupCallCommandDTO.forCall(callId));
    }

    public Response<GroupCallDTO> leaveGroupCall(String callId) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_LEAVE, GroupCallCommandDTO.forCall(callId));
    }

    public Response<GroupCallDTO> endGroupCall(String callId) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_END, GroupCallCommandDTO.forCall(callId));
    }

    public Response<GroupCallDTO> setGroupCallMedia(String callId, boolean micEnabled, boolean cameraEnabled)
            throws IOException {
        return sendGroup(ActionType.GROUP_CALL_MEDIA_STATE, GroupCallCommandDTO.media(callId, micEnabled, cameraEnabled));
    }


    public Response<GroupCallDTO> getActiveGroupCall(long groupId) throws IOException {
        return sendGroup(ActionType.GROUP_CALL_GET_ACTIVE, GroupCallCommandDTO.forGroup(groupId));
    }

    public Response<List<GroupCallDTO>> getGroupCallHistory(long groupId, int limit) throws IOException {
        GroupCallCommandDTO command = GroupCallCommandDTO.forGroup(groupId);
        command.setLimit(limit);
        Response<String> raw = sendRaw(ActionType.GROUP_CALL_HISTORY, JsonUtils.toJson(command));
        List<GroupCallDTO> calls = new ArrayList<>();
        if (raw != null && hasData(raw)) {
            GroupCallDTO[] values = JsonUtils.fromJson(raw.getData(), GroupCallDTO[].class);
            if (values != null) calls.addAll(Arrays.asList(values));
        }
        return copy(raw, calls);
    }

    private Response<GroupCallDTO> sendGroup(ActionType action, GroupCallCommandDTO command) throws IOException {
        Response<String> raw = sendRaw(action, JsonUtils.toJson(command));
        GroupCallDTO data = raw != null && hasData(raw) ? JsonUtils.fromJson(raw.getData(), GroupCallDTO.class) : null;
        return copy(raw, data);
    }

    private Response<CallDTO> send(ActionType action, Object payload)
            throws IOException {
        Response<String> raw = sendRaw(action, JsonUtils.toJson(payload));
        CallDTO data = raw != null && hasData(raw)
                ? JsonUtils.fromJson(raw.getData(), CallDTO.class)
                : null;
        return copy(raw, data);
    }

    private Response<String> sendRaw(ActionType action, String data) throws IOException {
        return tcpClient.sendRequest(new Request<>(action, authToken, data));
    }

    private static boolean hasData(Response<String> raw) {
        return raw.isSuccess()
                && raw.getData() != null
                && !raw.getData().isBlank()
                && !"null".equals(raw.getData());
    }

    private static <T> Response<T> copy(Response<String> raw, T data) {
        if (raw == null) {
            return new Response<>(null, null, "Server không phản hồi", data);
        }
        Response<T> response = new Response<>(
                raw.getRequestId(),
                raw.getStatusCode(),
                raw.getMessage(),
                data
        );
        response.setTimestamp(raw.getTimestamp());
        return response;
    }
}
