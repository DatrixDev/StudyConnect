package com.studyconnect.server.network.tcp;

import com.studyconnect.server.event.ServerEventListener;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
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
    private final int port;
    private final ServerEventListener eventListener;
    private final ExecutorService clientPool;
    private final ClientConnectionManager connectionManager;
    private final RequestRouter requestRouter;
    private final AudioRelayServer audioRelayServer;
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
        if (port < 0 || port > 65535 || maximumClients < 1) {
            throw new IllegalArgumentException("Cấu hình TCP Server không hợp lệ");
        }
        this.port = port;
        this.eventListener = eventListener;
        this.clientPool = new ThreadPoolExecutor(0, maximumClients, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>());
        this.connectionManager =
                new ClientConnectionManager();

        try {
            this.audioRelayServer = new AudioRelayServer(udpPort);

        } catch (SocketException e) {
            throw new IllegalStateException(
                    "Không thể mở UDP cổng 50000"
            );
        }
        this.requestRouter =
                new RequestRouter(connectionManager, this::notifyPostCreated,audioRelayServer);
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
                serverSocket = new ServerSocket(port);
                audioRelayServer.start();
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

                    ClientHandler handler = new ClientHandler(
                            clientSocket,
                            requestRouter,
                            connectionManager,
                            this::log,
                            this::notifyClientCountChanged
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
        audioRelayServer.close();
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
