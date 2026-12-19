package com.studyconnect.server.model.dao;

import com.studyconnect.common.dto.UserDTO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


public class InMemoryUserDAO extends UserDAO {
    private final Map<Long, UserDTO> users = new ConcurrentHashMap<>();
    private final Map<Long, String> statuses = new ConcurrentHashMap<>();
    private final Map<Long, String> legacyRoles = new ConcurrentHashMap<>();

    public UserDTO add(long id, String username, String fullName) {
        UserDTO user = new UserDTO(id, username, fullName, username + "@example.invalid", null, false);
        users.put(id, user);
        statuses.put(id, "ACTIVE");
        return user;
    }

    private final Map<Long, String> passwordHashes = new ConcurrentHashMap<>();

    /** Đặt mật khẩu (băm PBKDF2 như thật) để kiểm thử đăng nhập. */
    public void setPassword(long id, String password) {
        passwordHashes.put(id, com.studyconnect.server.util.PasswordUtils.hash(password));
    }

    @Override
    public Optional<com.studyconnect.server.model.entity.User> findByUsernameOrEmail(String account) {
        for (UserDTO dto : users.values()) {
            if (!dto.getUsername().equalsIgnoreCase(account) && !account.equalsIgnoreCase(dto.getEmail())) continue;
            String hash = passwordHashes.get(dto.getId());
            if (hash == null) return Optional.empty();
            com.studyconnect.server.model.entity.User user = new com.studyconnect.server.model.entity.User();
            user.setId(dto.getId());
            user.setUsername(dto.getUsername());
            user.setFullname(dto.getFullName());
            user.setEmail(dto.getEmail());
            user.setPasswordHash(hash);
            user.setRole(legacyRoles.getOrDefault(dto.getId(), "USER"));
            user.setStatus(statuses.getOrDefault(dto.getId(), "ACTIVE"));
            return Optional.of(user);
        }
        return Optional.empty();
    }

    public void setLegacyRole(long id, String role) {
        legacyRoles.put(id, role);
    }

    @Override
    public Optional<String> findLegacyRole(long userId) {
        if (!users.containsKey(userId)) return Optional.empty();
        return Optional.of(legacyRoles.getOrDefault(userId, "USER"));
    }

    public void lock(long id) {
        statuses.put(id, "LOCKED");
    }

    @Override
    public boolean isActive(long userId) {
        return "ACTIVE".equals(statuses.get(userId));
    }

    @Override
    public List<UserDTO> findByIds(Set<Long> userIds) {
        List<UserDTO> result = new ArrayList<>();
        if (userIds == null) return result;
        for (Long id : userIds) {
            UserDTO user = users.get(id);
            if (user != null && isActive(id)) result.add(copy(user));
        }
        return result;
    }

    @Override
    public Optional<UserDTO> findById(long userId) {
        UserDTO user = users.get(userId);
        return user == null ? Optional.empty() : Optional.of(copy(user));
    }

    @Override
    public void updateLastSeen(long userId) {
    }

    private static UserDTO copy(UserDTO user) {
        return new UserDTO(user.getId(), user.getUsername(), user.getFullName(), user.getEmail(),
                user.getAvatarUrl(), false);
    }
}
