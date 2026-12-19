package com.studyconnect.server.service;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GetGroupMessagesDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.SendGroupMessageDTO;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


class GroupChatServiceTest {
    private InMemoryUserDAO users;
    private InMemoryGroupChatDAO dao;
    private GroupChatService service;

    @BeforeEach
    void setUp() {
        users = new InMemoryUserDAO();
        users.add(1, "an", "An");
        users.add(2, "binh", "Bình");
        users.add(3, "chi", "Chi");
        users.add(4, "dung", "Dũng");
        users.add(5, "em", "Em");
        users.add(9, "ngoai", "Người ngoài");
        dao = new InMemoryGroupChatDAO(users);
        service = new GroupChatService(dao, users, 5);
    }

    private long createGroup(String requestId) throws Exception {
        GroupChatService.GroupChange change = service.create(1, new CreateGroupDTO(requestId, "  Nhóm   Java ",
                List.of(2L, 3L)));
        return change.groupId();
    }

    private MessageDTO send(long userId, long groupId, String clientId, String text) throws Exception {
        return service.send(userId, new SendGroupMessageDTO(groupId, clientId, text)).message();
    }

    @Test
    void createsGroupWithOwnerMembersAndSystemMessageIdempotently() throws Exception {
        String requestId = UUID.randomUUID().toString();
        GroupChatService.GroupChange first = service.create(1, new CreateGroupDTO(requestId, "  Nhóm   Java ",
                List.of(2L, 3L, 1L, 2L)));
        assertTrue(first.changed());
        assertEquals("Nhóm Java", first.groupName());
        assertEquals(List.of(1L, 2L, 3L), first.recipientIds());
        assertNotNull(first.systemMessage());
        assertTrue(first.systemMessage().isSystemMessage());

        GroupChatService.GroupChange retry = service.create(1, new CreateGroupDTO(requestId, "Nhóm Java",
                List.of(2L, 3L)));
        assertFalse(retry.changed(), "Gửi lại cùng requestId không tạo nhóm thứ hai");
        assertEquals(first.groupId(), retry.groupId());
        assertEquals(1, dao.countGroups());

        List<GroupMemberDTO> members = service.detail(1, first.groupId(), Set.of(2L)).getMembers();
        assertEquals(GroupMemberDTO.OWNER, members.get(0).getRole());
        assertTrue(members.stream().filter(m -> m.getUserId() == 2).findFirst().orElseThrow().isOnline());
    }

    @Test
    void rejectsInvalidGroupCreation() {
        String id = UUID.randomUUID().toString();
        assertThrows(IllegalArgumentException.class,
                () -> service.create(1, new CreateGroupDTO(id, "Nhóm", List.of(2L))), "cần ít nhất 2 người khác");
        assertThrows(IllegalArgumentException.class,
                () -> service.create(1, new CreateGroupDTO(id, " ", List.of(2L, 3L))));
        assertThrows(IllegalArgumentException.class,
                () -> service.create(1, new CreateGroupDTO("not-a-uuid", "Nhóm", List.of(2L, 3L))));
        assertThrows(IllegalArgumentException.class,
                () -> service.create(1, new CreateGroupDTO(id, "x".repeat(101), List.of(2L, 3L))));
        assertThrows(IllegalArgumentException.class,
                () -> service.create(1, new CreateGroupDTO(id, "Nhóm", List.of(2L, 3L, 4L, 5L, 9L))),
                "vượt giới hạn 5 thành viên");
        users.lock(3);
        assertThrows(NoSuchElementException.class,
                () -> service.create(1, new CreateGroupDTO(id, "Nhóm", List.of(2L, 3L))), "tài khoản bị khóa");
    }

    @Test
    void outsiderCannotReadSendOrViewByGuessingGroupId() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        assertThrows(SecurityException.class, () -> send(9, groupId, UUID.randomUUID().toString(), "xin chào"));
        assertThrows(SecurityException.class,
                () -> service.messages(9, new GetGroupMessagesDTO(groupId, null, null, 20)));
        assertThrows(SecurityException.class, () -> service.detail(9, groupId, Set.of()));
        assertThrows(SecurityException.class, () -> service.markRead(9, groupId, 0));
        assertThrows(SecurityException.class, () -> service.messages(9, new GetGroupMessagesDTO(999, null, null, 20)));
        assertTrue(service.listConversations(9).isEmpty());
    }

    @Test
    void retryWithSameClientIdDoesNotDuplicateAndCannotBeReusedInAnotherGroup() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        long otherGroup = service.create(1, new CreateGroupDTO(UUID.randomUUID().toString(), "Nhóm 2",
                List.of(4L, 5L))).groupId();
        String clientId = UUID.randomUUID().toString();
        GroupChatService.SendOutcome first = service.send(1, new SendGroupMessageDTO(groupId, clientId, "Bài 1"));
        GroupChatService.SendOutcome retry = service.send(1, new SendGroupMessageDTO(groupId, clientId, "Bài 1"));
        assertTrue(first.created());
        assertFalse(retry.created());
        assertEquals(first.message().getId(), retry.message().getId());
        assertEquals(1, dao.countMessagesByClientId(clientId));
        assertThrows(IllegalStateException.class,
                () -> service.send(1, new SendGroupMessageDTO(otherGroup, clientId, "Bài 1")));

        assertTrue(service.send(2, new SendGroupMessageDTO(groupId, clientId, "Bài của Bình")).created());
    }

    @Test
    void newMemberSeesOnlyMessagesAfterJoiningAndRemovedMemberLosesAccess() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        MessageDTO before = send(2, groupId, UUID.randomUUID().toString(), "Trước khi Dũng vào");
        GroupChatService.GroupChange added = service.addMembers(1, GroupCommandDTO.forUsers(groupId, List.of(4L)));
        assertEquals(List.of(4L), added.targetUserIds());
        MessageDTO after = send(3, groupId, UUID.randomUUID().toString(), "Sau khi Dũng vào");

        List<MessageDTO> visible = service.messages(4, new GetGroupMessagesDTO(groupId, null, null, 50)).messages();
        assertTrue(visible.stream().noneMatch(m -> m.getId() == before.getId()), "Không thấy tin trước khi vào nhóm");
        assertTrue(visible.stream().anyMatch(m -> m.getId() == after.getId()));

        GroupChatService.GroupChange removed = service.removeMember(1, GroupCommandDTO.forUser(groupId, 4));
        assertEquals(List.of(4L), removed.removedUserIds());
        assertFalse(removed.recipientIds().contains(4L), "Người bị xóa không nhận sự kiện tiếp theo");
        assertThrows(SecurityException.class,
                () -> service.messages(4, new GetGroupMessagesDTO(groupId, null, null, 50)));
        assertThrows(SecurityException.class, () -> send(4, groupId, UUID.randomUUID().toString(), "còn gửi?"));
        assertTrue(service.listConversations(4).isEmpty());


        MessageDTO whileAway = send(2, groupId, UUID.randomUUID().toString(), "Lúc Dũng vắng");
        service.addMembers(1, GroupCommandDTO.forUsers(groupId, List.of(4L)));
        List<MessageDTO> again = service.messages(4, new GetGroupMessagesDTO(groupId, null, null, 50)).messages();
        assertTrue(again.stream().noneMatch(m -> m.getId() == whileAway.getId() || m.getId() == after.getId()));
    }

    @Test
    void enforcesRolePermissions() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        assertThrows(SecurityException.class, () -> service.rename(2, GroupCommandDTO.rename(groupId, "Đổi")));
        assertThrows(SecurityException.class,
                () -> service.addMembers(2, GroupCommandDTO.forUsers(groupId, List.of(4L))));
        assertThrows(SecurityException.class, () -> service.removeMember(2, GroupCommandDTO.forUser(groupId, 3)));
        assertThrows(SecurityException.class,
                () -> service.transferOwnership(2, GroupCommandDTO.forUser(groupId, 3)));

        dao.setRole(groupId, 2, GroupMemberDTO.ADMIN);
        dao.setRole(groupId, 3, GroupMemberDTO.ADMIN);
        assertThrows(SecurityException.class, () -> service.removeMember(2, GroupCommandDTO.forUser(groupId, 1)));
        assertThrows(SecurityException.class, () -> service.removeMember(2, GroupCommandDTO.forUser(groupId, 3)));
        service.addMembers(2, GroupCommandDTO.forUsers(groupId, List.of(4L)));
        assertTrue(service.removeMember(2, GroupCommandDTO.forUser(groupId, 4)).changed());
        GroupChatService.GroupChange renamed = service.rename(1, GroupCommandDTO.rename(groupId, "Nhóm Mới"));
        assertEquals("Nhóm Mới", renamed.groupName());
        assertThrows(IllegalStateException.class,
                () -> service.addMembers(1, GroupCommandDTO.forUsers(groupId, List.of(4L, 5L, 9L))), "vượt giới hạn");
    }

    @Test
    void ownerLeavingTransfersOwnershipAndLastMemberDisbands() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        dao.setRole(groupId, 3, GroupMemberDTO.ADMIN);
        GroupChatService.GroupChange left = service.leave(1, new GroupCommandDTO(groupId));
        assertEquals(GroupChangeEventDTO.MEMBER_LEFT, left.change());
        assertEquals(3L, left.ownerId(), "Ưu tiên quản trị viên khi chủ nhóm rời mà không chỉ định");
        assertEquals(List.of(1L), left.removedUserIds());

        GroupChatService.GroupChange transfer = service.transferOwnership(3, GroupCommandDTO.forUser(groupId, 2));
        assertEquals(2L, transfer.ownerId());
        assertEquals(GroupMemberDTO.MEMBER, dao.findMembership(groupId, 3).orElseThrow().role());

        service.leave(3, new GroupCommandDTO(groupId));
        GroupChatService.GroupChange last = service.leave(2, new GroupCommandDTO(groupId));
        assertEquals(GroupChangeEventDTO.DISBANDED, last.change());
        assertFalse(dao.findGroup(groupId).orElseThrow().active());
        assertThrows(SecurityException.class, () -> service.detail(2, groupId, Set.of()));
    }

    @Test
    void computesPerMemberDeliveredAndReadCounts() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        GroupChatService.SendOutcome sent = service.send(1, new SendGroupMessageDTO(groupId,
                UUID.randomUUID().toString(), "Có ai không?"));
        assertEquals(2, sent.message().getRecipientCount());
        assertEquals(0, sent.message().getReadCount());

        MessageDTO delivered = service.markDelivered(sent.message(), List.of(1L, 2L));
        assertEquals(1, delivered.getDeliveredCount(), "Không tính người gửi");
        assertEquals(MessageStatus.SENT, delivered.getStatus());

        GroupReceiptDTO receipt = service.markRead(2, groupId, sent.message().getId());
        assertNotNull(receipt);
        assertNull(service.markRead(2, groupId, sent.message().getId()), "Mốc không đổi thì không phát sự kiện");
        service.markRead(3, groupId, 0);
        List<MessageDTO> page = service.messages(1, new GetGroupMessagesDTO(groupId, null, null, 10)).messages();
        MessageDTO mine = page.stream().filter(m -> m.getId() == sent.message().getId()).findFirst().orElseThrow();
        assertEquals(2, mine.getReadCount());
        assertEquals(MessageStatus.READ, mine.getStatus());

        ConversationDTO forChi = service.listConversations(3).get(0);
        assertEquals(0, forChi.getUnreadCount());
        send(2, groupId, UUID.randomUUID().toString(), "Mới");
        assertEquals(1, service.listConversations(3).get(0).getUnreadCount());
    }

    @Test
    void paginatesHistoryOldestFirstWithinPage() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        for (int i = 0; i < 7; i++) send(2, groupId, UUID.randomUUID().toString(), "Tin " + i);
        List<MessageDTO> latest = service.messages(3, new GetGroupMessagesDTO(groupId, null, null, 3)).messages();
        assertEquals(List.of("Tin 4", "Tin 5", "Tin 6"), latest.stream().map(MessageDTO::getContent).toList());
        List<MessageDTO> older = service.messages(3,
                new GetGroupMessagesDTO(groupId, latest.get(0).getId(), null, 3)).messages();
        assertEquals(List.of("Tin 1", "Tin 2", "Tin 3"), older.stream().map(MessageDTO::getContent).toList());
        List<MessageDTO> newer = service.messages(3,
                new GetGroupMessagesDTO(groupId, null, older.get(2).getId(), 2)).messages();
        assertEquals(List.of("Tin 4", "Tin 5"), newer.stream().map(MessageDTO::getContent).toList());
        assertThrows(IllegalArgumentException.class, () -> service.messages(3,
                new GetGroupMessagesDTO(groupId, 5L, 1L, 3)));
    }

    @Test
    void validatesMessageContent() throws Exception {
        long groupId = createGroup(UUID.randomUUID().toString());
        assertThrows(IllegalArgumentException.class, () -> send(1, groupId, UUID.randomUUID().toString(), "   "));
        assertThrows(IllegalArgumentException.class,
                () -> send(1, groupId, UUID.randomUUID().toString(), "a".repeat(5001)));
        assertThrows(IllegalArgumentException.class, () -> send(1, groupId, "abc", "Xin chào"));
    }
}
