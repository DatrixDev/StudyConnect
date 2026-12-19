package com.studyconnect.client.service;

import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;


public class StudyGroupClientService {
    private final TCPClient tcpClient;
    private final String authToken;

    public StudyGroupClientService(TCPClient tcpClient, String authToken) {
        if (tcpClient == null) throw new IllegalArgumentException("TCPClient không được null");
        if (authToken == null || authToken.isBlank()) throw new IllegalArgumentException("Token đăng nhập không hợp lệ");
        this.tcpClient = tcpClient;
        this.authToken = authToken;
    }

    public boolean isAvailable() {
        return tcpClient.supportsFeature(ProtocolInfo.FEATURE_STUDY_GROUPS);
    }

    public int maxGroupMembers() {
        int value = tcpClient.getServerInfo().getMaxGroupMembers();
        return value > 0 ? value : 50;
    }

    public Response<List<StudyGroupDTO>> search(String query, boolean mineOnly, String groupType, int offset, int limit)
            throws IOException {
        return list(send(ActionType.STUDY_GROUP_SEARCH, StudyGroupCommandDTO.search(query,
                mineOnly ? StudyGroupCommandDTO.SCOPE_MINE : StudyGroupCommandDTO.SCOPE_ALL, groupType, offset, limit)),
                StudyGroupDTO[].class);
    }

    public Response<StudyGroupDTO> get(long studyGroupId) throws IOException {
        return convert(send(ActionType.STUDY_GROUP_GET, StudyGroupCommandDTO.forGroup(studyGroupId)), StudyGroupDTO.class);
    }


    public Response<StudyGroupDTO> create(StudyGroupCommandDTO command) throws IOException {
        if (command.getRequestId() == null && command.getChatGroupId() <= 0) {
            command.setRequestId(UUID.randomUUID().toString());
        }
        return convert(send(ActionType.STUDY_GROUP_CREATE, command), StudyGroupDTO.class);
    }

    public Response<StudyGroupDTO> update(StudyGroupCommandDTO command) throws IOException {
        return convert(send(ActionType.STUDY_GROUP_UPDATE, command), StudyGroupDTO.class);
    }

    public Response<StudyGroupDTO> join(long studyGroupId, String message) throws IOException {
        StudyGroupCommandDTO command = StudyGroupCommandDTO.forGroup(studyGroupId);
        command.setMessage(message);
        return convert(send(ActionType.STUDY_GROUP_JOIN, command), StudyGroupDTO.class);
    }

    public Response<StudyGroupDTO> cancelRequest(long studyGroupId) throws IOException {
        return convert(send(ActionType.STUDY_GROUP_CANCEL_REQUEST, StudyGroupCommandDTO.forGroup(studyGroupId)),
                StudyGroupDTO.class);
    }

    public Response<String> invite(long studyGroupId, List<Long> userIds) throws IOException {
        return send(ActionType.STUDY_GROUP_INVITE, StudyGroupCommandDTO.invite(studyGroupId, userIds));
    }

    public Response<String> decide(long joinRequestId, boolean approve) throws IOException {
        return send(ActionType.STUDY_GROUP_DECIDE_REQUEST, StudyGroupCommandDTO.decide(joinRequestId, approve));
    }

    public Response<List<StudyGroupRequestDTO>> requests(long studyGroupId) throws IOException {
        return list(send(ActionType.STUDY_GROUP_LIST_REQUESTS, StudyGroupCommandDTO.forGroup(studyGroupId)),
                StudyGroupRequestDTO[].class);
    }

    public Response<List<StudyGroupRequestDTO>> myRequests() throws IOException {
        return list(send(ActionType.STUDY_GROUP_MY_REQUESTS, null), StudyGroupRequestDTO[].class);
    }

    public Response<List<GroupMemberDTO>> members(long studyGroupId) throws IOException {
        return list(send(ActionType.STUDY_GROUP_MEMBERS, StudyGroupCommandDTO.forGroup(studyGroupId)),
                GroupMemberDTO[].class);
    }

    public Response<List<StudyGroupPostDTO>> posts(long studyGroupId, Long beforePostId, int limit) throws IOException {
        StudyGroupCommandDTO command = StudyGroupCommandDTO.forGroup(studyGroupId);
        command.setBeforePostId(beforePostId);
        command.setLimit(limit);
        return list(send(ActionType.STUDY_GROUP_POSTS, command), StudyGroupPostDTO[].class);
    }


    public Response<StudyGroupPostDTO> createPost(long studyGroupId, long parentPostId, String requestId, String content)
            throws IOException {
        return convert(send(ActionType.STUDY_GROUP_POST_CREATE,
                StudyGroupCommandDTO.post(studyGroupId, parentPostId, requestId, content)), StudyGroupPostDTO.class);
    }

    public Response<String> deletePost(long postId) throws IOException {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setPostId(postId);
        return send(ActionType.STUDY_GROUP_POST_DELETE, command);
    }



    public Response<GroupChangeEventDTO> setRole(long chatGroupId, long userId, String role) throws IOException {
        return convert(send(ActionType.GROUP_SET_ROLE, GroupCommandDTO.setRole(chatGroupId, userId, role)),
                GroupChangeEventDTO.class);
    }

    public Response<GroupChangeEventDTO> removeMember(long chatGroupId, long userId) throws IOException {
        return convert(send(ActionType.GROUP_REMOVE_MEMBER, GroupCommandDTO.forUser(chatGroupId, userId)),
                GroupChangeEventDTO.class);
    }

    public Response<GroupChangeEventDTO> transferOwnership(long chatGroupId, long userId) throws IOException {
        return convert(send(ActionType.GROUP_TRANSFER_OWNERSHIP, GroupCommandDTO.forUser(chatGroupId, userId)),
                GroupChangeEventDTO.class);
    }

    public Response<GroupChangeEventDTO> leave(long chatGroupId) throws IOException {
        return convert(send(ActionType.GROUP_LEAVE, new GroupCommandDTO(chatGroupId)), GroupChangeEventDTO.class);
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

    private <T> Response<List<T>> list(Response<String> raw, Class<T[]> type) {
        List<T> data = new ArrayList<>();
        if (raw != null && raw.isSuccess() && hasData(raw)) {
            T[] values = JsonUtils.fromJson(raw.getData(), type);
            if (values != null) data.addAll(Arrays.asList(values));
        }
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
