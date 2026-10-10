package com.studyconnect.client.service;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GetMessagesDTO;
import com.studyconnect.common.dto.MarkMessagesReadDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageDeliveryMode;
import com.studyconnect.common.dto.MessageReadEventDTO;
import com.studyconnect.common.dto.SendMessageDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public class MessageService {
    private final TCPClient tcpClient;

    private final String authToken;
    private final UserDTO currentUser;

    public MessageService(TCPClient tcpClient, String authToken, UserDTO currentUser) {
        if (tcpClient == null) throw new IllegalArgumentException("TCPClient không được null");
        if (authToken == null || authToken.isBlank()) {
            throw new IllegalArgumentException("Token đăng nhập không hợp lệ");
        }
        if (currentUser == null || currentUser.getId() <= 0) {
            throw new IllegalArgumentException("Người dùng hiện tại không hợp lệ");
        }
        this.tcpClient = tcpClient;
        this.authToken = authToken;
        this.currentUser = currentUser;

    }



    public SendMessageDTO createOutgoingMessage(long receiverId, String content) {
        SendMessageDTO message = new SendMessageDTO();
        message.setClientMessageId(UUID.randomUUID().toString());
        message.setSenderId(currentUser.getId());
        message.setSenderName(displayName(currentUser));
        message.setSenderAvatarUrl(currentUser.getAvatarUrl());
        message.setReceiverId(receiverId);
        message.setContent(content == null ? "" : content.trim());
        message.setCreatedAt(System.currentTimeMillis());
        message.setDeliveryMode(MessageDeliveryMode.SERVER_RELAY);
        return message;
    }

    public Response<MessageDTO> sendMessage(SendMessageDTO message)
            throws IOException {
        message.setDeliveryMode(MessageDeliveryMode.SERVER_RELAY);
        return convert(
                send(ActionType.SEND_MESSAGE, message),
                MessageDTO.class
        );
    }







    public Response<List<MessageDTO>> getMessages(
            long otherUserId, Long beforeMessageId, int limit
    ) throws IOException {
        Response<String> raw = send(
                ActionType.GET_MESSAGE_HISTORY,
                new GetMessagesDTO(otherUserId, beforeMessageId, limit)
        );
        List<MessageDTO> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            MessageDTO[] values = JsonUtils.fromJson(raw.getData(), MessageDTO[].class);
            if (values != null) data.addAll(Arrays.asList(values));
        }
        return copy(raw, data);
    }

    public Response<List<ConversationDTO>> getConversations() throws IOException {
        Response<String> raw = send(ActionType.GET_CONVERSATIONS, null);
        List<ConversationDTO> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            ConversationDTO[] values = JsonUtils.fromJson(
                    raw.getData(), ConversationDTO[].class);
            if (values != null) data.addAll(Arrays.asList(values));
        }
        return copy(raw, data);
    }

    public Response<MessageReadEventDTO> markMessagesRead(long otherUserId)
            throws IOException {
        return convert(
                send(ActionType.MARK_MESSAGE_READ,
                        new MarkMessagesReadDTO(otherUserId)),
                MessageReadEventDTO.class
        );
    }

    private Response<String> send(ActionType action, Object payload) throws IOException {
        Request<String> request = new Request<>(
                action,
                authToken,
                payload == null ? "" : JsonUtils.toJson(payload)
        );
        return tcpClient.sendRequest(request);
    }

    private <T> Response<T> convert(Response<String> raw, Class<T> type) {
        T data = null;
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            data = JsonUtils.fromJson(raw.getData(), type);
        }
        return copy(raw, data);
    }

    private <T> Response<T> copy(Response<String> raw, T data) {
        if (raw == null) return new Response<>(null, null, "Server không trả về phản hồi", data);
        Response<T> response = new Response<>(
                raw.getRequestId(), raw.getStatusCode(), raw.getMessage(), data);
        response.setTimestamp(raw.getTimestamp());
        return response;
    }

    private boolean hasData(Response<String> response) {
        return response.getData() != null
                && !response.getData().isBlank()
                && !"null".equals(response.getData());
    }

    private String displayName(UserDTO user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName().trim();
        }
        return user.getUsername();
    }


}
