package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class MarkNotificationsReadDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Danh sách rỗng nghĩa là đánh dấu tất cả thông báo đã đọc. */
    private List<Long> notificationIds = new ArrayList<>();

    public MarkNotificationsReadDTO() {
    }

    public MarkNotificationsReadDTO(List<Long> notificationIds) {
        this.notificationIds = notificationIds == null ? new ArrayList<>() : notificationIds;
    }

    public List<Long> getNotificationIds() { return notificationIds; }
    public void setNotificationIds(List<Long> notificationIds) { this.notificationIds = notificationIds; }
}
