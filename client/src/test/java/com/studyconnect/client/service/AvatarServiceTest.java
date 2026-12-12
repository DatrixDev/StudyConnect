package com.studyconnect.client.service;

import com.studyconnect.client.network.file.FileTransferClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarServiceTest {
    private AvatarService service;

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.shutdown();
        }
    }

    private static BufferedImage image() {
        return new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
    }

    private static String url(long userId, int version) {
        return "avatar:" + userId + "-uuid" + version + ".png";
    }

    @Test
    void cacheNeverGrowsBeyondLimitAndEvictsLeastRecentlyUsed() {
        service = new AvatarService(null, 3);
        BufferedImage first = image();
        service.put(1, url(1, 1), first);
        service.put(2, url(2, 1), image());
        service.put(3, url(3, 1), image());

        // Truy cập ảnh 1 để ảnh 2 trở thành ảnh ít dùng nhất.
        assertSame(first, service.getCached(1, url(1, 1)));
        service.put(4, url(4, 1), image());

        assertEquals(3, service.size());
        assertSame(first, service.getCached(1, url(1, 1)));
        assertNull(service.getCached(2, url(2, 1)));

        for (int userId = 10; userId < 100; userId++) {
            service.put(userId, url(userId, 1), image());
            assertTrue(service.size() <= service.getMaxEntries());
        }
        assertEquals(3, service.size());
    }

    @Test
    void newAvatarUrlIsNotServedFromOldEntry() {
        service = new AvatarService(null, 10);
        service.put(7, url(7, 1), image());

        assertNull(service.getCached(7, url(7, 2)));
        assertNotEquals(AvatarService.key(7, url(7, 1)), AvatarService.key(7, url(7, 2)));
        assertEquals(AvatarService.key(7, url(7, 1)), AvatarService.key(7, "  " + url(7, 1) + " "));
    }

    @Test
    void putIgnoresInvalidEntries() {
        service = new AvatarService(null, 10);
        service.put(0, url(1, 1), image());
        service.put(5, "/images/default-avatar.png", image());
        service.put(5, url(5, 1), null);
        assertEquals(0, service.size());
    }

    @Test
    void rejectsNonPositiveLimit() {
        assertThrows(IllegalArgumentException.class, () -> new AvatarService(null, 0));
    }

    @Test
    void readsUserIdFromServerAvatarUrl() {
        assertEquals(42L, AvatarService.userIdFromAvatarUrl("avatar:42-8f1c2d.png"));
        assertEquals(-1L, AvatarService.userIdFromAvatarUrl("avatar:abc-8f1c2d.png"));
        assertEquals(-1L, AvatarService.userIdFromAvatarUrl("avatar:-8f1c2d.png"));
        assertEquals(-1L, AvatarService.userIdFromAvatarUrl("https://example.com/a.png"));
        assertEquals(-1L, AvatarService.userIdFromAvatarUrl(null));
        assertTrue(AvatarService.isServerAvatar(" avatar:1-x.png"));
    }

    @Test
    void loadDeliversCachedImageOnEdt() throws Exception {
        service = new AvatarService(null, 10);
        BufferedImage cached = image();
        service.put(3, url(3, 1), cached);

        CompletableFuture<BufferedImage> result = new CompletableFuture<>();
        AtomicBoolean onEdt = new AtomicBoolean();
        service.load(3, url(3, 1), loaded -> {
            onEdt.set(SwingUtilities.isEventDispatchThread());
            result.complete(loaded);
        });

        assertSame(cached, result.get(5, TimeUnit.SECONDS));
        assertTrue(onEdt.get());
    }

    @Test
    void failedDownloadReturnsNullAndIsNotCached() throws Exception {
        // Cổng 1 trên máy cục bộ không có File Server: tải thất bại ngay.
        service = new AvatarService(new FileTransferClient("127.0.0.1", 1), 10);

        CompletableFuture<BufferedImage> result = new CompletableFuture<>();
        service.load(9, url(9, 1), result::complete);

        assertNull(result.get(15, TimeUnit.SECONDS));
        assertNull(service.getCached(9, url(9, 1)));
        assertEquals(0, service.size());
    }
}
