package com.studyconnect.server.backup;

/** Lỗi sao lưu/khôi phục với thông điệp tiếng Việt hiển thị được cho quản trị viên (không chứa bí mật). */
public class BackupException extends Exception {
    public BackupException(String message, Throwable cause) {
        super(message, cause);
    }
}
