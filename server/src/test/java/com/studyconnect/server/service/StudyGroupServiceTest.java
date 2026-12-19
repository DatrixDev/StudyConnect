package com.studyconnect.server.service;

import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupEventDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryStudyGroupDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


class StudyGroupServiceTest {
    private static final long AN = 1, BINH = 2, CHI = 3, DUNG = 4, EM = 5;

    private InMemoryUserDAO users;
    private InMemoryGroupChatDAO chats;
    private GroupChatService groups;
    private StudyGroupService study;

    @BeforeEach
    void setUp() {
        users = new InMemoryUserDAO();
        users.add(AN, "an", "An");
        users.add(BINH, "binh", "Bình");
        users.add(CHI, "chi", "Chi");
        users.add(DUNG, "dung", "Dũng");
        users.add(EM, "em", "Em");
        chats = new InMemoryGroupChatDAO(users);
        groups = new GroupChatService(chats, users, 4);
        study = new StudyGroupService(new InMemoryStudyGroupDAO(chats, users), groups, users);
    }

    private StudyGroupDTO create(long owner, String name, String visibility, String policy) throws Exception {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setRequestId(UUID.randomUUID().toString());
        command.setName(name);
        command.setSubject("Cấu trúc dữ liệu");
        command.setDescription("Ôn thi cuối kỳ");
        command.setGroupType(StudyGroupDTO.TYPE_SUBJECT);
        command.setVisibility(visibility);
        command.setJoinPolicy(policy);
        return study.create(owner, command).value();
    }

    private static StudyGroupCommandDTO forGroup(long id) {
        return StudyGroupCommandDTO.forGroup(id);
    }

    private StudyGroupDTO join(long userId, long groupId) throws Exception {
        return study.join(userId, forGroup(groupId)).value();
    }

    @Test
    void createsGroupBackedByChatGroupAndRetryDoesNotDuplicate() throws Exception {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setRequestId(UUID.randomUUID().toString());
        command.setName("  CTDL   K66 ");
        command.setSubject("Cấu trúc dữ liệu");
        command.setVisibility(StudyGroupDTO.PUBLIC);
        command.setJoinPolicy(StudyGroupDTO.JOIN_OPEN);
        StudyGroupService.Outcome<StudyGroupDTO> first = study.create(AN, command);
        StudyGroupDTO group = first.value();
        assertEquals("CTDL K66", group.getName());
        assertEquals(GroupMemberDTO.OWNER, group.getMyRole());
        assertEquals(1, group.getMemberCount(), "Nhóm học tập chỉ cần người tạo");
        assertNotNull(first.groupChange(), "Hội thoại nhóm xuất hiện trong Tin nhắn của người tạo");
        assertEquals(StudyGroupEventDTO.CREATED, first.event().getChange());
        assertEquals(1, groups.listConversations(AN).size());

        StudyGroupService.Outcome<StudyGroupDTO> retry = study.create(AN, command);
        assertEquals(group.getId(), retry.value().getId());
        assertNull(retry.event(), "Gửi lại không tạo nhóm thứ hai");
        assertEquals(1, study.search(AN, StudyGroupCommandDTO.search("", "MINE", null, 0, 20)).size());

        StudyGroupCommandDTO invalid = new StudyGroupCommandDTO();
        invalid.setRequestId(UUID.randomUUID().toString());
        invalid.setName("Nhóm");
        assertThrows(IllegalArgumentException.class, () -> study.create(AN, invalid), "Thiếu môn học/chủ đề");
        invalid.setSubject("Toán");
        invalid.setDescription("x".repeat(StudyGroupService.MAX_DESCRIPTION_LENGTH + 1));
        assertThrows(IllegalArgumentException.class, () -> study.create(AN, invalid));
    }

    @Test
    void privateGroupsAreHiddenFromOutsidersAndOnlyJoinableByInvite() throws Exception {
        StudyGroupDTO open = create(AN, "Giải tích công khai", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_OPEN);
        StudyGroupDTO hidden = create(AN, "Nhóm kín", StudyGroupDTO.PRIVATE, StudyGroupDTO.JOIN_OPEN);
        assertEquals(StudyGroupDTO.JOIN_INVITE_ONLY, hidden.getJoinPolicy(), "Nhóm riêng tư chỉ qua lời mời");

        List<StudyGroupDTO> found = study.search(BINH, StudyGroupCommandDTO.search("nhóm", null, null, 0, 20));
        assertTrue(found.isEmpty(), "Tìm 'nhóm' không lộ nhóm riêng tư");
        found = study.search(BINH, StudyGroupCommandDTO.search("", null, null, 0, 20));
        assertEquals(List.of(open.getId()), found.stream().map(StudyGroupDTO::getId).toList());
        assertThrows(NoSuchElementException.class, () -> study.get(BINH, hidden.getId()), "Giống ID không tồn tại");
        assertThrows(NoSuchElementException.class, () -> study.get(BINH, 999));
        assertThrows(NoSuchElementException.class, () -> join(BINH, hidden.getId()));
        assertThrows(NoSuchElementException.class, () -> study.posts(BINH, forGroup(hidden.getId())));

        List<Long> invited = study.invite(AN, StudyGroupCommandDTO.invite(hidden.getId(), List.of(BINH, CHI))).value();
        assertEquals(List.of(BINH, CHI), invited);
        StudyGroupDTO seenByInvitee = study.get(BINH, hidden.getId());
        assertEquals(StudyGroupRequestDTO.KIND_INVITE, seenByInvitee.getMyPendingKind());
        assertFalse(seenByInvitee.isMember());
        assertThrows(SecurityException.class, () -> study.posts(BINH, forGroup(hidden.getId())),
                "Được mời chưa phải thành viên");

        StudyGroupRequestDTO invite = study.myRequests(BINH).get(0);
        assertTrue(invite.isInvite());
        StudyGroupService.Outcome<StudyGroupDTO> accepted = study.decide(BINH,
                StudyGroupCommandDTO.decide(invite.getId(), true));
        assertTrue(accepted.value().isMember());
        assertTrue(accepted.groupChange().changed());
        assertTrue(groups.activeMemberIds(hidden.getChatGroupId()).contains(BINH), "Chung danh sách với nhóm chat");

        StudyGroupRequestDTO chiInvite = study.myRequests(CHI).get(0);
        study.decide(CHI, StudyGroupCommandDTO.decide(chiInvite.getId(), false));
        assertThrows(NoSuchElementException.class, () -> study.get(CHI, hidden.getId()), "Từ chối thì không còn thấy");
        assertThrows(IllegalStateException.class, () -> study.decide(CHI, StudyGroupCommandDTO.decide(chiInvite.getId(), true)));
    }

    @Test
    void approvalFlowRequiresManagerAndSupportsCancelAndReject() throws Exception {
        StudyGroupDTO group = create(AN, "Lớp CNPM", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_APPROVAL);
        StudyGroupDTO pending = join(BINH, group.getId());
        assertFalse(pending.isMember());
        assertEquals(StudyGroupRequestDTO.KIND_REQUEST, pending.getMyPendingKind());
        assertEquals(pending.getMyPendingKind(), join(BINH, group.getId()).getMyPendingKind(), "Gửi lại không tạo yêu cầu thứ hai");
        assertEquals(1, study.get(AN, group.getId()).getPendingRequestCount());
        assertThrows(SecurityException.class, () -> study.requests(BINH, group.getId()));

        long requestId = study.requests(AN, group.getId()).get(0).getId();
        assertThrows(SecurityException.class, () -> study.decide(BINH, StudyGroupCommandDTO.decide(requestId, true)),
                "Không tự duyệt yêu cầu của mình");
        join(CHI, group.getId());
        assertThrows(NoSuchElementException.class, () -> study.decide(CHI, StudyGroupCommandDTO.decide(requestId, true)),
                "Người ngoài không thấy yêu cầu của người khác");

        StudyGroupService.Outcome<StudyGroupDTO> approved = study.decide(AN, StudyGroupCommandDTO.decide(requestId, true));
        assertTrue(approved.recipients().contains(BINH));
        assertEquals(GroupMemberDTO.MEMBER, study.get(BINH, group.getId()).getMyRole());
        assertThrows(IllegalStateException.class, () -> study.decide(AN, StudyGroupCommandDTO.decide(requestId, true)));

        study.cancelRequest(CHI, forGroup(group.getId()));
        assertNull(study.get(CHI, group.getId()).getMyPendingKind());
        join(DUNG, group.getId());
        long dungRequest = study.requests(AN, group.getId()).get(0).getId();
        study.decide(AN, StudyGroupCommandDTO.decide(dungRequest, false));
        assertFalse(study.get(DUNG, group.getId()).isMember());


        join(CHI, group.getId());
        join(DUNG, group.getId());
        join(EM, group.getId());
        List<StudyGroupRequestDTO> waiting = study.requests(AN, group.getId());
        study.decide(AN, StudyGroupCommandDTO.decide(waiting.get(0).getId(), true));
        study.decide(AN, StudyGroupCommandDTO.decide(waiting.get(1).getId(), true));
        assertThrows(IllegalStateException.class,
                () -> study.decide(AN, StudyGroupCommandDTO.decide(waiting.get(2).getId(), true)));
        assertEquals(1, study.requests(AN, group.getId()).size(), "Yêu cầu bị nhóm đầy được mở lại");
    }

    @Test
    void adminRoleComesFromChatGroupAndOwnershipTransferIsShared() throws Exception {
        StudyGroupDTO group = create(AN, "Nhóm Java", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_OPEN);
        join(BINH, group.getId());
        join(CHI, group.getId());
        assertThrows(SecurityException.class, () -> study.invite(BINH, StudyGroupCommandDTO.invite(group.getId(), List.of(DUNG))));
        assertThrows(SecurityException.class,
                () -> groups.setRole(BINH, GroupCommandDTO.setRole(group.getChatGroupId(), CHI, GroupMemberDTO.ADMIN)));
        assertTrue(groups.setRole(AN, GroupCommandDTO.setRole(group.getChatGroupId(), BINH, GroupMemberDTO.ADMIN)).changed());
        assertTrue(study.get(BINH, group.getId()).isManager());
        assertEquals(List.of(DUNG), study.invite(BINH, StudyGroupCommandDTO.invite(group.getId(), List.of(DUNG))).value());

        groups.leave(AN, new GroupCommandDTO(group.getChatGroupId()));
        StudyGroupDTO afterLeave = study.get(BINH, group.getId());
        assertEquals(BINH, afterLeave.getOwnerId(), "Quản trị viên lâu nhất trở thành chủ nhóm");
        assertTrue(afterLeave.isOwner());
        assertFalse(study.get(AN, group.getId()).isMember());
        assertThrows(SecurityException.class, () -> study.posts(AN, forGroup(group.getId())));
    }

    @Test
    void postsAreMembersOnlyDeduplicatedAndRevokedOnRemoval() throws Exception {
        StudyGroupDTO group = create(AN, "Nhóm Mạng", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_OPEN);
        join(BINH, group.getId());
        join(CHI, group.getId());
        String requestId = UUID.randomUUID().toString();
        StudyGroupService.Outcome<StudyGroupPostDTO> first = study.createPost(BINH,
                StudyGroupCommandDTO.post(group.getId(), 0, requestId, "  Ai có đề năm ngoái không?  "));
        assertEquals("Ai có đề năm ngoái không?", first.value().getContent());
        assertEquals(Set.of(AN, BINH, CHI), first.recipients());
        StudyGroupService.Outcome<StudyGroupPostDTO> retry = study.createPost(BINH,
                StudyGroupCommandDTO.post(group.getId(), 0, requestId, "Ai có đề năm ngoái không?"));
        assertEquals(first.value().getId(), retry.value().getId());
        assertNull(retry.event(), "Gửi lại không đăng trùng");

        StudyGroupPostDTO reply = study.createPost(CHI, StudyGroupCommandDTO.post(group.getId(), first.value().getId(),
                UUID.randomUUID().toString(), "Mình có")).value();
        assertThrows(IllegalArgumentException.class, () -> study.createPost(AN, StudyGroupCommandDTO.post(group.getId(),
                reply.getId(), UUID.randomUUID().toString(), "Trả lời lồng")));
        assertThrows(IllegalArgumentException.class, () -> study.createPost(AN, StudyGroupCommandDTO.post(group.getId(),
                0, UUID.randomUUID().toString(), "   ")));
        assertThrows(SecurityException.class, () -> study.createPost(DUNG, StudyGroupCommandDTO.post(group.getId(),
                0, UUID.randomUUID().toString(), "Người ngoài")));

        List<StudyGroupPostDTO> page = study.posts(AN, forGroup(group.getId()));
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).getReplies().size());
        assertTrue(page.get(0).isCanDelete(), "Chủ nhóm xóa được bài");
        assertFalse(study.posts(CHI, forGroup(group.getId())).get(0).isCanDelete());
        StudyGroupCommandDTO delete = new StudyGroupCommandDTO();
        delete.setPostId(first.value().getId());
        assertThrows(SecurityException.class, () -> study.deletePost(CHI, delete));

        groups.removeMember(AN, GroupCommandDTO.forUser(group.getChatGroupId(), BINH));
        assertThrows(SecurityException.class, () -> study.posts(BINH, forGroup(group.getId())), "Bị xóa thì mất quyền ngay");
        assertThrows(SecurityException.class, () -> study.deletePost(BINH, delete));
        study.deletePost(AN, delete);
        assertTrue(study.posts(CHI, forGroup(group.getId())).isEmpty());
    }

    @Test
    void switchingToPrivateCancelsRequestsAndRenamesChat() throws Exception {
        StudyGroupDTO group = create(AN, "Nhóm OOP", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_APPROVAL);
        join(BINH, group.getId());
        StudyGroupCommandDTO update = forGroup(group.getId());
        update.setName("Nhóm OOP nâng cao");
        update.setSubject("Lập trình hướng đối tượng");
        update.setVisibility(StudyGroupDTO.PRIVATE);
        update.setJoinPolicy(StudyGroupDTO.JOIN_OPEN);
        StudyGroupService.Outcome<StudyGroupDTO> outcome = study.update(AN, update);
        assertEquals(StudyGroupDTO.JOIN_INVITE_ONLY, outcome.value().getJoinPolicy());
        assertEquals("Nhóm OOP nâng cao", chats.findGroup(group.getChatGroupId()).orElseThrow().name(), "Một nguồn tên");
        assertTrue(outcome.recipients().contains(BINH), "Người có yêu cầu bị hủy được báo");
        assertThrows(NoSuchElementException.class, () -> study.get(BINH, group.getId()));
        assertTrue(study.myRequests(BINH).isEmpty());
        assertThrows(NoSuchElementException.class, () -> study.update(BINH, update), "Nhóm riêng tư: người ngoài không thấy");
    }

    @Test
    void linksExistingChatGroupOnlyByOwnerAndOnce() throws Exception {
        long chatId = groups.create(AN, new com.studyconnect.common.dto.CreateGroupDTO(UUID.randomUUID().toString(),
                "Nhóm chat cũ", List.of(BINH, CHI))).groupId();
        StudyGroupCommandDTO link = new StudyGroupCommandDTO();
        link.setChatGroupId(chatId);
        link.setSubject("Xác suất");
        assertThrows(SecurityException.class, () -> study.create(BINH, link));
        assertThrows(SecurityException.class, () -> study.create(DUNG, link));
        StudyGroupDTO linked = study.create(AN, link).value();
        assertEquals(3, linked.getMemberCount(), "Thành viên nhóm chat là thành viên nhóm học tập");
        assertEquals("Nhóm chat cũ", linked.getName());
        assertThrows(IllegalStateException.class, () -> study.create(AN, link));


        study.invite(AN, StudyGroupCommandDTO.invite(linked.getId(), List.of(DUNG)));
        GroupChatService.GroupChange added = groups.addMembers(AN, GroupCommandDTO.forUsers(chatId, List.of(DUNG)));
        assertTrue(study.onChatGroupChanged(added).isPresent());
        assertTrue(study.myRequests(DUNG).isEmpty());
        assertTrue(study.get(DUNG, linked.getId()).isMember());
    }
}
