package com.studyconnect.server.service;

import com.studyconnect.common.dto.ChangePasswordDTO;
import com.studyconnect.common.dto.FollowDTO;
import com.studyconnect.common.dto.UpdateProfileDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.dto.UserProfileDTO;
import com.studyconnect.server.model.dao.FollowDAO;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.util.PasswordUtils;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;

public class UserService {
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$");
    private static final int SEARCH_LIMIT = 30;

    private final UserDAO userDAO;
    private final FollowDAO followDAO;
    private final SessionManager sessionManager;

    public UserService() {
        this(new UserDAO(), new FollowDAO(), SessionManager.getInstance());
    }

    public UserService(UserDAO userDAO, FollowDAO followDAO, SessionManager sessionManager) {
        if (userDAO == null || followDAO == null || sessionManager == null) {
            throw new IllegalArgumentException("Thành phần người dùng không được null");
        }
        this.userDAO = userDAO;
        this.followDAO = followDAO;
        this.sessionManager = sessionManager;
    }

    public UserProfileDTO getProfile(long userId, long viewerId) throws SQLException {
        validateUserId(userId);
        return userDAO.findProfile(userId, viewerId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy người dùng"));
    }

    public UserDTO updateProfile(long userId, UpdateProfileDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Dữ liệu hồ sơ không hợp lệ");
        String fullName = command.getFullName() == null ? "" : command.getFullName().trim();
        String email = command.getEmail() == null ? "" : command.getEmail().trim().toLowerCase(Locale.ROOT);
        if (fullName.isEmpty()) throw new IllegalArgumentException("Họ tên không được để trống");
        if (fullName.length() > 100) throw new IllegalArgumentException("Họ tên không được vượt quá 100 ký tự");
        if (email.isEmpty() || email.length() > 255 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("Email không hợp lệ");
        }
        if (userDAO.emailUsedByOther(email, userId)) {
            throw new IllegalStateException("Email đã được tài khoản khác sử dụng");
        }
        if (!userDAO.updateProfile(userId, fullName, email)) {
            throw new NoSuchElementException("Không tìm thấy tài khoản cần cập nhật");
        }
        return userDAO.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài khoản"));
    }

    /** Đổi mật khẩu và thu hồi các phiên đăng nhập khác của người dùng. */
    public void changePassword(long userId, String currentToken, ChangePasswordDTO command) throws SQLException {
        if (command == null || isBlank(command.getCurrentPassword()) || isBlank(command.getNewPassword())) {
            throw new IllegalArgumentException("Vui lòng nhập mật khẩu hiện tại và mật khẩu mới");
        }
        String newPassword = command.getNewPassword();
        if (newPassword.length() < 6) throw new IllegalArgumentException("Mật khẩu mới phải có ít nhất 6 ký tự");
        if (newPassword.length() > 256) throw new IllegalArgumentException("Mật khẩu không được vượt quá 256 ký tự");
        if (newPassword.equals(command.getCurrentPassword())) {
            throw new IllegalArgumentException("Mật khẩu mới phải khác mật khẩu hiện tại");
        }
        String storedHash = userDAO.findPasswordHash(userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài khoản"));
        if (!PasswordUtils.verify(command.getCurrentPassword(), storedHash)) {
            throw new IllegalArgumentException("Mật khẩu hiện tại không đúng");
        }
        if (!userDAO.updatePasswordHash(userId, PasswordUtils.hash(newPassword))) {
            throw new NoSuchElementException("Không tìm thấy tài khoản");
        }
        sessionManager.removeOtherUserSessions(userId, currentToken);
    }

    public UserDTO updateAvatar(long userId, String avatarUrl) throws SQLException {
        if (!userDAO.updateAvatar(userId, avatarUrl)) {
            throw new NoSuchElementException("Không tìm thấy tài khoản");
        }
        return userDAO.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài khoản"));
    }

    public List<UserDTO> searchUsers(long currentUserId, String query) throws SQLException {
        String text = query == null ? "" : query.trim();
        if (text.length() > 100) throw new IllegalArgumentException("Từ khóa tìm kiếm quá dài");
        return userDAO.search(text, currentUserId, SEARCH_LIMIT);
    }

    public FollowDTO setFollowing(long followerId, long followingId, boolean follow) throws SQLException {
        validateUserId(followingId);
        if (followerId == followingId) throw new IllegalArgumentException("Không thể tự theo dõi chính mình");
        if (!userDAO.isActive(followingId)) {
            throw new NoSuchElementException("Người dùng không tồn tại hoặc đã bị khóa");
        }
        boolean changed = follow
                ? followDAO.follow(followerId, followingId)
                : followDAO.unfollow(followerId, followingId);
        FollowDTO result = new FollowDTO(
                followerId,
                followingId,
                follow,
                followDAO.countFollowers(followingId),
                followDAO.countFollowing(followerId),
                System.currentTimeMillis()
        );
        return changed ? result : markUnchanged(result);
    }

    public List<UserDTO> getFollowers(long userId) throws SQLException {
        validateUserId(userId);
        return followDAO.findFollowers(userId);
    }

    public List<UserDTO> getFollowing(long userId) throws SQLException {
        validateUserId(userId);
        return followDAO.findFollowing(userId);
    }

    /** Quan hệ không đổi (đã theo dõi từ trước/chưa từng theo dõi): updatedAt = 0 để không gửi thông báo lặp. */
    private FollowDTO markUnchanged(FollowDTO result) {
        result.setUpdatedAt(0L);
        return result;
    }

    private void validateUserId(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("ID người dùng không hợp lệ");
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
