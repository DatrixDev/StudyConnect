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

    public UserDTO add(long id, String username, String fullName) {
        UserDTO user = new UserDTO(id, username, fullName, username + "@example.invalid", null, false);
        users.put(id, user);
        statuses.put(id, "ACTIVE");
        return user;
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
