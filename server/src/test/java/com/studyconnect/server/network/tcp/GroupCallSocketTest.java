package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GroupCallCommandDTO;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.network.udp.GroupMediaRouter;
import com.studyconnect.server.network.udp.VideoRelayServer;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.GroupCallService;
import com.studyconnect.server.service.GroupChatService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;


class GroupCallSocketTest {
    private static final long AN = 201, BINH = 202, CHI = 203, DUNG = 204, NGOAI = 209;
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    private final SessionManager sessions = SessionManager.getInstance();
    private final List<AutoCloseable> resources = new CopyOnWriteArrayList<>();
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private AudioRelayServer audioRelay;
    private VideoRelayServer videoRelay;
    private GroupCallService groupCalls;

    @BeforeEach
    void startServer() throws IOException {
        InMemoryUserDAO users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        users.add(DUNG, "dung", "Dũng");
        users.add(NGOAI, "ngoai", "Người ngoài");
        GroupChatService groups = new GroupChatService(new InMemoryGroupChatDAO(users), users, 50);
        connections = new ClientConnectionManager();
        audioRelay = new AudioRelayServer(0, LOOPBACK);
        videoRelay = new VideoRelayServer(0, LOOPBACK);
        audioRelay.start();
        videoRelay.start();
        GroupMediaRouter mediaRouter = new GroupMediaRouter(connections::getUserHosts);
        groupCalls = new GroupCallService(groups, null, mediaRouter, 4, 45, System::currentTimeMillis, false);
        RequestRouter router = new RequestRouter(connections, audioRelay, videoRelay,
                new AuthService(users, sessions), users, groups, mediaRouter, groupCalls);
        serverSocket = new ServerSocket(0, 20, LOOPBACK);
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
        for (AutoCloseable resource : resources) resource.close();
        serverSocket.close();
        connections.closeAll();
        audioRelay.close();
        videoRelay.close();
        groupCalls.close();
        for (long id : new long[]{AN, BINH, CHI, DUNG, NGOAI}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, boolean modern) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        resources.add(peer);
        if (modern) {
            ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
            assertTrue(hello.hasFeature(ProtocolInfo.FEATURE_GROUP_CALL));
            assertEquals(4, hello.getMaxGroupCallParticipants());
        }
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    private DatagramSocket udp() throws IOException {
        DatagramSocket socket = new DatagramSocket(0, LOOPBACK);
        socket.setSoTimeout(1500);
        resources.add(socket::close);
        return socket;
    }

    private static void send(DatagramSocket socket, byte[] data, int port) throws IOException {
        socket.send(new DatagramPacket(data, data.length, LOOPBACK, port));
    }

    private static byte[] receive(DatagramSocket socket, int timeoutMillis) throws IOException {
        socket.setSoTimeout(timeoutMillis);
        byte[] buffer = new byte[GroupMediaPacket.MAX_PACKET_LENGTH + 16];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        try {
            socket.receive(packet);
        } catch (SocketTimeoutException timeout) {
            return null;
        }
        byte[] data = new byte[packet.getLength()];
        System.arraycopy(packet.getData(), packet.getOffset(), data, 0, packet.getLength());
        return data;
    }

    private static GroupCallDTO awaitCall(Peer peer, Predicate<GroupCallDTO> condition) throws Exception {
        for (int attempt = 0; attempt < 10; attempt++) {
            GroupCallDTO call = JsonUtils.fromJson(peer.awaitEvent("GROUP_CALL_UPDATED").data(), GroupCallDTO.class);
            assertEquals(0, call.getMediaToken(), "Sự kiện không được chứa mã media");
            if (condition.test(call)) return call;
        }
        fail("Không nhận được cập nhật cuộc gọi mong đợi");
        return null;
    }

    @Test
    void threeParticipantsExchangeAudioAndVideoThroughAuthenticatedRelay() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        Peer dung = connect(DUNG, false);
        Peer ngoai = connect(NGOAI, true);
        long groupId = JsonUtils.fromJson(an.ok(ActionType.GROUP_CREATE,
                new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm học", List.of(BINH, CHI, DUNG))),
                ConversationDTO.class).getGroupId();

        GroupCallDTO started = JsonUtils.fromJson(an.ok(ActionType.GROUP_CALL_START,
                GroupCallCommandDTO.start(groupId, "VIDEO")), GroupCallDTO.class);
        String callId = started.getCallId();
        assertNotEquals(0, started.getMediaToken());
        assertEquals(audioRelay.getSnapshot().port(), started.getAudioPort());
        assertEquals(videoRelay.getSnapshot().port(), started.getVideoPort());
        GroupCallDTO invite = awaitCall(binh, call -> GroupCallDTO.CHANGE_STARTED.equals(call.getChange()));
        assertEquals(GroupCallParticipantDTO.INVITED, invite.participant(BINH).getState());
        awaitCall(chi, call -> GroupCallDTO.CHANGE_STARTED.equals(call.getChange()));


        assertEquals(StatusCode.FORBIDDEN, ngoai.request(ActionType.GROUP_CALL_JOIN,
                GroupCallCommandDTO.forCall(callId)).status());
        assertEquals(StatusCode.FORBIDDEN, ngoai.request(ActionType.GROUP_CALL_GET_ACTIVE,
                GroupCallCommandDTO.forGroup(groupId)).status());
        ngoai.assertNoEvent("GROUP_CALL_UPDATED", 100);

        assertTrue(dung.events.stream().noneMatch(event -> event.type().startsWith("GROUP_")));
        assertEquals(StatusCode.BAD_REQUEST, dung.request(ActionType.GROUP_CALL_JOIN,
                GroupCallCommandDTO.forCall(callId)).status());

        long tokenBinh = JsonUtils.fromJson(binh.ok(ActionType.GROUP_CALL_JOIN, GroupCallCommandDTO.forCall(callId)),
                GroupCallDTO.class).getMediaToken();
        long tokenChi = JsonUtils.fromJson(chi.ok(ActionType.GROUP_CALL_JOIN, GroupCallCommandDTO.forCall(callId)),
                GroupCallDTO.class).getMediaToken();
        GroupCallDTO joined = awaitCall(an, call -> call.joinedCount() == 3);
        assertEquals(3, joined.joinedCount());

        int audioPort = started.getAudioPort();
        int videoPort = started.getVideoPort();
        DatagramSocket anAudio = udp(), binhAudio = udp(), chiAudio = udp();
        DatagramSocket anVideo = udp(), binhVideo = udp(), chiVideo = udp();
        send(anAudio, GroupMediaPacket.keepAlive(started.getMediaToken(), 0), audioPort);
        send(binhAudio, GroupMediaPacket.keepAlive(tokenBinh, 0), audioPort);
        send(chiAudio, GroupMediaPacket.keepAlive(tokenChi, 0), audioPort);
        send(anVideo, GroupMediaPacket.keepAlive(started.getMediaToken(), 0), videoPort);
        send(binhVideo, GroupMediaPacket.keepAlive(tokenBinh, 0), videoPort);
        send(chiVideo, GroupMediaPacket.keepAlive(tokenChi, 0), videoPort);
        Thread.sleep(200);

        byte[] pcm = new byte[640];
        pcm[10] = 7;
        send(anAudio, GroupMediaPacket.audio(started.getMediaToken(), 1, pcm, 0, pcm.length), audioPort);
        byte[] atBinh = receive(binhAudio, 1500);
        byte[] atChi = receive(chiAudio, 1500);
        assertNotNull(atBinh);
        assertNotNull(atChi);
        assertEquals(AN, GroupMediaPacket.readId(atBinh, 0), "Bên nhận biết người nói qua userId");
        assertEquals(7, atChi[GroupMediaPacket.HEADER_LENGTH + 10]);
        assertNull(receive(anAudio, 300), "Không phát lại tiếng của chính mình");

        byte[] jpeg = new byte[1800];
        send(binhVideo, GroupMediaPacket.videoChunk(tokenBinh, 1, 5, 0, 2, jpeg, 0, 1200), videoPort);
        GroupMediaPacket.VideoChunk chunk = GroupMediaPacket.readVideoChunk(receive(anVideo, 1500), 0,
                GroupMediaPacket.VIDEO_HEADER_LENGTH + 1200);
        assertNotNull(chunk);
        assertEquals(BINH, chunk.senderId());
        assertEquals(5, chunk.frameId());
        assertNotNull(receive(chiVideo, 1500));


        DatagramSocket attacker = udp();
        send(attacker, GroupMediaPacket.audio(tokenBinh ^ 0x5A5AL, 1, pcm, 0, pcm.length), audioPort);
        assertNull(receive(anAudio, 300));


        an.ok(ActionType.GROUP_REMOVE_MEMBER, GroupCommandDTO.forUser(groupId, CHI));
        GroupCallDTO afterRemoval = awaitCall(binh, call -> call.participant(CHI) != null
                && GroupCallParticipantDTO.REMOVED.equals(call.participant(CHI).getState()));
        assertEquals(2, afterRemoval.joinedCount());
        send(anAudio, GroupMediaPacket.audio(started.getMediaToken(), 2, pcm, 0, pcm.length), audioPort);
        assertNotNull(receive(binhAudio, 1500));
        assertNull(receive(chiAudio, 400), "Người bị xóa không còn nhận âm thanh");
        send(chiAudio, GroupMediaPacket.audio(tokenChi, 3, pcm, 0, pcm.length), audioPort);
        assertNull(receive(binhAudio, 400), "Người bị xóa không còn gửi âm thanh");
        assertEquals(StatusCode.FORBIDDEN, chi.request(ActionType.GROUP_CALL_JOIN,
                GroupCallCommandDTO.forCall(callId)).status());


        assertEquals(StatusCode.FORBIDDEN, binh.request(ActionType.GROUP_CALL_END,
                GroupCallCommandDTO.forCall(callId)).status());
        an.ok(ActionType.GROUP_CALL_END, GroupCallCommandDTO.forCall(callId));
        GroupCallDTO ended = awaitCall(binh, call -> GroupCallDTO.ENDED.equals(call.getStatus()));
        assertEquals("ENDED_BY_USER", ended.getEndReason());
        send(binhAudio, GroupMediaPacket.audio(tokenBinh, 4, pcm, 0, pcm.length), audioPort);
        assertNull(receive(anAudio, 300), "Kết thúc thì mọi mã đều hết hiệu lực");
        GroupCallDTO[] history = JsonUtils.fromJson(binh.ok(ActionType.GROUP_CALL_HISTORY,
                GroupCallCommandDTO.forGroup(groupId)), GroupCallDTO[].class);
        assertEquals(1, history.length);
        assertEquals(3, history[0].getPeakParticipants());
    }

    @Test
    void disconnectingParticipantLeavesCallAndOneToOneBusyIsShared() throws Exception {
        Peer an = connect(AN, true);
        Peer binh = connect(BINH, true);
        Peer chi = connect(CHI, true);
        long groupId = JsonUtils.fromJson(an.ok(ActionType.GROUP_CREATE,
                new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm", List.of(BINH, CHI))),
                ConversationDTO.class).getGroupId();
        String callId = JsonUtils.fromJson(an.ok(ActionType.GROUP_CALL_START,
                GroupCallCommandDTO.start(groupId, "AUDIO")), GroupCallDTO.class).getCallId();
        binh.ok(ActionType.GROUP_CALL_JOIN, GroupCallCommandDTO.forCall(callId));
        chi.ok(ActionType.GROUP_CALL_JOIN, GroupCallCommandDTO.forCall(callId));


        assertEquals(StatusCode.BAD_REQUEST, chi.request(ActionType.REQUEST_CALL,
                new com.studyconnect.common.dto.CallRequestDTO(BINH, "AUDIO")).status());

        chi.close();
        GroupCallDTO update = awaitCall(an, call -> call.participant(CHI) != null
                && GroupCallParticipantDTO.LEFT.equals(call.participant(CHI).getState()));
        assertEquals("DISCONNECTED", update.participant(CHI).getLeaveReason());
        assertTrue(update.isActive());
        assertFalse(groupCalls.isInCall(CHI));
    }
}
