package com.studyconnect.server.model.database;

import com.studyconnect.server.util.ServerConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public final class DatabaseConnection {
    private static volatile Settings settings = Settings.from(ServerConfig.current());

    public DatabaseConnection() {
    }

    /** Áp dụng cấu hình mới cho các kết nối tạo sau thời điểm gọi. */
    public static void configure(ServerConfig config) {
        settings = Settings.from(config);
    }

    public static Connection getConnection() throws SQLException {
        return open(settings);
    }

    /** Thử kết nối bằng cấu hình chưa lưu; trả về null nếu kết nối được, ngược lại là thông báo lỗi. */
    public static String check(ServerConfig config) {
        try (Connection connection = open(Settings.from(config))) {
            return connection.isValid(3) ? null : "Kết nối không hợp lệ";
        } catch (SQLException exception) {
            return rootMessage(exception);
        }
    }

    /** Thông báo ngắn gọn từ nguyên nhân gốc (ví dụ "Connection refused") để hiển thị cho quản trị viên. */
    public static String rootMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        return message.replace('\n', ' ').trim();
    }

    private static Connection open(Settings current) throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", current.username());
        properties.setProperty("password", current.password());
        // Giới hạn thời gian chờ để thread Server không bị treo khi MySQL không phản hồi.
        properties.setProperty("connectTimeout", String.valueOf(current.connectTimeoutMillis()));
        properties.setProperty("socketTimeout", String.valueOf(current.socketTimeoutMillis()));
        return DriverManager.getConnection(current.url(), properties);
    }

    public static boolean testConnection() {
        try (
                Connection connection = getConnection()
        ) {
            return connection != null && connection.isValid(3);

        } catch (SQLException e) {
            System.err.println("Kết nối MySQL thất bại: " + e.getMessage());

            return false;
        }
    }

    /** Thông tin hiển thị cho quản trị viên, không chứa mật khẩu. */
    public static String describe() {
        Settings current = settings;
        String url = current.url();
        int query = url.indexOf('?');
        return (query < 0 ? url : url.substring(0, query)) + " (user: " + current.username() + ")";
    }

    private record Settings(
            String url,
            String username,
            String password,
            int connectTimeoutMillis,
            int socketTimeoutMillis
    ) {
        static Settings from(ServerConfig config) {
            return new Settings(
                    config.getDbUrl(),
                    config.getDbUsername(),
                    config.getDbPassword(),
                    config.getDbConnectTimeoutSeconds() * 1000,
                    config.getDbQueryTimeoutSeconds() * 1000
            );
        }
    }
}
