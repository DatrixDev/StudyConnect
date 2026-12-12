package com.studyconnect.server.service;

import com.studyconnect.common.dto.NotificationDTO;
import com.studyconnect.common.dto.NotificationListDTO;
import com.studyconnect.server.model.dao.NotificationDAO;

import java.sql.SQLException;
import java.util.List;
import java.util.function.Consumer;

public class NotificationService {
    public static final String FOLLOW = "FOLLOW";
    public static final String LIKE = "LIKE";
    public static final String COMMENT = "COMMENT";
    public static final String REPLY = "REPLY";
    public static final String MISSED_CALL = "MISSED_CALL";
    public static final String MODERATION = "MODERATION";

    private static final int PAGE_SIZE = 50;
    private static final int MAX_CONTENT_LENGTH = 255;

    private final NotificationDAO notificationDAO;
    private final Consumer<NotificationDTO> publisher;

    /**
     * @param publisher gửi thông báo vừa tạo đến người nhận đang online; có thể null.
     */
    public NotificationService(NotificationDAO notificationDAO, Consumer<NotificationDTO> publisher) {
        if (notificationDAO == null) throw new IllegalArgumentException("NotificationDAO không được null");
        this.notificationDAO = notificationDAO;
        this.publisher = publisher;
    }

    /**
     * Tạo thông báo phụ. Lỗi lưu thông báo không làm thất bại thao tác chính (like, bình luận...).
     */
    public void notifyUser(long userId, Long actorId, String type,
                           String referenceType, String referenceId, String content) {
        if (userId <= 0 || (actorId != null && actorId == userId)) return;
        String text = content == null ? "" : content.trim();
        if (text.length() > MAX_CONTENT_LENGTH) text = text.substring(0, MAX_CONTENT_LENGTH - 1) + "…";
        try {
            // Thích/bỏ thích hoặc theo dõi/bỏ theo dõi lặp lại không tạo thêm thông báo chưa đọc.
            if (actorId != null && notificationDAO.existsUnread(userId, actorId, type, referenceId)) return;
            NotificationDTO notification = notificationDAO.create(
                    userId, actorId, type, referenceType, referenceId, text);
            if (publisher != null) publisher.accept(notification);
        } catch (SQLException exception) {
            System.err.println("Không thể tạo thông báo " + type + " cho user " + userId + ": "
                    + exception.getMessage());
        }
    }

    public NotificationListDTO getNotifications(long userId) throws SQLException {
        return new NotificationListDTO(
                notificationDAO.findByUser(userId, PAGE_SIZE),
                notificationDAO.countUnread(userId)
        );
    }

    public NotificationListDTO markRead(long userId, List<Long> notificationIds) throws SQLException {
        notificationDAO.markRead(userId, notificationIds);
        return getNotifications(userId);
    }
}
