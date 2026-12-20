package com.studyconnect.server.security;

import com.studyconnect.common.protocol.Permission;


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
