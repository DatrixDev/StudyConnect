package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;

/** Người dùng đã đăng nhập nhưng thiếu quyền; RequestRouter luôn trả FORBIDDEN. */
public class PermissionDeniedException extends SecurityException {
    private static final long serialVersionUID = 1L;

    private final transient Permission permission;

    public PermissionDeniedException(Permission permission) {
        super("Bạn không có quyền: " + permission.getDescription() + ".");
        this.permission = permission;
    }

    public PermissionDeniedException(String message) {
        super(message);
        this.permission = null;
    }

    public Permission getPermission() {
        return permission;
    }
}
