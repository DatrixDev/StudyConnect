package com.studyconnect.server.view;

import com.studyconnect.server.network.tcp.ClientConnectionManager;
import com.studyconnect.server.network.udp.UDPServer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class NetworkMonitoringPanel extends JPanel {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private final DefaultTableModel model = new DefaultTableModel(new Object[]{
            "ID kết nối", "User ID", "Username", "IP", "Port", "Kết nối lúc", "Thời gian (s)",
            "Request", "Response", "Byte nhận", "Byte gửi", "Hoạt động cuối", "Phiên hết hạn", "Trạng thái"
    }, 0) {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JButton disconnectButton = ServerTheme.secondaryButton("Ngắt kết nối đã chọn");
    private final JLabel tcpStatus = new JLabel("TCP đã dừng");
    private final JTextArea udpDetails = new JTextArea();
    private Consumer<String> disconnectListener;
    private final RateSample audioRate = new RateSample();
    private final RateSample videoRate = new RateSample();

    public NetworkMonitoringPanel() {
        setLayout(new BorderLayout(0, 12));
        setBackground(ServerTheme.BACKGROUND);
        setBorder(new EmptyBorder(4, 4, 16, 10));
        JPanel toolbar = ServerTheme.card(new BorderLayout(12, 0));
        tcpStatus.setFont(ServerTheme.font(Font.PLAIN, 13));
        toolbar.add(tcpStatus, BorderLayout.CENTER);
        toolbar.add(disconnectButton, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        ServerTheme.configureTable(table);
        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int index = 0; index < table.getColumnCount(); index++) {
            table.getColumnModel().getColumn(index).setPreferredWidth(index == 0 ? 265 : 125);
        }
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("TCP", new JScrollPane(table));
        udpDetails.setEditable(false);
        udpDetails.setFont(ServerTheme.font(Font.PLAIN, 14));
        udpDetails.setForeground(ServerTheme.TEXT);
        udpDetails.setBorder(new EmptyBorder(16, 16, 16, 16));
        tabs.addTab("UDP / File Server", new JScrollPane(udpDetails));
        add(tabs, BorderLayout.CENTER);

        disconnectButton.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(event ->
                disconnectButton.setEnabled(table.getSelectedRow() >= 0));
        disconnectButton.addActionListener(event -> {
            int row = table.getSelectedRow();
            if (row < 0 || disconnectListener == null) return;
            String id = String.valueOf(model.getValueAt(table.convertRowIndexToModel(row), 0));
            disconnectListener.accept(id);
        });
        setSnapshots(false, List.of(), null, null, "File Server đã dừng.", Map.of());
    }

    public void setDisconnectListener(Consumer<String> listener) {
        disconnectListener = listener;
    }

    public void setSnapshots(boolean running, List<ClientConnectionManager.ConnectionSnapshot> clients,
                             UDPServer.Snapshot audio, UDPServer.Snapshot video, String fileServerInfo,
                             Map<Long, String> usernames) {
        String selectedId = null;
        int selected = table.getSelectedRow();
        if (selected >= 0) selectedId = String.valueOf(model.getValueAt(table.convertRowIndexToModel(selected), 0));
        model.setRowCount(0);
        long now = System.currentTimeMillis();
        for (ClientConnectionManager.ConnectionSnapshot client : clients) {
            model.addRow(new Object[]{client.connectionId(), client.userId(),
                    client.userId() == null ? "Chưa xác thực" : usernames.getOrDefault(client.userId(), "—"),
                    client.ipAddress(), client.port(),
                    DATE_TIME.format(Instant.ofEpochMilli(client.connectedAt()).atZone(ZoneId.systemDefault())),
                    Math.max(0, (now - client.connectedAt()) / 1000), client.requests(), client.responses(),
                    client.receivedBytes(), client.sentBytes(),
                    ServerTheme.formatTime(client.lastActivityAt()),
                    ServerTheme.formatTime(client.sessionExpiresAt()),
                    client.authenticated() ? "Đã đăng nhập" : "Chưa đăng nhập"});
            if (client.connectionId().equals(selectedId)) {
                int row = table.convertRowIndexToView(model.getRowCount() - 1);
                table.setRowSelectionInterval(row, row);
            }
        }
        tcpStatus.setText((running ? "TCP đang chạy" : "TCP đã dừng") + "  •  " + clients.size() + " kết nối");
        udpDetails.setText(relayText("UDP Audio Relay", audio, audioRate)
                + "\n\n" + relayText("UDP Video Relay", video, videoRate)
                + "\n\n" + fileServerInfo
                + "\n\nPacket loss: chưa có cơ chế đo bằng sequence/ack; Client video tự bỏ khung hình thiếu mảnh."
                + "\nSố byte là dữ liệu ứng dụng, không bao gồm header IP/TCP/UDP."
                + "\nBộ đếm được đặt lại khi khởi động một Server mới.");
    }

    private String relayText(String name, UDPServer.Snapshot udp, RateSample sample) {
        if (udp == null) {
            sample.reset();
            return name + ": đã dừng. Chưa có dữ liệu cho lần chạy hiện tại.";
        }
        return name + ": " + (udp.running() ? "Đang chạy" : "Đã dừng")
                + "\nCổng: " + udp.port() + "  •  Phiên relay: " + udp.sessions()
                + "\nPacket nhận/gửi: " + udp.receivedPackets() + " / " + udp.sentPackets()
                + "  •  Bị loại bỏ: " + udp.droppedPackets()
                + "\nByte nhận/gửi: " + ServerTheme.formatBytes(udp.receivedBytes())
                + " / " + ServerTheme.formatBytes(udp.sentBytes())
                + "\nLưu lượng: " + sample.update(udp.receivedBytes(), udp.sentBytes())
                + "  •  Lỗi I/O: " + udp.errors();
    }


    private static final class RateSample {
        private long nanos;
        private long received;
        private long sent;

        String update(long receivedBytes, long sentBytes) {
            long now = System.nanoTime();
            double elapsed = (now - nanos) / 1_000_000_000.0;
            String rate = "Đang thu thập mẫu";
            if (nanos != 0 && elapsed > 0 && receivedBytes >= received && sentBytes >= sent) {
                rate = String.format(java.util.Locale.ROOT, "nhận %.0f B/s, gửi %.0f B/s",
                        (receivedBytes - received) / elapsed, (sentBytes - sent) / elapsed);
            }
            nanos = now;
            received = receivedBytes;
            sent = sentBytes;
            return rate;
        }

        void reset() {
            nanos = 0;
        }
    }
}
