package com.studyconnect.server.service;

import com.studyconnect.common.dto.AuthResponseDTO;
import com.studyconnect.common.dto.LoginDTO;
import com.studyconnect.common.dto.RegisterDTO;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.model.dao.UserDAO;
import com.studyconnect.server.model.entity.User;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.security.LoginRateLimiter;
import com.studyconnect.server.util.PasswordUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class AuthServiceTest {
    private static final long USER_ID = 9_000_000_001L;
    private static final String HASH = PasswordUtils.hash("test-password");
    private final SessionManager sessions = SessionManager.getInstance();
    private final TestUserDAO users = new TestUserDAO();
    private final AuthService auth = new AuthService(users, sessions);

    @AfterEach
    void cleanup() { sessions.removeUserSessions(USER_ID); }

    @Test
    void validLoginCreatesSessionAndWrongPasswordDoesNot() {
        assertEquals(StatusCode.UNAUTHORIZED, auth.login("bad", login("wrong")).getStatusCode());
        assertFalse(sessions.getActiveUserIds().contains(USER_ID));
        Response<String> response = auth.login("ok", login("test-password"));
        assertTrue(response.isSuccess());
        AuthResponseDTO result = JsonUtils.fromJson(response.getData(), AuthResponseDTO.class);
        assertEquals(USER_ID, sessions.getUserId(result.getToken()));
        assertFalse(response.getData().contains(HASH));
    }

    @Test
    void accountLockedDuringPasswordVerificationCannotKeepANewSession() {
        users.lockAfterLookup = true;
        assertEquals(StatusCode.FORBIDDEN, auth.login("locked", login("test-password")).getStatusCode());
        assertFalse(sessions.getActiveUserIds().contains(USER_ID));
    }

    @Test
    void databaseFailureAfterSessionCreationRemovesThatSession() {
        users.failActiveCheck = true;
        assertEquals(StatusCode.SERVER_ERROR, auth.login("failure", login("test-password")).getStatusCode());
        assertFalse(sessions.getActiveUserIds().contains(USER_ID));
    }

    @Test
    void lockingRevokesAllTokensAndUnlockingDoesNotRestoreThem() throws Exception {
        String first = sessions.createSession(USER_ID);
        String second = sessions.createSession(USER_ID);
        assertTrue(auth.updateAccountStatus(USER_ID, "LOCKED"));
        assertFalse(sessions.isValid(first));
        assertFalse(sessions.isValid(second));
        assertThrows(SecurityException.class, () -> auth.requireActiveUser(first));
        assertTrue(auth.updateAccountStatus(USER_ID, "ACTIVE"));
        assertFalse(sessions.isValid(first));
    }

    @Test
    void serverRechecksAccountStateInsteadOfTrustingTokenAlone() throws Exception {
        String token = sessions.createSession(USER_ID);
        assertEquals(USER_ID, auth.requireActiveUser(token));
        users.user.setStatus("LOCKED");
        assertThrows(SecurityException.class, () -> auth.requireActiveUser(token));
        assertFalse(sessions.isValid(token));
    }

    @Test
    void failedDatabaseUpdateDoesNotRevokeValidSessions() {
        String token = sessions.createSession(USER_ID);
        users.failUpdate = true;
        assertThrows(SQLException.class, () -> auth.updateAccountStatus(USER_ID, "LOCKED"));
        assertTrue(sessions.isValid(token));
    }

    @Test
    void revocationDuringDatabaseCheckCannotAuthorizeTheRequest() {
        String token = sessions.createSession(USER_ID);
        users.revokeDuringCheck = true;
        assertThrows(SecurityException.class, () -> auth.requireActiveUser(token));
    }

    @Test
    void validatesRegistrationLengthsBeforeDatabaseAccess() {
        RegisterDTO command = new RegisterDTO();
        command.setUsername("test_user");
        command.setPassword("test-password");
        command.setEmail("test@example.com");
        command.setFullName("a".repeat(101));
        assertEquals(StatusCode.BAD_REQUEST, auth.register("register", command).getStatusCode());
        command.setFullName("Test");
        command.setPassword("a".repeat(257));
        assertEquals(StatusCode.BAD_REQUEST, auth.register("register", command).getStatusCode());
    }

    @Test
    void lockedAccountIsOnlyRevealedAfterTheCorrectPassword() {
        users.user.setStatus("LOCKED");
        Response<String> wrong = auth.login("locked-wrong", login("wrong"));
        assertEquals(StatusCode.UNAUTHORIZED, wrong.getStatusCode());
        assertFalse(wrong.getMessage().contains("khóa"));
        assertEquals(StatusCode.FORBIDDEN, auth.login("locked-right", login("test-password")).getStatusCode());
        assertFalse(sessions.getActiveUserIds().contains(USER_ID));
    }

    @Test
    void unknownAccountGetsTheSameAnswerAsAWrongPassword() {
        users.missing = true;
        Response<String> response = auth.login("missing", login("test-password"));
        assertEquals(StatusCode.UNAUTHORIZED, response.getStatusCode());
        users.missing = false;
        assertEquals(response.getMessage(), auth.login("wrong", login("wrong")).getMessage());
    }

    @Test
    void repeatedFailuresBlockLoginEvenWithTheRightPassword() throws Exception {
        for (int i = 0; i < LoginRateLimiter.DEFAULT_PAIR_LIMIT; i++) {
            assertEquals(StatusCode.UNAUTHORIZED, auth.login("bad" + i, login("wrong"), "10.0.0.5").getStatusCode());
        }
        Response<String> blocked = auth.login("blocked", login("test-password"), "10.0.0.5");
        assertEquals(StatusCode.FORBIDDEN, blocked.getStatusCode());
        assertTrue(blocked.getMessage().contains("quá nhiều lần"));
        assertFalse(sessions.getActiveUserIds().contains(USER_ID));
        assertTrue(auth.login("other-ip", login("test-password"), "10.0.0.6").isSuccess(),
                "Máy khác không bị ảnh hưởng");
        assertEquals(AuthService.Authentication.Status.RATE_LIMITED,
                auth.authenticate("test_user", "test-password", "10.0.0.5").status());
    }

    @Test
    void registrationIsLimitedPerAddress() {
        RegisterDTO command = new RegisterDTO();
        command.setUsername("x");
        for (int i = 0; i < LoginRateLimiter.DEFAULT_REGISTER_LIMIT; i++) {
            command.setUsername("new_user_" + i);
            command.setPassword("test-password");
            command.setEmail("n" + i + "@example.com");
            command.setFullName("New");
            assertEquals(StatusCode.CONFLICT, auth.register("r" + i, command, "10.0.0.7").getStatusCode());
        }
        command.setUsername("new_user_x");
        Response<String> blocked = auth.register("blocked", command, "10.0.0.7");
        assertEquals(StatusCode.FORBIDDEN, blocked.getStatusCode());
    }

    private LoginDTO login(String password) {
        LoginDTO command = new LoginDTO();
        command.setUsername("test_user");
        command.setPassword(password);
        return command;
    }

    private static class TestUserDAO extends UserDAO {
        private final User user = new User();
        private boolean lockAfterLookup;
        private boolean failActiveCheck;
        private boolean failUpdate;
        private boolean revokeDuringCheck;
        private boolean missing;

        TestUserDAO() {
            user.setId(USER_ID);
            user.setUsername("test_user");
            user.setFullname("Test");
            user.setEmail("test@example.com");
            user.setStatus("ACTIVE");
            user.setPasswordHash(HASH);
        }

        @Override
        public Optional<User> findByUsernameOrEmail(String account) {
            return missing ? Optional.empty() : Optional.of(user);
        }
        @Override
        public boolean usernameExists(String username) { return true; }
        @Override
        public void updateLastSeen(long id) { }
        @Override
        public boolean isActive(long id) throws SQLException {
            if (failActiveCheck) throw new SQLException("Test database unavailable");
            if (revokeDuringCheck) SessionManager.getInstance().removeUserSessions(id);
            return !lockAfterLookup && "ACTIVE".equals(user.getStatus());
        }
        @Override
        public boolean updateStatus(long id, String status) throws SQLException {
            if (failUpdate) throw new SQLException("Test update failed");
            if (!"ACTIVE".equals(status) && !"LOCKED".equals(status)) throw new IllegalArgumentException();
            user.setStatus(status);
            return true;
        }
    }
}
