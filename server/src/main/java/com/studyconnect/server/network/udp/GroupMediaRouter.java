package com.studyconnect.server.network.udp;

import com.studyconnect.common.protocol.GroupMediaPacket;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongFunction;


public final class GroupMediaRouter {
    public static final int CHANNEL_AUDIO = 0;
    public static final int CHANNEL_VIDEO = 1;

    static final int AUDIO_PACKETS_PER_SECOND = 80;

    static final int VIDEO_PACKETS_PER_SECOND = 600;

    private final LongFunction<Set<InetAddress>> allowedHosts;
    private final Map<Long, Participant> byToken = new ConcurrentHashMap<>();
    private final Map<String, Map<Long, Participant>> byCall = new ConcurrentHashMap<>();
    private final LongAdder forwarded = new LongAdder();
    private final LongAdder dropped = new LongAdder();


    public GroupMediaRouter(LongFunction<Set<InetAddress>> allowedHosts) {
        this.allowedHosts = allowedHosts == null ? userId -> Set.of() : allowedHosts;
    }


    public void register(String callId, long userId, long token) {
        if (callId == null || userId <= 0 || token == 0) throw new IllegalArgumentException("Thông tin media không hợp lệ");
        Map<Long, Participant> participants = byCall.computeIfAbsent(callId, key -> new ConcurrentHashMap<>());
        Participant previous = participants.put(userId, new Participant(callId, userId, token));
        if (previous != null) byToken.remove(previous.token);
        byToken.put(token, participants.get(userId));
    }

    public void unregister(String callId, long userId) {
        Map<Long, Participant> participants = callId == null ? null : byCall.get(callId);
        if (participants == null) return;
        Participant removed = participants.remove(userId);
        if (removed != null) byToken.remove(removed.token);
        if (participants.isEmpty()) byCall.remove(callId, participants);
    }

    public void removeCall(String callId) {
        Map<Long, Participant> participants = callId == null ? null : byCall.remove(callId);
        if (participants == null) return;
        for (Participant participant : participants.values()) byToken.remove(participant.token);
    }


    public long lastPacketAt(String callId, long userId) {
        Map<Long, Participant> participants = callId == null ? null : byCall.get(callId);
        Participant participant = participants == null ? null : participants.get(userId);
        return participant == null ? 0L : Math.max(participant.lastSeen[CHANNEL_AUDIO], participant.lastSeen[CHANNEL_VIDEO]);
    }

    public int activeCalls() {
        return byCall.size();
    }

    public int activeParticipants() {
        return byToken.size();
    }

    public long forwardedPackets() {
        return forwarded.sum();
    }

    public long droppedPackets() {
        return dropped.sum();
    }


    public int route(int channel, byte[] data, int offset, int length, InetAddress address, int port,
                     PacketSender sender) throws IOException {
        if (!GroupMediaPacket.isGroupPacket(data, offset, length) || !validKind(channel, data, offset, length)) {
            dropped.increment();
            return -1;
        }
        Participant participant = byToken.get(GroupMediaPacket.readId(data, offset));
        if (participant == null) {
            dropped.increment();
            return -1;
        }

        long now = System.currentTimeMillis();
        InetSocketAddress source = new InetSocketAddress(address, port);
        InetSocketAddress bound = participant.endpoints[channel];
        if (!source.equals(bound)) {

            if (!allowedHosts.apply(participant.userId).contains(address)) {
                dropped.increment();
                return -1;
            }
            participant.endpoints[channel] = source;
        }
        participant.lastSeen[channel] = now;
        if (!participant.allow(channel, now)) {
            dropped.increment();
            return -1;
        }
        if (GroupMediaPacket.kind(data, offset) == GroupMediaPacket.KIND_KEEPALIVE) return 0;

        Map<Long, Participant> participants = byCall.get(participant.callId);
        if (participants == null) {
            dropped.increment();
            return -1;
        }
        GroupMediaPacket.writeId(data, offset, participant.userId);
        int count = 0;
        List<Participant> targets = new ArrayList<>(participants.values());
        for (Participant target : targets) {
            if (target.userId == participant.userId) continue;
            InetSocketAddress endpoint = target.endpoints[channel];
            if (endpoint == null) continue;
            sender.send(data, offset, length, endpoint);
            count++;
        }
        forwarded.add(count);
        return count;
    }

    private static boolean validKind(int channel, byte[] data, int offset, int length) {
        int kind = GroupMediaPacket.kind(data, offset);
        if (kind == GroupMediaPacket.KIND_KEEPALIVE) return length == GroupMediaPacket.HEADER_LENGTH;
        if (channel == CHANNEL_AUDIO) {
            return kind == GroupMediaPacket.KIND_AUDIO && length > GroupMediaPacket.HEADER_LENGTH
                    && length <= GroupMediaPacket.HEADER_LENGTH + GroupMediaPacket.MAX_AUDIO_PAYLOAD;
        }
        return channel == CHANNEL_VIDEO && kind == GroupMediaPacket.KIND_VIDEO
                && GroupMediaPacket.readVideoChunk(data, offset, length) != null;
    }

    @FunctionalInterface
    public interface PacketSender {
        void send(byte[] data, int offset, int length, InetSocketAddress target) throws IOException;
    }

    private static final class Participant {
        private final String callId;
        private final long userId;
        private final long token;
        private final InetSocketAddress[] endpoints = new InetSocketAddress[2];
        private final long[] lastSeen = new long[2];
        private final long[] windowStart = new long[2];
        private final int[] windowCount = new int[2];

        Participant(String callId, long userId, long token) {
            this.callId = callId;
            this.userId = userId;
            this.token = token;
        }


        boolean allow(int channel, long now) {
            if (now - windowStart[channel] >= 1000) {
                windowStart[channel] = now;
                windowCount[channel] = 0;
            }
            int limit = channel == CHANNEL_AUDIO ? AUDIO_PACKETS_PER_SECOND : VIDEO_PACKETS_PER_SECOND;
            return ++windowCount[channel] <= limit;
        }
    }
}
