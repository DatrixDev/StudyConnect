package com.studyconnect.client;

import com.studyconnect.client.view.component.ThemeManager;
import com.studyconnect.client.controller.AuthController;
import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.network.tcp.TCPClient;
import com.studyconnect.client.service.AuthService;
import com.studyconnect.client.service.CommentService;
import com.studyconnect.client.service.PostService;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;

public class ClientApplication {

//    private static final String DEFAULT_SERVER_HOST = "161.248.4.200";
    private static final String DEFAULT_SERVER_HOST = "localhost";
    private static final int DEFAULT_SERVER_PORT = 2006;

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");

        String serverHost = (args.length > 0) ? args[0] : DEFAULT_SERVER_HOST;
        int serverPort = parsePort(args, 1, DEFAULT_SERVER_PORT);
        int filePort = parsePort(args, 2, serverPort + 1);

        configureLookAndFeel();

        TCPClient tcpClient = new TCPClient(
                serverHost,
                serverPort
        );

        FileTransferClient fileTransferClient = new FileTransferClient(
                serverHost,
                filePort
        );

        try {
            tcpClient.connect();

        } catch (IOException exception) {
            JOptionPane.showMessageDialog(
                    null,
                    "Không thể kết nối đến Server "
                            + serverHost
                            + ":"
                            + serverPort
                            + "\n"
                            + exception.getMessage()
                            + "\nHãy kiểm tra Server rồi đăng nhập lại (ứng dụng sẽ tự kết nối lại).",
                    "Lỗi kết nối",
                    JOptionPane.WARNING_MESSAGE
            );
        }

        Runtime.getRuntime().addShutdownHook(
                new Thread(
                        tcpClient::close,
                        "tcp-client-shutdown"
                )
        );

        AuthService authService = new AuthService(tcpClient);
        PostService postService = new PostService(tcpClient, null);
        CommentService commentService = new CommentService(tcpClient, null);

        SwingUtilities.invokeLater(() -> {
            AuthController controller = new AuthController(
                    authService,
                    postService,
                    commentService,
                    tcpClient,
                    fileTransferClient
            );

            controller.showLogin();
        });
    }

    private static int parsePort(String[] args, int index, int fallback) {
        if (args.length <= index) return fallback;
        try {
            int port = Integer.parseInt(args[index].trim());
            if (port > 0 && port < 65536) return port;
        } catch (NumberFormatException ignored) {
        }
        System.err.println("Cổng không hợp lệ: " + args[index] + ", dùng " + fallback);
        return fallback;
    }

    /** FlatLaf, design token chung và chế độ Sáng/Tối đã lưu (spec §36). */
    private static void configureLookAndFeel() {
        ThemeManager.installSaved();
    }
}
