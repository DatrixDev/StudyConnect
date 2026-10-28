
package com.studyconnect.client.service;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallDecisionDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;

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

    private Response<CallDTO> send(ActionType action, Object payload)
            throws IOException {

        Request<String> request = new Request<>(
                action,
                authToken,
                JsonUtils.toJson(payload)
        );

        Response<String> raw = tcpClient.sendRequest(request);

        if (raw == null) {
            return new Response<>(
                    null, null, "Server không phản hồi", null
            );
        }

        CallDTO data = null;

        if (raw.isSuccess()
                && raw.getData() != null
                && !raw.getData().isBlank()
                && !"null".equals(raw.getData())) {

            data = JsonUtils.fromJson(
                    raw.getData(), CallDTO.class
            );
        }

        Response<CallDTO> response = new Response<>(
                raw.getRequestId(),
                raw.getStatusCode(),
                raw.getMessage(),
                data
        );

        response.setTimestamp(raw.getTimestamp());
        return response;
    }
}
