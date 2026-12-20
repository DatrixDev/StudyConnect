package com.studyconnect.client.network;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientTlsTest {
    private static final String PASSWORD = "mat-khau-keystore-thu";
    @TempDir
    static Path temp;
    static Path keystore;
    static String fingerprint;

    @BeforeAll
    static void createKeystore() throws Exception {
        keystore = temp.resolve("server.p12");
        Path keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "studyconnect",
                "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
                "-validity", "30", "-storetype", "PKCS12", "-keystore", keystore.toString(), "-storepass", PASSWORD,
                "-keypass", PASSWORD).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, output);
        KeyStore store = load();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(store.getCertificate("studyconnect").getEncoded());
        fingerprint = HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest);
    }

    private static KeyStore load() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            store.load(in, PASSWORD.toCharArray());
        }
        return store;
    }

    /** Server TLS của JDK: đọc một chuỗi UTF rồi gửi lại. */
    private static SSLServerSocket echoServer() throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(load(), PASSWORD.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory()
                .createServerSocket(0, 4, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    String text = new DataInputStream(socket.getInputStream()).readUTF();
                    DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                    out.writeUTF("echo:" + text);
                    out.flush();
                } catch (IOException ignored) {
                    // handshake bị Client từ chối: chờ kết nối tiếp
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }

    private static String roundTrip(ClientTls tls, String host, int port) throws IOException {
        Socket plain = new Socket(InetAddress.getLoopbackAddress(), port);
        plain.setSoTimeout(5000);
        try (Socket socket = tls.wrap(plain, host, port)) {
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeUTF("xin chào");
            out.flush();
            return new DataInputStream(socket.getInputStream()).readUTF();
        }
    }

    @Test
    void pinnedCertificateConnectsAndWrongPinIsRejected() throws Exception {
        try (SSLServerSocket server = echoServer()) {
            int port = server.getLocalPort();
            assertEquals("echo:xin chào", roundTrip(ClientTls.create(fingerprint, null, null), "127.0.0.1", port));
            String wrong = "00" + fingerprint.substring(2);
            IOException rejected = assertThrows(IOException.class,
                    () -> roundTrip(ClientTls.create(wrong, null, null), "127.0.0.1", port));
            assertTrue(rejected.getMessage().contains("kết nối an toàn"), rejected.getMessage());
        }
    }

    @Test
    void truststoreModeVerifiesHostName() throws Exception {
        try (SSLServerSocket server = echoServer()) {
            int port = server.getLocalPort();
            ClientTls trusted = ClientTls.create(null, keystore, PASSWORD.toCharArray());
            assertEquals("echo:xin chào", roundTrip(trusted, "localhost", port));
            ClientTls again = ClientTls.create(null, keystore, PASSWORD.toCharArray());
            assertThrows(IOException.class, () -> roundTrip(again, "127.0.0.1", port),
                    "chứng chỉ chỉ có tên localhost: kết nối bằng IP phải bị từ chối");
            assertThrows(IOException.class, () -> roundTrip(ClientTls.create(null, null, null), "localhost", port),
                    "chứng chỉ tự ký không có trong kho CA mặc định");
        }
    }

    @Test
    void disabledByDefaultAndRejectsMalformedPins() throws Exception {
        assertFalse(ClientTls.disabled().enabled());
        Socket socket = new Socket();
        assertTrue(ClientTls.disabled().wrap(socket, "localhost", 1) == socket);
        assertThrows(IllegalArgumentException.class, () -> ClientTls.create("abc", null, null));
        assertTrue(ClientTls.create("sha256/" + fingerprint.replace(":", "").toLowerCase(), null, null).enabled());
    }
}
