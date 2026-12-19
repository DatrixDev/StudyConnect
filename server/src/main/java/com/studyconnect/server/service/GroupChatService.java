package com.studyconnect.server.service;

import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.CreateGroupDTO;
import com.studyconnect.common.dto.GetGroupMessagesDTO;
import com.studyconnect.common.dto.GroupChangeEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupDetailDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.GroupReceiptDTO;
import com.studyconnect.common.dto.MessageDTO;
import com.studyconnect.common.dto.MessageStatus;
import com.studyconnect.common.dto.SendGroupMessageDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.model.dao.UserDAO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;


public class GroupChatService {
    public static final int DEFAULT_MAX_MEMBERS = 50;
    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_CONTENT_LENGTH = 5000;

    public static final int MIN_INITIAL_OTHER_MEMBERS = 2;
    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 100;
    public static final String HISTORY_POLICY =
            "Thành viên mới chỉ xem tin nhắn từ lúc được thêm vào nhóm. Người rời nhóm hoặc bị xóa "
                    + "mất quyền xem hội thoại và không nhận thêm tin; nếu được thêm lại chỉ xem tin từ lần tham gia mới.";

    private final GroupChatDAO groupDAO;
    private final UserDAO userDAO;
    private final int maxMembers;

    public GroupChatService() {
        this(new GroupChatDAO(), new UserDAO(), DEFAULT_MAX_MEMBERS);
    }

    public GroupChatService(GroupChatDAO groupDAO, UserDAO userDAO, int maxMembers) {
        if (groupDAO == null || userDAO == null) throw new IllegalArgumentException("DAO không được null");
        if (maxMembers < 3) throw new IllegalArgumentException("Giới hạn thành viên nhóm không hợp lệ");
        this.groupDAO = groupDAO;
        this.userDAO = userDAO;
        this.maxMembers = maxMembers;
    }

    public int getMaxMembers() {
        return maxMembers;
    }

    public GroupChatDAO getGroupDAO() {
        return groupDAO;
    }


    public record GroupChange(
            long groupId,
            String change,
            long actorId,
            String actorName,
            List<Long> targetUserIds,
            List<Long> removedUserIds,
            MessageDTO systemMessage,
            List<Long> recipientIds,
            String groupName,
            long ownerId,
            boolean changed
    ) {
        public GroupChangeEventDTO toEvent() {
            GroupChangeEventDTO event = new GroupChangeEventDTO();
            event.setGroupId(groupId);
            event.setChange(change);
            event.setActorId(actorId);
            event.setActorName(actorName);
            event.setTargetUserIds(targetUserIds);
            event.setGroupName(groupName);
            event.setOwnerId(ownerId);
            event.setMemberCount(recipientIds.size());
            event.setSystemMessage(systemMessage);
            event.setTimestamp(System.currentTimeMillis());
            return event;
        }
    }

    public record SendOutcome(MessageDTO message, boolean created, List<Long> recipientIds) {
    }

    public record HistoryPage(List<MessageDTO> messages, GroupReceiptDTO changedReceipt, List<Long> memberIds) {
    }



    public GroupChange create(long creatorId, CreateGroupDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thông tin nhóm không hợp lệ");
        String requestId = requireUuid(command.getRequestId(), "Mã yêu cầu tạo nhóm không hợp lệ");
        String name = normalizeName(command.getName());
        Set<Long> memberIds = new LinkedHashSet<>();
        for (Long id : command.getMemberIds()) {
            if (id == null || id <= 0) throw new IllegalArgumentException("Thành viên không hợp lệ");
            if (id != creatorId) memberIds.add(id);
        }
        if (memberIds.size() < MIN_INITIAL_OTHER_MEMBERS) {
            throw new IllegalArgumentException("Hãy chọn ít nhất " + MIN_INITIAL_OTHER_MEMBERS
                    + " người để tạo nhóm (nhóm gồm cả bạn)");
        }
        if (memberIds.size() + 1 > maxMembers) {
            throw new IllegalArgumentException("Nhóm tối đa " + maxMembers + " thành viên");
        }
        Map<Long, UserDTO> users = activeUsers(memberIds);
        String creatorName = displayName(creatorId);
        String memberNames = memberIds.stream().map(id -> name(users.get(id))).collect(Collectors.joining(", "));
        GroupChatDAO.CreateResult result = groupDAO.createGroup(creatorId, name, new ArrayList<>(memberIds),
                requestId, creatorName + " đã tạo nhóm “" + name + "” với " + memberNames);
        GroupChatDAO.GroupInfo group = requireGroup(result.groupId());
        if (group.createdBy() != creatorId) throw new SecurityException("Không có quyền với nhóm này");
        MessageDTO system = result.systemMessageId() > 0
                ? groupDAO.findMessage(result.systemMessageId()).orElse(null) : null;
        List<Long> recipients = activeMemberIds(group.id());
        List<Long> targets = new ArrayList<>(recipients);
        targets.remove(creatorId);
        return new GroupChange(group.id(), GroupChangeEventDTO.CREATED, creatorId, creatorName, targets,
                List.of(), system, recipients, group.name(), group.ownerId(), result.created());
    }

    public List<ConversationDTO> listConversations(long userId) throws SQLException {
        return groupDAO.findConversations(userId);
    }


    public Optional<ConversationDTO> findConversation(long userId, long groupId) throws SQLException {
        return groupDAO.findConversations(userId).stream()
                .filter(item -> item.getGroupId() == groupId)
                .findFirst();
    }

    public GroupDetailDTO detail(long userId, long groupId, Set<Long> onlineUserIds) throws SQLException {
        requireActiveMember(groupId, userId);
        ConversationDTO conversation = findConversation(userId, groupId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm"));
        List<GroupMemberDTO> members = groupDAO.findActiveMembers(groupId);
        Set<Long> online = onlineUserIds == null ? Set.of() : onlineUserIds;
        members.forEach(member -> member.setOnline(online.contains(member.getUserId())));
        return new GroupDetailDTO(conversation, members, maxMembers, HISTORY_POLICY);
    }



    public GroupChange rename(long actorId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        GroupChatDAO.Membership actor = requireActiveMember(groupId, actorId);
        if (!actor.manager()) throw new SecurityException("Chỉ chủ nhóm hoặc quản trị viên được đổi tên nhóm");
        String name = normalizeName(command.getName());
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        if (name.equals(group.name())) {
            return new GroupChange(groupId, GroupChangeEventDTO.RENAMED, actorId, displayName(actorId), List.of(),
                    List.of(), null, activeMemberIds(groupId), name, group.ownerId(), false);
        }
        groupDAO.rename(groupId, name);
        String actorName = displayName(actorId);
        MessageDTO system = groupDAO.insertSystemMessage(groupId, actorId,
                actorName + " đã đổi tên nhóm thành “" + name + "”");
        return new GroupChange(groupId, GroupChangeEventDTO.RENAMED, actorId, actorName, List.of(), List.of(),
                system, activeMemberIds(groupId), name, group.ownerId(), true);
    }

    public GroupChange addMembers(long actorId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        GroupChatDAO.Membership actor = requireActiveMember(groupId, actorId);
        if (!actor.manager()) throw new SecurityException("Chỉ chủ nhóm hoặc quản trị viên được thêm thành viên");
        Set<Long> userIds = new LinkedHashSet<>();
        for (Long id : command.getUserIds()) {
            if (id == null || id <= 0) throw new IllegalArgumentException("Thành viên không hợp lệ");
            if (id != actorId) userIds.add(id);
        }
        if (userIds.isEmpty()) throw new IllegalArgumentException("Hãy chọn người cần thêm");
        Map<Long, UserDTO> users = activeUsers(userIds);
        GroupChatDAO.AddResult result = groupDAO.addMembers(groupId, actorId, userIds, maxMembers);
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        String actorName = displayName(actorId);
        if (result.addedUserIds().isEmpty()) {
            return new GroupChange(groupId, GroupChangeEventDTO.MEMBERS_ADDED, actorId, actorName, List.of(),
                    List.of(), null, activeMemberIds(groupId), group.name(), group.ownerId(), false);
        }
        String names = result.addedUserIds().stream().map(id -> name(users.get(id))).collect(Collectors.joining(", "));
        MessageDTO system = groupDAO.insertSystemMessage(groupId, actorId, actorName + " đã thêm " + names + " vào nhóm");
        return new GroupChange(groupId, GroupChangeEventDTO.MEMBERS_ADDED, actorId, actorName,
                result.addedUserIds(), List.of(), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }

    public GroupChange removeMember(long actorId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        long targetId = command.getUserId();
        if (targetId <= 0) throw new IllegalArgumentException("Thành viên không hợp lệ");
        if (targetId == actorId) throw new IllegalArgumentException("Dùng chức năng Rời nhóm để rời khỏi nhóm");
        GroupChatDAO.Membership actor = requireActiveMember(groupId, actorId);
        if (!actor.manager()) throw new SecurityException("Chỉ chủ nhóm hoặc quản trị viên được xóa thành viên");
        GroupChatDAO.Membership target = groupDAO.findMembership(groupId, targetId)
                .filter(GroupChatDAO.Membership::active)
                .orElseThrow(() -> new NoSuchElementException("Người này không còn trong nhóm"));
        if (GroupMemberDTO.OWNER.equals(target.role())) throw new SecurityException("Không thể xóa chủ nhóm");
        if (GroupMemberDTO.ADMIN.equals(target.role()) && !GroupMemberDTO.OWNER.equals(actor.role())) {
            throw new SecurityException("Chỉ chủ nhóm được xóa quản trị viên");
        }
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        String actorName = displayName(actorId);
        if (!groupDAO.deactivateMember(groupId, targetId, GroupChatDAO.REMOVED)) {
            return new GroupChange(groupId, GroupChangeEventDTO.MEMBER_REMOVED, actorId, actorName, List.of(targetId),
                    List.of(), null, activeMemberIds(groupId), group.name(), group.ownerId(), false);
        }
        MessageDTO system = groupDAO.insertSystemMessage(groupId, actorId,
                actorName + " đã xóa " + displayName(targetId) + " khỏi nhóm");
        return new GroupChange(groupId, GroupChangeEventDTO.MEMBER_REMOVED, actorId, actorName, List.of(targetId),
                List.of(targetId), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }


    public GroupChange leave(long userId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        GroupChatDAO.Membership self = requireActiveMember(groupId, userId);
        String actorName = displayName(userId);
        List<GroupChatDAO.Membership> others = groupDAO.findActiveMemberships(groupId).stream()
                .filter(member -> member.userId() != userId)
                .toList();
        long ownerId = requireGroup(groupId).ownerId();
        String extra = "";
        if (GroupMemberDTO.OWNER.equals(self.role()) && !others.isEmpty()) {
            GroupChatDAO.Membership successor = chooseSuccessor(others, command.getUserId());
            groupDAO.transferOwnership(groupId, userId, successor.userId(), GroupMemberDTO.MEMBER);
            ownerId = successor.userId();
            extra = "; " + displayName(successor.userId()) + " trở thành chủ nhóm";
        }
        if (!groupDAO.deactivateMember(groupId, userId, GroupChatDAO.LEFT)) {
            throw new NoSuchElementException("Bạn không còn trong nhóm");
        }
        if (others.isEmpty()) {
            groupDAO.disband(groupId);
            return new GroupChange(groupId, GroupChangeEventDTO.DISBANDED, userId, actorName, List.of(userId),
                    List.of(userId), null, List.of(), requireGroup(groupId).name(), ownerId, true);
        }
        MessageDTO system = groupDAO.insertSystemMessage(groupId, userId, actorName + " đã rời nhóm" + extra);
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        return new GroupChange(groupId, GroupChangeEventDTO.MEMBER_LEFT, userId, actorName, List.of(userId),
                List.of(userId), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }

    public GroupChange transferOwnership(long ownerId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        long targetId = command.getUserId();
        if (targetId <= 0 || targetId == ownerId) throw new IllegalArgumentException("Người nhận quyền không hợp lệ");
        GroupChatDAO.Membership actor = requireActiveMember(groupId, ownerId);
        if (!GroupMemberDTO.OWNER.equals(actor.role())) throw new SecurityException("Chỉ chủ nhóm được chuyển quyền");
        groupDAO.findMembership(groupId, targetId)
                .filter(GroupChatDAO.Membership::active)
                .orElseThrow(() -> new NoSuchElementException("Người nhận quyền không còn trong nhóm"));
        groupDAO.transferOwnership(groupId, ownerId, targetId, GroupMemberDTO.MEMBER);
        String actorName = displayName(ownerId);
        MessageDTO system = groupDAO.insertSystemMessage(groupId, ownerId,
                actorName + " đã chuyển quyền chủ nhóm cho " + displayName(targetId));
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        return new GroupChange(groupId, GroupChangeEventDTO.OWNER_CHANGED, ownerId, actorName, List.of(targetId),
                List.of(), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }


    public GroupChange setRole(long actorId, GroupCommandDTO command) throws SQLException {
        long groupId = requireGroupId(command);
        long targetId = command.getUserId();
        String role = command.getRole() == null ? "" : command.getRole().trim().toUpperCase(java.util.Locale.ROOT);
        if (!GroupMemberDTO.ADMIN.equals(role) && !GroupMemberDTO.MEMBER.equals(role)) {
            throw new IllegalArgumentException("Vai trò không hợp lệ");
        }
        if (targetId <= 0 || targetId == actorId) throw new IllegalArgumentException("Thành viên không hợp lệ");
        GroupChatDAO.Membership actor = requireActiveMember(groupId, actorId);
        if (!GroupMemberDTO.OWNER.equals(actor.role())) throw new SecurityException("Chỉ chủ nhóm được đổi vai trò");
        GroupChatDAO.Membership target = groupDAO.findMembership(groupId, targetId)
                .filter(GroupChatDAO.Membership::active)
                .orElseThrow(() -> new NoSuchElementException("Người này không còn trong nhóm"));
        if (GroupMemberDTO.OWNER.equals(target.role())) throw new IllegalArgumentException("Không thể đổi vai trò chủ nhóm");
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        String actorName = displayName(actorId);
        if (role.equals(target.role()) || !groupDAO.setRole(groupId, targetId, role)) {
            return new GroupChange(groupId, GroupChangeEventDTO.ROLE_CHANGED, actorId, actorName, List.of(targetId),
                    List.of(), null, activeMemberIds(groupId), group.name(), group.ownerId(), false);
        }
        String targetName = displayName(targetId);
        String text = GroupMemberDTO.ADMIN.equals(role)
                ? actorName + " đã đặt " + targetName + " làm quản trị viên"
                : actorName + " đã gỡ quyền quản trị viên của " + targetName;
        MessageDTO system = groupDAO.insertSystemMessage(groupId, actorId, text);
        return new GroupChange(groupId, GroupChangeEventDTO.ROLE_CHANGED, actorId, actorName, List.of(targetId),
                List.of(), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }


    public GroupChange admit(long groupId, long actorId, Collection<Long> userIds, String systemText)
            throws SQLException {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : userIds) {
            if (id == null || id <= 0) throw new IllegalArgumentException("Thành viên không hợp lệ");
            ids.add(id);
        }
        if (ids.isEmpty()) throw new IllegalArgumentException("Hãy chọn người cần thêm");
        activeUsers(ids);
        GroupChatDAO.GroupInfo group = requireGroup(groupId);
        if (!group.active()) throw new NoSuchElementException("Nhóm không còn hoạt động");
        GroupChatDAO.AddResult result = groupDAO.addMembers(groupId, actorId, ids, maxMembers);
        String actorName = displayName(actorId);
        if (result.addedUserIds().isEmpty()) {
            return new GroupChange(groupId, GroupChangeEventDTO.MEMBERS_ADDED, actorId, actorName, List.of(),
                    List.of(), null, activeMemberIds(groupId), group.name(), group.ownerId(), false);
        }
        MessageDTO system = groupDAO.insertSystemMessage(groupId, actorId, systemText);
        return new GroupChange(groupId, GroupChangeEventDTO.MEMBERS_ADDED, actorId, actorName,
                result.addedUserIds(), List.of(), system, activeMemberIds(groupId), group.name(), group.ownerId(), true);
    }

    public String userDisplayName(long userId) throws SQLException {
        return displayName(userId);
    }



    public SendOutcome send(long senderId, SendGroupMessageDTO command) throws SQLException {
        if (command == null || command.getGroupId() <= 0) throw new IllegalArgumentException("Nhóm không hợp lệ");
        String clientMessageId = requireUuid(command.getClientMessageId(), "clientMessageId không phải UUID hợp lệ");
        String content = command.getContent() == null ? "" : command.getContent().trim();
        if (content.isEmpty()) throw new IllegalArgumentException("Nội dung tin nhắn không được để trống");
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Tin nhắn không được vượt quá " + MAX_CONTENT_LENGTH + " ký tự");
        }
        long groupId = command.getGroupId();
        requireActiveMember(groupId, senderId);
        GroupChatDAO.SavedMessage saved = groupDAO.saveOrGet(groupId, senderId, clientMessageId,
                MessageDTO.TYPE_TEXT, content);
        MessageDTO message = saved.message();

        if (message.getSenderId() != senderId || message.getGroupId() != groupId || message.isSystemMessage()) {
            throw new IllegalStateException("clientMessageId đã được dùng cho hội thoại khác");
        }
        List<GroupChatDAO.Membership> members = groupDAO.findActiveMemberships(groupId);
        decorate(List.of(message), members);
        return new SendOutcome(message, saved.created(),
                members.stream().map(GroupChatDAO.Membership::userId).toList());
    }


    public MessageDTO markDelivered(MessageDTO message, Collection<Long> deliveredUserIds) throws SQLException {
        List<Long> recipients = deliveredUserIds == null ? List.of()
                : deliveredUserIds.stream().filter(id -> id != message.getSenderId()).toList();
        if (!recipients.isEmpty()) groupDAO.markDelivered(message.getGroupId(), recipients, message.getId());
        decorate(List.of(message), groupDAO.findActiveMemberships(message.getGroupId()));
        return message;
    }

    public HistoryPage messages(long userId, GetGroupMessagesDTO query) throws SQLException {
        if (query == null || query.getGroupId() <= 0) throw new IllegalArgumentException("Nhóm không hợp lệ");
        Long before = query.getBeforeMessageId();
        Long after = query.getAfterMessageId();
        if ((before != null && before <= 0) || (after != null && after < 0)) {
            throw new IllegalArgumentException("Mã phân trang không hợp lệ");
        }
        if (before != null && after != null) throw new IllegalArgumentException("Chỉ dùng một kiểu phân trang");
        int limit = query.getLimit() <= 0 ? DEFAULT_PAGE_SIZE : Math.min(query.getLimit(), MAX_PAGE_SIZE);
        GroupChatDAO.Membership membership = requireActiveMember(query.getGroupId(), userId);
        List<MessageDTO> messages = groupDAO.findMessages(query.getGroupId(), membership.visibleFromMessageId(),
                before, after, limit);
        long newest = messages.stream().mapToLong(MessageDTO::getId).max().orElse(0L);
        GroupReceiptDTO changed = null;
        if (newest > membership.lastDeliveredMessageId()) {
            groupDAO.markDelivered(query.getGroupId(), List.of(userId), newest);
            changed = new GroupReceiptDTO(query.getGroupId(), userId, newest,
                    membership.lastReadMessageId(), System.currentTimeMillis());
        }
        List<GroupChatDAO.Membership> members = groupDAO.findActiveMemberships(query.getGroupId());
        decorate(messages, members);
        return new HistoryPage(messages, changed, members.stream().map(GroupChatDAO.Membership::userId).toList());
    }


    public GroupReceiptDTO markRead(long userId, long groupId, long upToMessageId) throws SQLException {
        if (groupId <= 0) throw new IllegalArgumentException("Nhóm không hợp lệ");
        GroupChatDAO.Membership membership = requireActiveMember(groupId, userId);
        long target = upToMessageId <= 0 ? Long.MAX_VALUE : upToMessageId;
        GroupReceiptDTO receipt = groupDAO.markRead(groupId, userId, target);
        return receipt.getLastReadMessageId() > membership.lastReadMessageId() ? receipt : null;
    }

    public List<Long> activeMemberIds(long groupId) throws SQLException {
        return groupDAO.findActiveMemberships(groupId).stream().map(GroupChatDAO.Membership::userId).toList();
    }


    public GroupChatDAO.Membership requireActiveMember(long groupId, long userId) throws SQLException {
        if (groupId <= 0) throw new IllegalArgumentException("Nhóm không hợp lệ");
        GroupChatDAO.GroupInfo group = groupDAO.findGroup(groupId)
                .orElseThrow(() -> new SecurityException("Bạn không phải thành viên của nhóm này"));
        if (!group.active()) throw new SecurityException("Nhóm đã giải tán");
        return groupDAO.findMembership(groupId, userId)
                .filter(GroupChatDAO.Membership::active)
                .orElseThrow(() -> new SecurityException("Bạn không phải thành viên của nhóm này"));
    }


    public static void decorate(List<MessageDTO> messages, List<GroupChatDAO.Membership> members) {
        for (MessageDTO message : messages) {
            if (message.isSystemMessage()) {
                message.setStatus(MessageStatus.SENT);
                continue;
            }
            int recipients = 0;
            int delivered = 0;
            int read = 0;
            for (GroupChatDAO.Membership member : members) {
                if (member.userId() == message.getSenderId() || member.visibleFromMessageId() >= message.getId()) {
                    continue;
                }
                recipients++;
                if (member.lastDeliveredMessageId() >= message.getId()) delivered++;
                if (member.lastReadMessageId() >= message.getId()) read++;
            }
            message.setRecipientCount(recipients);
            message.setDeliveredCount(Math.max(delivered, read));
            message.setReadCount(read);
            if (recipients > 0 && read >= recipients) message.setStatus(MessageStatus.READ);
            else if (recipients > 0 && Math.max(delivered, read) >= recipients) message.setStatus(MessageStatus.DELIVERED);
            else message.setStatus(MessageStatus.SENT);
        }
    }



    private GroupChatDAO.Membership chooseSuccessor(List<GroupChatDAO.Membership> others, long requestedId) {
        if (requestedId > 0) {
            return others.stream().filter(member -> member.userId() == requestedId).findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Người nhận quyền không còn trong nhóm"));
        }
        return others.stream().filter(member -> GroupMemberDTO.ADMIN.equals(member.role())).findFirst()
                .orElse(others.get(0));
    }

    private GroupChatDAO.GroupInfo requireGroup(long groupId) throws SQLException {
        return groupDAO.findGroup(groupId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm"));
    }

    private long requireGroupId(GroupCommandDTO command) {
        if (command == null || command.getGroupId() <= 0) throw new IllegalArgumentException("Nhóm không hợp lệ");
        return command.getGroupId();
    }

    private Map<Long, UserDTO> activeUsers(Set<Long> ids) throws SQLException {
        Map<Long, UserDTO> users = userDAO.findByIds(ids).stream()
                .collect(Collectors.toMap(UserDTO::getId, Function.identity(), (first, second) -> first));
        if (!users.keySet().containsAll(ids)) {
            throw new NoSuchElementException("Một số người dùng không tồn tại hoặc đã bị khóa");
        }
        return users;
    }

    private String displayName(long userId) throws SQLException {
        return userDAO.findById(userId).map(GroupChatService::name).orElse("Người dùng #" + userId);
    }

    private static String name(UserDTO user) {
        if (user == null) return "Người dùng";
        if (user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        return user.getUsername();
    }

    static String normalizeName(String value) {
        String name = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) throw new IllegalArgumentException("Tên nhóm không được để trống");
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Tên nhóm không được vượt quá " + MAX_NAME_LENGTH + " ký tự");
        }
        if (name.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Tên nhóm chứa ký tự không hợp lệ");
        return name;
    }

    static String requireUuid(String value, String message) {
        String normalized = value == null ? "" : value.trim();
        try {
            if (normalized.length() != 36) throw new IllegalArgumentException();
            UUID.fromString(normalized);
            return normalized.toLowerCase(java.util.Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(message);
        }
    }
}
