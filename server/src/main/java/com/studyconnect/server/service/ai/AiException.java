package com.studyconnect.server.service.ai;

/** Lỗi khi gọi Nexora AI, đã phân loại để quyết định có thử lại, có tính vào circuit breaker và báo gì cho người dùng. */
public class AiException extends Exception {
    public enum Code {
        /** Server chưa cấu hình URL workflow. */
        NOT_CONFIGURED(false),
        /** Không kết nối được, n8n quá tải (429/502/503/504) hoặc circuit breaker đang ngắt. */
        UNAVAILABLE(true),
        /** Quá thời gian chờ. */
        TIMEOUT(true),
        /** Workflow lỗi (HTTP 500). Không thử lại để không nhân đôi tải cho lỗi lặp lại. */
        UPSTREAM(false),
        /** Phản hồi không đúng định dạng. */
        BAD_RESPONSE(false),
        /** Workflow từ chối yêu cầu (4xx) hoặc báo lỗi nghiệp vụ. */
        REJECTED(false),
        /** Người dùng hủy hoặc Server dừng. */
        CANCELLED(false),
        /** Hàng đợi đầy hoặc người dùng đã có quá nhiều yêu cầu đang chờ. */
        BUSY(false);

        private final boolean retryable;

        Code(boolean retryable) {
            this.retryable = retryable;
        }

        public boolean retryable() {
            return retryable;
        }
    }

    private final Code code;

    public AiException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public AiException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }

    public boolean retryable() {
        return code.retryable();
    }

    /** Thông báo cho người dùng; không lộ địa chỉ nội bộ hay chi tiết kỹ thuật. */
    public String userMessage() {
        return switch (code) {
            case NOT_CONFIGURED -> "Nexora AI chưa được cấu hình trên Server.";
            case UNAVAILABLE -> "Không kết nối được Nexora AI. Vui lòng thử lại sau ít phút.";
            case TIMEOUT -> "Nexora AI phản hồi quá lâu. Vui lòng thử lại hoặc hỏi ngắn gọn hơn.";
            case UPSTREAM, BAD_RESPONSE -> "Nexora AI gặp lỗi khi xử lý yêu cầu. Vui lòng thử lại.";
            case REJECTED -> getMessage() == null || getMessage().isBlank()
                    ? "Nexora AI không xử lý được yêu cầu này." : getMessage();
            case CANCELLED -> "Đã hủy yêu cầu.";
            case BUSY -> getMessage() == null || getMessage().isBlank()
                    ? "Nexora AI đang bận, vui lòng thử lại sau." : getMessage();
        };
    }
}
