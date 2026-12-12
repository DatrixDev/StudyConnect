package com.studyconnect.client.network.tcp;

import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Giữ kết nối sau khi đăng nhập: gửi PING định kỳ (Server đóng kết nối im lặng quá lâu),
 * tự kết nối lại với thời gian chờ tăng dần khi mất mạng và khôi phục phiên bằng RESUME_SESSION.
 * Mọi việc chạy trên một thread riêng; listener được gọi từ thread đó.
 */
public class ConnectionMonitor implements AutoCloseable {
    public interface Listener {
        void onDisconnected();

        void onReconnected(AuthResponseDTO session);

        void onSessionExpired(String message);
    }

    static final long HEARTBEAT_SECONDS = 20;
    private static final long[] RETRY_DELAYS_SECONDS = {1, 2, 4, 8, 15, 30};

    private final TCPClient tcpClient;
    private final Supplier<String> tokenSupplier;
    private final Listener listener;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "studyconnect-connection-monitor");
        thread.setDaemon(true);
        return thread;
    });
    private final long heartbeatSeconds;

    // Chỉ đọc/ghi trên thread của scheduler.
    private boolean reconnecting;
    private int attempt;
    private volatile boolean closed;

    public ConnectionMonitor(TCPClient tcpClient, Supplier<String> tokenSupplier, Listener listener) {
        this(tcpClient, tokenSupplier, listener, HEARTBEAT_SECONDS);
    }

    ConnectionMonitor(TCPClient tcpClient, Supplier<String> tokenSupplier, Listener listener, long heartbeatSeconds) {
        this.tcpClient = tcpClient;
        this.tokenSupplier = tokenSupplier;
        this.listener = listener;
        this.heartbeatSeconds = heartbeatSeconds;
    }

    public void start() {
        tcpClient.setDisconnectListener(() -> runSafely(this::handleDisconnected));
        scheduler.scheduleWithFixedDelay(this::heartbeat, heartbeatSeconds, heartbeatSeconds, TimeUnit.SECONDS);
    }

    /** Ứng dụng tự phát hiện mất kết nối (ví dụ gửi request thất bại) có thể báo ngay thay vì đợi PING. */
    public void connectionLost() {
        runSafely(() -> {
            if (!tcpClient.isConnected()) handleDisconnected();
        });
    }

    private void heartbeat() {
        if (closed || reconnecting) return;
        if (!tcpClient.isConnected()) {
            handleDisconnected();
            return;
        }
        try {
            Response<String> response = tcpClient.sendRequest(
                    new Request<>(ActionType.PING, tokenSupplier.get(), ""));
            if (isSessionRejected(response)) expire(response.getMessage());
        } catch (IOException | IllegalStateException exception) {
            // Không nhận được PONG: coi như kết nối hỏng (kể cả trường hợp socket treo nửa vời).
            tcpClient.dropConnection();
            handleDisconnected();
        }
    }

    private void handleDisconnected() {
        if (closed || reconnecting) return;
        reconnecting = true;
        attempt = 0;
        listener.onDisconnected();
        scheduleReconnect();
    }

    private void scheduleReconnect() {
        if (closed) return;
        long delay = RETRY_DELAYS_SECONDS[Math.min(attempt, RETRY_DELAYS_SECONDS.length - 1)];
        attempt++;
        scheduler.schedule(this::tryReconnect, delay, TimeUnit.SECONDS);
    }

    private void tryReconnect() {
        if (closed) return;
        try {
            tcpClient.connect();
            Response<String> response = tcpClient.sendRequest(
                    new Request<>(ActionType.RESUME_SESSION, tokenSupplier.get(), ""));
            if (response.isSuccess()) {
                AuthResponseDTO session = JsonUtils.fromJson(response.getData(), AuthResponseDTO.class);
                reconnecting = false;
                listener.onReconnected(session);
            } else if (isSessionRejected(response)) {
                expire(response.getMessage());
            } else {
                // Ví dụ database tạm lỗi: giữ kết nối, thử khôi phục phiên lần sau.
                scheduleReconnect();
            }
        } catch (IOException | RuntimeException exception) {
            scheduleReconnect();
        }
    }

    private static boolean isSessionRejected(Response<String> response) {
        return response.getStatusCode() == StatusCode.UNAUTHORIZED
                || response.getStatusCode() == StatusCode.FORBIDDEN;
    }

    private void expire(String message) {
        if (closed) return;
        close();
        listener.onSessionExpired(message == null || message.isBlank()
                ? "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại." : message);
    }

    private void runSafely(Runnable task) {
        if (closed) return;
        try {
            scheduler.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Đã đóng.
        }
    }

    @Override
    public void close() {
        closed = true;
        tcpClient.setDisconnectListener(null);
        scheduler.shutdownNow();
    }
}
