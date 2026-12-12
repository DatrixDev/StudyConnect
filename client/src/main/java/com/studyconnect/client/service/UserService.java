package com.studyconnect.client.service;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.ChangePasswordDTO;
import com.studyconnect.common.dto.FollowDTO;
import com.studyconnect.common.dto.UpdateProfileDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.dto.UserProfileDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Hồ sơ, tìm kiếm và theo dõi người dùng. Token lấy từ phiên hiện tại. */
public class UserService {
    private final TCPClient tcpClient;

    public UserService(TCPClient tcpClient) {
        if (tcpClient == null) {
            throw new IllegalArgumentException("TCPClient không được null");
        }
        this.tcpClient = tcpClient;
    }

    /** userId &lt;= 0: hồ sơ của chính người đang đăng nhập. */
    public Response<UserProfileDTO> getProfile(long userId) throws IOException {
        String data = userId > 0 ? JsonUtils.toJson(userId) : "";
        return toEntity(send(ActionType.GET_PROFILE, data), UserProfileDTO.class);
    }

    public Response<UserDTO> updateProfile(UpdateProfileDTO command) throws IOException {
        if (command == null) {
            throw new IllegalArgumentException("Thông tin hồ sơ không được null");
        }
        return toEntity(send(ActionType.UPDATE_PROFILE, JsonUtils.toJson(command)), UserDTO.class);
    }

    /** Server không trả dữ liệu khi đổi mật khẩu thành công: data = TRUE. */
    public Response<Boolean> changePassword(ChangePasswordDTO command) throws IOException {
        if (command == null) {
            throw new IllegalArgumentException("Thông tin đổi mật khẩu không được null");
        }
        Response<String> raw = send(ActionType.CHANGE_PASSWORD, JsonUtils.toJson(command));
        return copy(raw, raw.isSuccess() ? Boolean.TRUE : null);
    }

    public Response<List<UserDTO>> searchUsers(String query) throws IOException {
        String text = query == null ? "" : query.trim();
        return toList(send(ActionType.SEARCH_USERS, JsonUtils.toJson(text)));
    }

    public Response<FollowDTO> follow(long userId) throws IOException {
        return setFollowing(userId, true);
    }

    public Response<FollowDTO> unfollow(long userId) throws IOException {
        return setFollowing(userId, false);
    }

    private Response<FollowDTO> setFollowing(long userId, boolean follow) throws IOException {
        if (userId <= 0) {
            throw new IllegalArgumentException("Mã người dùng không hợp lệ");
        }
        return toEntity(
                send(follow ? ActionType.FOLLOW_USER : ActionType.UNFOLLOW_USER, JsonUtils.toJson(userId)),
                FollowDTO.class
        );
    }

    public Response<List<UserDTO>> getFollowers(long userId) throws IOException {
        return toList(send(ActionType.GET_FOLLOWERS, userId > 0 ? JsonUtils.toJson(userId) : ""));
    }

    public Response<List<UserDTO>> getFollowing(long userId) throws IOException {
        return toList(send(ActionType.GET_FOLLOWING, userId > 0 ? JsonUtils.toJson(userId) : ""));
    }

    public Response<List<UserDTO>> getOnlineUsers() throws IOException {
        return toList(send(ActionType.GET_ONLINE_USERS, ""));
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

    private <T> Response<T> toEntity(Response<String> raw, Class<T> type) {
        T data = null;
        if (raw.isSuccess() && raw.getData() != null && !raw.getData().isBlank()) {
            data = JsonUtils.fromJson(raw.getData(), type);
        }
        return copy(raw, data);
    }

    private Response<List<UserDTO>> toList(Response<String> raw) {
        List<UserDTO> users = new ArrayList<>();
        if (raw.isSuccess() && raw.getData() != null && !raw.getData().isBlank()) {
            UserDTO[] array = JsonUtils.fromJson(raw.getData(), UserDTO[].class);
            if (array != null) {
                users.addAll(Arrays.asList(array));
            }
        }
        return copy(raw, users);
    }

    private <T> Response<T> copy(Response<String> raw, T data) {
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
