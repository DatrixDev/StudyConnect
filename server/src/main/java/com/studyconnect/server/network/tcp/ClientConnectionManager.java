package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.network.session.SessionManager;

import java.io.IOException;
import java.net.InetAddress;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongConsumer;

public class ClientConnectionManager {
    private final Set<ClientHandler> connections =
            ConcurrentHashMap.newKeySet();
    private final ConcurrentMap<Long, Set<ClientHandler>>
            connectionsByUser = new ConcurrentHashMap<>();
    private final ConcurrentMap<ClientHandler, Long>
            usersByConnection = new ConcurrentHashMap<>();
    private final ConcurrentMap<ClientHandler, String> tokensByConnection = new ConcurrentHashMap<>();
    private final Object membershipLock = new Object();
    private final SessionManager sessionManager = SessionManager.getInstance();

    private volatile Runnable presenceChangedListener;
    private volatile LongConsumer userDisconnectedListener;

    public void register(ClientHandler handler) {
        if (handler != null) {
            synchronized (membershipLock) {
                connections.add(handler);
            }
        }
    }

    public void authenticate(
            ClientHandler handler,
            long userId,
            String token
    ) {
        if (handler == null || userId <= 0) {
            return;
        }

        Long offlineUser = null;
        synchronized (membershipLock) {
            Long sessionUser = sessionManager.getUserId(token);
            if (!connections.contains(handler) || !handler.isOpen()
                    || sessionUser == null || sessionUser != userId) return;
            Long previousUser = usersByConnection.put(handler, userId);
            tokensByConnection.put(handler, token);
            if (previousUser != null && previousUser == userId) return;
            if (previousUser != null && removeFromUser(previousUser, handler)) offlineUser = previousUser;
            connectionsByUser.computeIfAbsent(userId,
                    ignored -> ConcurrentHashMap.newKeySet()).add(handler);
        }
        if (offlineUser != null) notifyUserDisconnected(offlineUser);
        notifyPresenceChanged();
    }

    public void unauthenticate(ClientHandler handler) {
        if (handler == null) {
            return;
        }
        boolean userBecameOffline;
        Long userId;
        synchronized (membershipLock) {
            tokensByConnection.remove(handler);
            userId = usersByConnection.remove(handler);
            if (userId == null) return;
            userBecameOffline = removeFromUser(userId, handler);
        }

        if (userBecameOffline) {
            notifyUserDisconnected(userId);
            notifyPresenceChanged();
        }
    }

    public void unregister(ClientHandler handler) {
        if (handler == null) {
            return;
        }
        synchronized (membershipLock) {
            connections.remove(handler);
        }
        unauthenticate(handler);
    }

    public void broadcastAuthenticated(
            ServerEvent<String> event,
            ClientHandler excludedConnection
    ) {
        if (event == null) {
            return;
        }

        for (ClientHandler handler : usersByConnection.keySet()) {
            if (handler == excludedConnection || !handler.supportsEvent(event.getType())
                    || !handler.isOpen() || !hasValidSession(handler)) {
                continue;
            }

            try {
                handler.sendEvent(event);
            } catch (IOException exception) {
                System.err.println(
                        "Không thể gửi event đến "
                                + handler.getRemoteAddress()
                                + ": "
                                + exception.getMessage()
                );
                handler.close();
                unregister(handler);
            }
        }
    }

    public boolean sendToUser(long userId, ServerEvent<String> event) {
        return sendToUser(userId, event, null);
    }


    public boolean sendToUser(long userId, ServerEvent<String> event, ClientHandler excludedConnection) {
        if (userId <= 0 || event == null) {
            return false;
        }
        Set<ClientHandler> userConnections = connectionsByUser.get(userId);
        if (userConnections == null || userConnections.isEmpty()) {
            return false;
        }
        boolean delivered = false;
        for (ClientHandler handler : new ArrayList<>(userConnections)) {
            if (handler == excludedConnection) continue;
            if (!Long.valueOf(userId).equals(usersByConnection.get(handler))) continue;
            if (!handler.supportsEvent(event.getType())) continue;
            if (!handler.isOpen() || !hasValidSession(handler)) {
                handler.close();
                unregister(handler);
                continue;
            }
            try {
                handler.sendEvent(event);
                delivered = true;
            } catch (IOException exception) {
                System.err.println(
                        "Không thể gửi event riêng tới user " + userId
                                + ": " + exception.getMessage()
                );
                handler.close();
                unregister(handler);
            }
        }
        return delivered;
    }


    public Set<Long> sendToUsers(java.util.Collection<Long> userIds, ServerEvent<String> event) {
        Set<Long> delivered = new HashSet<>();
        if (userIds == null || event == null) return delivered;
        for (Long userId : new java.util.LinkedHashSet<>(userIds)) {
            if (userId != null && sendToUser(userId, event)) delivered.add(userId);
        }
        return delivered;
    }


    public boolean isUserReachable(long userId, ServerEventType type) {
        Set<ClientHandler> userConnections = connectionsByUser.get(userId);
        if (userConnections == null) return false;
        for (ClientHandler handler : userConnections) {
            if (handler.isOpen() && hasValidSession(handler) && handler.supportsEvent(type)) return true;
        }
        return false;
    }

    public int getConnectionCount() {
        return connections.size();
    }

    public void closeAll() {
        synchronized (membershipLock) {
            for (ClientHandler handler : connections) {
                handler.close();
            }
            connections.clear();
            connectionsByUser.clear();
            usersByConnection.clear();
            tokensByConnection.clear();
        }
    }

    private boolean removeFromUser(
            long userId,
            ClientHandler handler
    ) {
        Set<ClientHandler> userConnections =
                connectionsByUser.get(userId);
        if (userConnections == null) {
            return false;
        }

        userConnections.remove(handler);

        if (!userConnections.isEmpty()) return false;

        boolean removed = connectionsByUser.remove(userId, userConnections);

        return removed;
    }

    private void notifyPresenceChanged() {
        Runnable listener = presenceChangedListener;

        if (listener == null) return;

        try {
            listener.run();
        } catch (RuntimeException exception) {
            System.err.println("Không thể thông báo thay đổi online: " + exception.getMessage());
        }
    }

    public Set<Long> getOnlineUserIds() {
        Set<Long> online = new HashSet<>();
        for (ClientHandler handler : usersByConnection.keySet()) {
            Long userId = usersByConnection.get(handler);
            if (userId != null && handler.isOpen() && hasValidSession(handler)) online.add(userId);
        }
        return Set.copyOf(online);
    }

    public List<ConnectionSnapshot> getConnectionSnapshots() {
        List<ConnectionSnapshot> snapshots = new ArrayList<>();
        for (ClientHandler handler : connections) {
            if (!handler.isOpen()) continue;
            Long userId = hasValidSession(handler) ? usersByConnection.get(handler) : null;
            String token = userId == null ? null : tokensByConnection.get(handler);
            long sessionCreatedAt = token == null ? 0 : sessionManager.getCreatedAt(token);
            snapshots.add(new ConnectionSnapshot(
                    handler.getConnectionId(),
                    userId,
                    handler.getRemoteHost(),
                    handler.getRemotePort(),
                    handler.getConnectedAt(),
                    userId != null,
                    handler.getRequestCount(),
                    handler.getResponseCount(),
                    handler.getReceivedBytes(),
                    handler.getSentBytes(),
                    handler.getLastActivityAt(),
                    sessionCreatedAt,
                    sessionCreatedAt == 0 ? 0
                            : sessionCreatedAt + sessionManager.getTimeoutMinutes() * 60_000L
            ));
        }
        snapshots.sort(Comparator.comparingLong(ConnectionSnapshot::connectedAt));
        return snapshots;
    }

    public void setPresenceChangedListener(Runnable presenceChangedListener) {
        this.presenceChangedListener = presenceChangedListener;
    }

    public void setUserDisconnectedListener(LongConsumer listener) {
        userDisconnectedListener = listener;
    }

    private void notifyUserDisconnected(long userId) {
        LongConsumer listener = userDisconnectedListener;
        if (listener == null) return;
        try {
            listener.accept(userId);
        } catch (RuntimeException exception) {
            System.err.println("Không thể kết thúc cuộc gọi khi offline: " + exception.getClass().getSimpleName());
        }
    }

    public boolean disconnect(String connectionId) {
        if (connectionId == null) return false;
        for (ClientHandler handler : connections) {
            if (connectionId.equals(handler.getConnectionId())) {
                handler.close();
                return true;
            }
        }
        return false;
    }

    public void disconnectUser(long userId) {
        for (ClientHandler handler : usersByConnection.keySet()) {
            if (Long.valueOf(userId).equals(usersByConnection.get(handler))) {
                handler.close();
                unregister(handler);
            }
        }
    }


    public void revokeConnections(long userId, String keptToken, String reason) {
        ServerEvent<String> event = new ServerEvent<>(ServerEventType.SESSION_REVOKED, JsonUtils.toJson(reason));
        event.setTimestamp(System.currentTimeMillis());
        for (ClientHandler handler : usersByConnection.keySet()) {
            if (!Long.valueOf(userId).equals(usersByConnection.get(handler))) continue;
            if (keptToken != null && keptToken.equals(tokensByConnection.get(handler))) continue;
            try {
                handler.sendEvent(event);
            } catch (IOException ignored) {
            }
            handler.close();
            unregister(handler);
        }
    }


    /** Người dùng có ít nhất một kết nối đang mở và mọi kết nối đang mở đều đạt phiên bản giao thức này. */
    public boolean allConnectionsAtLeast(long userId, int protocolVersion) {
        Set<ClientHandler> userConnections = connectionsByUser.get(userId);
        if (userConnections == null) return false;
        boolean any = false;
        for (ClientHandler handler : userConnections) {
            if (!handler.isOpen()) continue;
            if (handler.getProtocolVersion() < protocolVersion) return false;
            any = true;
        }
        return any;
    }

    public Set<InetAddress> getUserHosts(long userId) {
        Set<InetAddress> hosts = new HashSet<>();
        Set<ClientHandler> userConnections = connectionsByUser.get(userId);
        if (userConnections == null) return hosts;
        for (ClientHandler handler : userConnections) {
            if (handler.isOpen() && handler.getInetAddress() != null) hosts.add(handler.getInetAddress());
        }
        return hosts;
    }

    public void disconnectExpiredSessions() {
        sessionManager.removeExpiredSessions();
        for (ClientHandler handler : tokensByConnection.keySet()) {
            if (!hasValidSession(handler)) {
                handler.close();
                unregister(handler);
            }
        }
    }

    private boolean hasValidSession(ClientHandler handler) {
        String token = tokensByConnection.get(handler);
        Long userId = usersByConnection.get(handler);
        return userId != null && userId.equals(sessionManager.getUserId(token));
    }



    public record ConnectionSnapshot(
            String connectionId,
            Long userId,
            String ipAddress,
            int port,
            long connectedAt,
            boolean authenticated,
            long requests,
            long responses,
            long receivedBytes,
            long sentBytes,
            long lastActivityAt,
            long sessionCreatedAt,
            long sessionExpiresAt
    ) {
    }
}
