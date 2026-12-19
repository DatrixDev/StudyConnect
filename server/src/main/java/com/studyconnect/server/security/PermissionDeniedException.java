package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;

/** Người dùng đã đăng nhập nhưng thiếu quyền; RequestRouter luôn trả FORBIDDEN. */
public class PermissionDeniedException extends SecurityException {
    private static final long serialVersionUID = 1L;

    private final transient Permission permission;
    private final boolean restriction;

    public PermissionDeniedException(Permission permission) {
        super("Bạn không có quyền: " + permission.getDescription() + ".");
        this.permission = permission;
        this.restriction = false;
    }

    public PermissionDeniedException(String message) {
        super(message);
        this.permission = null;
        this.restriction = false;
    }

    /** Người dùng có quyền theo vai trò nhưng đang bị hạn chế (message nêu lý do và thời gian còn lại). */
    public PermissionDeniedException(Permission permission, String restrictionMessage) {
        super(restrictionMessage);
        this.permission = permission;
        this.restriction = true;
    }

    public boolean isRestriction() {
        return restriction;
    }

    public Permission getPermission() {
        return permission;
    }
}
