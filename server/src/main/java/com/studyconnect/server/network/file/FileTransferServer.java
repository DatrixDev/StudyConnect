package com.studyconnect.server.network.file;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class FileTransferServer {
    private final int port;
    private final ExecutorService pool;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private volatile boolean running;
    private volatile ServerSocket serverSocket;

    public FileTransferServer(int port) {
        this(port, 16);
    }

    public FileTransferServer(int port, int maximumTransfers) {
        if (port < 0 || port > 65535 || maximumTransfers < 1) {
            throw new IllegalArgumentException("Cấu hình File Server không hợp lệ");
        }
        this.port = port;
        // Không xếp hàng socket: từ chối ngay khi đủ số phiên truyền tệp.
        this.pool = new ThreadPoolExecutor(0, maximumTransfers, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>());
    }

    public void run() {
        if (!started.compareAndSet(false, true)) return;

        try {
            synchronized (this) {
                if (stopped.get()) return;
                serverSocket = new ServerSocket(port);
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
                    socket.setSoTimeout(30_000);
                    connections.add(socket);
                    try {
                        pool.execute(() -> {
                            try {
                                new FileUploadHandler(socket).run();
                            } finally {
                                connections.remove(socket);
                                closeSocket(socket);
                            }
                        });
                    } catch (RejectedExecutionException exception) {
                        connections.remove(socket);
                        closeSocket(socket);
                    }
                }
            }
        } catch (SocketException e) {
            if (running) {
                e.printStackTrace();
            }
        } catch (IOException e) {
            e.printStackTrace();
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
        // Interrupt không đánh thức socket.read(); phải đóng cả socket đang truyền.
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

    public boolean isRunning() { return running; }
    public int getConnectionCount() { return connections.size(); }
    public int getPort() {
        ServerSocket current = serverSocket;
        return current == null ? port : current.getLocalPort();
    }
}
