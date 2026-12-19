package com.studyconnect.server.network.file;

import com.studyconnect.server.util.ServerConfig;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class FileTransferServer {

    private static final int FINISHED_HISTORY_LIMIT = 200;

    private final InetAddress bindAddress;
    private final int port;
    private final int timeoutMillis;
    private final FileUploadHandler.Settings settings;
    private final DocumentTransferHandler.Context documents;
    private final ExecutorService pool;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    private final Set<Transfer> activeTransfers = ConcurrentHashMap.newKeySet();
    private final Deque<Transfer> finishedTransfers = new ArrayDeque<>();
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private volatile com.studyconnect.server.network.guard.ServerTls tls =
            com.studyconnect.server.network.guard.ServerTls.disabled();
    private volatile com.studyconnect.server.network.guard.ConnectionGuard guard =
            new com.studyconnect.server.network.guard.ConnectionGuard(10_000, 1_000_000);

    /** Bật TLS trên cổng File Server; gọi trước {@link #run()}. */
    public void setTls(com.studyconnect.server.network.guard.ServerTls tls) {
        this.tls = tls == null ? com.studyconnect.server.network.guard.ServerTls.disabled() : tls;
    }

    public void setConnectionGuard(com.studyconnect.server.network.guard.ConnectionGuard guard) {
        if (guard != null) this.guard = guard;
    }

    public com.studyconnect.server.network.guard.ConnectionGuard getConnectionGuard() {
        return guard;
    }

    public FileTransferServer(int port) {
        this(port, 16);
    }

    public FileTransferServer(int port, int maximumTransfers) {
        this(null, port, maximumTransfers, 30, FileUploadHandler.Settings.defaults(),
                defaultDocuments(Paths.get("server-data", "uploads", "library"), 25L * 1024 * 1024));
    }


    public FileTransferServer(ServerConfig config) {
        this(resolveBindAddress(config.getBindHost()), config.getFilePort(), config.getMaxFileTransfers(),
                config.getFileTimeoutSeconds(), new FileUploadHandler.Settings(
                        Paths.get(config.getUploadDirectory()),
                        Paths.get(config.getAvatarDirectory()),
                        config.getMaxImageMb() * 1024L * 1024L,
                        config.getMaxDocumentMb() * 1024L * 1024L
                ), defaultDocuments(Paths.get(config.getLibraryDirectory()), config.getMaxLibraryMb() * 1024L * 1024L));
        this.guard = new com.studyconnect.server.network.guard.ConnectionGuard(config.getMaxConnectionsPerIp(),
                config.getConnectionsPerMinutePerIp());
    }

    
    private static DocumentTransferHandler.Context defaultDocuments(java.nio.file.Path directory, long maxBytes) {
        return new DocumentTransferHandler.Context(directory,
                token -> new com.studyconnect.server.service.AuthService().requireActiveUser(token),
                (userId, permission) -> com.studyconnect.server.security.PermissionService.getDefault()
                        .require(userId, permission),
                () -> new com.studyconnect.server.service.DocumentService(
                        new com.studyconnect.server.model.dao.DocumentDAO(),
                        new com.studyconnect.server.model.dao.StudyGroupDAO(
                                new com.studyconnect.server.model.dao.GroupChatDAO()), maxBytes));
    }

    
    private volatile java.util.function.Consumer<TransferSnapshot> failureListener;

    public void setDocumentListener(java.util.function.Consumer<com.studyconnect.server.service.DocumentService.Change> listener) {
        documents.setListener(listener);
    }

    public java.nio.file.Path getLibraryDirectory() {
        return documents.directory();
    }

    private FileTransferServer(InetAddress bindAddress, int port, int maximumTransfers, int timeoutSeconds,
                               FileUploadHandler.Settings settings, DocumentTransferHandler.Context documents) {
        if (port < 0 || port > 65535 || maximumTransfers < 1 || timeoutSeconds < 1) {
            throw new IllegalArgumentException("Cấu hình File Server không hợp lệ");
        }
        this.bindAddress = bindAddress;
        this.port = port;
        this.timeoutMillis = (int) TimeUnit.SECONDS.toMillis(timeoutSeconds);
        this.settings = settings;
        this.documents = documents;

        this.pool = new ThreadPoolExecutor(0, maximumTransfers, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>());
    }

    private static InetAddress resolveBindAddress(String host) {
        if (host == null || host.isBlank() || "0.0.0.0".equals(host.trim())) return null;
        try {
            return InetAddress.getByName(host.trim());
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("Địa chỉ bind không hợp lệ: " + host);
        }
    }

    public void run() {
        if (!started.compareAndSet(false, true)) return;

        try {
            synchronized (this) {
                if (stopped.get()) return;
                serverSocket = new ServerSocket(port, 50, bindAddress);
                running = true;
            }

            System.out.println("File Server đang chạy tại cổng " + getPort());

            while (running) {
                Socket socket = serverSocket.accept();
                synchronized (this) {
                    if (!running) {
                        closeSocket(socket);
                        break;
                    }
                    InetAddress remote = socket.getInetAddress();
                    var limiter = guard;
                    var allowed = limiter.tryAcquire(remote);
                    if (!allowed.allowed()) {
                        closeSocket(socket);
                        Transfer rejected = new Transfer(remote == null ? "--" : remote.getHostAddress());
                        rejected.fail("Từ chối: " + allowed.reason());
                        archive(rejected);
                        continue;
                    }
                    java.util.concurrent.atomic.AtomicBoolean released = new java.util.concurrent.atomic.AtomicBoolean();
                    Runnable release = () -> {
                        if (released.compareAndSet(false, true)) limiter.release(remote);
                    };
                    socket.setSoTimeout(timeoutMillis);
                    connections.add(socket);
                    Transfer transfer = new Transfer(socket.getInetAddress() == null
                            ? "--" : socket.getInetAddress().getHostAddress());
                    try {
                        pool.execute(() -> {
                            activeTransfers.add(transfer);
                            try {
                                new FileUploadHandler(socket, settings, transfer, documents, tls).run();
                            } finally {
                                release.run();
                                connections.remove(socket);
                                closeSocket(socket);
                                transfer.finishIfRunning("Kết nối đã đóng trước khi hoàn tất");
                                archive(transfer);
                            }
                        });
                    } catch (RejectedExecutionException exception) {
                        release.run();
                        connections.remove(socket);
                        closeSocket(socket);
                        transfer.fail("Từ chối: đã đạt giới hạn phiên truyền tệp");
                        archive(transfer);
                    }
                }
            }
        } catch (SocketException e) {
            if (running) {
                System.err.println("[ERROR] File Server lỗi socket: " + e.getMessage());
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Không thể chạy File Server tại cổng " + port + ": " + e.getMessage());
        } finally {
            stop();
        }
    }

    public synchronized void stop() {
        if (!stopped.compareAndSet(false, true)) return;
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException igrored) {
            }
        }
        for (Socket socket : connections) closeSocket(socket);
        connections.clear();
        pool.shutdownNow();
    }

    private void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private void archive(Transfer transfer) {
        activeTransfers.remove(transfer);
        synchronized (finishedTransfers) {
            finishedTransfers.addFirst(transfer);
            while (finishedTransfers.size() > FINISHED_HISTORY_LIMIT) finishedTransfers.removeLast();
        }
        java.util.function.Consumer<TransferSnapshot> listener = failureListener;
        if (listener != null && Transfer.FAILED.equals(transfer.status)) {
            try {
                listener.accept(transfer.snapshot());
            } catch (RuntimeException exception) {
                System.err.println("[ERROR] Không ghi được sự kiện truyền tệp thất bại: " + exception.getMessage());
            }
        }
    }

    /**
     * Nhận mọi phiên truyền tệp thất bại (tải lên bị từ chối, sai phiên đăng nhập, vượt giới hạn phiên...) để ghi sự kiện
     * bảo mật. Gọi trên luồng xử lý phiên đó; không được chặn lâu.
     */
    public void setFailureListener(java.util.function.Consumer<TransferSnapshot> listener) {
        this.failureListener = listener;
    }


    public List<TransferSnapshot> getTransfers() {
        List<TransferSnapshot> result = new ArrayList<>();
        for (Transfer transfer : activeTransfers) result.add(transfer.snapshot());
        result.sort(Comparator.comparingLong(TransferSnapshot::startedAt).reversed());
        synchronized (finishedTransfers) {
            for (Transfer transfer : finishedTransfers) result.add(transfer.snapshot());
        }
        return result;
    }

    public Path getUploadDirectory() { return settings.uploadDirectory(); }
    public Path getAvatarDirectory() { return settings.avatarDirectory(); }
    public boolean isRunning() { return running; }
    public int getConnectionCount() { return connections.size(); }
    public int getPort() {
        ServerSocket current = serverSocket;
        return current == null ? port : current.getLocalPort();
    }

    public record TransferSnapshot(String id, String remoteHost, String operation, Long userId,
                                   String fileName, long totalBytes, long receivedBytes, long sentBytes,
                                   long startedAt, long finishedAt, String status, String error) {
        public boolean upload() {
            return operation != null && operation.startsWith("UPLOAD");
        }


        public int progress() {
            if (totalBytes <= 0) return -1;
            long done = upload() ? receivedBytes : sentBytes;
            return (int) Math.min(100, done * 100 / totalBytes);
        }
    }


    static final class Transfer {
        static final String RUNNING = "RUNNING";
        static final String COMPLETED = "COMPLETED";
        static final String FAILED = "FAILED";

        static final String CLOSED = "CLOSED";

        private final String id = UUID.randomUUID().toString();
        private final String remoteHost;
        private final long startedAt = System.currentTimeMillis();
        final AtomicLong receivedBytes = new AtomicLong();
        final AtomicLong sentBytes = new AtomicLong();
        private volatile String operation = "--";
        private volatile Long userId;
        private volatile String fileName;
        private volatile long totalBytes;
        private volatile long finishedAt;
        private volatile String status = RUNNING;
        private volatile String error;

        Transfer(String remoteHost) {
            this.remoteHost = remoteHost;
        }

        void setOperation(String operation) { this.operation = operation; }
        void setUserId(long userId) { this.userId = userId; }

        void describe(String fileName, long totalBytes) {
            this.fileName = fileName;
            this.totalBytes = totalBytes;
        }

        void complete() { finish(COMPLETED, null); }
        void close() { finish(CLOSED, null); }
        void fail(String message) { finish(FAILED, message); }

        void finishIfRunning(String message) {
            if (RUNNING.equals(status)) fail(message);
        }

        private void finish(String status, String error) {
            if (!RUNNING.equals(this.status)) return;
            this.error = error;
            this.finishedAt = System.currentTimeMillis();
            this.status = status;
        }

        TransferSnapshot snapshot() {
            return new TransferSnapshot(id, remoteHost, operation, userId, fileName, totalBytes,
                    receivedBytes.get(), sentBytes.get(), startedAt, finishedAt, status, error);
        }
    }
}
