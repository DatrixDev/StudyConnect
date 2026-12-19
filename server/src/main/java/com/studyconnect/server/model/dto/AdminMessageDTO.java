package com.studyconnect.server.model.dto;


public record AdminMessageDTO(
        long id,
        String clientMessageId,
        long senderId,
        String senderName,
        long receiverId,
        String receiverName,
        int contentLength,
        String deliveryMode,
        String status,
        long createdAt,
        long deliveredAt,
        long readAt
) {
}
