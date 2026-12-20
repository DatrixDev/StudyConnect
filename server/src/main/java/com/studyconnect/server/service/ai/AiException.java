package com.studyconnect.server.service.ai;


public class AiException extends Exception {
    public enum Code {

        NOT_CONFIGURED(false),

        UNAVAILABLE(true),

        TIMEOUT(true),

        UPSTREAM(false),

        BAD_RESPONSE(false),

        REJECTED(false),

        CANCELLED(false),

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
