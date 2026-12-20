package com.studyconnect.server.network.guard;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTlsTest {
    private static final String PASSWORD = "mat-khau-keystore-thu";
    @TempDir
    static Path temp;
    static Path keystore;

    /** Sinh keystore PKCS12 tự ký bằng keytool của JDK đang chạy test. */
    static Path generateKeystore(Path directory, String password) throws Exception {
        Path file = directory.resolve("server.p12");
        Path keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "studyconnect",
                "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=localhost", "-ext",
                "SAN=dns:localhost,ip:127.0.0.1", "-validity", "30", "-storetype", "PKCS12", "-keystore",
                file.toString(), "-storepass", password, "-keypass", password).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, output);
        return file;
    }

    @BeforeAll
    static void createKeystore() throws Exception {
        keystore = generateKeystore(temp, PASSWORD);
    }

    private static ServerTls tls(String mode) {
        return ServerTls.create(mode, keystore.toString(), PASSWORD.toCharArray());
    }

    /** Server giả: nhận một kết nối, đọc một chuỗi UTF rồi gửi lại kèm cờ TLS. */
    private record Echo(ServerSocket listener, CompletableFuture<Boolean> encrypted) implements AutoCloseable {
        static Echo start(ServerTls tls) throws IOException {
            ServerSocket listener = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
            CompletableFuture<Boolean> encrypted = new CompletableFuture<>();
            Thread thread = new Thread(() -> {
                try (Socket raw = listener.accept()) {
                    raw.setSoTimeout(5000);
                    ServerTls.Opened opened = tls.open(raw, 5000);
                    DataInputStream in = new DataInputStream(opened.input());
                    DataOutputStream out = new DataOutputStream(opened.socket().getOutputStream());
                    String text = in.readUTF();
                    out.writeUTF((opened.encrypted() ? "tls:" : "plain:") + text);
                    out.flush();
                    encrypted.complete(opened.encrypted());
                    opened.socket().close();
                } catch (Exception exception) {
                    encrypted.completeExceptionally(exception);
                }
            });
            thread.setDaemon(true);
            thread.start();
            return new Echo(listener, encrypted);
        }

        @Override
        public void close() throws IOException {
            listener.close();
        }
    }

    private static Socket tlsClient(int port) throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            trust.load(in, PASSWORD.toCharArray());
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket("localhost", port);
        SSLParameters parameters = socket.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(parameters);
        socket.setSoTimeout(5000);
        socket.startHandshake();
        return socket;
    }

    private static String roundTrip(Socket socket, String text) throws IOException {
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        out.writeUTF(text);
        out.flush();
        return new DataInputStream(socket.getInputStream()).readUTF();
    }

    @Test
    void optionalModeAcceptsTlsAndLegacyClientsOnSamePort() throws Exception {
        ServerTls tls = tls("optional");
        assertTrue(tls.status().ready(), tls.status().detail());
        assertEquals(95, tls.status().fingerprint().length());
        try (Echo echo = Echo.start(tls); Socket client = tlsClient(echo.listener().getLocalPort())) {
            assertEquals("tls:xin chào", roundTrip(client, "xin chào"));
            assertTrue(echo.encrypted().get(5, TimeUnit.SECONDS));
            assertTrue(((SSLSocket) client).getSession().getProtocol().startsWith("TLSv1."));
        }
        try (Echo echo = Echo.start(tls);
             Socket client = new Socket(InetAddress.getLoopbackAddress(), echo.listener().getLocalPort())) {
            client.setSoTimeout(5000);
            assertEquals("plain:Client cũ", roundTrip(client, "Client cũ"), "byte đầu tiên được trả lại cho luồng đọc");
            assertFalse(echo.encrypted().get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void requiredModeRejectsPlainClients() throws Exception {
        ServerTls tls = tls("required");
        try (Echo echo = Echo.start(tls);
             Socket client = new Socket(InetAddress.getLoopbackAddress(), echo.listener().getLocalPort())) {
            client.setSoTimeout(5000);
            new DataOutputStream(client.getOutputStream()).writeUTF("không mã hóa");
            Exception failure = assertThrows(Exception.class, () -> echo.encrypted().get(5, TimeUnit.SECONDS));
            assertTrue(failure.getCause().getMessage().contains("chỉ nhận kết nối TLS"));
        }
        try (Echo echo = Echo.start(tls); Socket client = tlsClient(echo.listener().getLocalPort())) {
            assertEquals("tls:ok", roundTrip(client, "ok"));
        }
    }

    @Test
    void misconfiguredKeystoreFailsClosedWhenRequired() {
        ServerTls optional = ServerTls.create("optional", keystore.toString(), "sai-mat-khau".toCharArray());
        assertFalse(optional.status().ready());
        assertEquals(ServerTls.Mode.OFF, optional.mode(), "optional lỗi keystore: chạy như cũ, báo ở Trung tâm bảo mật");
        assertFalse(optional.status().detail().contains("sai-mat-khau"));
        IllegalStateException required = assertThrows(IllegalStateException.class,
                () -> ServerTls.create("required", keystore.toString(), null));
        assertTrue(required.getMessage().contains(ServerTls.PASSWORD_ENV));
        assertThrows(IllegalArgumentException.class, () -> ServerTls.parseMode("maybe"));
        assertEquals(ServerTls.Mode.OFF, ServerTls.create("off", null, null).mode());
    }
}
