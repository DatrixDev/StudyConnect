package com.studyconnect.client.controller;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.DocumentClientService;
import com.studyconnect.client.view.document.DocumentsPage;
import com.studyconnect.common.dto.LeaderboardDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerEventType;

import javax.swing.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Tab "Đóng góp của tôi" và "Bảng xếp hạng" của trang Tài liệu: tải nền, bỏ kết quả cũ, làm mới khi có thay đổi. */
public class DocumentStatsController implements AutoCloseable {
    /** Bảng xếp hạng được Server giữ 60 giây; Client không hỏi lại sớm hơn khi chỉ chuyển tab. */
    static final long LEADERBOARD_REFRESH_MILLIS = 60_000L;

    private final DocumentsPage page;
    private final DocumentClientService service;
    private final TCPClient tcpClient;
    private final Runnable libraryShown;
    private final Consumer<ServerEvent<String>> documentListener;
    private volatile boolean closed;
    private boolean statsDirty = true;
    private int statsGeneration;
    private int boardGeneration;
    private String loadedPeriod;
    private long boardLoadedAt;

    public DocumentStatsController(DocumentsPage page, DocumentClientService service, TCPClient tcpClient,
                                   Runnable libraryShown) {
        this.page = page;
        this.service = service;
        this.tcpClient = tcpClient;
        this.libraryShown = libraryShown;
        page.contribution().setRefreshAction(this::loadMyStats);
        page.leaderboard().setPeriodListener(this::loadLeaderboard);
        page.setTabListener(this::onTabShown);
        documentListener = event -> SwingUtilities.invokeLater(() -> {
            statsDirty = true;
            if (!closed && page.isShowing() && page.getSelectedTab() == DocumentsPage.TAB_CONTRIBUTION) loadMyStats();
        });
        tcpClient.addServerEventListener(ServerEventType.DOCUMENT_UPDATED, documentListener);
    }

    /** Gọi khi mở trang Tài liệu. */
    public void onPageShown() {
        if (closed) return;
        page.setStatsAvailable(service.isAvailable() && service.isStatsAvailable());
        page.leaderboard().setCurrentUserId(CurrentUser.getUserId());
        onTabShown(page.getSelectedTab());
    }

    private void onTabShown(int tab) {
        if (closed) return;
        switch (tab) {
            case DocumentsPage.TAB_CONTRIBUTION -> {
                if (statsDirty || page.contribution().getStats() == null) loadMyStats();
            }
            case DocumentsPage.TAB_LEADERBOARD -> {
                String period = page.leaderboard().getPeriod();
                if (!period.equals(loadedPeriod) || System.currentTimeMillis() - boardLoadedAt > LEADERBOARD_REFRESH_MILLIS) {
                    loadLeaderboard(period);
                }
            }
            default -> libraryShown.run();
        }
    }

    public void loadMyStats() {
        if (closed) return;
        int generation = ++statsGeneration;
        statsDirty = false;
        page.contribution().showLoading();
        background(service::myStats, response -> {
            if (generation != statsGeneration) return;
            if (response.isSuccess()) page.contribution().setStats(response.getData());
            else page.contribution().showError(message(response, "Không thể tải thống kê đóng góp."));
        }, error -> {
            if (generation != statsGeneration) return;
            statsDirty = true;
            page.contribution().showError(error);
        });
    }

    public void loadLeaderboard(String period) {
        if (closed || !LeaderboardDTO.isPeriod(period)) return;
        int generation = ++boardGeneration;
        page.leaderboard().showLoading();
        background(() -> service.leaderboard(period), response -> {
            if (generation != boardGeneration) return;
            if (response.isSuccess() && response.getData() != null) {
                loadedPeriod = period;
                boardLoadedAt = System.currentTimeMillis();
                page.leaderboard().setBoard(response.getData());
            } else {
                loadedPeriod = null;
                page.leaderboard().showError(message(response, "Không thể tải bảng xếp hạng."));
            }
        }, error -> {
            if (generation != boardGeneration) return;
            loadedPeriod = null;
            page.leaderboard().showError(error);
        });
    }

    private static String message(Response<?> response, String fallback) {
        return response.getMessage() == null || response.getMessage().isBlank() ? fallback : response.getMessage();
    }

    private <T> void background(Callable<Response<T>> call, Consumer<Response<T>> onResponse, Consumer<String> onError) {
        new SwingWorker<Response<T>, Void>() {
            @Override
            protected Response<T> doInBackground() throws Exception {
                return call.call();
            }

            @Override
            protected void done() {
                if (closed) return;
                try {
                    Response<T> response = get();
                    if (response == null) onError.accept("Server không phản hồi.");
                    else onResponse.accept(response);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    onError.accept("Không thể kết nối Server: " + cause.getMessage());
                }
            }
        }.execute();
    }

    @Override
    public void close() {
        closed = true;
        tcpClient.removeServerEventListener(ServerEventType.DOCUMENT_UPDATED, documentListener);
    }

    /** Test: số lần đã yêu cầu thống kê và bảng xếp hạng. */
    int statsRequests() {
        return statsGeneration;
    }

    int leaderboardRequests() {
        return boardGeneration;
    }
}
