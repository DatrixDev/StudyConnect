package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;

import java.time.Duration;

/** Gửi một yêu cầu JSON tới workflow n8n. Tách ra để test thay bằng bản giả. */
public interface AiTransport {
    /**
     * @param cancellation hủy giữa chừng thì phải ném {@link AiException.Code#CANCELLED}
     * @return phản hồi JSON dạng object của workflow (HTTP 2xx)
     */
    JsonObject post(String url, JsonObject body, Duration timeout, Cancellation cancellation) throws AiException;
}
