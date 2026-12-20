package com.studyconnect.common.dto;

import com.studyconnect.common.protocol.Permission;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;






public class AccessDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long userId;
    private List<String> roles = new ArrayList<>();
    private List<String> permissions = new ArrayList<>();
    private String reason;
    private List<RestrictionDTO> restrictions = new ArrayList<>();

    public AccessDTO() {
    }

    public AccessDTO(long userId, List<String> roles, List<String> permissions) {
        this.userId = userId;
        setRoles(roles);
        setPermissions(permissions);
    }

    public long getUserId() { return userId; }
    public void setUserId(long userId) { this.userId = userId; }

    public List<String> getRoles() { return roles == null ? List.of() : roles; }
    public void setRoles(List<String> roles) { this.roles = roles == null ? new ArrayList<>() : new ArrayList<>(roles); }

    public List<String> getPermissions() { return permissions == null ? List.of() : permissions; }
    public void setPermissions(List<String> permissions) {
        this.permissions = permissions == null ? new ArrayList<>() : new ArrayList<>(permissions);
    }


    public List<RestrictionDTO> getRestrictions() { return restrictions == null ? List.of() : restrictions; }
    public void setRestrictions(List<RestrictionDTO> restrictions) {
        this.restrictions = restrictions == null ? new ArrayList<>() : new ArrayList<>(restrictions);
    }


    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }


    public Set<Permission> permissionSet() {
        EnumSet<Permission> result = EnumSet.noneOf(Permission.class);
        for (String code : getPermissions()) {
            Permission permission = Permission.fromCode(code);
            if (permission != null) result.add(permission);
        }
        return result;
    }
}
