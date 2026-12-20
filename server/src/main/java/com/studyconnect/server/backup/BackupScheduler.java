package com.studyconnect.server.backup;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;






public final class BackupScheduler implements AutoCloseable {

    public interface Events {
        default void restoreTested(String name, BackupService.CheckResult result) {
        }

        default void restoreTestFailed(String name, String error) {
        }

        default void offsiteCopied(String name, boolean ok, String detail) {
        }

        default void retentionDeleted(List<String> names) {
        }
    }

    private final BackupService service;
    private final Events events;
    private final Clock clock;
    private final Consumer<String> log;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "backup-scheduler");
        thread.setDaemon(true);
        return thread;
    });
    private ScheduledFuture<?> task;
    private volatile LocalDate attempted;

    public BackupScheduler(BackupService service, Clock clock, Consumer<String> log, Events events) {
        this.service = service;
        this.events = events == null ? new Events() {
        } : events;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
        this.log = log == null ? message -> {
        } : log;
    }

    public synchronized void start() {
        if (task != null || !service.settings().scheduleEnabled()) return;

        task = executor.scheduleWithFixedDelay(this::safeTick, 120, 60, TimeUnit.SECONDS);
    }


    public Instant scheduledToday() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        return now.with(service.settings().scheduleTime()).withSecond(0).withNano(0).toInstant();
    }


    public Instant nextRun() {
        Instant today = scheduledToday();
        boolean doneToday;
        try {
            doneToday = service.scheduledSince(today);
        } catch (IOException exception) {
            doneToday = false;
        }
        Instant now = clock.instant();
        if (now.isBefore(today) || !doneToday) return now.isBefore(today) ? today : now;
        return ZonedDateTime.ofInstant(today, clock.getZone()).plusDays(1).toInstant();
    }

    private void safeTick() {
        try {
            tick();
        } catch (RuntimeException exception) {
            log.accept("Lỗi lịch sao lưu: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
    }


    boolean tick() {
        if (!service.settings().scheduleEnabled()) return false;
        Instant now = clock.instant();
        Instant today = scheduledToday();
        LocalDate date = LocalDate.now(clock);
        if (now.isBefore(today) || date.equals(attempted)) return false;
        if (service.maintenance() != null && service.maintenance().enabled()) return false;
        try {
            if (service.scheduledSince(today)) {
                attempted = date;
                return false;
            }
        } catch (IOException exception) {
            log.accept("Không đọc được danh sách bản sao lưu: " + exception.getMessage());
            return false;
        }
        attempted = date;
        runScheduled();
        return true;
    }

    private void runScheduled() {
        BackupRecord record;
        try {
            record = service.create(BackupService.Kind.SCHEDULED, "Lịch tự động");
        } catch (BackupException exception) {
            log.accept(exception.getMessage());
            return;
        }
        log.accept("Đã sao lưu tự động " + record.name() + " (" + BackupService.humanBytes(record.bytes()) + ")");
        if (service.settings().verifyConfigured()) {
            try {
                BackupService.CheckResult result = service.testRestore(record.name());
                log.accept(result.detail());
                events.restoreTested(record.name(), result);
            } catch (BackupException exception) {
                log.accept("Khôi phục thử bản tự động thất bại: " + exception.getMessage());
                events.restoreTestFailed(record.name(), exception.getMessage());
            }
        }
        if (service.settings().offsiteDirectory() != null) {
            try {
                service.copyOffsite(record.name());
                log.accept("Đã chép " + record.name() + " ra ngoài máy chủ");
                events.offsiteCopied(record.name(), true, "OK");
            } catch (BackupException exception) {
                log.accept(exception.getMessage());
                events.offsiteCopied(record.name(), false, exception.getMessage());
            }
        }
        try {
            List<String> deleted = service.applyRetention();
            if (!deleted.isEmpty()) {
                log.accept("Đã xóa " + deleted.size() + " bản sao lưu cũ theo retention: " + String.join(", ", deleted));
                events.retentionDeleted(deleted);
            }
        } catch (BackupException exception) {
            log.accept(exception.getMessage());
        }
    }

    @Override
    public synchronized void close() {
        if (task != null) task.cancel(false);
        task = null;
        executor.shutdownNow();
    }
}
