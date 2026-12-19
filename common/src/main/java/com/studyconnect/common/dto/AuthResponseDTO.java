package com.studyconnect.common.dto;

import java.io.Serializable;

public class AuthResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String token;
    private UserDTO user;
    /** Protocol v3: vai trò và quyền hiệu lực. Null khi Server cũ hơn hoặc Client cũ không đọc. */
    private AccessDTO access;

    public AuthResponseDTO() {
    }

    public AuthResponseDTO(String token, UserDTO user) {
        this.token = token;
        this.user = user;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public UserDTO getUser() {
        return user;
    }

    public void setUser(UserDTO user) {
        this.user = user;
    }

    public AccessDTO getAccess() {
        return access;
    }

    public void setAccess(AccessDTO access) {
        this.access = access;
    }
}
