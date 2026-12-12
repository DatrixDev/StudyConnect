package com.studyconnect.client.service;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.file.FileTransferClient;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Tải ảnh đại diện lưu trên File Server (avatarUrl dạng "avatar:&lt;tên tệp&gt;")
 * và giữ trong bộ nhớ đệm có giới hạn (bỏ ảnh ít dùng nhất khi đầy).
 */
public final class AvatarService {
    public static final String AVATAR_PREFIX = "avatar:";
    public static final int DEFAULT_MAX_ENTRIES = 120;

    private static volatile AvatarService shared;

    private final FileTransferClient fileTransferClient;
    private final int maxEntries;
    private final Map<String, BufferedImage> cache;
    private final Map<String, List<Consumer<BufferedImage>>> pending = new HashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "studyconnect-avatar-loader");
        thread.setDaemon(true);
        return thread;
    });

    public AvatarService(FileTransferClient fileTransferClient, int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("Số ảnh tối đa trong bộ nhớ đệm phải lớn hơn 0");
        }
        this.fileTransferClient = fileTransferClient;
        this.maxEntries = maxEntries;
        this.cache = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) {
                return size() > AvatarService.this.maxEntries;
            }
        };
    }

    /** Dịch vụ dùng chung cho mọi AvatarView của phiên đăng nhập hiện tại. */
    public static void install(AvatarService service) {
        shared = service;
    }

    public static AvatarService shared() {
        return shared;
    }

    public static boolean isServerAvatar(String avatarUrl) {
        return avatarUrl != null && avatarUrl.trim().startsWith(AVATAR_PREFIX);
    }

    /**
     * Server lưu ảnh với tên "&lt;userId&gt;-&lt;uuid&gt;.&lt;đuôi&gt;"; dùng khi nơi hiển thị
     * chỉ có avatarUrl mà không có mã người dùng. Trả về -1 nếu không đọc được.
     */
    public static long userIdFromAvatarUrl(String avatarUrl) {
        if (!isServerAvatar(avatarUrl)) {
            return -1L;
        }
        String name = avatarUrl.trim().substring(AVATAR_PREFIX.length());
        int separator = name.indexOf('-');
        if (separator <= 0) {
            return -1L;
        }
        try {
            long userId = Long.parseLong(name.substring(0, separator));
            return userId > 0 ? userId : -1L;
        } catch (NumberFormatException exception) {
            return -1L;
        }
    }

    static String key(long userId, String avatarUrl) {
        return userId + "|" + (avatarUrl == null ? "" : avatarUrl.trim());
    }

    public BufferedImage getCached(long userId, String avatarUrl) {
        synchronized (cache) {
            return cache.get(key(userId, avatarUrl));
        }
    }

    public void put(long userId, String avatarUrl, BufferedImage image) {
        if (userId <= 0 || !isServerAvatar(avatarUrl) || image == null) {
            return;
        }
        synchronized (cache) {
            cache.put(key(userId, avatarUrl), image);
        }
    }

    public int size() {
        synchronized (cache) {
            return cache.size();
        }
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    public void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }

    /** Dừng luồng tải khi phiên đăng nhập kết thúc. */
    public void shutdown() {
        executor.shutdownNow();
        clear();
    }

    /**
     * Tải ảnh ở luồng nền; callback chạy trên EDT, nhận null nếu không tải được
     * (khi đó nơi hiển thị dùng ảnh mặc định).
     */
    public void load(long userId, String avatarUrl, Consumer<BufferedImage> onLoaded) {
        if (onLoaded == null) {
            return;
        }
        BufferedImage cached = getCached(userId, avatarUrl);
        if (cached != null) {
            SwingUtilities.invokeLater(() -> onLoaded.accept(cached));
            return;
        }
        if (userId <= 0 || !isServerAvatar(avatarUrl) || fileTransferClient == null) {
            SwingUtilities.invokeLater(() -> onLoaded.accept(null));
            return;
        }

        String key = key(userId, avatarUrl);
        synchronized (pending) {
            List<Consumer<BufferedImage>> waiting = pending.get(key);
            if (waiting != null) {
                waiting.add(onLoaded);
                return;
            }
            waiting = new ArrayList<>();
            waiting.add(onLoaded);
            pending.put(key, waiting);
        }

        Runnable task = () -> {
            BufferedImage image = null;
            try {
                byte[] bytes = fileTransferClient.downloadAvatar(userId, CurrentUser.getToken());
                image = ImageIO.read(new ByteArrayInputStream(bytes));
                if (image == null) {
                    System.err.println("Ảnh đại diện của người dùng " + userId + " không đọc được");
                }
            } catch (IOException | RuntimeException exception) {
                System.err.println("Không thể tải ảnh đại diện của người dùng "
                        + userId + ": " + exception.getMessage());
            }
            if (image != null) {
                put(userId, avatarUrl, image);
            }

            List<Consumer<BufferedImage>> callbacks;
            synchronized (pending) {
                callbacks = pending.remove(key);
            }
            BufferedImage result = image;
            if (callbacks != null) {
                SwingUtilities.invokeLater(() -> callbacks.forEach(callback -> callback.accept(result)));
            }
        };
        try {
            executor.execute(task);
        } catch (RejectedExecutionException exception) {
            synchronized (pending) {
                pending.remove(key);
            }
            SwingUtilities.invokeLater(() -> onLoaded.accept(null));
        }
    }
}
