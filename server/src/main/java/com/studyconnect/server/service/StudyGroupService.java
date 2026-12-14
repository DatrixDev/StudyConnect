package com.studyconnect.server.service;

import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupEventDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;
import com.studyconnect.server.model.dao.UserDAO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;


public class StudyGroupService {
    public static final int MAX_DESCRIPTION_LENGTH = 1000;
    public static final int MAX_SUBJECT_LENGTH = 100;
    public static final int MAX_POST_LENGTH = 5000;
    public static final int MAX_REQUEST_MESSAGE_LENGTH = 500;
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 50;
    public static final int MAX_INVITES_PER_REQUEST = 20;
    static final int MAX_REPLIES_PER_PAGE = 400;

    private final StudyGroupDAO dao;
    private final GroupChatService groups;
    private final UserDAO users;

    public StudyGroupService(StudyGroupDAO dao, GroupChatService groups, UserDAO users) {
        this.dao = dao;
        this.groups = groups;
        this.users = users;
    }

    public StudyGroupDAO getDao() {
        return dao;
    }

    
    public record Outcome<T>(T value, GroupChatService.GroupChange groupChange, StudyGroupEventDTO event,
                             Set<Long> recipients) {
        static <T> Outcome<T> of(T value) {
            return new Outcome<>(value, null, null, Set.of());
        }
    }



    public Outcome<StudyGroupDTO> create(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thông tin nhóm học tập không hợp lệ");
        Fields fields = validateFields(command);
        StudyGroupDAO.CreateResult result;
        GroupChatService.GroupChange change = null;
        if (command.getChatGroupId() > 0) {
            GroupChatDAO.Membership membership = groups.requireActiveMember(command.getChatGroupId(), userId);
            if (!GroupMemberDTO.OWNER.equals(membership.role())) {
                throw new SecurityException("Chỉ chủ nhóm chat được biến nhóm thành nhóm học tập");
            }
            result = dao.link(command.getChatGroupId(), userId, fields.description, fields.subject, fields.groupType,
                    fields.visibility, fields.joinPolicy);
        } else {
            String requestId = GroupChatService.requireUuid(command.getRequestId(), "Mã yêu cầu tạo nhóm không hợp lệ");
            String name = GroupChatService.normalizeName(command.getName());
            String creatorName = groups.userDisplayName(userId);
            result = dao.create(userId, name, requestId, creatorName + " đã tạo nhóm học tập “" + name + "”",
                    fields.description, fields.subject, fields.groupType, fields.visibility, fields.joinPolicy);
            if (result.created()) {
                GroupChatDAO.GroupInfo chat = groups.getGroupDAO().findGroup(result.chatGroupId()).orElseThrow();
                change = new GroupChatService.GroupChange(chat.id(), GroupChangeEventDTO.CREATED, userId, creatorName,
                        List.of(), List.of(), result.systemMessageId() > 0
                        ? groups.getGroupDAO().findMessage(result.systemMessageId()).orElse(null) : null,
                        List.of(userId), chat.name(), chat.ownerId(), true);
            }
        }
        StudyGroupDTO group = requireVisible(userId, result.studyGroupId());
        if (!group.isMember()) throw new SecurityException("Không có quyền với nhóm này");
        StudyGroupEventDTO event = result.created()
                ? new StudyGroupEventDTO(group.getId(), group.getChatGroupId(), StudyGroupEventDTO.CREATED, userId)
                : null;
        Set<Long> recipients = event == null ? Set.of() : new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId()));
        return new Outcome<>(group, change, event, recipients);
    }

    public List<StudyGroupDTO> search(long userId, StudyGroupCommandDTO command) throws SQLException {
        StudyGroupCommandDTO query = command == null ? new StudyGroupCommandDTO() : command;
        String text = query.getQuery() == null ? "" : query.getQuery().trim();
        if (text.length() > 100) text = text.substring(0, 100);
        boolean mine = StudyGroupCommandDTO.SCOPE_MINE.equalsIgnoreCase(query.getScope());
        String type = query.getGroupTypeFilter() == null || query.getGroupTypeFilter().isBlank()
                ? null : normalizeType(query.getGroupTypeFilter());
        int limit = pageSize(query.getLimit());
        int offset = Math.max(0, Math.min(query.getOffset(), 10_000));
        return dao.search(userId, text, mine, type, offset, limit);
    }

    
    public StudyGroupDTO get(long userId, long studyGroupId) throws SQLException {
        StudyGroupDTO group = requireVisible(userId, studyGroupId);
        if (group.isManager()) group.setPendingRequestCount(dao.countPendingRequests(group.getId()));
        return group;
    }

    public Outcome<StudyGroupDTO> update(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thông tin nhóm học tập không hợp lệ");
        StudyGroupDTO group = requireManager(userId, command.getStudyGroupId());
        Fields fields = validateFields(command);
        GroupChatService.GroupChange change = null;
        if (command.getName() != null && !command.getName().isBlank()) {
            String name = GroupChatService.normalizeName(command.getName());
            if (!name.equals(group.getName())) {
                change = groups.rename(userId, GroupCommandDTO.rename(group.getChatGroupId(), name));
            }
        }
        dao.update(group.getId(), fields.description, fields.subject, fields.groupType, fields.visibility,
                fields.joinPolicy);
        Set<Long> recipients = new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId()));

        if (StudyGroupDTO.JOIN_INVITE_ONLY.equals(fields.joinPolicy)) {
            recipients.addAll(dao.cancelPending(group.getId(), StudyGroupRequestDTO.KIND_REQUEST, userId));
        }
        StudyGroupDTO updated = get(userId, group.getId());
        return new Outcome<>(updated, change,
                new StudyGroupEventDTO(group.getId(), group.getChatGroupId(), StudyGroupEventDTO.UPDATED, userId),
                recipients);
    }



    
    public Outcome<StudyGroupDTO> join(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        StudyGroupDTO group = requireVisible(userId, command.getStudyGroupId());
        if (group.isMember()) throw new IllegalStateException("Bạn đã là thành viên của nhóm này");
        if (StudyGroupRequestDTO.KIND_INVITE.equals(group.getMyPendingKind())) {
            return accept(userId, group, dao.findRequest(group.getMyPendingRequestId()).orElseThrow());
        }
        if (StudyGroupDTO.JOIN_OPEN.equals(group.getJoinPolicy()) && !group.isPrivate()) {
            GroupChatService.GroupChange change = groups.admit(group.getChatGroupId(), userId, List.of(userId),
                    groups.userDisplayName(userId) + " đã tham gia nhóm học tập");
            dao.resolvePending(group.getId(), List.of(userId), userId);
            return membershipOutcome(userId, group, change);
        }
        if (StudyGroupDTO.JOIN_APPROVAL.equals(group.getJoinPolicy()) && !group.isPrivate()) {
            if (StudyGroupRequestDTO.KIND_REQUEST.equals(group.getMyPendingKind())) {
                return Outcome.of(group);
            }
            dao.createRequest(group.getId(), userId, StudyGroupRequestDTO.KIND_REQUEST, userId,
                    normalizeMessage(command.getMessage()));
            return requestOutcome(userId, group, Set.of(userId));
        }
        throw new SecurityException("Nhóm này chỉ tham gia được qua lời mời");
    }

    public Outcome<StudyGroupDTO> cancelRequest(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        StudyGroupDTO group = requireVisible(userId, command.getStudyGroupId());
        StudyGroupRequestDTO request = dao.findPending(group.getId(), userId)
                .filter(pending -> StudyGroupRequestDTO.KIND_REQUEST.equals(pending.getKind()))
                .orElseThrow(() -> new NoSuchElementException("Không có yêu cầu tham gia đang chờ"));
        dao.decide(request.getId(), StudyGroupRequestDTO.CANCELLED, userId);
        return requestOutcome(userId, group, Set.of(userId));
    }

    
    public Outcome<List<Long>> invite(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        StudyGroupDTO group = requireManager(userId, command.getStudyGroupId());
        Set<Long> targets = new LinkedHashSet<>();
        for (Long id : command.getUserIds()) {
            if (id == null || id <= 0) throw new IllegalArgumentException("Người được mời không hợp lệ");
            if (id != userId) targets.add(id);
        }
        if (targets.isEmpty()) throw new IllegalArgumentException("Hãy chọn người cần mời");
        if (targets.size() > MAX_INVITES_PER_REQUEST) {
            throw new IllegalArgumentException("Mỗi lần mời tối đa " + MAX_INVITES_PER_REQUEST + " người");
        }
        Map<Long, UserDTO> found = new LinkedHashMap<>();
        for (UserDTO user : users.findByIds(targets)) found.put(user.getId(), user);
        if (!found.keySet().containsAll(targets)) {
            throw new NoSuchElementException("Một số người dùng không tồn tại hoặc đã bị khóa");
        }
        Set<Long> active = new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId()));
        Map<Long, Long> approvedRequests = new LinkedHashMap<>();
        List<Long> invited = new ArrayList<>();
        for (long target : targets) {
            if (active.contains(target)) continue;
            Optional<StudyGroupRequestDTO> pending = dao.findPending(group.getId(), target);
            if (pending.isPresent() && StudyGroupRequestDTO.KIND_REQUEST.equals(pending.get().getKind())) {
                if (dao.decide(pending.get().getId(), StudyGroupRequestDTO.APPROVED, userId)) {
                    approvedRequests.put(target, pending.get().getId());
                }
            } else if (pending.isEmpty()) {
                dao.createRequest(group.getId(), target, StudyGroupRequestDTO.KIND_INVITE, userId,
                        normalizeMessage(command.getMessage()));
                invited.add(target);
            }
        }
        List<Long> approved = new ArrayList<>(approvedRequests.keySet());
        GroupChatService.GroupChange change = null;
        if (!approved.isEmpty()) {
            try {
                change = groups.admit(group.getChatGroupId(), userId, approved,
                        groups.userDisplayName(userId) + " đã duyệt " + names(approved) + " vào nhóm học tập");
            } catch (SQLException | RuntimeException failure) {
                for (long requestId : approvedRequests.values()) dao.reopen(requestId);
                throw failure;
            }
        }
        Set<Long> recipients = new LinkedHashSet<>(managerIds(group.getChatGroupId()));
        recipients.addAll(invited);
        recipients.addAll(approved);
        List<Long> handled = new ArrayList<>(invited);
        handled.addAll(approved);
        return new Outcome<>(handled, change, new StudyGroupEventDTO(group.getId(), group.getChatGroupId(),
                approved.isEmpty() ? StudyGroupEventDTO.REQUESTS_CHANGED : StudyGroupEventDTO.MEMBERS_CHANGED, userId),
                recipients);
    }

    
    public Outcome<StudyGroupDTO> decide(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null || command.getJoinRequestId() <= 0) throw new IllegalArgumentException("Yêu cầu không hợp lệ");
        StudyGroupRequestDTO request = dao.findRequest(command.getJoinRequestId())
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu"));
        StudyGroupDTO group = dao.findById(request.getStudyGroupId(), userId)
                .filter(found -> "ACTIVE".equals(found.getStatus()))
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu"));
        boolean invitee = request.isInvite() && request.getUserId() == userId;
        if (!invitee && !group.isManager()) {
            if (request.getUserId() == userId) throw new SecurityException("Bạn không thể tự duyệt yêu cầu của mình");
            throw new NoSuchElementException("Không tìm thấy yêu cầu");
        }
        if (!request.isPending()) throw new IllegalStateException("Yêu cầu này đã được xử lý");
        if (request.isInvite() && !invitee && command.isApprove()) {
            throw new SecurityException("Chỉ người được mời mới nhận lời mời");
        }
        if (!command.isApprove()) {
            String status = request.isInvite() && !invitee ? StudyGroupRequestDTO.CANCELLED : StudyGroupRequestDTO.REJECTED;
            if (!dao.decide(request.getId(), status, userId)) throw new IllegalStateException("Yêu cầu này đã được xử lý");
            return requestOutcome(userId, group, Set.of(request.getUserId()));
        }
        if (invitee) return accept(userId, group, request);
        if (!dao.decide(request.getId(), StudyGroupRequestDTO.APPROVED, userId)) {
            throw new IllegalStateException("Yêu cầu này đã được xử lý");
        }
        GroupChatService.GroupChange change;
        try {
            change = groups.admit(group.getChatGroupId(), userId, List.of(request.getUserId()),
                    groups.userDisplayName(userId) + " đã duyệt " + groups.userDisplayName(request.getUserId())
                            + " vào nhóm học tập");
        } catch (SQLException | RuntimeException failure) {
            dao.reopen(request.getId());
            throw failure;
        }
        return membershipOutcome(userId, group, change, request.getUserId());
    }

    private Outcome<StudyGroupDTO> accept(long userId, StudyGroupDTO group, StudyGroupRequestDTO invite)
            throws SQLException {
        if (!dao.decide(invite.getId(), StudyGroupRequestDTO.APPROVED, userId)) {
            throw new IllegalStateException("Lời mời này đã được xử lý");
        }
        GroupChatService.GroupChange change;
        try {
            change = groups.admit(group.getChatGroupId(), userId, List.of(userId),
                    groups.userDisplayName(userId) + " đã tham gia nhóm học tập theo lời mời của "
                            + groups.userDisplayName(invite.getCreatedBy()));
        } catch (SQLException | RuntimeException failure) {
            dao.reopen(invite.getId());
            throw failure;
        }
        return membershipOutcome(userId, group, change);
    }

    
    public List<StudyGroupRequestDTO> requests(long userId, long studyGroupId) throws SQLException {
        StudyGroupDTO group = requireManager(userId, studyGroupId);
        return dao.findPendingForGroup(group.getId(), 100);
    }

    
    public List<StudyGroupRequestDTO> myRequests(long userId) throws SQLException {
        return dao.findPendingForUser(userId, 100);
    }

    public List<GroupMemberDTO> members(long userId, long studyGroupId, Set<Long> onlineUserIds) throws SQLException {
        StudyGroupDTO group = requireMember(userId, studyGroupId);
        List<GroupMemberDTO> members = groups.getGroupDAO().findActiveMembers(group.getChatGroupId());
        for (GroupMemberDTO member : members) {
            member.setOnline(onlineUserIds != null && onlineUserIds.contains(member.getUserId()));

            member.setVisibleFromMessageId(0);
            member.setLastDeliveredMessageId(0);
            member.setLastReadMessageId(0);
        }
        return members;
    }



    public List<StudyGroupPostDTO> posts(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Nhóm không hợp lệ");
        StudyGroupDTO group = requireMember(userId, command.getStudyGroupId());
        List<StudyGroupPostDTO> top = dao.findTopPosts(group.getId(), command.getBeforePostId(),
                pageSize(command.getLimit()));
        Map<Long, StudyGroupPostDTO> byId = new LinkedHashMap<>();
        for (StudyGroupPostDTO post : top) {
            post.setCanDelete(post.getAuthorId() == userId || group.isManager());
            byId.put(post.getId(), post);
        }
        Map<Long, List<StudyGroupPostDTO>> replies = new LinkedHashMap<>();
        for (StudyGroupPostDTO reply : dao.findReplies(byId.keySet(), MAX_REPLIES_PER_PAGE)) {
            reply.setCanDelete(reply.getAuthorId() == userId || group.isManager());
            replies.computeIfAbsent(reply.getParentId(), ignored -> new ArrayList<>()).add(reply);
        }
        for (StudyGroupPostDTO post : top) post.setReplies(replies.getOrDefault(post.getId(), List.of()));
        return top;
    }

    public Outcome<StudyGroupPostDTO> createPost(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Bài viết không hợp lệ");
        StudyGroupDTO group = requireMember(userId, command.getStudyGroupId());
        String requestId = GroupChatService.requireUuid(command.getRequestId(), "Mã bài viết không hợp lệ");
        String content = normalizePost(command.getContent());
        long parentId = Math.max(0, command.getParentPostId());
        if (parentId > 0) {
            StudyGroupPostDTO parent = dao.findPost(parentId)
                    .filter(post -> post.getStudyGroupId() == group.getId())
                    .orElseThrow(() -> new NoSuchElementException("Bài viết gốc không còn tồn tại"));
            if (parent.getParentId() > 0) throw new IllegalArgumentException("Chỉ trả lời được bài viết gốc");
        }
        StudyGroupDAO.SavedPost saved = dao.insertPost(group.getId(), userId, parentId, requestId, content);
        if (saved.post().getStudyGroupId() != group.getId() || saved.post().getParentId() != parentId) {
            throw new IllegalStateException("Mã bài viết đã được dùng cho bài khác");
        }
        saved.post().setCanDelete(true);
        if (!saved.created()) return Outcome.of(saved.post());
        return new Outcome<>(saved.post(), null, new StudyGroupEventDTO(group.getId(), group.getChatGroupId(),
                StudyGroupEventDTO.POSTS_CHANGED, userId), new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId())));
    }

    public Outcome<Long> deletePost(long userId, StudyGroupCommandDTO command) throws SQLException {
        if (command == null || command.getPostId() <= 0) throw new IllegalArgumentException("Bài viết không hợp lệ");
        StudyGroupPostDTO post = dao.findPost(command.getPostId())
                .orElseThrow(() -> new NoSuchElementException("Bài viết không còn tồn tại"));
        StudyGroupDTO group = requireMember(userId, post.getStudyGroupId());
        if (post.getAuthorId() != userId && !group.isManager()) {
            throw new SecurityException("Chỉ người viết hoặc quản lý nhóm được xóa bài");
        }
        if (!dao.softDeletePost(post.getId(), userId)) throw new NoSuchElementException("Bài viết không còn tồn tại");
        return new Outcome<>(post.getId(), null, new StudyGroupEventDTO(group.getId(), group.getChatGroupId(),
                StudyGroupEventDTO.POSTS_CHANGED, userId), new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId())));
    }



    
    public Optional<Outcome<Long>> onChatGroupChanged(GroupChatService.GroupChange change) throws SQLException {
        if (change == null || !change.changed()) return Optional.empty();
        Optional<Long> studyGroupId = dao.findIdByChatGroup(change.groupId());
        if (studyGroupId.isEmpty() || change.recipientIds().isEmpty()) return Optional.empty();
        if (GroupChangeEventDTO.MEMBERS_ADDED.equals(change.change())) {

            dao.resolvePending(studyGroupId.get(), change.targetUserIds(), change.actorId());
        }
        String kind = GroupChangeEventDTO.RENAMED.equals(change.change())
                ? StudyGroupEventDTO.UPDATED : StudyGroupEventDTO.MEMBERS_CHANGED;
        return Optional.of(new Outcome<>(studyGroupId.get(), null,
                new StudyGroupEventDTO(studyGroupId.get(), change.groupId(), kind, change.actorId()),
                new LinkedHashSet<>(change.recipientIds())));
    }



    
    StudyGroupDTO requireVisible(long userId, long studyGroupId) throws SQLException {
        if (studyGroupId <= 0) throw new IllegalArgumentException("Nhóm học tập không hợp lệ");
        StudyGroupDTO group = dao.findById(studyGroupId, userId)
                .filter(found -> "ACTIVE".equals(found.getStatus()))
                .orElseThrow(StudyGroupService::notFound);
        Optional<StudyGroupRequestDTO> pending = group.isMember() ? Optional.empty() : dao.findPending(group.getId(), userId);
        if (pending.isPresent()) {
            group.setMyPendingKind(pending.get().getKind());
            group.setMyPendingRequestId(pending.get().getId());
        }
        boolean invited = pending.isPresent() && pending.get().isInvite();
        if (group.isPrivate() && !group.isMember() && !invited) throw notFound();
        group.setMaxMembers(groups.getMaxMembers());
        return group;
    }

    StudyGroupDTO requireMember(long userId, long studyGroupId) throws SQLException {
        StudyGroupDTO group = requireVisible(userId, studyGroupId);
        if (!group.isMember()) throw new SecurityException("Chỉ thành viên nhóm được xem nội dung này");
        return group;
    }

    StudyGroupDTO requireManager(long userId, long studyGroupId) throws SQLException {
        StudyGroupDTO group = requireMember(userId, studyGroupId);
        if (!group.isManager()) throw new SecurityException("Chỉ chủ nhóm hoặc quản trị viên được thực hiện");
        return group;
    }

    private static NoSuchElementException notFound() {
        return new NoSuchElementException("Không tìm thấy nhóm học tập");
    }

    private List<Long> managerIds(long chatGroupId) throws SQLException {
        return groups.getGroupDAO().findActiveMemberships(chatGroupId).stream()
                .filter(GroupChatDAO.Membership::manager)
                .map(GroupChatDAO.Membership::userId)
                .toList();
    }

    private Outcome<StudyGroupDTO> membershipOutcome(long userId, StudyGroupDTO group,
                                                     GroupChatService.GroupChange change, long... extra)
            throws SQLException {
        Set<Long> recipients = new LinkedHashSet<>(groups.activeMemberIds(group.getChatGroupId()));
        for (long id : extra) recipients.add(id);
        return new Outcome<>(get(userId, group.getId()), change, new StudyGroupEventDTO(group.getId(),
                group.getChatGroupId(), StudyGroupEventDTO.MEMBERS_CHANGED, userId), recipients);
    }

    private Outcome<StudyGroupDTO> requestOutcome(long userId, StudyGroupDTO group, Set<Long> extra)
            throws SQLException {
        Set<Long> recipients = new LinkedHashSet<>(managerIds(group.getChatGroupId()));
        recipients.addAll(extra);
        return new Outcome<>(requireVisibleOrSame(userId, group), null, new StudyGroupEventDTO(group.getId(), group.getChatGroupId(),
                StudyGroupEventDTO.REQUESTS_CHANGED, userId), recipients);
    }

    private StudyGroupDTO requireVisibleOrSame(long userId, StudyGroupDTO fallback) throws SQLException {
        try {
            return get(userId, fallback.getId());
        } catch (NoSuchElementException hidden) {
            return fallback;
        }
    }

    private String names(List<Long> userIds) throws SQLException {
        List<String> names = new ArrayList<>();
        for (long id : userIds) names.add(groups.userDisplayName(id));
        return String.join(", ", names);
    }



    private record Fields(String description, String subject, String groupType, String visibility, String joinPolicy) {
    }

    private static Fields validateFields(StudyGroupCommandDTO command) {
        String subject = command.getSubject() == null ? "" : command.getSubject().trim().replaceAll("\\s+", " ");
        if (subject.isEmpty()) throw new IllegalArgumentException("Hãy nhập môn học, lớp hoặc chủ đề");
        if (subject.length() > MAX_SUBJECT_LENGTH) {
            throw new IllegalArgumentException("Môn học/chủ đề tối đa " + MAX_SUBJECT_LENGTH + " ký tự");
        }
        if (subject.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Môn học/chủ đề chứa ký tự không hợp lệ");
        }
        String description = command.getDescription() == null ? "" : command.getDescription().strip();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Mô tả tối đa " + MAX_DESCRIPTION_LENGTH + " ký tự");
        }
        if (hasBadControl(description)) throw new IllegalArgumentException("Mô tả chứa ký tự không hợp lệ");
        String type = normalizeType(command.getGroupType());
        String visibility = command.getVisibility() == null || command.getVisibility().isBlank()
                ? StudyGroupDTO.PUBLIC : command.getVisibility().trim().toUpperCase(Locale.ROOT);
        if (!StudyGroupDTO.PUBLIC.equals(visibility) && !StudyGroupDTO.PRIVATE.equals(visibility)) {
            throw new IllegalArgumentException("Chế độ hiển thị không hợp lệ");
        }
        String policy = command.getJoinPolicy() == null || command.getJoinPolicy().isBlank()
                ? StudyGroupDTO.JOIN_APPROVAL : command.getJoinPolicy().trim().toUpperCase(Locale.ROOT);
        if (!StudyGroupDTO.JOIN_OPEN.equals(policy) && !StudyGroupDTO.JOIN_APPROVAL.equals(policy)
                && !StudyGroupDTO.JOIN_INVITE_ONLY.equals(policy)) {
            throw new IllegalArgumentException("Cách tham gia không hợp lệ");
        }

        if (StudyGroupDTO.PRIVATE.equals(visibility)) policy = StudyGroupDTO.JOIN_INVITE_ONLY;
        return new Fields(description.isEmpty() ? null : description, subject, type, visibility, policy);
    }

    static String normalizeType(String value) {
        String type = value == null || value.isBlank() ? StudyGroupDTO.TYPE_SUBJECT : value.trim().toUpperCase(Locale.ROOT);
        if (!StudyGroupDTO.TYPE_SUBJECT.equals(type) && !StudyGroupDTO.TYPE_CLASS.equals(type)
                && !StudyGroupDTO.TYPE_TOPIC.equals(type)) {
            throw new IllegalArgumentException("Loại nhóm không hợp lệ");
        }
        return type;
    }

    static String normalizePost(String value) {
        String content = value == null ? "" : value.strip();
        if (content.isEmpty()) throw new IllegalArgumentException("Nội dung bài viết không được để trống");
        if (content.length() > MAX_POST_LENGTH) {
            throw new IllegalArgumentException("Bài viết tối đa " + MAX_POST_LENGTH + " ký tự");
        }
        if (hasBadControl(content)) throw new IllegalArgumentException("Bài viết chứa ký tự không hợp lệ");
        return content;
    }

    private static String normalizeMessage(String value) {
        String message = value == null ? "" : value.strip();
        if (message.length() > MAX_REQUEST_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Lời nhắn tối đa " + MAX_REQUEST_MESSAGE_LENGTH + " ký tự");
        }
        if (hasBadControl(message)) throw new IllegalArgumentException("Lời nhắn chứa ký tự không hợp lệ");
        return message.isEmpty() ? null : message;
    }

    private static boolean hasBadControl(String text) {
        return text.chars().anyMatch(ch -> Character.isISOControl(ch) && ch != '\n' && ch != '\t' && ch != '\r');
    }

    private static int pageSize(int requested) {
        if (requested <= 0) return DEFAULT_PAGE_SIZE;
        return Math.min(requested, MAX_PAGE_SIZE);
    }
}
