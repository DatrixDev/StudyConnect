package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class NotificationListDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private List<NotificationDTO> notifications = new ArrayList<>();
    private int unreadCount;

    public NotificationListDTO() {
    }

    public NotificationListDTO(List<NotificationDTO> notifications, int unreadCount) {
        this.notifications = notifications == null ? new ArrayList<>() : notifications;
        this.unreadCount = unreadCount;
    }

    public List<NotificationDTO> getNotifications() { return notifications; }
    public void setNotifications(List<NotificationDTO> notifications) { this.notifications = notifications; }
    public int getUnreadCount() { return unreadCount; }
    public void setUnreadCount(int unreadCount) { this.unreadCount = unreadCount; }
}
