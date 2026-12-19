package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageDeliveryMode;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.UserDTO;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;


public class InMemoryGroupChatDAO extends GroupChatDAO {
    private final InMemoryUserDAO users;
    private final Map<Long, GroupRow> groups = new LinkedHashMap<>();
    private final Map<String, MemberRow> members = new LinkedHashMap<>();
    private final List<MessageRow> messages = new ArrayList<>();
    private long nextGroupId = 1;
    private long nextMessageId = 1;
    private long clock = 1_700_000_000_000L;

    public InMemoryGroupChatDAO(InMemoryUserDAO users) {
        this.users = users;
    }

    private static final class GroupRow {
        long id;
        String name;
        long ownerId;
        long createdBy;
        String requestId;
        String status = ACTIVE;
        long createdAt;
    }

    private static final class MemberRow {
        long groupId;
        long userId;
        String role;
        String status = ACTIVE;
        long visibleFrom;
        long delivered;
        long read;
        long joinedAt;
    }

    private record MessageRow(long id, long groupId, long senderId, String clientMessageId, String type,
                              String content, long createdAt) {
    }

    private static String key(long groupId, long userId) {
        return groupId + ":" + userId;
    }

    @Override
    public synchronized Optional<GroupInfo> findGroup(long groupId) {
        GroupRow row = groups.get(groupId);
        if (row == null) return Optional.empty();
        return Optional.of(new GroupInfo(row.id, row.name, row.ownerId, row.createdBy, row.status,
                row.createdAt, row.createdAt));
    }

    @Override
    public synchronized CreateResult createGroup(long creatorId, String name, List<Long> memberIds,
                                                 String requestId, String systemText) {
        for (GroupRow row : groups.values()) {
            if (row.createdBy == creatorId && requestId != null && requestId.equals(row.requestId)) {
                return new CreateResult(row.id, false, 0L);
            }
        }
        GroupRow row = new GroupRow();
        row.id = nextGroupId++;
        row.name = name;
        row.ownerId = creatorId;
        row.createdBy = creatorId;
        row.requestId = requestId;
        row.createdAt = ++clock;
        groups.put(row.id, row);
        putMember(row.id, creatorId, GroupMemberDTO.OWNER, 0);
        for (Long id : memberIds) putMember(row.id, id, GroupMemberDTO.MEMBER, 0);
        long systemId = insert(row.id, creatorId, UUID.randomUUID().toString(), MessageDTO.TYPE_SYSTEM, systemText);
        return new CreateResult(row.id, true, systemId);
    }

    private void putMember(long groupId, long userId, String role, long watermark) {
        MemberRow member = members.computeIfAbsent(key(groupId, userId), ignored -> new MemberRow());
        member.groupId = groupId;
        member.userId = userId;
        member.role = role;
        member.status = ACTIVE;
        member.visibleFrom = watermark;
        member.delivered = watermark;
        member.read = watermark;
        member.joinedAt = ++clock;
    }

    @Override
    public synchronized void rename(long groupId, String name) {
        GroupRow row = groups.get(groupId);
        if (row != null && ACTIVE.equals(row.status)) row.name = name;
    }

    @Override
    public synchronized void disband(long groupId) {
        GroupRow row = groups.get(groupId);
        if (row != null) row.status = "DISBANDED";
    }

    @Override
    public synchronized Optional<Membership> findMembership(long groupId, long userId) {
        MemberRow row = members.get(key(groupId, userId));
        return row == null ? Optional.empty() : Optional.of(toMembership(row));
    }

    @Override
    public synchronized List<Membership> findActiveMemberships(long groupId) {
        return activeRows(groupId).stream().map(this::toMembership).toList();
    }

    private List<MemberRow> activeRows(long groupId) {
        return members.values().stream()
                .filter(row -> row.groupId == groupId && ACTIVE.equals(row.status))
                .sorted(Comparator.comparingInt((MemberRow row) -> roleOrder(row.role))
                        .thenComparingLong(row -> row.joinedAt).thenComparingLong(row -> row.userId))
                .toList();
    }

    private static int roleOrder(String role) {
        if (GroupMemberDTO.OWNER.equals(role)) return 0;
        if (GroupMemberDTO.ADMIN.equals(role)) return 1;
        return 2;
    }

    private Membership toMembership(MemberRow row) {
        return new Membership(row.groupId, row.userId, row.role, row.status, row.visibleFrom, row.delivered,
                row.read, row.joinedAt);
    }

    @Override
    public synchronized List<GroupMemberDTO> findActiveMembers(long groupId) {
        List<GroupMemberDTO> result = new ArrayList<>();
        for (MemberRow row : activeRows(groupId)) {
            UserDTO user = users.findById(row.userId).orElseThrow();
            GroupMemberDTO member = new GroupMemberDTO();
            member.setUserId(row.userId);
            member.setRole(row.role);
            member.setJoinedAt(row.joinedAt);
            member.setVisibleFromMessageId(row.visibleFrom);
            member.setLastDeliveredMessageId(row.delivered);
            member.setLastReadMessageId(row.read);
            member.setUsername(user.getUsername());
            member.setFullName(user.getFullName());
            result.add(member);
        }
        return result;
    }

    @Override
    public synchronized AddResult addMembers(long groupId, long actorId, Collection<Long> userIds, int maxMembers) {
        GroupRow group = groups.get(groupId);
        if (group == null || !ACTIVE.equals(group.status)) {
            throw new NoSuchElementException("Không tìm thấy nhóm hoặc nhóm đã giải tán");
        }
        List<Long> active = activeRows(groupId).stream().map(row -> row.userId).toList();
        List<Long> toAdd = new ArrayList<>();
        for (Long id : userIds) {
            if (id != null && !active.contains(id) && !toAdd.contains(id)) toAdd.add(id);
        }
        if (active.size() + toAdd.size() > maxMembers) {
            throw new IllegalStateException("Nhóm tối đa " + maxMembers + " thành viên (hiện có " + active.size() + ")");
        }
        long watermark = maxId(groupId);
        for (Long id : toAdd) putMember(groupId, id, GroupMemberDTO.MEMBER, watermark);
        return new AddResult(toAdd, watermark);
    }

    @Override
    public synchronized boolean deactivateMember(long groupId, long userId, String status) {
        if (!LEFT.equals(status) && !REMOVED.equals(status)) throw new IllegalArgumentException();
        MemberRow row = members.get(key(groupId, userId));
        if (row == null || !ACTIVE.equals(row.status)) return false;
        row.status = status;
        return true;
    }

    @Override
    public synchronized void transferOwnership(long groupId, long fromUserId, long toUserId, String previousOwnerRole) {
        GroupRow group = groups.get(groupId);
        if (group == null || !ACTIVE.equals(group.status)) throw new NoSuchElementException("Nhóm đã giải tán");
        MemberRow to = members.get(key(groupId, toUserId));
        if (to == null || !ACTIVE.equals(to.status)) throw new NoSuchElementException("Người nhận quyền không còn trong nhóm");
        to.role = GroupMemberDTO.OWNER;
        MemberRow from = members.get(key(groupId, fromUserId));
        if (from != null) from.role = previousOwnerRole;
        group.ownerId = toUserId;
    }

    @Override
    public synchronized boolean setRole(long groupId, long userId, String role) {
        MemberRow row = members.get(key(groupId, userId));
        if (row == null || !ACTIVE.equals(row.status) || GroupMemberDTO.OWNER.equals(row.role)) return false;
        row.role = role;
        return true;
    }

    @Override
    public synchronized List<ConversationDTO> findConversations(long userId) {
        List<ConversationDTO> result = new ArrayList<>();
        for (MemberRow me : members.values()) {
            if (me.userId != userId || !ACTIVE.equals(me.status)) continue;
            GroupRow group = groups.get(me.groupId);
            if (group == null || !ACTIVE.equals(group.status)) continue;
            ConversationDTO conversation = new ConversationDTO();
            conversation.setType(ConversationDTO.TYPE_GROUP);
            conversation.setGroupId(group.id);
            conversation.setGroupName(group.name);
            conversation.setOwnerId(group.ownerId);
            conversation.setCreatedAt(group.createdAt);
            conversation.setMyRole(me.role);
            conversation.setMemberCount(activeRows(group.id).size());
            long floor = Math.max(me.read, me.visibleFrom);
            conversation.setUnreadCount((int) messages.stream()
                    .filter(m -> m.groupId == group.id && m.id > floor && m.senderId != userId
                            && MessageDTO.TYPE_TEXT.equals(m.type)).count());
            messages.stream().filter(m -> m.groupId == group.id && m.id > me.visibleFrom)
                    .max(Comparator.comparingLong(MessageRow::id))
                    .ifPresent(m -> conversation.setLastMessage(toDto(m)));
            result.add(conversation);
        }
        return result;
    }

    @Override
    public synchronized Optional<MessageDTO> findBySenderAndClientId(long senderId, String clientMessageId) {
        return messages.stream()
                .filter(m -> m.senderId == senderId && m.clientMessageId.equals(clientMessageId))
                .findFirst().map(this::toDto);
    }

    @Override
    public synchronized SavedMessage saveOrGet(long groupId, long senderId, String clientMessageId,
                                               String messageType, String content) {
        Optional<MessageDTO> existing = findBySenderAndClientId(senderId, clientMessageId);
        if (existing.isPresent()) return new SavedMessage(existing.get(), false);
        long id = insert(groupId, senderId, clientMessageId, messageType, content);
        return new SavedMessage(findMessage(id).orElseThrow(), true);
    }

    @Override
    public synchronized MessageDTO insertSystemMessage(long groupId, long actorId, String text) {
        long id = insert(groupId, actorId, UUID.randomUUID().toString(), MessageDTO.TYPE_SYSTEM, text);
        return findMessage(id).orElseThrow();
    }

    private long insert(long groupId, long senderId, String clientMessageId, String type, String content) {
        if (MessageDTO.TYPE_TEXT.equals(type)) {
            GroupRow group = groups.get(groupId);
            MemberRow member = members.get(key(groupId, senderId));
            if (group == null || !ACTIVE.equals(group.status) || member == null || !ACTIVE.equals(member.status)) {
                throw new SecurityException("Bạn không còn là thành viên của nhóm này");
            }
        }
        MessageRow row = new MessageRow(nextMessageId++, groupId, senderId, clientMessageId, type, content, ++clock);
        messages.add(row);
        return row.id();
    }

    @Override
    public synchronized List<MessageDTO> findMessages(long groupId, long visibleFrom, Long beforeId, Long afterId,
                                                      int limit) {
        List<MessageRow> rows = messages.stream()
                .filter(m -> m.groupId == groupId && m.id > visibleFrom)
                .filter(m -> beforeId == null || m.id < beforeId)
                .filter(m -> afterId == null || m.id > afterId)
                .sorted(afterId != null ? Comparator.comparingLong(MessageRow::id)
                        : Comparator.comparingLong(MessageRow::id).reversed())
                .limit(limit)
                .toList();
        List<MessageDTO> result = new ArrayList<>(rows.stream().map(this::toDto).toList());
        if (afterId == null) java.util.Collections.reverse(result);
        return result;
    }

    @Override
    public synchronized Optional<MessageDTO> findMessage(long messageId) {
        return messages.stream().filter(m -> m.id == messageId).findFirst().map(this::toDto);
    }

    @Override
    public synchronized long maxMessageId(long groupId) {
        return maxId(groupId);
    }

    private long maxId(long groupId) {
        return messages.stream().filter(m -> m.groupId == groupId).mapToLong(MessageRow::id).max().orElse(0L);
    }

    @Override
    public synchronized void markDelivered(long groupId, Collection<Long> userIds, long messageId) {
        if (userIds == null || messageId <= 0) return;
        for (Long id : userIds) {
            MemberRow row = members.get(key(groupId, id));
            if (row != null && ACTIVE.equals(row.status)) row.delivered = Math.max(row.delivered, messageId);
        }
    }

    @Override
    public synchronized GroupReceiptDTO markRead(long groupId, long userId, long upToMessageId) {
        long target = Math.min(upToMessageId, maxId(groupId));
        MemberRow row = members.get(key(groupId, userId));
        if (row == null) throw new NoSuchElementException("Không còn là thành viên nhóm");
        if (ACTIVE.equals(row.status)) {
            row.read = Math.max(row.read, target);
            row.delivered = Math.max(row.delivered, target);
        }
        return new GroupReceiptDTO(groupId, userId, row.delivered, row.read, System.currentTimeMillis());
    }

    @Override
    public synchronized long countGroups() {
        return groups.values().stream().filter(group -> ACTIVE.equals(group.status)).count();
    }

    @Override
    public synchronized long countMessages() {
        return messages.stream().filter(m -> MessageDTO.TYPE_TEXT.equals(m.type)).count();
    }

    public synchronized long countMessagesByClientId(String clientMessageId) {
        return messages.stream().filter(m -> m.clientMessageId.equals(clientMessageId)).count();
    }

    private MessageDTO toDto(MessageRow row) {
        UserDTO sender = users.findById(row.senderId()).orElse(null);
        String name = sender == null ? null
                : sender.getFullName() == null || sender.getFullName().isBlank() ? sender.getUsername() : sender.getFullName();
        MessageDTO message = new MessageDTO(row.id(), row.clientMessageId(), row.senderId(), name, null, 0L,
                row.content(), row.createdAt(), MessageStatus.SENT, MessageDeliveryMode.SERVER_RELAY, 0L, 0L);
        message.setGroupId(row.groupId());
        message.setMessageType(row.type());
        return message;
    }
}
