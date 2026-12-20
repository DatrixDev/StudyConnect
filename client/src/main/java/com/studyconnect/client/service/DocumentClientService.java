package com.studyconnect.client.service;

import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.ContributionStatsDTO;
import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.DocumentEventDTO;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.common.util.JsonUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


public class DocumentClientService {
    private final TCPClient tcpClient;
    private final FileTransferClient fileClient;
    private final String authToken;

    public DocumentClientService(TCPClient tcpClient, FileTransferClient fileClient, String authToken) {
        if (tcpClient == null || fileClient == null) throw new IllegalArgumentException("Thiếu kết nối tới Server");
        if (authToken == null || authToken.isBlank()) throw new IllegalArgumentException("Token đăng nhập không hợp lệ");
        this.tcpClient = tcpClient;
        this.fileClient = fileClient;
        this.authToken = authToken;
    }

    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_DOCUMENT_LIBRARY);
    }

    /** Server có thống kê đóng góp và bảng xếp hạng (giao thức v3, migration V12 hoặc chế độ tương thích). */
    public boolean isStatsAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_DOCUMENT_STATS);
    }

    public Response<ContributionStatsDTO> myStats() throws IOException {
        return convert(send(ActionType.DOCUMENT_MY_STATS, null), ContributionStatsDTO.class);
    }

    public Response<LeaderboardDTO> leaderboard(String period) throws IOException {
        if (!LeaderboardDTO.isPeriod(period)) throw new IllegalArgumentException("Khoảng thời gian xếp hạng không hợp lệ");
        DocumentCommandDTO command = new DocumentCommandDTO();
        command.setScope(period);
        return convert(send(ActionType.DOCUMENT_LEADERBOARD, command), LeaderboardDTO.class);
    }


    public long maxBytes() {
        return tcpClient.getServerInfo().getMaxDocumentBytes();
    }


    public void validateFile(File file) {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("Hãy chọn một tệp");
        DocumentFormats.sanitizeFileName(file.getName());
        if (file.length() <= 0) throw new IllegalArgumentException("Tệp không có dữ liệu");
        long max = maxBytes();
        if (max > 0 && file.length() > max) {
            throw new IllegalArgumentException("Tệp vượt quá giới hạn " + DocumentFormats.formatSize(max) + " của Server");
        }
    }

    public Response<List<DocumentDTO>> search(DocumentCommandDTO query) throws IOException {
        Response<String> raw = send(ActionType.DOCUMENT_SEARCH, query);
        List<DocumentDTO> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            DocumentDTO[] values = JsonUtils.fromJson(raw.getData(), DocumentDTO[].class);
            if (values != null) data.addAll(Arrays.asList(values));
        }
        return copy(raw, data);
    }

    public Response<DocumentDTO> get(long documentId) throws IOException {
        return convert(send(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(documentId)), DocumentDTO.class);
    }

    public Response<DocumentDTO> update(DocumentCommandDTO command) throws IOException {
        return convert(send(ActionType.DOCUMENT_UPDATE, command), DocumentDTO.class);
    }

    public Response<DocumentEventDTO> delete(long documentId) throws IOException {
        return convert(send(ActionType.DOCUMENT_DELETE, DocumentCommandDTO.forDocument(documentId)),
                DocumentEventDTO.class);
    }

    public Response<String> report(long documentId, String reason, String detail) throws IOException {
        return send(ActionType.DOCUMENT_REPORT, DocumentCommandDTO.report(documentId, reason, detail));
    }


    public DocumentDTO upload(File file, DocumentCommandDTO meta, FileTransferClient.ProgressListener listener)
            throws IOException {
        return fileClient.uploadDocument(file, meta, authToken, listener);
    }

    public void download(long documentId, Path target, FileTransferClient.ProgressListener listener) throws IOException {
        fileClient.downloadDocument(documentId, authToken, target, listener);
    }

    public FileTransferClient.Preview preview(long documentId) throws IOException {
        return fileClient.previewDocument(documentId, authToken);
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
