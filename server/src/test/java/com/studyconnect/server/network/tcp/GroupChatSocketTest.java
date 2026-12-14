package com.studyconnect.server.network.tcp;

import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GetGroupMessagesDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.dto.SendGroupMessageDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.FrameData;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupChatService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;


class GroupChatSocketTest {
    private static final long AN = 101, BINH = 102, CHI = 103, DUNG = 104, NGOAI = 109;

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private InMemoryUserDAO users;
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;

    @BeforeEach
    void startServer() throws IOException {
        users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        users.add(DUNG, "dung", "Dũng");
        users.add(NGOAI, "ngoai", "Người ngoài");
        InMemoryGroupChatDAO groupDAO = new InMemoryGroupChatDAO(users);
        GroupChatService groups = new GroupChatService(groupDAO, users, GroupChatService.DEFAULT_MAX_MEMBERS);
        connections = new ClientConnectionManager();
        RequestRouter router = new RequestRouter(connections, new AudioRelayServer(0),
                new AuthService(users, sessions), users, groups);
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
    void stopServer() throws IOException {
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        for (long id : new long[]{AN, BINH, CHI, DUNG, NGOAI}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, boolean modernClient) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        if (modernClient) {
            ProtocolHelloDTO server = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
            assertEquals(ProtocolInfo.VERSION_GROUPS, server.getProtocolVersion());
            assertTrue(server.hasFeature(ProtocolInfo.FEATURE_GROUP_CHAT));
            assertEquals(GroupChatService.DEFAULT_MAX_MEMBERS, server.getMaxGroupMembers());
        }
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    @Test
    void threeClientsChatInGroupWithDedupeRemovalAndLegacyCompatibility() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        Peer dung = connect(DUNG, false);
        Peer ngoai = connect(NGOAI, true);

        ConversationDTO group = JsonUtils.fromJson(an.ok(ActionType.GROUP_CREATE,
                new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm ôn thi", List.of(BINH, CHI, DUNG))),
                ConversationDTO.class);
        long groupId = group.getGroupId();
        assertTrue(groupId > 0);
        assertEquals(4, group.getMemberCount());
        assertEquals("CREATED", JsonUtils.fromJson(binh.awaitEvent("GROUP_UPDATED").data(),
                GroupChangeEventDTO.class).getChange());
        chi.awaitEvent("GROUP_UPDATED");


        String clientId = UUID.randomUUID().toString();
        MessageDTO sent = JsonUtils.fromJson(an.ok(ActionType.GROUP_SEND_MESSAGE,
                new SendGroupMessageDTO(groupId, clientId, "Chào cả nhóm")), MessageDTO.class);
        assertEquals(3, sent.getRecipientCount());
        assertEquals(2, sent.getDeliveredCount(), "Bình và Chi đã nhận qua sự kiện");
        MessageDTO atBinh = JsonUtils.fromJson(binh.awaitEvent("GROUP_MESSAGE_RECEIVED").data(), MessageDTO.class);
        assertEquals(sent.getId(), atBinh.getId());
        assertEquals("An", atBinh.getSenderName());
        chi.awaitEvent("GROUP_MESSAGE_RECEIVED");


        Reply retry = an.request(ActionType.GROUP_SEND_MESSAGE, new SendGroupMessageDTO(groupId, clientId, "Chào cả nhóm"));
        assertEquals(StatusCode.SUCCESS, retry.status());
        assertEquals(sent.getId(), JsonUtils.fromJson(retry.data(), MessageDTO.class).getId());
        binh.assertNoEvent("GROUP_MESSAGE_RECEIVED", 400);


        assertEquals(StatusCode.FORBIDDEN, ngoai.request(ActionType.GROUP_GET_MESSAGES,
                new GetGroupMessagesDTO(groupId, null, null, 20)).status());
        assertEquals(StatusCode.FORBIDDEN, ngoai.request(ActionType.GROUP_SEND_MESSAGE,
                new SendGroupMessageDTO(groupId, UUID.randomUUID().toString(), "lọt vào?")).status());
        assertEquals(StatusCode.FORBIDDEN, ngoai.request(ActionType.GROUP_GET_DETAIL,
                new GroupCommandDTO(groupId)).status());
        ngoai.assertNoEvent("GROUP_MESSAGE_RECEIVED", 100);


        binh.ok(ActionType.GROUP_MARK_READ, new GroupReceiptDTO(groupId, BINH, 0, sent.getId(), 0));
        GroupReceiptDTO receipt = JsonUtils.fromJson(an.awaitEvent("GROUP_RECEIPT_UPDATED").data(), GroupReceiptDTO.class);
        assertEquals(BINH, receipt.getUserId());
        assertEquals(sent.getId(), receipt.getLastReadMessageId());


        an.ok(ActionType.GROUP_REMOVE_MEMBER, GroupCommandDTO.forUser(groupId, CHI));
        GroupChangeEventDTO removed = JsonUtils.fromJson(chi.awaitEvent("GROUP_REMOVED").data(), GroupChangeEventDTO.class);
        assertEquals(GroupChangeEventDTO.MEMBER_REMOVED, removed.getChange());
        assertNull(removed.getSystemMessage());
        binh.awaitEvent("GROUP_UPDATED");
        an.ok(ActionType.GROUP_SEND_MESSAGE, new SendGroupMessageDTO(groupId, UUID.randomUUID().toString(), "Sau khi xóa"));
        binh.awaitEvent("GROUP_MESSAGE_RECEIVED");
        chi.assertNoEvent("GROUP_MESSAGE_RECEIVED", 400);
        assertEquals(StatusCode.FORBIDDEN, chi.request(ActionType.GROUP_GET_MESSAGES,
                new GetGroupMessagesDTO(groupId, null, null, 20)).status());


        assertEquals("PONG", JsonUtils.fromJson(dung.ok(ActionType.PING, null), String.class));
        assertTrue(dung.events.stream().noneMatch(event -> event.type().startsWith("GROUP_")));
        assertEquals(StatusCode.BAD_REQUEST, dung.request(ActionType.GROUP_LIST, null).status());


        MessageDTO[] history = JsonUtils.fromJson(binh.ok(ActionType.GROUP_GET_MESSAGES,
                new GetGroupMessagesDTO(groupId, null, null, 50)), MessageDTO[].class);
        assertTrue(history.length >= 4);
        for (int i = 1; i < history.length; i++) assertTrue(history[i - 1].getId() < history[i].getId());
    }

    @Test
    void lockedAccountStopsReceivingAndSending() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        long groupId = JsonUtils.fromJson(an.ok(ActionType.GROUP_CREATE,
                new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm", List.of(BINH, CHI))),
                ConversationDTO.class).getGroupId();
        binh.awaitEvent("GROUP_UPDATED");

        users.lock(BINH);
        sessions.removeUserSessions(BINH);
        an.ok(ActionType.GROUP_SEND_MESSAGE, new SendGroupMessageDTO(groupId, UUID.randomUUID().toString(), "Còn ai?"));
        chi.awaitEvent("GROUP_MESSAGE_RECEIVED");
        binh.assertNoEvent("GROUP_MESSAGE_RECEIVED", 400);

        boolean rejected;
        try {
            rejected = binh.request(ActionType.GROUP_SEND_MESSAGE,
                    new SendGroupMessageDTO(groupId, UUID.randomUUID().toString(), "Tôi bị khóa")).status()
                    != StatusCode.SUCCESS;
        } catch (Exception connectionClosed) {
            rejected = true;
        }
        assertTrue(rejected);
    }

    @Test
    void ownerLeavingTransfersOwnershipOverTheWire() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        long groupId = JsonUtils.fromJson(an.ok(ActionType.GROUP_CREATE,
                new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm", List.of(BINH, CHI))),
                ConversationDTO.class).getGroupId();
        binh.awaitEvent("GROUP_UPDATED");
        chi.awaitEvent("GROUP_UPDATED");

        an.ok(ActionType.GROUP_LEAVE, GroupCommandDTO.forUser(groupId, CHI));
        GroupChangeEventDTO left = JsonUtils.fromJson(binh.awaitEvent("GROUP_UPDATED").data(), GroupChangeEventDTO.class);
        assertEquals(GroupChangeEventDTO.MEMBER_LEFT, left.getChange());
        assertEquals(CHI, left.getOwnerId());
        assertNotNull(left.getSystemMessage());
        ConversationDTO[] forChi = JsonUtils.fromJson(chi.ok(ActionType.GROUP_LIST, null), ConversationDTO[].class);
        assertEquals("OWNER", forChi[0].getMyRole());
        ConversationDTO[] forAn = JsonUtils.fromJson(an.ok(ActionType.GROUP_LIST, null), ConversationDTO[].class);
        assertEquals(0, forAn.length);
    }

}
