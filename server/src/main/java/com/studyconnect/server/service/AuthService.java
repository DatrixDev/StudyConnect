package com.studyconnect.server.service;

import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.LoginDTO;
import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.model.entity.User;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.security.AuditService;
import com.studyconnect.server.security.LoginRateLimiter;
import com.studyconnect.server.util.PasswordUtils;

import java.sql.SQLException;
import java.util.Optional;
import java.util.Locale;
import java.util.regex.Pattern;

public class AuthService {
    private static final Pattern USERNAME_PATTERN = Pattern.compile("[a-zA-Z0-9_]{3,30}");

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$");

    /** Bộ đếm dùng chung cho mọi AuthService mặc định (TCP, GUI quản trị). */
    private static final LoginRateLimiter SHARED_LIMITER = new LoginRateLimiter();

    private final UserDAO userDAO;
    private final SessionManager sessionManager;
    private final LoginRateLimiter rateLimiter;
    private final AuditService audit;

    /** Kết quả xác minh tài khoản + mật khẩu. {@code user} chỉ có khi {@code status == OK}. */
    public record Authentication(Status status, User user, long retryAfterMinutes) {
        public enum Status { OK, INVALID, LOCKED, RATE_LIMITED }
    }

    public AuthService() {
        this(new UserDAO(), SessionManager.getInstance(), SHARED_LIMITER, AuditService.getDefault());
    }

    /** Bộ đếm chống dò mật khẩu của Server đang chạy (Trung tâm bảo mật xem và gỡ chặn). */
    public static LoginRateLimiter sharedRateLimiter() {
        return SHARED_LIMITER;
    }

    /** Dùng trong test: bộ đếm riêng, không ghi database. */
    public AuthService(UserDAO userDAO, SessionManager sessionManager) {
        this(userDAO, sessionManager, new LoginRateLimiter(), AuditService.logOnly());
    }

    public AuthService(UserDAO userDAO, SessionManager sessionManager, LoginRateLimiter rateLimiter,
                       AuditService audit) {
        if (userDAO == null || sessionManager == null || rateLimiter == null || audit == null) {
            throw new IllegalArgumentException("Thành phần xác thực không được null");
        }
        this.userDAO = userDAO;
        this.sessionManager = sessionManager;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
    }

    public Response<String> register(String requestId, RegisterDTO registerDTO) {
        return register(requestId, registerDTO, null);
    }

    /** @param clientIp địa chỉ IP của Client, dùng để giới hạn số lần đăng ký (null = không giới hạn) */
    public Response<String> register(String requestId, RegisterDTO registerDTO, String clientIp) {
        String validationError = validateRegister(registerDTO);

        if (validationError != null) {
            return Response.error(requestId, StatusCode.BAD_REQUEST, validationError);
        }

        if (!rateLimiter.tryRegister(clientIp)) {
            audit.securityEvent("REGISTER_RATE_LIMITED", AuditService.SEVERITY_MEDIUM, null, null, clientIp,
                    "Vượt giới hạn đăng ký trong một giờ");
            return Response.error(requestId, StatusCode.FORBIDDEN,
                    "Đã đăng ký quá nhiều tài khoản từ máy này. Vui lòng thử lại sau.");
        }

        try {
            String username  = registerDTO.getUsername().trim();
            String email = registerDTO.getEmail().trim().toLowerCase(Locale.ROOT);

            registerDTO.setUsername(username);
            registerDTO.setEmail(email);
            registerDTO.setFullName(registerDTO.getFullName().trim());

            if (userDAO.usernameExists(username)) {
                return Response.error(requestId, StatusCode.CONFLICT, "Tên đăng nhập đã tồn tại");
            }

            if (userDAO.emailExists(email)) {
                return Response.error(requestId, StatusCode.CONFLICT, "Email đã tồn tại");
            }

            String passwordHash = PasswordUtils.hash(registerDTO.getPassword());

            UserDTO userDTO = userDAO.createUser(registerDTO, passwordHash);

            String token = createActiveSession(userDTO.getId());
            if (token == null) return Response.error(requestId, StatusCode.FORBIDDEN, "Tài khoản đã bị khóa");

            AuthResponseDTO authResponse = new AuthResponseDTO(token, userDTO);

            return Response.success(requestId, "Đăng ký thành công", JsonUtils.toJson(authResponse));
        } catch (SQLException e) {
            e.printStackTrace();
            return Response.error(requestId, StatusCode.SERVER_ERROR, "Không thể đăng ký tài khoản");
        }
    }

    public Response<String> login(String requestId, LoginDTO loginDTO) {
        return login(requestId, loginDTO, null);
    }

    /** @param clientIp địa chỉ IP của Client, dùng cho giới hạn đăng nhập sai và nhật ký bảo mật */
    public Response<String> login(String requestId, LoginDTO loginDTO, String clientIp) {
        if (loginDTO == null || isBlank(loginDTO.getUsername()) || isBlank(loginDTO.getPassword())) {
            return Response.error(requestId, StatusCode.BAD_REQUEST, "Vui lòng nhập tài khoản và mật khẩu");
        }

        try {
            Authentication authentication = authenticate(loginDTO.getUsername(), loginDTO.getPassword(), clientIp);
            switch (authentication.status()) {
                case RATE_LIMITED -> {
                    return Response.error(requestId, StatusCode.FORBIDDEN, rateLimitMessage(authentication));
                }
                case INVALID -> {
                    return invalidCredentials(requestId);
                }
                case LOCKED -> {
                    return Response.error(requestId, StatusCode.FORBIDDEN, "Tài khoản đã bị khóa");
                }
                default -> {
                }
            }
            User user = authentication.user();

            userDAO.updateLastSeen(user.getId());

            UserDTO userDTO = new UserDTO(user.getId(), user.getUsername(), user.getFullname(), user.getEmail(), user.getAvatarUrl(), true);

            String token = createActiveSession(user.getId());
            if (token == null) return Response.error(requestId, StatusCode.FORBIDDEN, "Tài khoản đã bị khóa");

            AuthResponseDTO authResponse = new AuthResponseDTO(token, userDTO);

            return Response.success(requestId, "Đăng nhập thành công", JsonUtils.toJson(authResponse));
        } catch (SQLException e) {
            e.printStackTrace();
            return Response.error(requestId, StatusCode.SERVER_ERROR, "Không thể đăng nhập");
        }
    }

    /**
     * Xác minh tài khoản và mật khẩu, có giới hạn đăng nhập sai. Dùng cho đăng nhập Client và đăng nhập
     * quản trị trên GUI Server. Luôn kiểm tra mật khẩu trước khi cho biết tài khoản bị khóa, và luôn chạy
     * PBKDF2 kể cả khi tài khoản không tồn tại, để không lộ tài khoản nào có thật.
     */
    public Authentication authenticate(String accountInput, String password, String clientIp) throws SQLException {
        String account = accountInput == null ? "" : accountInput.trim();
        if (account.isEmpty() || password == null || password.isEmpty()
                || account.length() > 255 || password.length() > 256) {
            return new Authentication(Authentication.Status.INVALID, null, 0);
        }
        LoginRateLimiter.Decision decision = rateLimiter.checkLogin(clientIp, account);
        if (!decision.allowed()) {
            return new Authentication(Authentication.Status.RATE_LIMITED, null, decision.retryAfterMinutes());
        }

        Optional<User> optionalUser = userDAO.findByUsernameOrEmail(account);
        String storedHash = optionalUser.map(User::getPasswordHash).orElseGet(DummyHash::value);
        boolean passwordMatches = PasswordUtils.verify(password, storedHash);
        if (optionalUser.isEmpty() || !passwordMatches) {
            Long userId = optionalUser.map(User::getId).orElse(null);
            // Chỉ lưu tên đăng nhập khi tài khoản có thật: chuỗi gõ sai có thể là mật khẩu gõ nhầm ô.
            String loginName = optionalUser.map(User::getUsername).orElse(null);
            boolean nowLocked = rateLimiter.recordFailure(clientIp, account);
            audit.securityEvent("LOGIN_FAILED", AuditService.SEVERITY_LOW, userId, loginName, clientIp,
                    optionalUser.isEmpty() ? "Tài khoản không tồn tại" : "Sai mật khẩu");
            if (nowLocked) {
                audit.securityEvent("LOGIN_RATE_LIMITED", AuditService.SEVERITY_MEDIUM, userId, loginName, clientIp,
                        "Tạm chặn đăng nhập do sai nhiều lần");
            }
            return new Authentication(Authentication.Status.INVALID, null, 0);
        }

        User user = optionalUser.get();
        if (!"ACTIVE".equals(user.getStatus())) {
            audit.securityEvent("LOGIN_LOCKED_ACCOUNT", AuditService.SEVERITY_LOW, user.getId(), user.getUsername(),
                    clientIp, "Đăng nhập vào tài khoản đang bị khóa");
            return new Authentication(Authentication.Status.LOCKED, null, 0);
        }
        rateLimiter.recordSuccess(clientIp, account);
        // Mức INFO, không kèm mật khẩu hay token: để phát hiện đăng nhập thành công sau nhiều lần sai hoặc từ IP lạ.
        audit.securityEvent("LOGIN_SUCCEEDED", AuditService.SEVERITY_INFO, user.getId(), user.getUsername(), clientIp,
                null);
        return new Authentication(Authentication.Status.OK, user, 0);
    }

    public static String rateLimitMessage(Authentication authentication) {
        return "Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau " + authentication.retryAfterMinutes() + " phút.";
    }

    /** Hash giả để thời gian xử lý tài khoản không tồn tại giống tài khoản có thật. */
    private static final class DummyHash {
        private static final String VALUE = PasswordUtils.hash("studyconnect-timing-equalizer");

        static String value() {
            return VALUE;
        }
    }

    private Response<String> invalidCredentials(String requestId) {
        return Response.error(requestId, StatusCode.UNAUTHORIZED, "Tên đăng nhập hoặc mật khẩu không đúng");
    }

    public long requireActiveUser(String token) throws SQLException {
        Long userId = sessionManager.getUserId(token);
        if (userId == null) {
            throw new SecurityException("Phiên đăng nhập không hợp lệ hoặc đã hết hạn");
        }
        if (!userDAO.isActive(userId)) {
            sessionManager.removeUserSessions(userId);
            throw new SecurityException("Tài khoản đã bị khóa hoặc không còn tồn tại");
        }
        if (!userId.equals(sessionManager.getUserId(token))) {
            throw new SecurityException("Phiên đăng nhập không hợp lệ hoặc đã hết hạn");
        }
        return userId;
    }

    public boolean updateAccountStatus(long userId, String status) throws SQLException {
        boolean updated = userDAO.updateStatus(userId, status);
        if (updated && "LOCKED".equals(status)) sessionManager.removeUserSessions(userId);
        return updated;
    }

    private String createActiveSession(long userId) throws SQLException {
        String token = sessionManager.createSession(userId);
        try {
            if (userDAO.isActive(userId)) return token;
            sessionManager.removeUserSessions(userId);
            return null;
        } catch (SQLException exception) {
            sessionManager.removeSession(token);
            throw exception;
        }
    }

    private String validateRegister(RegisterDTO dto) {
        if (dto == null) return "Dữ liệu đăng ký không hợp lệ";

        if (isBlank(dto.getUsername()) || !USERNAME_PATTERN.matcher(dto.getUsername().trim()).matches()) {
            return "Tên đăng nhập gồm 3-30 ký tự, " + "chỉ chứa chữ, số và dấu gạch dưới";
        }

        if (isBlank(dto.getPassword()) || dto.getPassword().length() < 6) {
            return "Mật khẩu phải có ít nhất 6 ký tự";
        }

        if (dto.getPassword().length() > 256) return "Mật khẩu không được vượt quá 256 ký tự";

        if (isBlank(dto.getFullName())) {
            return "Họ tên không được để trống";
        }
        if (dto.getFullName().trim().length() > 100) return "Họ tên không được vượt quá 100 ký tự";

        if (isBlank(dto.getEmail()) || !EMAIL_PATTERN.matcher(dto.getEmail().trim()).matches()) {
            return "Email không hợp lệ";
        }
        if (dto.getEmail().trim().length() > 255) return "Email không được vượt quá 255 ký tự";

        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
