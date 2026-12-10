package com.studyconnect.server.view;

import com.studyconnect.server.network.tcp.ClientConnectionManager;
import com.studyconnect.server.network.udp.AudioRelayServer;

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
            "Request", "Response", "Byte nhận", "Byte gửi", "Trạng thái"
    }, 0) {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JButton disconnectButton = ServerTheme.secondaryButton("Ngắt kết nối đã chọn");
    private final JLabel tcpStatus = new JLabel("TCP đã dừng");
    private final JTextArea udpDetails = new JTextArea();
    private Consumer<String> disconnectListener;
    private long previousNanos;
    private long previousReceived;
    private long previousSent;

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
        tabs.addTab("UDP", new JScrollPane(udpDetails));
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
        setSnapshots(false, List.of(), null, Map.of());
    }

    public void setDisconnectListener(Consumer<String> listener) {
        disconnectListener = listener;
    }

    public void setSnapshots(boolean running, List<ClientConnectionManager.ConnectionSnapshot> clients,
                             AudioRelayServer.Snapshot udp, Map<Long, String> usernames) {
        // Dữ liệu đã được lấy từ bộ đếm trong bộ nhớ, không truy vấn DB trên EDT.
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
                    client.receivedBytes(), client.sentBytes(), "Đang kết nối"});
            if (client.connectionId().equals(selectedId)) {
                int row = table.convertRowIndexToView(model.getRowCount() - 1);
                table.setRowSelectionInterval(row, row);
            }
        }
        tcpStatus.setText((running ? "TCP đang chạy" : "TCP đã dừng") + "  •  " + clients.size() + " kết nối");
        long nanos = System.nanoTime();
        double elapsed = (nanos - previousNanos) / 1_000_000_000.0;
        String rate = "Đang thu thập mẫu";
        if (udp != null && previousNanos != 0 && elapsed > 0
                && udp.receivedBytes() >= previousReceived && udp.sentBytes() >= previousSent) {
            rate = String.format(java.util.Locale.ROOT, "Nhận %.0f B/s; gửi %.0f B/s",
                    (udp.receivedBytes() - previousReceived) / elapsed,
                    (udp.sentBytes() - previousSent) / elapsed);
        }
        udpDetails.setText(udp == null ? "UDP Relay đã dừng. Chưa có dữ liệu cho lần chạy hiện tại."
                : "UDP Audio Relay: " + (udp.running() ? "Đang chạy" : "Đã dừng")
                + "\nCổng: " + udp.port() + "\nPhiên relay: " + udp.sessions()
                + "\nPacket nhận: " + udp.receivedPackets() + "\nPacket gửi: " + udp.sentPackets()
                + "\nByte nhận: " + udp.receivedBytes() + "\nByte gửi: " + udp.sentBytes()
                + "\nLưu lượng: " + rate + "\nLỗi I/O: " + udp.errors()
                + "\n\nPacket loss: Chưa có cơ chế đo bằng sequence/ack."
                + "\nSố byte là dữ liệu ứng dụng, không bao gồm header IP/TCP/UDP."
                + "\nBộ đếm UDP được đặt lại khi khởi động một Server mới.");
        previousNanos = udp == null ? 0 : nanos;
        previousReceived = udp == null ? 0 : udp.receivedBytes();
        previousSent = udp == null ? 0 : udp.sentBytes();
    }
}
