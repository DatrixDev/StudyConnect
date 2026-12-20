package com.studyconnect.server;

import com.studyconnect.server.controller.ServerController;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.util.ServerLog;
import com.studyconnect.server.view.ServerFrame;
import com.studyconnect.server.view.ServerThemeManager;

import javax.swing.*;

public class ServerApplication {

    public static void main(String[] args) {
        ServerLog.getInstance().captureConsole();
        ServerController.applyRuntimeSettings(ServerConfig.current());
        configureLookAndFeel();

        SwingUtilities.invokeLater(() -> {
            ServerFrame view = new ServerFrame();

            ServerController controller = new ServerController(view);
            Runtime.getRuntime().addShutdownHook(new Thread(controller::stopServicesForShutdown,
                    "studyconnect-service-shutdown"));

            view.setLocationRelativeTo(null);
            view.setVisible(true);
            if (java.util.Arrays.asList(args).contains("--auto-start")) {
                controller.startServices();
            }
        });
    }


    private static void configureLookAndFeel() {
        ServerThemeManager.install(ServerConfig.current().getUiTheme());
    }
}
