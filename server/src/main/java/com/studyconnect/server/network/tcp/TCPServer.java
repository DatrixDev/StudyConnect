package com.studyconnect.server.network.tcp;

import com.studyconnect.server.event.ServerEventListener;
import com.studyconnect.server.model.dao.CallHistoryDAO;
import com.studyconnect.server.network.udp.VideoRelayServer;
import com.studyconnect.server.service.CallService;
import com.studyconnect.server.util.ServerConfig;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.List;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.server.network.udp.AudioRelayServer;

public class TCPServer {
    private final InetAddress bindAddress;
    private final int port;
    private final int idleTimeoutMillis;
    private final ServerEventListener eventListener;
    private final ExecutorService clientPool;
    private final ClientConnectionManager connectionManager;
    private final RequestRouter requestRouter;
    private final AudioRelayServer audioRelayServer;
    private final VideoRelayServer videoRelayServer;
    private final CallService callService;
    private volatile com.studyconnect.server.network.guard.ServerTls tls =
            com.studyconnect.server.network.guard.ServerTls.disabled();
    private volatile com.studyconnect.server.network.guard.ConnectionGuard guard =
            new com.studyconnect.server.network.guard.ConnectionGuard(10_000, 1_000_000);
    private volatile java.util.function.BiConsumer<String, String> connectionRejectedListener;
    private final AtomicBoolean stopped =
            new AtomicBoolean(false);
    private final AtomicBoolean started = new AtomicBoolean();
    private final ScheduledExecutorService sessionCleaner = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "studyconnect-session-cleaner");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ServerSocket serverSocket;
    private volatile boolean running;

    public TCPServer(
            int port,
            ServerEventListener eventListener
    ) {
        this(port, 50000, 128, eventListener);
    }

    public TCPServer(int port, int udpPort, int maximumClients, ServerEventListener eventListener) {
        this(null, port, udpPort, udpPort == 0 ? 0 : udpPort + 1, maximumClients, 120, 45,
                com.studyconnect.server.service.GroupCallService.DEFAULT_MAX_PARTICIPANTS, eventListener);
    }


    public TCPServer(ServerConfig config, ServerEventListener eventListener) {
        this(config.getBindHost(), config.getTcpPort(), config.getAudioUdpPort(), config.getVideoUdpPort(),
                config.getMaxClients(), config.getTcpIdleTimeoutSeconds(), config.getCallRingTimeoutSeconds(),
                config.getGroupCallMaxParticipants(), eventListener);
        this.guard = new com.studyconnect.server.network.guard.ConnectionGuard(config.getMaxConnectionsPerIp(),
                config.getConnectionsPerMinutePerIp());
    }

    /** Bật TLS (tạo bằng {@link com.studyconnect.server.network.guard.ServerTls#create}); gọi trước {@link #run()}. */
    public void setTls(com.studyconnect.server.network.guard.ServerTls tls) {
        this.tls = tls == null ? com.studyconnect.server.network.guard.ServerTls.disabled() : tls;
    }

    public com.studyconnect.server.network.guard.ServerTls getTls() {
        return tls;
    }

    public void setConnectionGuard(com.studyconnect.server.network.guard.ConnectionGuard guard) {
        if (guard != null) this.guard = guard;
    }

    public com.studyconnect.server.network.guard.ConnectionGuard getConnectionGuard() {
        return guard;
    }

    /** Nhận (IP, lý do) mỗi khi một kết nối bị từ chối vì vượt giới hạn theo IP. */
    public void setConnectionRejectedListener(java.util.function.BiConsumer<String, String> listener) {
        this.connectionRejectedListener = listener;
    }

    private TCPServer(String bindHost, int port, int audioPort, int videoPort, int maximumClients,
                      int idleTimeoutSeconds, int ringTimeoutSeconds, int groupCallMaxParticipants,
                      ServerEventListener eventListener) {
        if (port < 0 || port > 65535 || maximumClients < 1 || idleTimeoutSeconds < 0) {
            throw new IllegalArgumentException("Cấu hình TCP Server không hợp lệ");
        }
        this.bindAddress = resolveBindAddress(bindHost);
        this.port = port;
        this.idleTimeoutMillis = (int) TimeUnit.SECONDS.toMillis(idleTimeoutSeconds);
        this.eventListener = eventListener;
        this.clientPool = new ThreadPoolExecutor(0, maximumClients, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>());
        this.connectionManager =
                new ClientConnectionManager();
        this.audioRelayServer = new AudioRelayServer(audioPort, bindAddress);
        this.videoRelayServer = new VideoRelayServer(videoPort, bindAddress);
        this.callService = new CallService(connectionManager, new CallHistoryDAO(), ringTimeoutSeconds);
        this.requestRouter = new RequestRouter(connectionManager, this::notifyPostCreated, audioRelayServer,
                videoRelayServer, callService, new RequestStatistics(), groupCallMaxParticipants, ringTimeoutSeconds);
    }


    private static InetAddress resolveBindAddress(String host) {
        if (host == null || host.isBlank() || "0.0.0.0".equals(host.trim())) return null;
        try {
            return InetAddress.getByName(host.trim());
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("Địa chỉ bind không hợp lệ: " + host);
        }
    }

    public TCPServer(int port) {
        this(port, null);
    }

    public void run() {
        if (!started.compareAndSet(false, true)) {
            log("Server đã chạy.");
            return;
        }
        if (stopped.get()) {
            log(
                    "Server này đã được dừng. "
                            + "Hãy tạo đối tượng TCPServer mới."
            );
            return;
        }

        try {
            synchronized (this) {
                if (stopped.get()) return;
                serverSocket = new ServerSocket(port, 50, bindAddress);
                audioRelayServer.start();
                videoRelayServer.start();
                running = true;
                sessionCleaner.scheduleWithFixedDelay(() -> {
                    try {
                        connectionManager.disconnectExpiredSessions();
                    } catch (RuntimeException exception) {
                        log("Không thể dọn phiên hết hạn: " + exception.getClass().getSimpleName());
                    }
                }, 30, 30, TimeUnit.SECONDS);
            }
            log("================================");
            log("Server đang chạy tại cổng " + getPort());
            log("UDP Audio Relay đang chạy tại cổng " + audioRelayServer.getSnapshot().port());
            log("UDP Video Relay đang chạy tại cổng " + videoRelayServer.getSnapshot().port());
            log("Server đang chờ client...");
            log("================================");
            notifyStatusChanged(true);

            while (running) {
                try {
                    Socket clientSocket =
                            serverSocket.accept();
                    if (!running) {
                        closeSocket(clientSocket);
                        break;
                    }

                    java.net.InetAddress remote = clientSocket.getInetAddress();
                    var limiter = guard;
                    var decision = limiter.tryAcquire(remote);
                    if (!decision.allowed()) {
                        closeSocket(clientSocket);
                        log("Từ chối kết nối: " + decision.reason());
                        var listener = connectionRejectedListener;
                        if (listener != null) {
                            try {
                                listener.accept(remote == null ? null : remote.getHostAddress(), decision.reason());
                            } catch (RuntimeException exception) {
                                log("Không ghi được sự kiện từ chối kết nối: " + exception.getMessage());
                            }
                        }
                        continue;
                    }
                    java.util.concurrent.atomic.AtomicBoolean released = new java.util.concurrent.atomic.AtomicBoolean();
                    Runnable release = () -> {
                        if (released.compareAndSet(false, true)) limiter.release(remote);
                    };
                    if (idleTimeoutMillis > 0) clientSocket.setSoTimeout(idleTimeoutMillis);
                    ClientHandler handler = new ClientHandler(
                            clientSocket,
                            requestRouter,
                            connectionManager,
                            this::log,
                            () -> {
                                release.run();
                                notifyClientCountChanged();
                            },
                            tls
                    );
                    connectionManager.register(handler);

                    log(
                            "Client kết nối: "
                                    + handler.getRemoteAddress()
                    );
                    notifyClientCountChanged();

                    try {
                        clientPool.submit(handler);
                    } catch (RejectedExecutionException exception) {
                        connectionManager.unregister(handler);
                        handler.close();
                        release.run();
                        log("Từ chối kết nối: đã đạt giới hạn Client hoặc Server đang dừng.");
                    }
                } catch (SocketException exception) {
                    if (running) {
                        log(
                                "Lỗi khi chấp nhận client: "
                                        + exception.getMessage()
                        );
                    }
                    break;
                }
            }
        } catch (IOException exception) {
            log(
                    "Không thể khởi động server tại cổng "
                            + port
                            + ": "
                            + exception.getMessage()
            );
        } finally {
            shutdown();
        }
    }

    public void stop() {
        shutdown();
    }

    private synchronized void shutdown() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }

        running = false;
        sessionCleaner.shutdownNow();
        callService.close();
        requestRouter.getGroupCallService().close();
        requestRouter.shutdownAi();
        audioRelayServer.close();
        videoRelayServer.close();
        closeServerSocket();
        connectionManager.closeAll();
        clientPool.shutdownNow();
        notifyClientCountChanged();
        notifyStatusChanged(false);
        log("TCP Server đã dừng.");
    }

    private void closeServerSocket() {
        ServerSocket currentServerSocket = serverSocket;
        if (currentServerSocket == null
                || currentServerSocket.isClosed()) {
            return;
        }
        try {
            currentServerSocket.close();
        } catch (IOException exception) {
            log(
                    "Lỗi khi đóng ServerSocket: "
                            + exception.getMessage()
            );
        }
    }

    private void closeSocket(Socket socket) {
        if (socket == null || socket.isClosed()) {
            return;
        }
        try {
            socket.close();
        } catch (IOException exception) {
            log(
                    "Lỗi khi đóng socket: "
                            + exception.getMessage()
            );
        }
    }

    private void log(String message) {
        if (eventListener != null) {
            eventListener.onLog(message);
        } else {
            System.out.println(message);
        }
    }

    private void notifyStatusChanged(boolean status) {
        if (eventListener != null) {
            eventListener.onStatusChanged(status);
        }
    }

    private void notifyClientCountChanged() {
        if (eventListener != null) {
            eventListener.onClientCountChanged(
                    connectionManager.getConnectionCount()
            );
        }
    }

    private void notifyPostCreated(PostDTO post) {
        if (eventListener != null) {
            eventListener.onPostCreated(post);
        }
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        ServerSocket current = serverSocket;
        return current == null ? port : current.getLocalPort();
    }

    public int getClientCount() {
        return connectionManager.getConnectionCount();
    }

    public AudioRelayServer.Snapshot getUdpSnapshot() {
        return audioRelayServer.getSnapshot();
    }

    public VideoRelayServer.Snapshot getVideoSnapshot() {
        return videoRelayServer.getSnapshot();
    }


    public RequestRouter getRequestRouter() {
        return requestRouter;
    }

    public String getBindHost() {
        return bindAddress == null ? "0.0.0.0" : bindAddress.getHostAddress();
    }


    public void revokeUser(long userId, String reason) {
        connectionManager.revokeConnections(userId, null, reason);
        notifyClientCountChanged();
    }

    public boolean disconnectClient(String connectionId) {
        return connectionManager.disconnect(connectionId);
    }

    public void disconnectUser(long userId) {
        connectionManager.disconnectUser(userId);
        notifyClientCountChanged();
    }

    public java.util.Set<Long> getOnlineUserIds() {
        return connectionManager.getOnlineUserIds();
    }

    public List<ClientConnectionManager.ConnectionSnapshot>
    getConnectionSnapshots() {
        return connectionManager.getConnectionSnapshots();
    }
}
