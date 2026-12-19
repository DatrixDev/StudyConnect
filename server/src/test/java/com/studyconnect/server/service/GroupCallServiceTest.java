package com.studyconnect.server.service;

import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.protocol.GroupMediaPacket;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import com.studyconnect.server.network.udp.GroupMediaRouter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;


class GroupCallServiceTest {
    private final AtomicLong now = new AtomicLong(1_000_000L);
    private InMemoryUserDAO users;
    private GroupChatService groups;
    private GroupMediaRouter router;
    private GroupCallService calls;
    private long groupId;

    @BeforeEach
    void setUp() throws Exception {
        users = new InMemoryUserDAO();
        users.add(1, "an", "An");
        users.add(2, "binh", "Bình");
        users.add(3, "chi", "Chi");
        users.add(4, "dung", "Dũng");
        users.add(9, "ngoai", "Người ngoài");
        groups = new GroupChatService(new InMemoryGroupChatDAO(users), users, 10);
        groupId = groups.create(1, new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm Java",
                List.of(2L, 3L, 4L))).groupId();
        InetAddress loopback = InetAddress.getLoopbackAddress();
        router = new GroupMediaRouter(userId -> Set.of(loopback));
        calls = new GroupCallService(groups, null, router, 3, 45, now::get, false);
    }

    @AfterEach
    void tearDown() {
        calls.close();
    }

    @Test
    void encryptedCallSharesOneKeyPrivatelyAndRejectsOldClients() throws Exception {
        GroupCallService.Result started = calls.start(1, groupId, "AUDIO", true);
        String key = started.call().getMediaKey();
        assertNotNull(MediaCrypto.fromKey(key), "Người bắt đầu nhận khóa hợp lệ");
        assertNull(started.update().call().getMediaKey(), "Sự kiện phát cho cả nhóm không có khóa");
        String callId = started.call().getCallId();

        IllegalStateException old = assertThrows(IllegalStateException.class, () -> calls.join(2, callId, false));
        assertTrue(old.getMessage().contains("cập nhật"), old.getMessage());
        assertFalse(calls.isInCall(2), "Client cũ không được vào cuộc gọi mã hóa");
        GroupCallService.Result joined = calls.join(2, callId, true);
        assertEquals(key, joined.call().getMediaKey(), "Cả cuộc gọi dùng chung một khóa");
        assertNull(joined.update().call().getMediaKey());
        assertNotEquals(started.call().getMediaToken(), joined.call().getMediaToken());
    }

    @Test
    void callStartedByOldClientStaysUnencryptedForEveryone() throws Exception {
        GroupCallService.Result started = calls.start(1, groupId, "AUDIO", false);
        assertNull(started.call().getMediaKey());
        GroupCallService.Result joined = calls.join(2, started.call().getCallId(), true);
        assertNull(joined.call().getMediaKey(), "Client mới tham gia cuộc gọi dạng rõ như trước");
        assertNull(calls.start(3, groupId, "AUDIO", true).call().getMediaKey());
    }

    @Test
    void startInvitesAllMembersAndIssuesTokenOnlyToCaller() throws Exception {
        GroupCallService.Result result = calls.start(1, groupId, "video");
        GroupCallDTO forCaller = result.call();
        assertNotEquals(0, forCaller.getMediaToken());
        assertEquals(0, result.update().call().getMediaToken(), "Sự kiện phát cho nhóm không có mã media");
        assertEquals("VIDEO", forCaller.getType());
        assertEquals(4, forCaller.getParticipants().size());
        assertEquals(GroupCallParticipantDTO.JOINED, forCaller.participant(1).getState());
        assertEquals(GroupCallParticipantDTO.INVITED, forCaller.participant(2).getState());
        assertEquals(3, forCaller.getMaxParticipants());
        assertTrue(calls.isInCall(1));

        GroupCallService.Result second = calls.start(2, groupId, "AUDIO");
        assertEquals(forCaller.getCallId(), second.call().getCallId(), "Nhóm đã có cuộc gọi thì tham gia cuộc đó");
        assertEquals(GroupCallDTO.CHANGE_JOINED, second.call().getChange());
    }

    @Test
    void outsidersAndRemovedMembersCannotStartJoinViewOrUseMedia() throws Exception {
        String callId = calls.start(1, groupId, "AUDIO").call().getCallId();
        assertThrows(SecurityException.class, () -> calls.start(9, groupId, "AUDIO"));
        assertThrows(SecurityException.class, () -> calls.join(9, callId));
        assertThrows(SecurityException.class, () -> calls.active(9, groupId));
        assertThrows(SecurityException.class, () -> calls.history(9, groupId, 10));

        long token = calls.join(3, callId).call().getMediaToken();
        GroupChatService.GroupChange removed = groups.removeMember(1, GroupCommandDTO.forUser(groupId, 3));
        GroupCallService.Update update = calls.onMembershipLost(groupId, removed.removedUserIds(), false);
        assertEquals(GroupCallParticipantDTO.REMOVED, update.call().participant(3).getState());
        assertFalse(calls.isInCall(3));
        byte[] pcm = new byte[640];
        assertEquals(-1, router.route(GroupMediaRouter.CHANNEL_AUDIO, GroupMediaPacket.audio(token, 1, pcm, 0, 640), 0,
                GroupMediaPacket.HEADER_LENGTH + 640, InetAddress.getLoopbackAddress(), 5000,
                (data, offset, length, target) -> fail("Không được chuyển tiếp")), "Mã media bị thu hồi ngay");
        assertThrows(SecurityException.class, () -> calls.join(3, callId));
    }

    @Test
    void enforcesParticipantLimitAndOneCallAtATime() throws Exception {
        String callId = calls.start(1, groupId, "AUDIO").call().getCallId();
        calls.join(2, callId);
        calls.join(3, callId);
        IllegalStateException full = assertThrows(IllegalStateException.class, () -> calls.join(4, callId));
        assertTrue(full.getMessage().contains("3"));
        calls.leave(3, callId);
        assertNotNull(calls.join(4, callId).call());

        calls.setOtherCallBusy(userId -> userId == 3);
        assertThrows(IllegalStateException.class, () -> calls.join(3, callId), "Đang gọi 1–1 thì không vào gọi nhóm");
    }

    @Test
    void onlyStarterOrGroupManagersCanEndForEveryone() throws Exception {
        String callId = calls.start(2, groupId, "AUDIO").call().getCallId();
        calls.join(3, callId);
        calls.join(4, callId);
        assertThrows(SecurityException.class, () -> calls.end(3, callId), "Thành viên thường chỉ được rời");
        GroupCallService.Update ended = calls.end(1, callId);
        assertEquals(GroupCallDTO.ENDED, ended.call().getStatus());
        assertEquals("ENDED_BY_USER", ended.call().getEndReason());
        assertFalse(calls.isInCall(2));
        assertNull(calls.activeForGroup(groupId));
        assertThrows(NoSuchElementException.class, () -> calls.join(3, callId));
        List<GroupCallDTO> history = calls.history(4, groupId, 10);
        assertEquals(1, history.size());
        assertEquals(GroupCallParticipantDTO.LEFT, history.get(0).participant(4).getState());
    }

    @Test
    void invitationsExpireAndCallWithNobodyElseEnds() throws Exception {
        String callId = calls.start(1, groupId, "AUDIO").call().getCallId();
        assertNull(calls.decline(1, callId), "Người đã tham gia không từ chối được");
        assertNotNull(calls.decline(2, callId));
        now.addAndGet(46_000);

        List<GroupCallService.Update> updates = calls.checkTimeouts();
        assertEquals(1, updates.size());
        GroupCallDTO ended = updates.get(0).call();
        assertEquals(GroupCallDTO.ENDED, ended.getStatus());
        assertEquals(GroupCallParticipantDTO.DECLINED, ended.participant(2).getState());
        assertEquals(GroupCallParticipantDTO.MISSED, ended.participant(3).getState());
        assertFalse(calls.isInCall(1));
    }

    @Test
    void participantWithoutMediaIsRemovedAfterThirtySeconds() throws Exception {
        String callId = calls.start(1, groupId, "AUDIO").call().getCallId();
        long tokenBinh = calls.join(2, callId).call().getMediaToken();
        long tokenAn = calls.start(1, groupId, "AUDIO").call().getMediaToken(); // tham gia lại: mã mới
        calls.join(3, callId);
        now.addAndGet(20_000);
        keepAlive(tokenAn);
        keepAlive(tokenBinh);
        now.addAndGet(15_000);
        List<GroupCallService.Update> updates = calls.checkTimeouts();
        assertEquals(1, updates.size());
        GroupCallDTO call = updates.get(0).call();
        assertEquals("MEDIA_TIMEOUT", call.participant(3).getLeaveReason());
        assertEquals(2, call.joinedCount());
        assertTrue(call.isActive());
    }

    private void keepAlive(long token) throws Exception {
        byte[] packet = GroupMediaPacket.keepAlive(token, 0);

        router.route(GroupMediaRouter.CHANNEL_AUDIO, packet, 0, packet.length, InetAddress.getLoopbackAddress(),
                6000, (data, offset, length, target) -> { });
    }

    @Test
    void disconnectAndDisbandReleaseParticipants() throws Exception {
        String callId = calls.start(1, groupId, "AUDIO").call().getCallId();
        calls.join(2, callId);
        calls.join(3, callId);
        GroupCallService.Update update = calls.disconnectUser(3);
        assertEquals("DISCONNECTED", update.call().participant(3).getLeaveReason());
        assertFalse(calls.isInCall(3));
        GroupCallService.Update disbanded = calls.onMembershipLost(groupId, List.of(1L, 2L), true);
        assertEquals("GROUP_DISBANDED", disbanded.call().getEndReason());
        assertEquals(0, router.activeParticipants());
    }

    @Test
    void mediaStateIsSharedOnlyForJoinedParticipants() throws Exception {
        String callId = calls.start(1, groupId, "VIDEO").call().getCallId();
        GroupCallService.Update update = calls.setMediaState(1, callId, false, true);
        assertFalse(update.call().participant(1).isMicEnabled());
        assertNull(calls.setMediaState(1, callId, false, true), "Không đổi thì không phát sự kiện");
        assertThrows(SecurityException.class, () -> calls.setMediaState(2, callId, true, true));
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new GroupCallService(groups, null, router, 2, 45));
        assertThrows(IllegalArgumentException.class, () -> new GroupCallService(groups, null, router, 9, 45));
        assertThrows(IllegalArgumentException.class, () -> calls.start(1, groupId, "SCREEN"));
    }
}
