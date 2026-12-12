package com.studyconnect.client.service;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.MarkNotificationsReadDTO;
import com.studyconnect.common.dto.NotificationListDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Thông báo của người đang đăng nhập (kèm số chưa đọc). */
public class NotificationService {
    private final TCPClient tcpClient;

    public NotificationService(TCPClient tcpClient) {
        if (tcpClient == null) {
            throw new IllegalArgumentException("TCPClient không được null");
        }
        this.tcpClient = tcpClient;
    }

    public Response<NotificationListDTO> getNotifications() throws IOException {
        return convert(send(ActionType.GET_NOTIFICATIONS, ""));
    }

    /** Danh sách rỗng: đánh dấu tất cả đã đọc. Server trả về danh sách mới nhất. */
    public Response<NotificationListDTO> markRead(List<Long> notificationIds) throws IOException {
        MarkNotificationsReadDTO command = new MarkNotificationsReadDTO(
                notificationIds == null ? new ArrayList<>() : new ArrayList<>(notificationIds)
        );
        return convert(send(ActionType.MARK_NOTIFICATIONS_READ, JsonUtils.toJson(command)));
    }

    private Response<String> send(ActionType action, String data) throws IOException {
        String token = CurrentUser.getToken();
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("Bạn chưa đăng nhập");
        }
        Response<String> raw = tcpClient.sendRequest(new Request<>(action, token, data));
        if (raw == null) {
            throw new IOException("Server không trả về phản hồi");
        }
        return raw;
    }

    private Response<NotificationListDTO> convert(Response<String> raw) {
        NotificationListDTO data = null;
        if (raw.isSuccess() && raw.getData() != null && !raw.getData().isBlank()) {
            data = JsonUtils.fromJson(raw.getData(), NotificationListDTO.class);
            if (data != null && data.getNotifications() == null) {
                data.setNotifications(new ArrayList<>());
            }
        }
        Response<NotificationListDTO> response = new Response<>(
                raw.getRequestId(),
                raw.getStatusCode(),
                raw.getMessage(),
                data
        );
        response.setTimestamp(raw.getTimestamp());
        return response;
    }
}
