package com.studyconnect.server;

import com.formdev.flatlaf.FlatLightLaf;
import com.studyconnect.server.controller.ServerController;
import com.studyconnect.server.util.ServerConfig;
import com.studyconnect.server.util.ServerLog;
import com.studyconnect.server.view.ServerFrame;

import javax.swing.*;
import java.awt.*;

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

        FlatLightLaf.setup();

        UIManager.put(
                "defaultFont",
                new Font("Segoe UI", Font.PLAIN, 14)
        );

        UIManager.put("Component.arc", 14);
        UIManager.put("Button.arc", 14);
        UIManager.put("TextComponent.arc", 12);

        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Component.innerFocusWidth", 0);

        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.trackArc", 999);
        UIManager.put("ScrollBar.showButtons", false);

        UIManager.put("Component.arrowType", "triangle");
        UIManager.put("ToolTip.arc", 10);
        UIManager.put("TabbedPane.showTabSeparators", true);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.rowHeight", 32);
    }
}
