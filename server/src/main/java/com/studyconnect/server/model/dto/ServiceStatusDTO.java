package com.studyconnect.server.model.dto;

/** Trạng thái một dịch vụ của Server tại thời điểm đọc. */
public record ServiceStatusDTO(String name, boolean running, String detail) {
}
