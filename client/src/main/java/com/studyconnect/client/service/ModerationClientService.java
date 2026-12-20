package com.studyconnect.client.service;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.AiReviewDTO;
import com.studyconnect.common.dto.ModerationCommandDTO;
import com.studyconnect.common.dto.ModerationPageDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/** Báo cáo vi phạm và Moderator Center (protocol v3, tính năng MODERATION). Server kiểm tra mọi quyền. */
public class ModerationClientService {
    private final TCPClient tcpClient;
    private final Supplier<String> token;

    public ModerationClientService(TCPClient tcpClient, Supplier<String> token) {
        if (tcpClient == null) throw new IllegalArgumentException("Thiếu kết nối tới Server");
        if (token == null) throw new IllegalArgumentException("Thiếu token đăng nhập");
        this.tcpClient = tcpClient;
        this.token = token;
    }

    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_MODERATION);
    }

    /** Server bật Nexora gợi ý kiểm duyệt (đã có V15 và workflow). */
    public boolean aiAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_AI_MODERATION);
    }

    public Response<AiReviewDTO> analyze(long reportId) throws IOException {
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setReportId(reportId);
        Response<String> raw = send(ActionType.MODERATION_AI_ANALYZE, command);
        return convert(raw, raw != null && raw.isSuccess() && hasData(raw)
                ? JsonUtils.fromJson(raw.getData(), AiReviewDTO.class) : null);
    }

    public Response<List<AiReviewDTO>> reviews(long reportId) throws IOException {
        ModerationCommandDTO command = new ModerationCommandDTO();
        command.setReportId(reportId);
        Response<String> raw = send(ActionType.MODERATION_AI_REVIEWS, command);
        List<AiReviewDTO> data = null;
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            AiReviewDTO[] rows = JsonUtils.fromJson(raw.getData(), AiReviewDTO[].class);
            data = rows == null ? List.of() : Arrays.asList(rows);
        }
        return convert(raw, data);
    }

    private static boolean hasData(Response<String> raw) {
        return raw.getData() != null && !raw.getData().isBlank() && !"null".equals(raw.getData());
    }

    private static <T> Response<T> convert(Response<String> raw, T data) {
        if (raw == null) return new Response<>(null, null, "Server không trả về phản hồi", null);
        Response<T> response = new Response<>(raw.getRequestId(), raw.getStatusCode(), raw.getMessage(), data);
        response.setTimestamp(raw.getTimestamp());
        return response;
    }

    public Response<String> report(String targetType, long targetId, String reason, String detail) throws IOException {
        return send(ActionType.CONTENT_REPORT, ModerationCommandDTO.report(targetType, targetId, reason, detail));
    }

    public Response<ModerationPageDTO> reports(ModerationCommandDTO filter) throws IOException {
        return page(send(ActionType.MODERATION_REPORTS, filter));
    }

    public Response<String> updateReport(ModerationCommandDTO command) throws IOException {
        return send(ActionType.MODERATION_REPORT_UPDATE, command);
    }

    public Response<String> setContentStatus(ModerationCommandDTO command) throws IOException {
        return send(ActionType.MODERATION_SET_CONTENT_STATUS, command);
    }

    public Response<String> warnUser(ModerationCommandDTO command) throws IOException {
        return send(ActionType.MODERATION_WARN_USER, command);
    }

    public Response<String> restrictUser(ModerationCommandDTO command) throws IOException {
        return send(ActionType.MODERATION_RESTRICT_USER, command);
    }

    public Response<String> liftRestriction(ModerationCommandDTO command) throws IOException {
        return send(ActionType.MODERATION_LIFT_RESTRICTION, command);
    }

    public Response<ModerationPageDTO> restrictions(ModerationCommandDTO filter) throws IOException {
        return page(send(ActionType.MODERATION_RESTRICTIONS, filter));
    }

    public Response<ModerationPageDTO> history(ModerationCommandDTO filter) throws IOException {
        return page(send(ActionType.MODERATION_HISTORY, filter));
    }

    private Response<String> send(ActionType action, Object payload) throws IOException {
        Request<String> request = new Request<>(action, token.get(), payload == null ? "" : JsonUtils.toJson(payload));
        return tcpClient.sendRequest(request);
    }

    private static Response<ModerationPageDTO> page(Response<String> raw) {
        if (raw == null) return new Response<>(null, null, "Server không trả về phản hồi", null);
        ModerationPageDTO data = null;
        if (raw.isSuccess() && raw.getData() != null && !raw.getData().isBlank() && !"null".equals(raw.getData())) {
            data = JsonUtils.fromJson(raw.getData(), ModerationPageDTO.class);
        }
        Response<ModerationPageDTO> response = new Response<>(raw.getRequestId(), raw.getStatusCode(),
                raw.getMessage(), data);
        response.setTimestamp(raw.getTimestamp());
        return response;
    }
}
