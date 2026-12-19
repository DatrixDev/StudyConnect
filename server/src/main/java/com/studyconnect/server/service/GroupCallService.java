package com.studyconnect.server.service;

import com.studyconnect.common.protocol.MediaCrypto;
import com.studyconnect.common.dto.GroupCallDTO;
import com.studyconnect.common.dto.GroupCallParticipantDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.server.model.dao.GroupCallHistoryDAO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.network.udp.GroupMediaRouter;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;


public class GroupCallService implements AutoCloseable {
    public static final int DEFAULT_MAX_PARTICIPANTS = 6;
    public static final int HARD_MAX_PARTICIPANTS = 8;
    public static final int MIN_PARTICIPANTS = 3;
    static final long MEDIA_TIMEOUT_MILLIS = 30_000;
    private static final int HISTORY_LIMIT = 50;
    private static final int RECENT_IN_MEMORY = 100;

    private final GroupChatService groups;
    private final GroupCallHistoryDAO historyDAO;
    private final GroupMediaRouter mediaRouter;
    private final int maxParticipants;
    private final long ringTimeoutMillis;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();

    private final Map<String, CallState> calls = new ConcurrentHashMap<>();
    private final Map<Long, String> callByGroup = new ConcurrentHashMap<>();
    private final Map<Long, String> callByUser = new ConcurrentHashMap<>();
    private final Deque<GroupCallDTO> recentEnded = new ArrayDeque<>();

    private final ScheduledExecutorService scheduler;
    private final ExecutorService historyWriter = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "studyconnect-group-call-history");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Consumer<Update> updateListener;
    private volatile LongPredicate otherCallBusy = userId -> false;

    public GroupCallService(GroupChatService groups, GroupCallHistoryDAO historyDAO, GroupMediaRouter mediaRouter,
                            int maxParticipants, int ringTimeoutSeconds) {
        this(groups, historyDAO, mediaRouter, maxParticipants, ringTimeoutSeconds, System::currentTimeMillis, true);
    }

    
    public GroupCallService(GroupChatService groups, GroupCallHistoryDAO historyDAO, GroupMediaRouter mediaRouter,
                            int maxParticipants, int ringTimeoutSeconds, LongSupplier clock, boolean startTimer) {
        if (groups == null) throw new IllegalArgumentException("GroupChatService không được null");
        if (maxParticipants < MIN_PARTICIPANTS || maxParticipants > HARD_MAX_PARTICIPANTS) {
            throw new IllegalArgumentException("Giới hạn người trong cuộc gọi nhóm phải từ "
                    + MIN_PARTICIPANTS + " đến " + HARD_MAX_PARTICIPANTS);
        }
        if (ringTimeoutSeconds <= 0) throw new IllegalArgumentException("Timeout đổ chuông không hợp lệ");
        this.groups = groups;
        this.historyDAO = historyDAO;
        this.mediaRouter = mediaRouter;
        this.maxParticipants = maxParticipants;
        this.ringTimeoutMillis = TimeUnit.SECONDS.toMillis(ringTimeoutSeconds);
        this.clock = clock == null ? System::currentTimeMillis : clock;
        if (startTimer) {
            scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "studyconnect-group-call-timer");
                thread.setDaemon(true);
                return thread;
            });
            scheduler.scheduleWithFixedDelay(this::checkTimeoutsSafely, 2, 2, TimeUnit.SECONDS);
        } else {
            scheduler = null;
        }
    }

    
    public void setUpdateListener(Consumer<Update> listener) {
        updateListener = listener;
    }

    
    public void setOtherCallBusy(LongPredicate busy) {
        otherCallBusy = busy == null ? userId -> false : busy;
    }

    public int getMaxParticipants() {
        return maxParticipants;
    }

    public boolean isInCall(long userId) {
        return callByUser.containsKey(userId);
    }

    
    public record Update(GroupCallDTO call, Set<Long> extraRecipients) {
    }

    
    public record Result(GroupCallDTO call, Update update) {
    }

    public Result start(long userId, long groupId, String type) throws SQLException {
        return start(userId, groupId, type, false);
    }

    /**
     * @param mediaCrypto Client của người gọi hỗ trợ mã hóa media: cuộc gọi mới được cấp khóa, và chỉ Client hỗ trợ mới
     *                    tham gia được; cuộc gọi do Client cũ bắt đầu chạy dạng rõ như trước
     */
    public Result start(long userId, long groupId, String type, boolean mediaCrypto) throws SQLException {
        String normalizedType = normalizeType(type);
        GroupChatDAO.Membership membership = groups.requireActiveMember(groupId, userId);
        String groupName = groups.getGroupDAO().findGroup(groupId).map(GroupChatDAO.GroupInfo::name).orElse("Nhóm");
        List<GroupMemberDTO> members = groups.getGroupDAO().findActiveMembers(groupId);
        CallState created;
        GroupCallDTO forCaller;
        synchronized (this) {
            String existing = callByGroup.get(groupId);
            if (existing != null) {

                return joinLocked(userId, calls.get(existing), membership, mediaCrypto);
            }
            requireFree(userId);
            long now = clock.getAsLong();
            created = new CallState(UUID.randomUUID().toString(), groupId, groupName, normalizedType, userId, now);
            created.mediaKey = mediaCrypto ? MediaCrypto.newKey() : null;
            for (GroupMemberDTO member : members) {
                ParticipantState participant = new ParticipantState(member.getUserId(), member.displayName(),
                        member.getAvatarUrl(), now);
                created.participants.put(member.getUserId(), participant);
            }
            ParticipantState starter = created.participants.computeIfAbsent(userId,
                    id -> new ParticipantState(id, "Người dùng #" + id, null, now));
            created.startedByName = starter.displayName;
            calls.put(created.callId, created);
            callByGroup.put(groupId, created.callId);
            markJoined(created, starter, now);
            forCaller = snapshot(created, GroupCallDTO.CHANGE_STARTED, userId);
            forCaller.setMediaToken(starter.token);
            forCaller.setMediaKey(created.mediaKey);
            persistInsert(created);
        }
        return new Result(forCaller, new Update(snapshot(created, GroupCallDTO.CHANGE_STARTED, userId), Set.of()));
    }

    public Result join(long userId, String callId) throws SQLException {
        return join(userId, callId, false);
    }

    public Result join(long userId, String callId, boolean mediaCrypto) throws SQLException {
        CallState call = requireCall(callId);
        GroupChatDAO.Membership membership = groups.requireActiveMember(call.groupId, userId);
        synchronized (this) {
            return joinLocked(userId, requireCall(callId), membership, mediaCrypto);
        }
    }

    private Result joinLocked(long userId, CallState call, GroupChatDAO.Membership membership, boolean mediaCrypto) {
        if (call == null || call.ended) throw new NoSuchElementException("Cuộc gọi nhóm đã kết thúc");
        if (call.mediaKey != null && !mediaCrypto) {
            throw new IllegalStateException("Cuộc gọi nhóm này mã hóa âm thanh và hình ảnh. "
                    + "Hãy cập nhật StudyConnect lên bản mới để tham gia.");
        }
        ParticipantState participant = call.participants.get(userId);
        boolean alreadyJoined = participant != null && participant.joined();
        if (!alreadyJoined) {
            requireFree(userId);
            if (call.joinedCount() >= maxParticipants) {
                throw new IllegalStateException("Cuộc gọi đã đủ " + maxParticipants + " người");
            }
        }
        long now = clock.getAsLong();
        if (participant == null) {

            participant = new ParticipantState(userId, "Người dùng #" + userId, null, now);
            call.participants.put(userId, participant);
            try {
                for (GroupMemberDTO member : groups.getGroupDAO().findActiveMembers(call.groupId)) {
                    if (member.getUserId() == userId) {
                        participant.displayName = member.displayName();
                        participant.avatarUrl = member.getAvatarUrl();
                    }
                }
            } catch (SQLException ignored) {

            }
        }

        markJoined(call, participant, now);
        GroupCallDTO forCaller = snapshot(call, GroupCallDTO.CHANGE_JOINED, userId);
        forCaller.setMediaToken(participant.token);
        forCaller.setMediaKey(call.mediaKey);
        persistUpdate(call, List.of(participant));
        return new Result(forCaller, new Update(snapshot(call, GroupCallDTO.CHANGE_JOINED, userId), Set.of()));
    }

    public synchronized Update decline(long userId, String callId) {
        CallState call = requireCall(callId);
        ParticipantState participant = call.participants.get(userId);
        if (participant == null) throw new SecurityException("Bạn không thuộc cuộc gọi này");
        if (!participant.invited()) return null;
        participant.state = GroupCallParticipantDTO.DECLINED;
        persistUpdate(call, List.of(participant));
        Update update = new Update(snapshot(call, GroupCallDTO.CHANGE_DECLINED, userId), Set.of());
        return endIfFinished(call, clock.getAsLong(), update);
    }

    public synchronized Update leave(long userId, String callId) {
        CallState call = requireCall(callId);
        ParticipantState participant = call.participants.get(userId);
        if (participant == null) throw new SecurityException("Bạn không thuộc cuộc gọi này");
        if (!participant.joined()) return null;
        long now = clock.getAsLong();
        markLeft(call, participant, GroupCallParticipantDTO.LEFT, "HANGUP", now);
        Update update = new Update(snapshot(call, GroupCallDTO.CHANGE_LEFT, userId), Set.of());
        return endIfFinished(call, now, update);
    }

    
    public Update end(long userId, String callId) throws SQLException {
        CallState call = requireCall(callId);
        GroupChatDAO.Membership membership = groups.requireActiveMember(call.groupId, userId);
        synchronized (this) {
            call = requireCall(callId);
            if (call.startedBy != userId && !membership.manager()) {
                throw new SecurityException("Chỉ người bắt đầu, chủ nhóm hoặc quản trị viên mới kết thúc được cuộc gọi cho mọi người");
            }
            return finish(call, "ENDED_BY_USER", userId, clock.getAsLong());
        }
    }

    public synchronized Update endByAdmin(String callId) {
        return finish(requireCall(callId), "ADMIN", 0, clock.getAsLong());
    }

    public synchronized Update setMediaState(long userId, String callId, boolean micEnabled, boolean cameraEnabled) {
        CallState call = requireCall(callId);
        ParticipantState participant = call.participants.get(userId);
        if (participant == null || !participant.joined()) throw new SecurityException("Bạn không ở trong cuộc gọi này");
        if (participant.micEnabled == micEnabled && participant.cameraEnabled == cameraEnabled) return null;
        participant.micEnabled = micEnabled;
        participant.cameraEnabled = cameraEnabled;
        return new Update(snapshot(call, GroupCallDTO.CHANGE_MEDIA, userId), Set.of());
    }

    
    public synchronized Update onMembershipLost(long groupId, Collection<Long> userIds, boolean disbanded) {
        String callId = callByGroup.get(groupId);
        CallState call = callId == null ? null : calls.get(callId);
        if (call == null) return null;
        long now = clock.getAsLong();
        if (disbanded) return finish(call, "GROUP_DISBANDED", 0, now);
        List<ParticipantState> changed = new ArrayList<>();
        long changedUser = 0;
        for (Long userId : userIds) {
            ParticipantState participant = userId == null ? null : call.participants.get(userId);
            if (participant == null) continue;
            if (participant.joined()) {
                markLeft(call, participant, GroupCallParticipantDTO.REMOVED, "MEMBERSHIP", now);
            } else if (participant.invited()) {
                participant.state = GroupCallParticipantDTO.REMOVED;
                persistUpdate(call, List.of(participant));
            } else {
                continue;
            }
            changed.add(participant);
            changedUser = participant.userId;
        }
        if (changed.isEmpty()) return null;
        Update update = new Update(snapshot(call, GroupCallDTO.CHANGE_REMOVED, changedUser), Set.of());
        return endIfFinished(call, now, update);
    }

    
    public synchronized Update disconnectUser(long userId) {
        String callId = callByUser.get(userId);
        CallState call = callId == null ? null : calls.get(callId);
        if (call == null) return null;
        ParticipantState participant = call.participants.get(userId);
        if (participant == null || !participant.joined()) return null;
        long now = clock.getAsLong();
        markLeft(call, participant, GroupCallParticipantDTO.LEFT, "DISCONNECTED", now);
        Update update = new Update(snapshot(call, GroupCallDTO.CHANGE_LEFT, userId), Set.of());
        return endIfFinished(call, now, update);
    }

    
    public GroupCallDTO active(long userId, long groupId) throws SQLException {
        groups.requireActiveMember(groupId, userId);
        return activeForGroup(groupId);
    }

    public synchronized GroupCallDTO activeForGroup(long groupId) {
        String callId = callByGroup.get(groupId);
        CallState call = callId == null ? null : calls.get(callId);
        return call == null ? null : snapshot(call, null, 0);
    }

    public synchronized List<GroupCallDTO> activeCalls() {
        List<GroupCallDTO> result = new ArrayList<>();
        for (CallState call : calls.values()) result.add(snapshot(call, null, 0));
        result.sort((first, second) -> Long.compare(second.getStartedAt(), first.getStartedAt()));
        return result;
    }

    
    public List<GroupCallDTO> history(long userId, long groupId, int limit) throws SQLException {
        groups.requireActiveMember(groupId, userId);
        int size = limit <= 0 ? 20 : Math.min(limit, HISTORY_LIMIT);
        if (historyDAO != null) return historyDAO.findByGroupForUser(groupId, userId, size);
        List<GroupCallDTO> result = new ArrayList<>();
        synchronized (this) {
            for (GroupCallDTO call : recentEnded) {
                if (call.getGroupId() == groupId && call.participant(userId) != null) result.add(call);
                if (result.size() >= size) break;
            }
        }
        return result;
    }

    
    public List<Update> checkTimeouts() {
        List<Update> updates = new ArrayList<>();
        synchronized (this) {
            long now = clock.getAsLong();
            for (CallState call : new ArrayList<>(calls.values())) {
                List<ParticipantState> changed = new ArrayList<>();
                String change = null;
                long changedUser = 0;
                for (ParticipantState participant : call.participants.values()) {
                    if (participant.invited() && now - participant.invitedAt >= ringTimeoutMillis) {
                        participant.state = GroupCallParticipantDTO.MISSED;
                        changed.add(participant);
                        change = change == null ? GroupCallDTO.CHANGE_MISSED : change;
                        changedUser = participant.userId;
                    } else if (participant.joined() && mediaRouter != null) {
                        long last = Math.max(participant.joinedAt,
                                mediaRouter.lastPacketAt(call.callId, participant.userId));
                        if (now - last > MEDIA_TIMEOUT_MILLIS) {
                            markLeft(call, participant, GroupCallParticipantDTO.LEFT, "MEDIA_TIMEOUT", now);
                            change = GroupCallDTO.CHANGE_LEFT;
                            changedUser = participant.userId;
                        }
                    }
                }
                if (!changed.isEmpty()) persistUpdate(call, changed);
                Update update = change == null ? null : new Update(snapshot(call, change, changedUser), Set.of());
                Update finished = endIfFinished(call, now, update);
                if (finished != null) updates.add(finished);
            }
        }
        return updates;
    }

    @Override
    public void close() {
        if (scheduler != null) scheduler.shutdownNow();
        historyWriter.shutdown();
    }

    private void checkTimeoutsSafely() {
        try {
            Consumer<Update> listener = updateListener;
            for (Update update : checkTimeouts()) {
                if (listener != null) listener.accept(update);
            }
        } catch (RuntimeException exception) {
            System.err.println("Không kiểm tra được cuộc gọi nhóm: " + exception.getMessage());
        }
    }

    private Update endIfFinished(CallState call, long now, Update update) {
        if (call.ended) return update;
        int joined = call.joinedCount();
        if (joined >= 2) {
            call.lastMultiAt = now;
            return update;
        }
        if (joined == 0) return finish(call, call.peak <= 1 ? "NO_ANSWER" : "EMPTY", 0, now);
        boolean pendingInvites = call.participants.values().stream().anyMatch(ParticipantState::invited);

        if (!pendingInvites && (call.peak <= 1 || now - call.lastMultiAt >= ringTimeoutMillis)) {
            return finish(call, call.peak <= 1 ? "NO_ANSWER" : "ALONE", 0, now);
        }
        return update;
    }

    private Update finish(CallState call, String reason, long actorId, long now) {
        if (call.ended) return null;

        call.ended = true;
        call.endedAt = now;
        call.endReason = reason;
        List<ParticipantState> changed = new ArrayList<>();
        for (ParticipantState participant : call.participants.values()) {
            if (participant.joined()) {
                markLeft(call, participant, GroupCallParticipantDTO.LEFT, reason, now);
                changed.add(participant);
            } else if (participant.invited()) {
                participant.state = GroupCallParticipantDTO.MISSED;
                changed.add(participant);
            }
        }
        calls.remove(call.callId);
        callByGroup.remove(call.groupId, call.callId);
        if (mediaRouter != null) mediaRouter.removeCall(call.callId);
        GroupCallDTO snapshot = snapshot(call, GroupCallDTO.CHANGE_ENDED, actorId);
        recentEnded.addFirst(snapshot(call, null, 0));
        while (recentEnded.size() > RECENT_IN_MEMORY) recentEnded.removeLast();
        persistUpdate(call, changed);
        return new Update(snapshot, Set.of());
    }

    private void markJoined(CallState call, ParticipantState participant, long now) {
        if (mediaRouter != null && participant.token != 0) mediaRouter.unregister(call.callId, participant.userId);
        participant.token = newToken();
        if (!participant.joined()) {
            participant.state = GroupCallParticipantDTO.JOINED;
            participant.joinedAt = now;
            if (participant.firstJoinedAt == 0) participant.firstJoinedAt = now;
            participant.leftAt = 0;
            participant.leaveReason = null;
        }
        participant.micEnabled = true;
        participant.cameraEnabled = true;
        callByUser.put(participant.userId, call.callId);
        if (mediaRouter != null) mediaRouter.register(call.callId, participant.userId, participant.token);
        call.peak = Math.max(call.peak, call.joinedCount());
        if (call.joinedCount() >= 2) call.lastMultiAt = now;
    }

    private void markLeft(CallState call, ParticipantState participant, String state, String reason, long now) {
        participant.totalMillis += Math.max(0, now - participant.joinedAt);
        participant.state = state;
        participant.leftAt = now;
        participant.leaveReason = reason;
        participant.token = 0;
        callByUser.remove(participant.userId, call.callId);
        if (mediaRouter != null) mediaRouter.unregister(call.callId, participant.userId);
        if (!call.ended) persistUpdate(call, List.of(participant));
    }

    private void requireFree(long userId) {
        if (callByUser.containsKey(userId) || otherCallBusy.test(userId)) {
            throw new IllegalStateException("Bạn đang có cuộc gọi khác");
        }
    }

    private CallState requireCall(String callId) {
        if (callId == null || callId.isBlank()) throw new IllegalArgumentException("Mã cuộc gọi không hợp lệ");
        CallState call = calls.get(callId);
        if (call == null) throw new NoSuchElementException("Cuộc gọi nhóm không tồn tại hoặc đã kết thúc");
        return call;
    }

    private long newToken() {
        long token;
        do {
            token = random.nextLong();
        } while (token == 0);
        return token;
    }

    private static String normalizeType(String type) {
        if (type == null) throw new IllegalArgumentException("Loại cuộc gọi phải là AUDIO hoặc VIDEO");
        String value = type.trim().toUpperCase();
        if (!value.equals("AUDIO") && !value.equals("VIDEO")) {
            throw new IllegalArgumentException("Loại cuộc gọi phải là AUDIO hoặc VIDEO");
        }
        return value;
    }

    private GroupCallDTO snapshot(CallState call, String change, long changedUserId) {
        GroupCallDTO dto = new GroupCallDTO();
        dto.setCallId(call.callId);
        dto.setGroupId(call.groupId);
        dto.setGroupName(call.groupName);
        dto.setType(call.type);
        dto.setStatus(call.ended ? GroupCallDTO.ENDED : GroupCallDTO.ACTIVE);
        dto.setStartedBy(call.startedBy);
        dto.setStartedByName(call.startedByName);
        dto.setStartedAt(call.startedAt);
        dto.setEndedAt(call.endedAt);
        dto.setEndReason(call.endReason);
        dto.setMaxParticipants(maxParticipants);
        dto.setPeakParticipants(call.peak);
        dto.setChange(change);
        dto.setChangedUserId(changedUserId);
        List<GroupCallParticipantDTO> participants = new ArrayList<>();
        for (ParticipantState participant : call.participants.values()) participants.add(participant.toDto());
        dto.setParticipants(participants);
        return dto;
    }

    private void persistInsert(CallState call) {
        if (historyDAO == null) return;
        GroupCallDTO snapshot = snapshot(call, null, 0);
        submit(() -> historyDAO.insert(snapshot), call.callId);
    }

    private void persistUpdate(CallState call, List<ParticipantState> changed) {
        if (historyDAO == null) return;
        GroupCallDTO snapshot = snapshot(call, null, 0);
        List<GroupCallParticipantDTO> rows = new ArrayList<>();
        for (ParticipantState participant : changed) rows.add(participant.toDto());
        submit(() -> historyDAO.update(snapshot, rows), call.callId);
    }

    private void submit(SqlTask task, String callId) {
        try {
            historyWriter.execute(() -> {
                try {
                    task.run();
                } catch (SQLException exception) {
                    System.err.println("Không thể lưu lịch sử cuộc gọi nhóm " + callId + ": " + exception.getMessage());
                }
            });
        } catch (RejectedExecutionException ignored) {

        }
    }

    @FunctionalInterface
    private interface SqlTask {
        void run() throws SQLException;
    }

    private static final class CallState {
        private final String callId;
        private final long groupId;
        private final String groupName;
        private final String type;
        private final long startedBy;
        private final long startedAt;
        private final Map<Long, ParticipantState> participants = new LinkedHashMap<>();
        private String startedByName;
        /** Khóa mã hóa media của cả cuộc gọi; chỉ gửi riêng cho từng người khi họ bắt đầu/tham gia. */
        private String mediaKey;
        private long lastMultiAt;
        private long endedAt;
        private String endReason;
        private boolean ended;
        private int peak;

        CallState(String callId, long groupId, String groupName, String type, long startedBy, long startedAt) {
            this.callId = callId;
            this.groupId = groupId;
            this.groupName = groupName;
            this.type = type;
            this.startedBy = startedBy;
            this.startedAt = startedAt;
            this.lastMultiAt = startedAt;
        }

        int joinedCount() {
            int count = 0;
            for (ParticipantState participant : participants.values()) if (participant.joined()) count++;
            return count;
        }
    }

    private static final class ParticipantState {
        private final long userId;
        private final long invitedAt;
        private String displayName;
        private String avatarUrl;
        private String state = GroupCallParticipantDTO.INVITED;
        private long token;
        private long joinedAt;
        private long firstJoinedAt;
        private long leftAt;
        private long totalMillis;
        private String leaveReason;
        private boolean micEnabled = true;
        private boolean cameraEnabled = true;

        ParticipantState(long userId, String displayName, String avatarUrl, long invitedAt) {
            this.userId = userId;
            this.displayName = displayName;
            this.avatarUrl = avatarUrl;
            this.invitedAt = invitedAt;
        }

        boolean joined() {
            return GroupCallParticipantDTO.JOINED.equals(state);
        }

        boolean invited() {
            return GroupCallParticipantDTO.INVITED.equals(state);
        }

        GroupCallParticipantDTO toDto() {
            GroupCallParticipantDTO dto = new GroupCallParticipantDTO(userId, displayName, state);
            dto.setAvatarUrl(avatarUrl);
            dto.setMicEnabled(micEnabled);
            dto.setCameraEnabled(cameraEnabled);
            dto.setJoinedAt(firstJoinedAt);
            dto.setLeftAt(leftAt);
            dto.setDurationSeconds(totalMillis / 1000);
            dto.setLeaveReason(leaveReason);
            return dto;
        }
    }

    
    public static Set<Long> participantIds(GroupCallDTO call) {
        Set<Long> ids = new HashSet<>();
        if (call != null) for (GroupCallParticipantDTO participant : call.getParticipants()) ids.add(participant.getUserId());
        return ids;
    }
}
