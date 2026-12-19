package com.studyconnect.server.network.file;

import com.studyconnect.server.network.session.SessionManager;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Socket;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileTransferTrackingTest {
    @Test
    void failedTransferIsRecordedWithOperationAndError() throws Exception {
        FileTransferServer server = new FileTransferServer(0);
        Thread thread = new Thread(server::run);
        SessionManager sessions = SessionManager.getInstance();
        String revoked = sessions.createSession(9_000_000_031L);
        sessions.removeSession(revoked);
        thread.start();
        try {
            long deadline = System.currentTimeMillis() + 3000;
            while (!server.isRunning() && System.currentTimeMillis() < deadline) Thread.sleep(10);
            try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                socket.setSoTimeout(2000);
                DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                output.writeUTF("UPLOAD_AVATAR");
                output.writeUTF(revoked);
                output.flush();
                DataInputStream input = new DataInputStream(socket.getInputStream());
                assertFalse(input.readBoolean());
                assertTrue(input.readUTF().contains("Phiên đăng nhập"));
            }
            deadline = System.currentTimeMillis() + 3000;
            while (server.getTransfers().isEmpty()
                    || "RUNNING".equals(server.getTransfers().get(0).status())) {
                if (System.currentTimeMillis() > deadline) break;
                Thread.sleep(10);
            }
            List<FileTransferServer.TransferSnapshot> transfers = server.getTransfers();
            assertEquals(1, transfers.size());
            FileTransferServer.TransferSnapshot transfer = transfers.get(0);
            assertEquals("UPLOAD_AVATAR", transfer.operation());
            assertEquals("FAILED", transfer.status());
            assertTrue(transfer.error().contains("Phiên đăng nhập"));
            assertTrue(transfer.receivedBytes() > 0);
            assertTrue(transfer.finishedAt() >= transfer.startedAt());
        } finally {
            server.stop();
            thread.join(3000);
            assertFalse(thread.isAlive());
        }
    }
}
