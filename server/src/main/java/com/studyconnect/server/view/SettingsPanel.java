package com.studyconnect.server.view;

import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.server.util.ServerConfig;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.util.LinkedHashMap;
import java.util.Map;


public class SettingsPanel extends JPanel {
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private final JPasswordField passwordField = new JPasswordField(18);
    private final JCheckBox clearPassword = new JCheckBox("Xóa mật khẩu đã lưu");
    private final JLabel passwordState = new JLabel(" ");
    private final JLabel status = new JLabel(" ");
    private final JComboBox<DesignTokens.Mode> themeBox = new JComboBox<>(DesignTokens.Mode.values());
    private final JButton saveButton = ServerTheme.primaryButton("Lưu cấu hình");
    private final JButton reloadButton = ServerTheme.secondaryButton("Tải lại từ file");
    private final JButton testDatabaseButton = ServerTheme.secondaryButton("Kiểm tra kết nối database");

    public SettingsPanel() {
        setLayout(new BorderLayout(0, 10));
        setBackground(ServerTheme.BACKGROUND);

        JPanel sections = new JPanel();
        sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));
        sections.setBackground(ServerTheme.BACKGROUND);
        sections.add(section("Mạng (áp dụng khi khởi động lại Server)", new String[][]{
                {"server.bind.host", "Địa chỉ lắng nghe (0.0.0.0 = mọi card mạng)"},
                {"server.tcp.port", "Cổng TCP"},
                {"server.file.port", "Cổng File Server"},
                {"server.audio.udp.port", "Cổng UDP thoại"},
                {"server.video.udp.port", "Cổng UDP video"},
        }, null));
        sections.add(section("Thread pool và timeout", new String[][]{
                {"server.tcp.max.clients", "Số Client TCP tối đa (luồng xử lý)"},
                {"server.file.max.transfers", "Số phiên truyền tệp đồng thời"},
                {"server.tcp.idle.timeout.seconds", "Đóng kết nối TCP không hoạt động sau (giây, 0 = tắt)"},
                {"server.file.timeout.seconds", "Timeout truyền tệp (giây)"},
                {"server.session.timeout.minutes", "Thời hạn phiên đăng nhập (phút, áp dụng ngay)"},
                {"server.call.ring.timeout.seconds", "Thời gian đổ chuông tối đa (giây)"},
                {"server.group.call.max.participants", "Số người tối đa mỗi cuộc gọi nhóm (3–8, khi khởi động lại)"},
        }, null));
        sections.add(section("Database MySQL (áp dụng ngay cho kết nối mới)", new String[][]{
                {"db.url", "JDBC URL"},
                {"db.username", "Tài khoản"},
                {"db.connect.timeout.seconds", "Timeout kết nối (giây)"},
                {"db.query.timeout.seconds", "Timeout đọc dữ liệu (giây)"},
        }, passwordRow()));
        sections.add(section("Lưu trữ tệp", new String[][]{
                {"storage.upload.dir", "Thư mục tệp bài viết"},
                {"storage.avatar.dir", "Thư mục ảnh đại diện"},
                {"storage.max.image.mb", "Ảnh tối đa (MB)"},
                {"storage.max.document.mb", "Tệp đính kèm bài viết tối đa (MB)"},
                {"storage.library.dir", "Thư mục thư viện tài liệu (khi khởi động lại)"},
                {"storage.max.library.mb", "Tệp thư viện tài liệu tối đa (MB, 1–200, khi khởi động lại)"},
                {"storage.library.quota.mb", "Quota thư viện mặc định mỗi người (MB, khi khởi động lại)"},
                {"storage.library.daily.uploads", "Tài liệu tải lên tối đa mỗi người/24 giờ (khi khởi động lại)"},
                {"storage.library.min.free.mb", "Ngừng nhận tài liệu khi ổ còn dưới (MB, khi khởi động lại)"},
        }, null));
        sections.add(section("Nexora AI (áp dụng khi khởi động lại Server)", new String[][]{
                {"ai.http.bind.host", "Địa chỉ HTTP nội bộ cho n8n (production: IP Tailscale của VPS)"},
                {"ai.http.port", "Cổng HTTP nội bộ"},
                {"ai.rag.url", "URL webhook RAG (trống = mặc định; biến NEXORA_RAG_URL được ưu tiên)"},
                {"ai.rag.timeout.seconds", "Thời gian chờ n8n cho mỗi câu hỏi (giây)"},
                {"ai.max.concurrent.requests", "Số câu hỏi AI xử lý song song"},
                {"ai.upload.dir", "Thư mục PDF tải lên cho AI"},
                {"ai.max.pdf.mb", "PDF cho AI tối đa (MB)"},
        }, null));
        sections.add(section("Giao diện (áp dụng ngay khi lưu)", new String[0][], "Chế độ", themeRow()));
        sections.add(section("Nhật ký", new String[][]{
                {"log.memory.max.entries", "Số dòng giữ trong bộ nhớ"},
                {"log.file.dir", "Thư mục file nhật ký"},
                {"log.file.max.kb", "Dung lượng mỗi file (KB)"},
                {"log.file.count", "Số file cũ giữ lại khi xoay vòng"},
        }, null));

        JScrollPane scroll = new JScrollPane(sections);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        JPanel footer = ServerTheme.card(new BorderLayout(10, 0));
        status.setFont(ServerTheme.font(Font.PLAIN, 12));
        status.setForeground(ServerTheme.MUTED);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(testDatabaseButton);
        buttons.add(reloadButton);
        buttons.add(saveButton);
        footer.add(status, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
    }

    private JComponent themeRow() {
        themeBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus) {
                Object text = value instanceof DesignTokens.Mode mode ? mode.label() : value;
                return super.getListCellRendererComponent(list, text, index, selected, focus);
            }
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row.setOpaque(false);
        row.add(themeBox);
        return row;
    }

    /** Chế độ giao diện đang chọn trên trang (chưa lưu). */
    public DesignTokens.Mode selectedTheme() {
        Object selected = themeBox.getSelectedItem();
        return selected instanceof DesignTokens.Mode mode ? mode : DesignTokens.Mode.LIGHT;
    }

    private JComponent passwordRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row.setOpaque(false);
        passwordField.putClientProperty("JTextField.placeholderText", "Để trống = giữ nguyên");
        passwordState.setFont(ServerTheme.font(Font.PLAIN, 12));
        passwordState.setForeground(ServerTheme.MUTED);
        clearPassword.setOpaque(false);
        row.add(passwordField);
        row.add(clearPassword);
        row.add(passwordState);
        return row;
    }

    private JComponent section(String title, String[][] rows, JComponent extraRow) {
        return section(title, rows, "Mật khẩu", extraRow);
    }

    private JComponent section(String title, String[][] rows, String extraLabel, JComponent extraRow) {
        JPanel card = ServerTheme.card(new GridBagLayout());
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(4, 4, 4, 12);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 2;
        JLabel heading = new JLabel(title);
        heading.setFont(ServerTheme.font(Font.BOLD, 15));
        heading.setForeground(ServerTheme.NAVY);
        card.add(heading, constraints);
        constraints.gridwidth = 1;
        int index = 1;
        for (String[] row : rows) {
            JTextField field = new JTextField(28);
            fields.put(row[0], field);
            addRow(card, constraints, index++, row[1], field);
        }
        if (extraRow != null) addRow(card, constraints, index, extraLabel, extraRow);
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(new EmptyBorder(0, 0, 10, 0));
        wrapper.add(card, BorderLayout.CENTER);
        wrapper.setMaximumSize(new Dimension(Integer.MAX_VALUE, wrapper.getPreferredSize().height));
        return wrapper;
    }

    private void addRow(JPanel card, GridBagConstraints constraints, int row, String text, JComponent field) {
        constraints.gridy = row;
        constraints.gridx = 0;
        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        JLabel label = new JLabel(text);
        label.setFont(ServerTheme.font(Font.PLAIN, 13));
        label.setForeground(ServerTheme.TEXT);
        card.add(label, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        card.add(field, constraints);
    }

    public void setConfig(ServerConfig config) {
        for (Map.Entry<String, JTextField> entry : fields.entrySet()) {
            entry.getValue().setText(config.text(entry.getKey()));
        }
        themeBox.setSelectedItem(config.getUiTheme());
        passwordField.setText("");
        clearPassword.setSelected(false);
        if (config.isDbPasswordFromEnvironment()) {
            passwordState.setText("Đang dùng biến môi trường " + ServerConfig.DB_PASSWORD_ENV);
        } else {
            passwordState.setText(config.hasStoredDbPassword() ? "Đã lưu mật khẩu" : "Chưa lưu mật khẩu");
        }
    }


    public void applyTo(ServerConfig config) {
        for (Map.Entry<String, JTextField> entry : fields.entrySet()) {
            config.set(entry.getKey(), entry.getValue().getText());
        }
        config.set("ui.theme", selectedTheme().key());
        char[] password = passwordField.getPassword();
        config.setDbPassword(password, clearPassword.isSelected());
        java.util.Arrays.fill(password, '\0');
    }

    public void setStatus(String text, boolean error) {
        status.setForeground(error ? ServerTheme.DANGER : ServerTheme.MUTED);
        status.setText(text);
    }

    public void setBusy(boolean busy) {
        saveButton.setEnabled(!busy);
        themeBox.setEnabled(!busy);
        reloadButton.setEnabled(!busy);
        testDatabaseButton.setEnabled(!busy);
    }

    public void addSaveListener(ActionListener listener) { saveButton.addActionListener(listener); }
    public void addReloadListener(ActionListener listener) { reloadButton.addActionListener(listener); }
    public void addTestDatabaseListener(ActionListener listener) { testDatabaseButton.addActionListener(listener); }
}
