package com.studyconnect.server.view;

import com.studyconnect.common.ui.ThemeHtml;
import com.studyconnect.server.model.dto.AdminFollowDTO;
import com.studyconnect.server.model.dto.AdminUserDTO;
import com.studyconnect.server.model.dto.DashboardSnapshot;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class ServerFrame extends JFrame {
    public static final String DASHBOARD_PAGE = "dashboard";
    public static final String NETWORK_PAGE = "network";
    public static final String USERS_PAGE = "users";
    public static final String CONTENT_PAGE = "content";
    public static final String COMMUNICATION_PAGE = "communication";
    public static final String FILES_PAGE = "files";
    public static final String AI_PAGE = "ai";
    public static final String LOGS_PAGE = "logs";
    public static final String SETTINGS_PAGE = "settings";
    public static final String ROLES_PAGE = "roles";
    public static final String AUDIT_PAGE = "audit";
    public static final String MODERATION_PAGE = "moderation";
    public static final String SECURITY_PAGE = "security";
    public static final String BACKUP_PAGE = "backup";

    private final CardLayout pageLayout = new CardLayout();
    private final JPanel pageDeck = new JPanel(pageLayout);
    private final DashboardPanel dashboardPanel = new DashboardPanel();
    private final UserManagementPanel userPanel = new UserManagementPanel();
    private final DataTablePanel<AdminFollowDTO> followPanel = new DataTablePanel<>(
            new String[]{"Người theo dõi", "ID", "Đang theo dõi", "ID", "Từ lúc"},
            follow -> new Object[]{follow.followerName(), follow.followerId(), follow.followingName(),
                    follow.followingId(), ServerTheme.formatTime(follow.createdAt())},
            follow -> follow.followerName() + " " + follow.followingName(),
            "Tìm theo tên người dùng...");
    private final DataTablePanel<com.studyconnect.server.model.dao.GroupChatDAO.AdminMembershipRow> membershipPanel =
            new DataTablePanel<>(
                    new String[]{"User ID", "Tài khoản", "Họ tên", "Nhóm", "Trạng thái nhóm", "Vai trò", "Thành viên",
                            "Tham gia lúc", "Rời lúc"},
                    row -> new Object[]{row.userId(), row.username(), row.fullName(), "#" + row.groupId() + " "
                            + row.groupName(), "ACTIVE".equals(row.groupStatus()) ? "Hoạt động" : "Đã giải tán",
                            roleText(row.role()), memberStatusText(row.status()), ServerTheme.formatTime(row.joinedAt()),
                            ServerTheme.formatTime(row.leftAt())},
                    row -> row.username() + " " + row.fullName() + " " + row.groupName(),
                    "Tìm tài khoản hoặc nhóm...");
    private final NetworkMonitoringPanel networkPanel = new NetworkMonitoringPanel();
    private final ContentPanel contentPanel = new ContentPanel();
    private final CommunicationPanel communicationPanel = new CommunicationPanel();
    private final FilePanel filePanel = new FilePanel();
    private final AiMonitorPanel aiPanel = new AiMonitorPanel();
    private final LogPanel logPanel = new LogPanel();
    private final SettingsPanel settingsPanel = new SettingsPanel();
    private final RolesPanel rolesPanel = new RolesPanel();
    private final AuditPanel auditPanel = new AuditPanel();
    private final SecurityCenterPanel securityPanel = new SecurityCenterPanel();
    private final BackupPanel backupPanel = new BackupPanel();
    private final ModerationPanel moderationPanel = new ModerationPanel();
    private final JLabel adminIdentity = new JLabel("Người vận hành  •  chưa đăng nhập quản trị");
    private final JButton adminButton = new JButton("Đăng nhập quản trị");
    private java.util.function.Predicate<String> pageGuard = page -> true;
    private final JLabel pageTitle = new JLabel("Tổng quan hệ thống");
    private final JLabel pageSubtitle = new JLabel("Trạng thái dịch vụ và hoạt động của StudyConnect Server");
    private final JLabel clockLabel = new JLabel();
    private final List<JButton> menuButtons = new ArrayList<>();
    private final List<Consumer<String>> pageListeners = new ArrayList<>();
    private final Timer clockTimer;
    private static final int SIDEBAR_WIDTH = 250;

    public ServerFrame() {
        setTitle("StudyConnect Server");
        setSize(1500, 900);
        setMinimumSize(new Dimension(1280, 720));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);


        initializeUI();
        setServerRunning(false);

        clockTimer = new Timer(
                1_000,
                event -> updateClock()
        );
        clockTimer.setInitialDelay(0);
        clockTimer.start();
    }

    private void initializeUI() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(ServerTheme.BACKGROUND);

        root.add(
                createSidebar(),
                BorderLayout.WEST
        );

        JPanel application = new JPanel(
                new BorderLayout()
        );
        application.setBackground(
                ServerTheme.BACKGROUND
        );

        application.add(
                createHeader(),
                BorderLayout.NORTH
        );

        pageDeck.setOpaque(false);
        pageDeck.setBorder(
                new EmptyBorder(12, 14, 12, 14)
        );

        followPanel.setEmptyText("Chưa có quan hệ theo dõi nào (hoặc chưa chạy migration V5).");
        JTabbedPane userTabs = new JTabbedPane();
        userTabs.addTab("Tài khoản", userPanel);
        userTabs.addTab("Theo dõi", followPanel);
        for (String role : new String[]{"OWNER", "ADMIN", "MEMBER"}) {
            membershipPanel.addFilter("Mọi vai trò", roleText(role), row -> role.equals(row.role()));
        }
        for (String status : new String[]{"ACTIVE", "LEFT", "REMOVED"}) {
            membershipPanel.addFilter("Mọi trạng thái", memberStatusText(status), row -> status.equals(row.status()));
        }
        membershipPanel.setEmptyText("Chưa có thành viên nhóm (hoặc chưa áp dụng migration V6).");
        userTabs.addTab("Nhóm & vai trò", membershipPanel);

        pageDeck.add(dashboardPanel, DASHBOARD_PAGE);
        pageDeck.add(networkPanel, NETWORK_PAGE);
        pageDeck.add(userTabs, USERS_PAGE);
        pageDeck.add(contentPanel, CONTENT_PAGE);
        pageDeck.add(communicationPanel, COMMUNICATION_PAGE);
        pageDeck.add(filePanel, FILES_PAGE);
        pageDeck.add(aiPanel, AI_PAGE);
        pageDeck.add(logPanel, LOGS_PAGE);
        pageDeck.add(settingsPanel, SETTINGS_PAGE);
        pageDeck.add(rolesPanel, ROLES_PAGE);
        pageDeck.add(auditPanel, AUDIT_PAGE);
        pageDeck.add(moderationPanel, MODERATION_PAGE);
        pageDeck.add(securityPanel, SECURITY_PAGE);
        pageDeck.add(backupPanel, BACKUP_PAGE);

        application.add(
                pageDeck,
                BorderLayout.CENTER
        );

        root.add(
                application,
                BorderLayout.CENTER
        );

        setContentPane(root);
    }

    private JComponent createSidebar() {
        JPanel sidebar = new JPanel(
                new BorderLayout()
        ) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                for (Component child : getComponents()) {
                    if (child instanceof JScrollPane scroll) {
                        size.width += scroll.getVerticalScrollBar().getPreferredSize().width;
                    }
                }
                size.width = Math.max(SIDEBAR_WIDTH, size.width);
                return size;
            }

            @Override
            public Dimension getMinimumSize() {
                return new Dimension(getPreferredSize().width, 0);
            }
        };

        sidebar.setBackground(
                ServerTheme.MINT
        );

        sidebar.setBorder(
                BorderFactory.createMatteBorder(
                        0,
                        0,
                        0,
                        1,
                        ServerTheme.BORDER
                )
        );

        JPanel upper = new JPanel();
        upper.setOpaque(false);
        upper.setLayout(
                new BoxLayout(
                        upper,
                        BoxLayout.Y_AXIS
                )
        );

        upper.setBorder(
                new EmptyBorder(
                        20,
                        12,
                        0,
                        12
                )
        );

        JLabel logo = new JLabel(
                "<html><div style='text-align:center'>"
                        + "<span style='color:" + ThemeHtml.css(ServerTheme.NAVY) + "'>Study</span>"
                        + "<span style='color:" + ThemeHtml.css(ServerTheme.TEAL) + "'>Connect</span>"
                        + " Server"
                        + "</div></html>",


                ServerTheme.imageIcon(
                        "/images/logo-final.png",
                        65,
                        55
                ),
                SwingConstants.CENTER
        );

        logo.setFont(
                ServerTheme.font(
                        Font.BOLD,
                        17
                )
        );
        logo.setForeground(ServerTheme.NAVY);

        logo.setHorizontalAlignment(
                SwingConstants.CENTER
        );
        logo.setHorizontalTextPosition(
                SwingConstants.CENTER
        );
        logo.setVerticalTextPosition(
                SwingConstants.BOTTOM
        );

        logo.setIconTextGap(5);
        logo.setAlignmentX(
                Component.LEFT_ALIGNMENT
        );

        logo.setPreferredSize(
                new Dimension(
                        SIDEBAR_WIDTH - 24,
                        112
                )
        );

        logo.setMinimumSize(
                new Dimension(
                        SIDEBAR_WIDTH - 24,
                        112
                )
        );

        logo.setMaximumSize(
                new Dimension(
                        Integer.MAX_VALUE,
                        112
                )
        );

        upper.add(logo);
        upper.add(
                Box.createVerticalStrut(18)
        );

        addMenu(upper, "Tổng quan hệ thống", "home", DASHBOARD_PAGE, true);
        addMenu(upper, "Giám sát mạng (TCP/UDP)", "server", NETWORK_PAGE, false);
        addMenu(upper, "Quản lý người dùng", "user", USERS_PAGE, false);
        addMenu(upper, "Quản lý nội dung", "file", CONTENT_PAGE, false);
        addMenu(upper, "Kiểm duyệt", "flag", MODERATION_PAGE, false);
        addMenu(upper, "Quản lý giao tiếp", "message", COMMUNICATION_PAGE, false);
        addMenu(upper, "Quản lý tệp", "folder", FILES_PAGE, false);
        addMenu(upper, "Quản lý Nexora AI", "sparkles", AI_PAGE, false);
        addMenu(upper, "Vai trò & quyền", "key", ROLES_PAGE, false);
        addMenu(upper, "Trung tâm bảo mật", "lock", SECURITY_PAGE, false);
        addMenu(upper, "Nhật ký kiểm toán", "shield", AUDIT_PAGE, false);
        addMenu(upper, "Sao lưu & khôi phục", "database", BACKUP_PAGE, false);
        addMenu(upper, "Nhật ký hệ thống", "audit", LOGS_PAGE, false);
        addMenu(upper, "Cài đặt Server", "settings", SETTINGS_PAGE, false);


        JPanel upperHolder = new JPanel(new BorderLayout());
        upperHolder.setOpaque(false);
        upperHolder.add(upper, BorderLayout.NORTH);
        JScrollPane menuScroll = new JScrollPane(upperHolder,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        menuScroll.setBorder(BorderFactory.createEmptyBorder());
        menuScroll.setOpaque(false);
        menuScroll.getViewport().setOpaque(false);
        menuScroll.getVerticalScrollBar().setUnitIncrement(16);
        sidebar.add(
                menuScroll,
                BorderLayout.CENTER
        );


        return sidebar;
    }

    private void addMenu(
            JPanel parent,
            String text,
            String icon,
            String page,
            boolean selected
    ) {
        JButton button = new JButton(
                text,
                ServerTheme.icon(
                        icon,
                        19,
                        selected
                                ? ServerTheme.ON_PRIMARY
                                : ServerTheme.NAVY
                )
        ) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                size.height = Math.max(44, size.height);
                return size;
            }

            @Override
            public Dimension getMinimumSize() {
                return getPreferredSize();
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };

        button.setHorizontalAlignment(
                SwingConstants.LEFT
        );
        button.setHorizontalTextPosition(
                SwingConstants.RIGHT
        );
        button.setIconTextGap(10);

        button.setFont(
                ServerTheme.font(
                        Font.BOLD,
                        13
                )
        );

        button.setFocusPainted(false);
        button.setBorderPainted(false);

        button.setBorder(
                new EmptyBorder(
                        12,
                        15,
                        12,
                        10
                )
        );

        button.setAlignmentX(
                Component.LEFT_ALIGNMENT
        );

        button.setCursor(
                Cursor.getPredefinedCursor(
                        Cursor.HAND_CURSOR
                )
        );

        button.putClientProperty(
                "JButton.buttonType",
                "roundRect"
        );
        button.putClientProperty("page", page);
        button.putClientProperty(
                "iconName",
                icon
        );

        button.addActionListener(
                event -> showPage(page, button)
        );

        menuButtons.add(button);
        styleMenuButton(button, selected);

        parent.add(button);
        parent.add(
                Box.createVerticalStrut(4)
        );
    }

    private void styleMenuButton(
            JButton button,
            boolean selected
    ) {
        String iconName = String.valueOf(
                button.getClientProperty(
                        "iconName"
                )
        );

        Color foreground = selected
                ? ServerTheme.ON_PRIMARY
                : ServerTheme.NAVY;

        button.setIcon(
                ServerTheme.icon(
                        iconName,
                        20,
                        foreground
                )
        );

        button.setForeground(foreground);

        if (selected) {
            button.setBackground(
                    ServerTheme.TEAL
            );
            button.setOpaque(true);
            button.setContentAreaFilled(true);

        } else {
            button.setBackground(
                    new Color(0, 0, 0, 0) // token-exempt: trong suốt
            );
            button.setOpaque(false);
            button.setContentAreaFilled(false);
        }

        button.repaint();
    }

    private void showPage(String page, JButton selectedButton) {
        if (!pageGuard.test(page)) return;
        pageLayout.show(pageDeck, page);
        for (JButton button : menuButtons) styleMenuButton(button, button == selectedButton);
        switch (page) {
            case NETWORK_PAGE -> setHeader("Giám sát mạng (TCP/UDP)",
                    "Kết nối TCP, phiên đăng nhập, UDP thoại/video và File Server");
            case USERS_PAGE -> setHeader("Quản lý người dùng", "Tài khoản, vai trò, trạng thái và quan hệ theo dõi");
            case CONTENT_PAGE -> setHeader("Quản lý nội dung", "Kiểm duyệt bài viết, bình luận và lượt thích");
            case COMMUNICATION_PAGE -> setHeader("Quản lý giao tiếp",
                    "Metadata tin nhắn, cuộc gọi thoại và video đang diễn ra/lịch sử");
            case FILES_PAGE -> setHeader("Quản lý tệp", "Tệp đính kèm và phiên truyền tải của File Server");
            case AI_PAGE -> setHeader("Quản lý Nexora AI", "Trạng thái dịch vụ, hàng đợi và chỉ mục tài liệu của Nexora AI");
            case LOGS_PAGE -> setHeader("Nhật ký hệ thống", "Nhật ký Server, kết nối, xác thực, quản trị, lỗi và AI");
            case SETTINGS_PAGE -> setHeader("Cài đặt Server", "Mạng, database, thread pool, timeout, lưu trữ, nhật ký");
            case ROLES_PAGE -> setHeader("Vai trò & quyền", "Vai trò, quyền và tài khoản quản trị (RBAC)");
            case AUDIT_PAGE -> setHeader("Nhật ký kiểm toán", "Thao tác quản trị (chỉ ghi thêm, không sửa hoặc xóa)");
            case SECURITY_PAGE -> setHeader("Trung tâm bảo mật",
                    "Sự kiện bảo mật, IP và tài khoản bị chặn, TLS, sao lưu và phân tích theo luật");
            case BACKUP_PAGE -> setHeader("Sao lưu & khôi phục",
                    "Database, tệp người dùng, cấu hình; kiểm tra checksum, khôi phục thử và khôi phục có xác nhận");
            case MODERATION_PAGE -> setHeader("Kiểm duyệt", "Báo cáo vi phạm, hạn chế quyền và lịch sử kiểm duyệt");
            default -> setHeader("Tổng quan hệ thống", "Trạng thái dịch vụ và hoạt động của StudyConnect Server");
        }
        for (Consumer<String> listener : new ArrayList<>(pageListeners)) listener.accept(page);
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(
                new BorderLayout(20, 0)
        );

        header.setBackground(ServerTheme.SURFACE);
        header.setPreferredSize(
                new Dimension(0, 96)
        );

        header.setBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(
                                0,
                                0,
                                1,
                                0,
                                ServerTheme.BORDER
                        ),
                        new EmptyBorder(
                                16,
                                28,
                                16,
                                28
                        )
                )
        );

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(
                new BoxLayout(
                        titles,
                        BoxLayout.Y_AXIS
                )
        );

        pageTitle.setFont(
                ServerTheme.font(
                        Font.BOLD,
                        25
                )
        );
        pageTitle.setForeground(
                ServerTheme.NAVY
        );

        pageSubtitle.setFont(
                ServerTheme.font(
                        Font.PLAIN,
                        12
                )
        );
        pageSubtitle.setForeground(
                ServerTheme.MUTED
        );

        titles.add(pageTitle);
        titles.add(
                Box.createVerticalStrut(5)
        );
        titles.add(pageSubtitle);

        JPanel admin = new JPanel();
        admin.setOpaque(false);
        admin.setLayout(
                new BoxLayout(
                        admin,
                        BoxLayout.Y_AXIS
                )
        );

        clockLabel.setFont(
                ServerTheme.font(
                        Font.PLAIN,
                        12
                )
        );
        clockLabel.setForeground(
                ServerTheme.NAVY
        );
        clockLabel.setAlignmentX(
                Component.RIGHT_ALIGNMENT
        );

        JLabel administrator = adminIdentity;
        administrator.setFont(
                ServerTheme.font(
                        Font.BOLD,
                        12
                )
        );
        administrator.setForeground(
                ServerTheme.NAVY
        );
        administrator.setAlignmentX(
                Component.RIGHT_ALIGNMENT
        );

        admin.add(clockLabel);
        admin.add(
                Box.createVerticalStrut(5)
        );
        admin.add(administrator);
        adminButton.setFont(ServerTheme.font(Font.BOLD, 12));
        adminButton.setForeground(ServerTheme.TEAL_DARK);
        adminButton.setBorderPainted(false);
        adminButton.setContentAreaFilled(false);
        adminButton.setFocusPainted(false);
        adminButton.setBorder(new EmptyBorder(3, 0, 0, 0));
        adminButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        adminButton.setAlignmentX(Component.RIGHT_ALIGNMENT);
        admin.add(adminButton);

        header.add(
                titles,
                BorderLayout.WEST
        );
        header.add(
                admin,
                BorderLayout.EAST
        );

        return header;
    }

    private void setHeader(String title, String subtitle) {
        pageTitle.setText(title);
        pageSubtitle.setText(subtitle);
    }

    private void updateClock() {
        Locale vietnamese =
                new Locale("vi", "VN");

        DateTimeFormatter formatter =
                DateTimeFormatter.ofPattern(
                        "EEEE, dd/MM/yyyy  •  HH:mm:ss",
                        vietnamese
                );

        String text = LocalDateTime.now()
                .format(formatter);

        if (!text.isBlank()) {
            text = Character.toUpperCase(
                    text.charAt(0)
            ) + text.substring(1);
        }

        clockLabel.setText(text);
    }

    @Override
    public void dispose() {
        clockTimer.stop();
        super.dispose();
    }

    public void setServerRunning(boolean running) { dashboardPanel.setServerRunning(running); }
    public void setClientCount(int count) { dashboardPanel.setClientCount(count); }
    public void appendLog(String message) { dashboardPanel.appendLog(message); }
    public void clearLog() { dashboardPanel.clearLog(); }
    public void addStartListener(ActionListener listener) { dashboardPanel.addStartListener(listener); }
    public void addStopListener(ActionListener listener) { dashboardPanel.addStopListener(listener); }
    public void addClearLogListener(ActionListener listener) { dashboardPanel.addClearLogListener(listener); }
    public void addPageChangeListener(Consumer<String> listener) { if (listener != null) pageListeners.add(listener); }
    public void updateDashboard(DashboardSnapshot snapshot) { dashboardPanel.setSnapshot(snapshot); }
    public NetworkMonitoringPanel getNetworkPanel() { return networkPanel; }
    public UserManagementPanel getUserPanel() { return userPanel; }
    public DataTablePanel<AdminFollowDTO> getFollowPanel() { return followPanel; }
    public DataTablePanel<com.studyconnect.server.model.dao.GroupChatDAO.AdminMembershipRow> getMembershipPanel() {
        return membershipPanel;
    }

    private static String roleText(String role) {
        if (role == null) return "--";
        return switch (role) {
            case "OWNER" -> "Chủ nhóm";
            case "ADMIN" -> "Quản trị viên";
            default -> "Thành viên";
        };
    }

    private static String memberStatusText(String status) {
        if (status == null) return "--";
        return switch (status) {
            case "ACTIVE" -> "Đang tham gia";
            case "LEFT" -> "Đã rời";
            case "REMOVED" -> "Bị xóa";
            default -> status;
        };
    }
    public ContentPanel getContentPanel() { return contentPanel; }
    public CommunicationPanel getCommunicationPanel() { return communicationPanel; }
    public FilePanel getFilePanel() { return filePanel; }
    public AiMonitorPanel getAiPanel() { return aiPanel; }
    public LogPanel getLogPanel() { return logPanel; }
    public SettingsPanel getSettingsPanel() { return settingsPanel; }
    public RolesPanel getRolesPanel() { return rolesPanel; }
    public AuditPanel getAuditPanel() { return auditPanel; }
    public SecurityCenterPanel getSecurityPanel() { return securityPanel; }
    public BackupPanel getBackupPanel() { return backupPanel; }
    public ModerationPanel getModerationPanel() { return moderationPanel; }


    public void setPageGuard(java.util.function.Predicate<String> guard) {
        pageGuard = guard == null ? page -> true : guard;
    }


    public void openPage(String page) {
        for (JButton button : menuButtons) {
            if (page.equals(button.getClientProperty("page"))) {
                showPage(page, button);
                return;
            }
        }
    }


    public void openPageUnchecked(String page) {
        java.util.function.Predicate<String> guard = pageGuard;
        pageGuard = ignored -> true;
        try {
            openPage(page);
        } finally {
            pageGuard = guard;
        }
    }

    public void setMenuHint(String page, String hint) {
        for (JButton button : menuButtons) {
            if (page.equals(button.getClientProperty("page"))) button.setToolTipText(hint);
        }
    }

    public void setAdminIdentity(String text, boolean loggedIn) {
        adminIdentity.setText(text);
        adminButton.setText(loggedIn ? "Đăng xuất quản trị" : "Đăng nhập quản trị");
    }

    public void addAdminButtonListener(ActionListener listener) { adminButton.addActionListener(listener); }
    public void setUsers(List<AdminUserDTO> users) { userPanel.setUsers(users); }
    public AdminUserDTO getSelectedUser() { return userPanel.getSelectedUser(); }
    public void setUserLoading(boolean loading) { userPanel.setLoading(loading); }
    public void showUserError(String message) { userPanel.showError(message); }
    public void addUserRefreshListener(ActionListener listener) { userPanel.addRefreshListener(listener); }
    public void addUserDetailListener(ActionListener listener) { userPanel.addDetailListener(listener); }
    public void addUserStatusListener(ActionListener listener) { userPanel.addToggleStatusListener(listener); }
    public void addUserRoleListener(ActionListener listener) { userPanel.addRoleListener(listener); }
    public void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "Lỗi", JOptionPane.ERROR_MESSAGE);
    }

    public void showInfo(String message) {
        JOptionPane.showMessageDialog(this, message, "Thông báo", JOptionPane.INFORMATION_MESSAGE);
    }

    public boolean confirm(String message) {
        return JOptionPane.showConfirmDialog(this, message, "Xác nhận",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }
}
