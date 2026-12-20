package com.studyconnect.client.service;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.AiCommandDTO;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Gọi các lệnh Nexora AI (lịch sử hội thoại lưu ở Server, giao thức v3). */
public class NexoraClientService {
    private final TCPClient tcpClient;
    private final FileTransferClient fileClient;
    private final String authToken;

    public NexoraClientService(TCPClient tcpClient, FileTransferClient fileClient, String authToken) {
        if (tcpClient == null || fileClient == null) throw new IllegalArgumentException("Thiếu kết nối tới Server");
        if (authToken == null || authToken.isBlank()) throw new IllegalArgumentException("Token đăng nhập không hợp lệ");
        this.tcpClient = tcpClient;
        this.fileClient = fileClient;
        this.authToken = authToken;
    }

    /** Server có lịch sử hội thoại Nexora AI (giao thức v3 và database đã chạy V13). */
    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_AI_CONVERSATIONS);
    }

    public Response<AiStatusDTO> status() throws IOException {
        return convert(send(ActionType.AI_STATUS, null), AiStatusDTO.class);
    }

    public Response<List<AiConversationDTO>> list(String query, int offset, int limit) throws IOException {
        AiCommandDTO command = new AiCommandDTO();
        command.setQuery(query == null || query.isBlank() ? null : query.trim());
        command.setOffset(Math.max(0, offset));
        command.setLimit(Math.max(1, Math.min(AiCommandDTO.MAX_PAGE_SIZE, limit)));
        Response<String> raw = send(ActionType.AI_CONVERSATION_LIST, command);
        List<AiConversationDTO> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            AiConversationDTO[] values = JsonUtils.fromJson(raw.getData(), AiConversationDTO[].class);
            if (values != null) data.addAll(Arrays.asList(values));
        }
        return copy(raw, data);
    }

    public Response<AiConversationDTO> get(long conversationId) throws IOException {
        return convert(send(ActionType.AI_CONVERSATION_GET, conversation(conversationId)), AiConversationDTO.class);
    }

    public Response<AiConversationDTO> rename(long conversationId, String title) throws IOException {
        AiCommandDTO command = conversation(conversationId);
        command.setTitle(title);
        return convert(send(ActionType.AI_CONVERSATION_RENAME, command), AiConversationDTO.class);
    }

    public Response<Void> delete(long conversationId) throws IOException {
        return copy(send(ActionType.AI_CONVERSATION_DELETE, conversation(conversationId)), null);
    }

    public Response<AiJobEventDTO> send(AiCommandDTO command) throws IOException {
        return convert(send(ActionType.AI_CHAT_SEND, command), AiJobEventDTO.class);
    }

    public Response<AiJobEventDTO> cancel(long jobId) throws IOException {
        AiCommandDTO command = new AiCommandDTO();
        command.setJobId(jobId);
        return convert(send(ActionType.AI_CHAT_CANCEL, command), AiJobEventDTO.class);
    }

    public Response<AiJobEventDTO> retry(long messageId) throws IOException {
        AiCommandDTO command = new AiCommandDTO();
        command.setMessageId(messageId);
        return convert(send(ActionType.AI_CHAT_RETRY, command), AiJobEventDTO.class);
    }

    /** Tải tệp đính kèm lên File Server, trả về mã tệp để gửi kèm câu hỏi (nguồn ai_attachment). */
    public long upload(File file, long maxBytes) throws IOException {
        return fileClient.uploadAiAttachment(file, authToken, maxBytes);
    }

    private static AiCommandDTO conversation(long id) {
        AiCommandDTO command = new AiCommandDTO();
        command.setConversationId(id);
        return command;
    }

    private Response<String> send(ActionType action, Object payload) throws IOException {
        Request<String> request = new Request<>(action, authToken, payload == null ? "" : JsonUtils.toJson(payload));
        return tcpClient.sendRequest(request);
    }

    private <T> Response<T> convert(Response<String> raw, Class<T> type) {
        T data = null;
        if (raw != null && raw.isSuccess() && hasData(raw)) data = JsonUtils.fromJson(raw.getData(), type);
        return copy(raw, data);
    }

    private static <T> Response<T> copy(Response<String> raw, T data) {
        if (raw == null) return new Response<>(null, null, "Server không trả về phản hồi", data);
        Response<T> response = new Response<>(raw.getRequestId(), raw.getStatusCode(), raw.getMessage(), data);
        response.setTimestamp(raw.getTimestamp());
        return response;
    }

    private static boolean hasData(Response<String> response) {
        return response.getData() != null && !response.getData().isBlank() && !"null".equals(response.getData());
    }
}
