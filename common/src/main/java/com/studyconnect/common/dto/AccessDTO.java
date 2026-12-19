package com.studyconnect.common.dto;

import com.studyconnect.common.protocol.Permission;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Vai trò và quyền hiệu lực của một người dùng (protocol v3). Dùng cho phản hồi
 * GET_MY_PERMISSIONS và sự kiện PERMISSIONS_CHANGED. Quyền được gửi dạng mã chuỗi để
 * Client cũ hơn bỏ qua mã chưa biết thay vì lỗi phân tích JSON.
 */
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

    /** Hạn chế quyền đang hiệu lực (quyền vẫn nằm trong permissions; Client tự so thời hạn). */
    public List<RestrictionDTO> getRestrictions() { return restrictions == null ? List.of() : restrictions; }
    public void setRestrictions(List<RestrictionDTO> restrictions) {
        this.restrictions = restrictions == null ? new ArrayList<>() : new ArrayList<>(restrictions);
    }

    /** Lý do thay đổi (chỉ có trong sự kiện PERMISSIONS_CHANGED). */
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    /** Các quyền đã biết; mã do Server mới hơn thêm vào bị bỏ qua. */
    public Set<Permission> permissionSet() {
        EnumSet<Permission> result = EnumSet.noneOf(Permission.class);
        for (String code : getPermissions()) {
            Permission permission = Permission.fromCode(code);
            if (permission != null) result.add(permission);
        }
        return result;
    }
}
