package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupEventDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryStudyGroupDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import com.studyconnect.server.service.StudyGroupService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;


class StudyGroupSocketTest {
    private static final long AN = 301, BINH = 302, CHI = 303, DUNG = 304;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private AudioRelayServer audioRelay;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        users.add(DUNG, "dung", "Dũng");
        InMemoryGroupChatDAO chats = new InMemoryGroupChatDAO(users);
        GroupChatService groups = new GroupChatService(chats, users, 50);
        StudyGroupService study = new StudyGroupService(new InMemoryStudyGroupDAO(chats, users), groups, users);
        connections = new ClientConnectionManager();
        audioRelay = new AudioRelayServer(0, InetAddress.getLoopbackAddress());
        RequestRouter router = new RequestRouter(connections, audioRelay, new AuthService(users, sessions), users,
                groups, study);
        serverSocket = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread acceptor = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(socket, router, connections, message -> { }, null);
                    connections.register(handler);
                    Thread thread = new Thread(handler, "test-client-handler");
                    thread.setDaemon(true);
                    thread.start();
                } catch (IOException closed) {
                    return;
                }
            }
        }, "test-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        audioRelay.close();
        for (long id : new long[]{AN, BINH, CHI, DUNG}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, boolean modern) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        if (modern) {
            ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
            assertTrue(hello.hasFeature(ProtocolInfo.FEATURE_STUDY_GROUPS));
        }
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    private static StudyGroupEventDTO studyEvent(Peer peer) throws InterruptedException {
        return JsonUtils.fromJson(peer.awaitEvent("STUDY_GROUP_UPDATED").data(), StudyGroupEventDTO.class);
    }


    private static StudyGroupEventDTO awaitStudyChange(Peer peer, String change) throws InterruptedException {
        for (int attempt = 0; attempt < 10; attempt++) {
            StudyGroupEventDTO event = studyEvent(peer);
            if (change.equals(event.getChange())) return event;
        }
        fail("Không nhận được thay đổi " + change);
        return null;
    }

    @Test
    void privateGroupInviteDiscussionAndRemovalOverTheWire() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        Peer dung = connect(DUNG, false);

        StudyGroupCommandDTO create = new StudyGroupCommandDTO();
        create.setRequestId(UUID.randomUUID().toString());
        create.setName("Ôn thi Mạng máy tính");
        create.setSubject("Mạng máy tính");
        create.setVisibility(StudyGroupDTO.PRIVATE);
        StudyGroupDTO group = JsonUtils.fromJson(an.ok(ActionType.STUDY_GROUP_CREATE, create), StudyGroupDTO.class);
        assertTrue(group.isOwner());
        an.awaitEvent("GROUP_UPDATED");
        assertEquals(1, JsonUtils.fromJson(an.ok(ActionType.GROUP_LIST, null), ConversationDTO[].class).length,
                "Hội thoại nhóm học tập có trong Tin nhắn");


        StudyGroupDTO[] seenByChi = JsonUtils.fromJson(chi.ok(ActionType.STUDY_GROUP_SEARCH,
                StudyGroupCommandDTO.search("Mạng", null, null, 0, 20)), StudyGroupDTO[].class);
        assertEquals(0, seenByChi.length);
        assertEquals(StatusCode.NOT_FOUND, chi.request(ActionType.STUDY_GROUP_GET,
                StudyGroupCommandDTO.forGroup(group.getId())).status());
        assertEquals(StatusCode.NOT_FOUND, chi.request(ActionType.STUDY_GROUP_POSTS,
                StudyGroupCommandDTO.forGroup(group.getId())).status());
        assertEquals(StatusCode.NOT_FOUND, chi.request(ActionType.STUDY_GROUP_JOIN,
                StudyGroupCommandDTO.forGroup(group.getId())).status());
        assertEquals(StatusCode.BAD_REQUEST, dung.request(ActionType.STUDY_GROUP_SEARCH,
                StudyGroupCommandDTO.search("", null, null, 0, 20)).status(), "Client cũ không dùng được G3");

        an.ok(ActionType.STUDY_GROUP_INVITE, StudyGroupCommandDTO.invite(group.getId(), List.of(BINH)));
        assertEquals(StudyGroupEventDTO.REQUESTS_CHANGED, studyEvent(binh).getChange());
        awaitStudyChange(an, StudyGroupEventDTO.REQUESTS_CHANGED);
        StudyGroupRequestDTO[] mine = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_MY_REQUESTS, null),
                StudyGroupRequestDTO[].class);
        assertEquals(1, mine.length);
        assertTrue(mine[0].isInvite());
        StudyGroupDTO joined = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_DECIDE_REQUEST,
                StudyGroupCommandDTO.decide(mine[0].getId(), true)), StudyGroupDTO.class);
        assertEquals(GroupMemberDTO.MEMBER, joined.getMyRole());
        binh.awaitEvent("GROUP_UPDATED");
        assertEquals(StudyGroupEventDTO.MEMBERS_CHANGED, studyEvent(an).getChange(), "Không gửi trùng sự kiện");

        StudyGroupPostDTO post = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_POST_CREATE,
                StudyGroupCommandDTO.post(group.getId(), 0, UUID.randomUUID().toString(), "Chia sẻ đề cương")),
                StudyGroupPostDTO.class);
        awaitStudyChange(an, StudyGroupEventDTO.POSTS_CHANGED);
        chi.assertNoEvent("STUDY_GROUP_UPDATED", 150);
        dung.assertNoEvent("STUDY_GROUP_UPDATED", 10);
        StudyGroupPostDTO[] posts = JsonUtils.fromJson(an.ok(ActionType.STUDY_GROUP_POSTS,
                StudyGroupCommandDTO.forGroup(group.getId())), StudyGroupPostDTO[].class);
        assertEquals(post.getId(), posts[0].getId());
        GroupMemberDTO[] members = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_MEMBERS,
                StudyGroupCommandDTO.forGroup(group.getId())), GroupMemberDTO[].class);
        assertEquals(2, members.length);


        an.ok(ActionType.GROUP_SET_ROLE, GroupCommandDTO.setRole(group.getChatGroupId(), BINH, GroupMemberDTO.ADMIN));
        assertTrue(JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_GET, StudyGroupCommandDTO.forGroup(group.getId())),
                StudyGroupDTO.class).isManager());
        binh.drainEvents();
        an.ok(ActionType.GROUP_REMOVE_MEMBER, GroupCommandDTO.forUser(group.getChatGroupId(), BINH));
        binh.awaitEvent("GROUP_REMOVED");
        assertEquals(StudyGroupEventDTO.MEMBERS_CHANGED, awaitStudyChange(an, StudyGroupEventDTO.MEMBERS_CHANGED).getChange());
        binh.assertNoEvent("STUDY_GROUP_UPDATED", 150);
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.STUDY_GROUP_POSTS,
                StudyGroupCommandDTO.forGroup(group.getId())).status(), "Bị xóa khỏi nhóm riêng tư thì không còn thấy");
        StudyGroupCommandDTO delete = new StudyGroupCommandDTO();
        delete.setPostId(post.getId());
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.STUDY_GROUP_POST_DELETE, delete).status());
    }

    @Test
    void publicApprovalGroupNotifiesManagersAndRequester() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        StudyGroupCommandDTO create = new StudyGroupCommandDTO();
        create.setRequestId(UUID.randomUUID().toString());
        create.setName("Lớp Giải tích 2");
        create.setSubject("Giải tích");
        create.setGroupType(StudyGroupDTO.TYPE_CLASS);
        create.setVisibility(StudyGroupDTO.PUBLIC);
        create.setJoinPolicy(StudyGroupDTO.JOIN_APPROVAL);
        StudyGroupDTO group = JsonUtils.fromJson(an.ok(ActionType.STUDY_GROUP_CREATE, create), StudyGroupDTO.class);

        StudyGroupDTO[] found = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_SEARCH,
                StudyGroupCommandDTO.search("giải", null, StudyGroupDTO.TYPE_CLASS, 0, 20)), StudyGroupDTO[].class);
        assertEquals(1, found.length);
        assertFalse(found[0].isMember());
        assertEquals(StatusCode.FORBIDDEN, binh.request(ActionType.STUDY_GROUP_POSTS,
                StudyGroupCommandDTO.forGroup(group.getId())).status(), "Nhóm công khai: bài viết chỉ cho thành viên");

        StudyGroupDTO pending = JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_JOIN,
                StudyGroupCommandDTO.forGroup(group.getId())), StudyGroupDTO.class);
        assertEquals(StudyGroupRequestDTO.KIND_REQUEST, pending.getMyPendingKind());
        awaitStudyChange(an, StudyGroupEventDTO.REQUESTS_CHANGED);
        assertEquals(StatusCode.FORBIDDEN, chi.request(ActionType.STUDY_GROUP_LIST_REQUESTS,
                StudyGroupCommandDTO.forGroup(group.getId())).status());
        StudyGroupRequestDTO[] requests = JsonUtils.fromJson(an.ok(ActionType.STUDY_GROUP_LIST_REQUESTS,
                StudyGroupCommandDTO.forGroup(group.getId())), StudyGroupRequestDTO[].class);
        assertEquals(1, requests.length);
        an.ok(ActionType.STUDY_GROUP_DECIDE_REQUEST, StudyGroupCommandDTO.decide(requests[0].getId(), true));
        binh.awaitEvent("GROUP_UPDATED");
        awaitStudyChange(binh, StudyGroupEventDTO.MEMBERS_CHANGED);
        assertEquals(StatusCode.CONFLICT, an.request(ActionType.STUDY_GROUP_DECIDE_REQUEST,
                StudyGroupCommandDTO.decide(requests[0].getId(), true)).status(), "Không duyệt hai lần");
        assertTrue(JsonUtils.fromJson(binh.ok(ActionType.STUDY_GROUP_GET, StudyGroupCommandDTO.forGroup(group.getId())),
                StudyGroupDTO.class).isMember());
    }
}
