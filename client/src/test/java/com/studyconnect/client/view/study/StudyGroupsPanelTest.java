package com.studyconnect.client.view.study;

import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;


class StudyGroupsPanelTest {
    private final List<String> calls = new ArrayList<>();

    private StudyGroupsPanel panel() {
        StudyGroupsPanel panel = new StudyGroupsPanel(1);
        panel.setActions((StudyGroupsPanel.Actions) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{StudyGroupsPanel.Actions.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    return null;
                }));
        return panel;
    }

    private static StudyGroupDTO group(long id, String role, String policy, String pendingKind) {
        StudyGroupDTO group = new StudyGroupDTO();
        group.setId(id);
        group.setChatGroupId(100 + id);
        group.setName("Nhóm " + id);
        group.setSubject("Giải tích");
        group.setGroupType(StudyGroupDTO.TYPE_SUBJECT);
        group.setVisibility(StudyGroupDTO.PUBLIC);
        group.setJoinPolicy(policy);
        group.setMyRole(role);
        group.setMyPendingKind(pendingKind);
        group.setMemberCount(3);
        group.setMaxMembers(50);
        group.setOwnerName("An");
        return group;
    }

    @Test
    void actionsFollowMembershipAndJoinPolicy() {
        StudyGroupsPanel panel = panel();
        panel.showGroup(group(1, null, StudyGroupDTO.JOIN_OPEN, null));
        assertTrue(panel.actionLabels().contains("Tham gia nhóm"));
        panel.showGroup(group(2, null, StudyGroupDTO.JOIN_APPROVAL, null));
        assertTrue(panel.actionLabels().contains("Gửi yêu cầu tham gia"));
        panel.showGroup(group(3, null, StudyGroupDTO.JOIN_APPROVAL, StudyGroupRequestDTO.KIND_REQUEST));
        assertEquals(List.of("Hủy yêu cầu"), panel.actionLabels());
        panel.showGroup(group(4, null, StudyGroupDTO.JOIN_INVITE_ONLY, StudyGroupRequestDTO.KIND_INVITE));
        assertEquals(List.of("Nhận lời mời", "Từ chối"), panel.actionLabels());
        panel.showGroup(group(5, null, StudyGroupDTO.JOIN_INVITE_ONLY, null));
        assertTrue(panel.actionLabels().isEmpty(), "Nhóm chỉ qua lời mời: không có nút tham gia");
        panel.showGroup(group(6, GroupMemberDTO.MEMBER, StudyGroupDTO.JOIN_OPEN, null));
        assertEquals(List.of("Mở trò chuyện nhóm", "Rời nhóm"), panel.actionLabels());
        panel.showGroup(group(7, GroupMemberDTO.ADMIN, StudyGroupDTO.JOIN_OPEN, null));
        assertEquals(List.of("Mở trò chuyện nhóm", "Mời thành viên", "Chỉnh sửa", "Rời nhóm"), panel.actionLabels());
    }

    @Test
    void listStatesAndPostsRender() {
        StudyGroupsPanel panel = panel();
        panel.setGroups(List.of(), 0);
        assertEquals(0, panel.groupCount());
        List<StudyGroupDTO> page = new ArrayList<>();
        for (int index = 1; index <= StudyGroupsPanel.PAGE_SIZE; index++) {
            page.add(group(index, null, StudyGroupDTO.JOIN_OPEN, null));
        }
        panel.setGroups(page, 0);
        panel.setGroups(List.of(group(99, GroupMemberDTO.OWNER, StudyGroupDTO.JOIN_OPEN, null)), StudyGroupsPanel.PAGE_SIZE);
        assertEquals(StudyGroupsPanel.PAGE_SIZE + 1, panel.groupCount(), "Trang sau được nối thêm");

        StudyGroupDTO member = group(99, GroupMemberDTO.OWNER, StudyGroupDTO.JOIN_OPEN, null);
        panel.showGroup(member);
        StudyGroupPostDTO post = new StudyGroupPostDTO();
        post.setId(10);
        post.setAuthorId(2);
        post.setAuthorName("Bình <b>");
        post.setContent("Ai có đề cương?");
        StudyGroupPostDTO reply = new StudyGroupPostDTO();
        reply.setId(11);
        reply.setParentId(10);
        reply.setAuthorName("Chi");
        reply.setContent("Mình có");
        post.setReplies(List.of(reply));
        post.setReplyCount(1);
        panel.setPosts(member, List.of(post), false);
        assertEquals(1, panel.visiblePostCount());
        panel.setPosts(group(5, GroupMemberDTO.MEMBER, StudyGroupDTO.JOIN_OPEN, null), List.of(post), true);
        assertEquals(1, panel.visiblePostCount(), "Kết quả của nhóm khác (đã đổi lựa chọn) bị bỏ qua");

        panel.refreshSearch();
        assertTrue(calls.contains("search"));
        panel.setAvailable(false);
        assertNull(panel.getSelectedGroup());
    }

    @Test
    void escapesHtmlAndLabelsRoles() {
        assertEquals("a &lt;b&gt; &amp;", StudyGroupsPanel.escape("a <b> &"));
        assertEquals("Chủ nhóm", StudyGroupsPanel.roleLabel(GroupMemberDTO.OWNER));
        assertEquals("Quản trị viên", StudyGroupsPanel.roleLabel(GroupMemberDTO.ADMIN));
        assertEquals("Thành viên", StudyGroupsPanel.roleLabel(GroupMemberDTO.MEMBER));
        assertEquals("", StudyGroupsPanel.formatTime(0));
    }
}
