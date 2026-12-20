package com.studyconnect.server.network.guard;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Locale;

/**
 * TLS cho TCP Server và File Server trên chính cổng đang dùng (không đổi port).
 *
 * <p>Bản ghi TLS luôn bắt đầu bằng byte 0x16 (handshake), còn khung giao thức cũ bắt đầu bằng độ dài
 * {@code writeUTF} (byte đầu 0x00). Server đọc byte đầu tiên để biết Client có dùng TLS hay không:
 * {@code optional} nhận cả hai (để chuyển dần Client cũ), {@code required} chỉ nhận TLS.
 * Chỉ bật TLS 1.3/1.2 với bộ mã mặc định của JDK; không tự viết thuật toán mã hóa.</p>
 */
public final class ServerTls {
    public enum Mode { OFF, OPTIONAL, REQUIRED }

    public static final String PASSWORD_ENV = "STUDYCONNECT_TLS_KEYSTORE_PASSWORD";
    private static final byte TLS_HANDSHAKE = 0x16;
    private static final String[] PROTOCOLS = {"TLSv1.3", "TLSv1.2"};

    private final Mode mode;
    private final SSLSocketFactory factory;
    private final Status status;

    /** Kết nối đã qua bước nhận biết TLS: đọc từ {@code input}, ghi vào {@code socket}. */
    public record Opened(Socket socket, InputStream input, boolean encrypted) {
    }

    /** Trạng thái hiển thị ở Trung tâm bảo mật; không chứa mật khẩu keystore. */
    public record Status(Mode mode, boolean ready, String detail, String subject, String fingerprint,
                         long notAfter) {
        public String modeLabel() {
            return switch (mode) {
                case OFF -> "Tắt (truyền dạng rõ)";
                case OPTIONAL -> "Tùy chọn (nhận cả TLS và Client cũ)";
                case REQUIRED -> "Bắt buộc";
            };
        }
    }

    private ServerTls(Mode mode, SSLSocketFactory factory, Status status) {
        this.mode = mode;
        this.factory = factory;
        this.status = status;
    }

    public static ServerTls disabled() {
        return new ServerTls(Mode.OFF, null, new Status(Mode.OFF, false,
                "TLS đang tắt: mật khẩu và token đi dạng rõ. Đặt server.tls.mode=optional hoặc required.", null, null, 0));
    }

    public static Mode parseMode(String value) {
        if (value == null || value.isBlank()) return Mode.OFF;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "off" -> Mode.OFF;
            case "optional" -> Mode.OPTIONAL;
            case "required" -> Mode.REQUIRED;
            default -> throw new IllegalArgumentException("server.tls.mode chỉ nhận off, optional hoặc required");
        };
    }

    /**
     * Tạo theo cấu hình. Keystore PKCS12 hỏng hoặc thiếu mật khẩu: {@code required} ném lỗi (không chạy dạng rõ khi
     * quản trị viên đã yêu cầu TLS), {@code optional} chạy như cũ và báo lỗi ở Trung tâm bảo mật.
     */
    public static ServerTls create(String modeText, String keystorePath, char[] password) {
        Mode mode = parseMode(modeText);
        if (mode == Mode.OFF) return disabled();
        try {
            if (keystorePath == null || keystorePath.isBlank()) {
                throw new GeneralSecurityException("chưa cấu hình server.tls.keystore");
            }
            if (password == null || password.length == 0) {
                throw new GeneralSecurityException("chưa đặt biến môi trường " + PASSWORD_ENV);
            }
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(Path.of(keystorePath))) {
                keyStore.load(in, password);
            } catch (IOException exception) {
                throw new GeneralSecurityException("không đọc được keystore " + Path.of(keystorePath).getFileName()
                        + " (" + exception.getMessage() + ")", exception);
            }
            X509Certificate certificate = firstCertificate(keyStore);
            certificate.checkValidity();
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(keyStore, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), null, null);
            Status status = new Status(mode, true, "Đang bật TLS với chứng chỉ "
                    + certificate.getSubjectX500Principal().getName(), certificate.getSubjectX500Principal().getName(),
                    fingerprint(certificate), certificate.getNotAfter().getTime());
            return new ServerTls(mode, context.getSocketFactory(), status);
        } catch (GeneralSecurityException exception) {
            String reason = "Không bật được TLS: " + exception.getMessage();
            if (mode == Mode.REQUIRED) throw new IllegalStateException(reason, exception);
            return new ServerTls(Mode.OFF, null, new Status(Mode.OPTIONAL, false,
                    reason + ". Server đang nhận kết nối dạng rõ.", null, null, 0));
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    public Status status() {
        return status;
    }

    public Mode mode() {
        return mode;
    }

    /**
     * Nhận biết và bắt tay TLS nếu cần. Đọc dùng timeout hiện có của socket (Client cũ có thể chưa gửi gì ngay),
     * riêng bước bắt tay TLS giới hạn {@code handshakeTimeoutMillis}.
     */
    public Opened open(Socket raw, int handshakeTimeoutMillis) throws IOException {
        if (mode == Mode.OFF) return new Opened(raw, raw.getInputStream(), false);
        InputStream in = raw.getInputStream();
        int first = in.read();
        if (first < 0) throw new EOFException("Client đóng kết nối trước khi gửi dữ liệu");
        if ((byte) first == TLS_HANDSHAKE) {
            int previousTimeout = raw.getSoTimeout();
            SSLSocket ssl = (SSLSocket) factory.createSocket(raw, new ByteArrayInputStream(new byte[]{(byte) first}),
                    true);
            SSLParameters parameters = ssl.getSSLParameters();
            parameters.setProtocols(supported(ssl.getSupportedProtocols()));
            ssl.setSSLParameters(parameters);
            ssl.setUseClientMode(false);
            if (handshakeTimeoutMillis > 0) ssl.setSoTimeout(handshakeTimeoutMillis);
            ssl.startHandshake();
            ssl.setSoTimeout(previousTimeout);
            return new Opened(ssl, ssl.getInputStream(), true);
        }
        if (mode == Mode.REQUIRED) {
            throw new IOException("Server chỉ nhận kết nối TLS; hãy cập nhật cấu hình Client");
        }
        PushbackInputStream pushback = new PushbackInputStream(in, 1);
        pushback.unread(first);
        return new Opened(raw, pushback, false);
    }

    private static String[] supported(String[] available) {
        return Arrays.stream(PROTOCOLS).filter(p -> Arrays.asList(available).contains(p)).toArray(String[]::new);
    }

    private static X509Certificate firstCertificate(KeyStore keyStore) throws GeneralSecurityException {
        for (String alias : Collections.list(keyStore.aliases())) {
            if (!keyStore.isKeyEntry(alias)) continue;
            Certificate certificate = keyStore.getCertificate(alias);
            if (certificate instanceof X509Certificate x509) return x509;
        }
        throw new GeneralSecurityException("keystore không có khóa riêng kèm chứng chỉ X.509");
    }

    /** Dấu vân tay SHA-256 của chứng chỉ, dạng AB:CD:..., dùng để ghim ở Client. */
    public static String fingerprint(X509Certificate certificate) throws GeneralSecurityException {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
        return HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest);
    }
}
