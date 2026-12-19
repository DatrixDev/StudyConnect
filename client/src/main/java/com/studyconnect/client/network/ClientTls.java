package com.studyconnect.client.network;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

/**
 * TLS phía Client cho TCP và File Server (spec §31). Mặc định tắt để Client cũ/Server chưa bật TLS vẫn chạy.
 *
 * <p>Cấu hình (thuộc tính JVM {@code -D...} hoặc biến môi trường):</p>
 * <ul>
 *   <li>{@code studyconnect.tls} / {@code STUDYCONNECT_TLS}: {@code on} để bật.</li>
 *   <li>{@code studyconnect.tls.pin} / {@code STUDYCONNECT_TLS_PIN}: dấu vân tay SHA-256 chứng chỉ Server (chứng chỉ
 *       tự ký trên VPS). Chứng chỉ phải khớp đúng và còn hạn.</li>
 *   <li>{@code studyconnect.tls.truststore} / {@code STUDYCONNECT_TLS_TRUSTSTORE} (PKCS12, mật khẩu ở
 *       {@code STUDYCONNECT_TLS_TRUSTSTORE_PASSWORD}): tin chứng chỉ trong tệp này, có kiểm tên máy.</li>
 *   <li>Không ghim, không truststore: dùng kho CA của Java, có kiểm tên máy.</li>
 * </ul>
 * Không có chế độ "tin mọi chứng chỉ".
 */
public final class ClientTls {
    private static final String[] PROTOCOLS = {"TLSv1.3", "TLSv1.2"};
    private static volatile ClientTls defaultInstance;

    private final boolean enabled;
    private final boolean pinned;
    private final SSLSocketFactory factory;

    private ClientTls(boolean enabled, boolean pinned, SSLSocketFactory factory) {
        this.enabled = enabled;
        this.pinned = pinned;
        this.factory = factory;
    }

    public static ClientTls disabled() {
        return new ClientTls(false, false, null);
    }

    public static ClientTls getDefault() {
        ClientTls current = defaultInstance;
        if (current == null) {
            synchronized (ClientTls.class) {
                current = defaultInstance;
                if (current == null) defaultInstance = current = fromEnvironment();
            }
        }
        return current;
    }

    public static void setDefault(ClientTls tls) {
        defaultInstance = tls;
    }

    static String setting(String property, String env) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) value = System.getenv(env);
        return value == null || value.isBlank() ? null : value.trim();
    }

    public static ClientTls fromEnvironment() {
        String flag = setting("studyconnect.tls", "STUDYCONNECT_TLS");
        if (flag == null || !Arrays.asList("on", "true", "1", "required").contains(flag.toLowerCase(Locale.ROOT))) {
            return disabled();
        }
        String truststore = setting("studyconnect.tls.truststore", "STUDYCONNECT_TLS_TRUSTSTORE");
        String password = System.getenv("STUDYCONNECT_TLS_TRUSTSTORE_PASSWORD");
        try {
            return create(setting("studyconnect.tls.pin", "STUDYCONNECT_TLS_PIN"),
                    truststore == null ? null : Path.of(truststore), password == null ? null : password.toCharArray());
        } catch (GeneralSecurityException | IOException exception) {
            // Cấu hình TLS sai thì không lùi về dạng rõ: mọi kết nối sẽ báo lỗi rõ ràng.
            throw new IllegalStateException("Cấu hình TLS của Client không hợp lệ: " + exception.getMessage(), exception);
        }
    }

    /** Tạo cấu hình đã bật TLS: ghim {@code pin} nếu có, nếu không dùng {@code truststore} hoặc kho CA của Java. */
    public static ClientTls create(String pin, Path truststore, char[] password)
            throws GeneralSecurityException, IOException {
        TrustManager[] trust;
        boolean pinned = pin != null && !pin.isBlank();
        if (pinned) {
            trust = new TrustManager[]{new PinnedTrustManager(parseFingerprint(pin))};
        } else {
            KeyStore store = null;
            if (truststore != null) {
                store = KeyStore.getInstance("PKCS12");
                try (InputStream in = Files.newInputStream(truststore)) {
                    store.load(in, password);
                }
            }
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(store);
            trust = factory.getTrustManagers();
        }
        if (password != null) Arrays.fill(password, '\0');
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trust, null);
        return new ClientTls(true, pinned, context.getSocketFactory());
    }

    public boolean enabled() {
        return enabled;
    }

    /** Bọc socket đã kết nối và bắt tay TLS; trả về chính socket khi TLS tắt. Lỗi thì đóng socket. */
    public Socket wrap(Socket connected, String host, int port) throws IOException {
        if (!enabled) return connected;
        try {
            SSLSocket ssl = (SSLSocket) factory.createSocket(connected, host, port, true);
            SSLParameters parameters = ssl.getSSLParameters();
            parameters.setProtocols(Arrays.stream(PROTOCOLS)
                    .filter(Arrays.asList(ssl.getSupportedProtocols())::contains).toArray(String[]::new));
            // Ghim chứng chỉ đã xác định đúng Server; không ghim thì bắt buộc kiểm tên máy theo chứng chỉ.
            if (!pinned) parameters.setEndpointIdentificationAlgorithm("HTTPS");
            ssl.setSSLParameters(parameters);
            ssl.startHandshake();
            return ssl;
        } catch (IOException | RuntimeException exception) {
            try {
                connected.close();
            } catch (IOException ignored) {
            }
            if (exception instanceof javax.net.ssl.SSLException ssl) {
                throw new IOException("Không thiết lập được kết nối an toàn (TLS) tới " + host + ":" + port
                        + ": " + ssl.getMessage(), ssl);
            }
            throw exception;
        }
    }

    static byte[] parseFingerprint(String text) {
        String hex = text.replace(":", "").replace(" ", "").trim();
        if (hex.regionMatches(true, 0, "sha256/", 0, 7)) hex = hex.substring(7);
        if (!hex.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Dấu vân tay TLS phải là SHA-256 (64 ký tự hex)");
        }
        return HexFormat.of().parseHex(hex.toLowerCase(Locale.ROOT));
    }

    /** Chỉ tin đúng chứng chỉ có SHA-256 đã ghim (và còn hạn). */
    static final class PinnedTrustManager implements X509TrustManager {
        private final byte[] expected;

        PinnedTrustManager(byte[] expected) {
            this.expected = expected.clone();
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length == 0) throw new CertificateException("Server không gửi chứng chỉ");
            X509Certificate leaf = chain[0];
            leaf.checkValidity();
            byte[] actual;
            try {
                actual = MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
            } catch (GeneralSecurityException exception) {
                throw new CertificateException(exception);
            }
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new CertificateException("Chứng chỉ Server không khớp dấu vân tay đã cấu hình "
                        + "(STUDYCONNECT_TLS_PIN). Không kết nối để tránh bị nghe lén.");
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Client không nhận kết nối TLS đến");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
