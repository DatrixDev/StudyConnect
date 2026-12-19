package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;
import com.studyconnect.common.dto.UserDTO;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;


public class InMemoryStudyGroupDAO extends StudyGroupDAO {
    private final InMemoryGroupChatDAO chats;
    private final InMemoryUserDAO users;
    private final Map<Long, Row> groups = new LinkedHashMap<>();
    private final Map<Long, StudyGroupRequestDTO> requests = new LinkedHashMap<>();
    private final Map<Long, PostRow> posts = new LinkedHashMap<>();
    private long nextGroupId = 1;
    private long nextRequestId = 1;
    private long nextPostId = 1;
    private long clock = 1_800_000_000_000L;

    public InMemoryStudyGroupDAO(InMemoryGroupChatDAO chats, InMemoryUserDAO users) {
        super(chats);
        this.chats = chats;
        this.users = users;
    }

    private static final class Row {
        long id;
        long chatGroupId;
        String description;
        String subject;
        String groupType;
        String visibility;
        String joinPolicy;
        long createdBy;
        long createdAt;
        long updatedAt;
    }

    private static final class PostRow {
        StudyGroupPostDTO post;
        String requestId;
        boolean active = true;
    }

    @Override
    public synchronized CreateResult create(long creatorId, String name, String requestId, String systemText,
                                            String description, String subject, String groupType,
                                            String visibility, String joinPolicy) {
        GroupChatDAO.CreateResult chat = chats.createGroup(creatorId, name, List.of(), requestId, systemText);
        if (!chat.created()) {
            for (Row row : groups.values()) {
                if (row.chatGroupId == chat.groupId()) return new CreateResult(row.id, row.chatGroupId, false, 0L);
            }
            throw new IllegalStateException("Mã yêu cầu đã được dùng cho một nhóm chat khác");
        }
        Row row = insert(chat.groupId(), creatorId, description, subject, groupType, visibility, joinPolicy);
        return new CreateResult(row.id, row.chatGroupId, true, chat.systemMessageId());
    }

    @Override
    public synchronized CreateResult link(long chatGroupId, long creatorId, String description, String subject,
                                          String groupType, String visibility, String joinPolicy) {
        for (Row row : groups.values()) {
            if (row.chatGroupId == chatGroupId) throw new IllegalStateException("Nhóm chat này đã là một nhóm học tập");
        }
        Row row = insert(chatGroupId, creatorId, description, subject, groupType, visibility, joinPolicy);
        return new CreateResult(row.id, chatGroupId, true, 0L);
    }

    private Row insert(long chatGroupId, long creatorId, String description, String subject, String groupType,
                       String visibility, String joinPolicy) {
        Row row = new Row();
        row.id = nextGroupId++;
        row.chatGroupId = chatGroupId;
        row.description = description;
        row.subject = subject;
        row.groupType = groupType;
        row.visibility = visibility;
        row.joinPolicy = joinPolicy;
        row.createdBy = creatorId;
        row.createdAt = ++clock;
        row.updatedAt = row.createdAt;
        groups.put(row.id, row);
        return row;
    }

    @Override
    public synchronized Optional<StudyGroupDTO> findById(long studyGroupId, long viewerId) {
        Row row = groups.get(studyGroupId);
        return row == null ? Optional.empty() : Optional.of(toDto(row, viewerId));
    }

    @Override
    public synchronized Optional<Long> findIdByChatGroup(long chatGroupId) {
        return groups.values().stream().filter(row -> row.chatGroupId == chatGroupId).map(row -> row.id).findFirst();
    }

    @Override
    public synchronized List<StudyGroupDTO> search(long viewerId, String query, boolean mineOnly, String groupType,
                                                   int offset, int limit) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<StudyGroupDTO> matches = new ArrayList<>();
        for (Row row : groups.values()) {
            StudyGroupDTO dto = toDto(row, viewerId);
            if (!"ACTIVE".equals(dto.getStatus())) continue;
            if (!StudyGroupDTO.PUBLIC.equals(dto.getVisibility()) && !dto.isMember()) continue;
            if (mineOnly && !dto.isMember()) continue;
            if (groupType != null && !groupType.equals(dto.getGroupType())) continue;
            if (!needle.isEmpty() && !contains(dto.getName(), needle) && !contains(dto.getSubject(), needle)
                    && !contains(dto.getDescription(), needle)) continue;
            matches.add(dto);
        }
        matches.sort(Comparator.comparing((StudyGroupDTO dto) -> !dto.isMember())
                .thenComparing(StudyGroupDTO::getUpdatedAt, Comparator.reverseOrder())
                .thenComparing(StudyGroupDTO::getId, Comparator.reverseOrder()));
        return matches.stream().skip(offset).limit(limit).toList();
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    @Override
    public synchronized void update(long studyGroupId, String description, String subject, String groupType,
                                    String visibility, String joinPolicy) {
        Row row = groups.get(studyGroupId);
        row.description = description;
        row.subject = subject;
        row.groupType = groupType;
        row.visibility = visibility;
        row.joinPolicy = joinPolicy;
        row.updatedAt = ++clock;
    }

    private StudyGroupDTO toDto(Row row, long viewerId) {
        GroupChatDAO.GroupInfo chat = chats.findGroup(row.chatGroupId).orElseThrow();
        StudyGroupDTO dto = new StudyGroupDTO();
        dto.setId(row.id);
        dto.setChatGroupId(row.chatGroupId);
        dto.setName(chat.name());
        dto.setDescription(row.description);
        dto.setSubject(row.subject);
        dto.setGroupType(row.groupType);
        dto.setVisibility(row.visibility);
        dto.setJoinPolicy(row.joinPolicy);
        dto.setOwnerId(chat.ownerId());
        dto.setOwnerName(name(chat.ownerId()));
        dto.setCreatedBy(row.createdBy);
        dto.setCreatedAt(row.createdAt);
        dto.setUpdatedAt(row.updatedAt);
        dto.setStatus(chat.status());
        dto.setMemberCount(chats.findActiveMemberships(row.chatGroupId).size());
        chats.findMembership(row.chatGroupId, viewerId)
                .filter(GroupChatDAO.Membership::active)
                .ifPresent(membership -> dto.setMyRole(membership.role()));
        return dto;
    }

    private String name(long userId) {
        return users.findById(userId).map(UserDTO::getFullName).orElse("Người dùng #" + userId);
    }



    @Override
    public synchronized Optional<StudyGroupRequestDTO> findPending(long studyGroupId, long userId) {
        return requests.values().stream()
                .filter(request -> request.getStudyGroupId() == studyGroupId && request.getUserId() == userId
                        && request.isPending())
                .findFirst().map(this::copy);
    }

    @Override
    public synchronized Optional<StudyGroupRequestDTO> findRequest(long requestId) {
        return Optional.ofNullable(requests.get(requestId)).map(this::copy);
    }

    @Override
    public synchronized StudyGroupRequestDTO createRequest(long studyGroupId, long userId, String kind, long createdBy,
                                                           String message) {
        Optional<StudyGroupRequestDTO> pending = findPending(studyGroupId, userId);
        if (pending.isPresent()) return pending.get();
        StudyGroupRequestDTO request = new StudyGroupRequestDTO();
        request.setId(nextRequestId++);
        request.setStudyGroupId(studyGroupId);
        request.setUserId(userId);
        request.setKind(kind);
        request.setStatus(StudyGroupRequestDTO.PENDING);
        request.setMessage(message);
        request.setCreatedBy(createdBy);
        request.setCreatedAt(++clock);
        requests.put(request.getId(), request);
        return copy(request);
    }

    @Override
    public synchronized boolean decide(long requestId, String status, long decidedBy) {
        StudyGroupRequestDTO request = requests.get(requestId);
        if (request == null || !request.isPending()) return false;
        request.setStatus(status);
        request.setDecidedBy(decidedBy);
        request.setDecidedAt(++clock);
        return true;
    }

    @Override
    public synchronized void reopen(long requestId) {
        StudyGroupRequestDTO request = requests.get(requestId);
        if (request == null) return;
        if (findPending(request.getStudyGroupId(), request.getUserId()).isPresent()) return;
        request.setStatus(StudyGroupRequestDTO.PENDING);
        request.setDecidedBy(0);
        request.setDecidedAt(0);
    }

    @Override
    public synchronized void resolvePending(long studyGroupId, Collection<Long> userIds, long actorId) {
        for (StudyGroupRequestDTO request : requests.values()) {
            if (request.getStudyGroupId() == studyGroupId && request.isPending() && userIds.contains(request.getUserId())) {
                decide(request.getId(), StudyGroupRequestDTO.APPROVED, actorId);
            }
        }
    }

    @Override
    public synchronized List<Long> cancelPending(long studyGroupId, String kind, long actorId) {
        List<Long> affected = new ArrayList<>();
        for (StudyGroupRequestDTO request : requests.values()) {
            if (request.getStudyGroupId() == studyGroupId && kind.equals(request.getKind()) && request.isPending()) {
                affected.add(request.getUserId());
                decide(request.getId(), StudyGroupRequestDTO.CANCELLED, actorId);
            }
        }
        return affected;
    }

    @Override
    public synchronized List<StudyGroupRequestDTO> findPendingForGroup(long studyGroupId, int limit) {
        return requests.values().stream()
                .filter(request -> request.getStudyGroupId() == studyGroupId && request.isPending())
                .limit(limit).map(this::copy).toList();
    }

    @Override
    public synchronized List<StudyGroupRequestDTO> findPendingForUser(long userId, int limit) {
        return requests.values().stream()
                .filter(request -> request.getUserId() == userId && request.isPending())
                .filter(request -> "ACTIVE".equals(chats.findGroup(groups.get(request.getStudyGroupId()).chatGroupId)
                        .orElseThrow().status()))
                .sorted(Comparator.comparing(StudyGroupRequestDTO::getId).reversed())
                .limit(limit).map(this::copy).toList();
    }

    @Override
    public synchronized int countPendingRequests(long studyGroupId) {
        return (int) requests.values().stream()
                .filter(request -> request.getStudyGroupId() == studyGroupId && request.isPending()
                        && StudyGroupRequestDTO.KIND_REQUEST.equals(request.getKind()))
                .count();
    }

    private StudyGroupRequestDTO copy(StudyGroupRequestDTO source) {
        StudyGroupRequestDTO request = new StudyGroupRequestDTO();
        request.setId(source.getId());
        request.setStudyGroupId(source.getStudyGroupId());
        request.setUserId(source.getUserId());
        request.setKind(source.getKind());
        request.setStatus(source.getStatus());
        request.setMessage(source.getMessage());
        request.setCreatedBy(source.getCreatedBy());
        request.setCreatedAt(source.getCreatedAt());
        request.setDecidedBy(source.getDecidedBy());
        request.setDecidedAt(source.getDecidedAt());
        Row row = groups.get(source.getStudyGroupId());
        request.setGroupName(chats.findGroup(row.chatGroupId).orElseThrow().name());
        request.setSubject(row.subject);
        request.setUserName(name(source.getUserId()));
        request.setCreatedByName(name(source.getCreatedBy()));
        return request;
    }



    @Override
    public synchronized SavedPost insertPost(long studyGroupId, long authorId, long parentId, String requestId,
                                             String content) {
        for (PostRow row : posts.values()) {
            if (row.post.getAuthorId() == authorId && requestId.equals(row.requestId)) {
                return new SavedPost(copy(row.post), false);
            }
        }
        StudyGroupPostDTO post = new StudyGroupPostDTO();
        post.setId(nextPostId++);
        post.setStudyGroupId(studyGroupId);
        post.setAuthorId(authorId);
        post.setAuthorName(name(authorId));
        post.setParentId(parentId);
        post.setContent(content);
        post.setCreatedAt(++clock);
        PostRow row = new PostRow();
        row.post = post;
        row.requestId = requestId;
        posts.put(post.getId(), row);
        return new SavedPost(copy(post), true);
    }

    @Override
    public synchronized Optional<StudyGroupPostDTO> findPost(long postId) {
        PostRow row = posts.get(postId);
        return row == null || !row.active ? Optional.empty() : Optional.of(copy(row.post));
    }

    @Override
    public synchronized List<StudyGroupPostDTO> findTopPosts(long studyGroupId, Long beforeId, int limit) {
        return posts.values().stream()
                .filter(row -> row.active && row.post.getStudyGroupId() == studyGroupId && row.post.getParentId() == 0)
                .filter(row -> beforeId == null || beforeId <= 0 || row.post.getId() < beforeId)
                .sorted(Comparator.comparing((PostRow row) -> row.post.getId()).reversed())
                .limit(limit).map(row -> copy(row.post)).toList();
    }

    @Override
    public synchronized List<StudyGroupPostDTO> findReplies(Collection<Long> parentIds, int maxTotal) {
        return posts.values().stream()
                .filter(row -> row.active && parentIds.contains(row.post.getParentId()))
                .limit(maxTotal).map(row -> copy(row.post)).toList();
    }

    @Override
    public synchronized boolean softDeletePost(long postId, long deletedBy) {
        PostRow row = posts.get(postId);
        if (row == null || !row.active) return false;
        row.active = false;
        return true;
    }

    private StudyGroupPostDTO copy(StudyGroupPostDTO source) {
        StudyGroupPostDTO post = new StudyGroupPostDTO();
        post.setId(source.getId());
        post.setStudyGroupId(source.getStudyGroupId());
        post.setAuthorId(source.getAuthorId());
        post.setAuthorName(source.getAuthorName());
        post.setParentId(source.getParentId());
        post.setContent(source.getContent());
        post.setCreatedAt(source.getCreatedAt());
        post.setReplyCount((int) posts.values().stream()
                .filter(row -> row.active && row.post.getParentId() == source.getId()).count());
        return post;
    }

    @Override
    public synchronized long countStudyGroups() {
        return groups.size();
    }

    @Override
    public synchronized long countPosts() {
        return posts.values().stream().filter(row -> row.active).count();
    }

    @Override
    public synchronized List<AdminRow> findForAdmin(int limit) {
        List<AdminRow> rows = new ArrayList<>();
        for (Row row : groups.values()) {
            GroupChatDAO.GroupInfo chat = chats.findGroup(row.chatGroupId).orElseThrow();
            rows.add(new AdminRow(row.id, row.chatGroupId, chat.name(), row.subject, row.groupType, row.visibility,
                    row.joinPolicy, name(chat.ownerId()), chats.findActiveMemberships(row.chatGroupId).size(),
                    (int) posts.values().stream().filter(post -> post.active && post.post.getStudyGroupId() == row.id).count(),
                    findPendingForGroup(row.id, 1000).size(), chat.status(), row.createdAt));
        }
        return rows.stream().limit(limit).toList();
    }
}
