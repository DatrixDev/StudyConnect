package com.studyconnect.server.network.file;

import org.junit.jupiter.api.Test;
import java.net.ServerSocket;
import java.net.Socket;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import com.studyconnect.server.network.session.SessionManager;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class FileTransferServerTest {
    @Test
    void stopClosesBlockedTransferAndRejectsExcessConnection() throws Exception {
        FileTransferServer server = new FileTransferServer(0, 1);
        Thread thread = new Thread(server::run);
        thread.start();
        try {
            await(server::isRunning);
            try (Socket blocked = new Socket("127.0.0.1", server.getPort())) {
                await(() -> server.getConnectionCount() == 1);
                try (Socket excess = new Socket("127.0.0.1", server.getPort())) {
                    excess.setSoTimeout(2000);
                    assertEquals(-1, excess.getInputStream().read());
                }
                int port = server.getPort();
                server.stop();
                blocked.setSoTimeout(2000);
                assertEquals(-1, blocked.getInputStream().read());
                thread.join(3000);
                assertFalse(thread.isAlive());
                assertEquals(0, server.getConnectionCount());
                try (ServerSocket replacement = new ServerSocket(port)) {
                    assertTrue(replacement.isBound());
                }
            }
        } finally {
            server.stop();
            thread.join(3000);
        }
    }

    @Test
    void stopBeforeRunDoesNotBindPort() {
        FileTransferServer server = new FileTransferServer(0);
        server.stop();
        server.run();
        assertFalse(server.isRunning());
    }

    @Test
    void rejectedTokenCannotStartUploadOrDownload() throws Exception {
        FileTransferServer server = new FileTransferServer(0);
        Thread thread = new Thread(server::run);
        SessionManager sessions = SessionManager.getInstance();
        String revoked = sessions.createSession(9_000_000_021L);
        sessions.removeSession(revoked);
        thread.start();
        try {
            await(server::isRunning);
            for (String operation : new String[]{"UPLOAD_POST_ATTACHMENT", "DOWNLOAD_POST_ATTACHMENT"}) {
                try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                    socket.setSoTimeout(2000);
                    DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                    output.writeUTF(operation);
                    output.writeUTF(revoked);
                    output.flush();
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    assertFalse(input.readBoolean());
                    assertTrue(input.readUTF().contains("Phiên đăng nhập"));
                }
            }
        } finally {
            server.stop();
            thread.join(3000);
            assertFalse(thread.isAlive());
        }
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(condition.getAsBoolean());
    }
}
