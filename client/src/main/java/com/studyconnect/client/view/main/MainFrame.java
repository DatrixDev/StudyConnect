package com.studyconnect.client.view.main;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.network.file.FileTransferClient;
import com.studyconnect.client.view.ai.AiAsianPanel;
import com.studyconnect.client.view.component.*;
import com.studyconnect.client.view.message.MessagesPanel;
import com.studyconnect.client.view.profile.ProfilePanel;
import com.studyconnect.common.dto.CreatePostDTO;
import com.studyconnect.common.dto.PostAttachmentDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.RestrictionDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.ui.DesignTokens;
import com.studyconnect.common.ui.ThemeHtml;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

public class MainFrame extends JFrame {
    private AiAsianPanel nexoraPanel;
    private final CardLayout contentLayout = new CardLayout();
    private final JPanel contentDeck = new JPanel(contentLayout);
    private final List<SidebarMenuButton> menuButtons = new ArrayList<>();
    private final List<String> menuCards = new ArrayList<>();
    private final FileTransferClient fileTransferClient;
    private final ProfilePanel profilePanel;
    private String displayName = resolveDisplayName();

    private final JLabel greetingTitle = new JLabel();
    private final JLabel profileCardName = new JLabel();
    private final JLabel profileCardAccount = new JLabel();

    private final JTextField postTitleField = new JTextField();
    private final JTextArea postContentArea = new JTextArea(3, 20);
    private final JButton createPostButton = MainTheme.textButton(
            "Tạo bài viết",
            true
    );
    private final MainTheme.VerticalPanel postsContainer =
            new MainTheme.VerticalPanel();
    private final JLabel postsStatusLabel = new JLabel(
            "Đang tải bài viết...",
            SwingConstants.CENTER
    );
    private final List<Consumer<String>> categoryListeners =
            new ArrayList<>();
    private final PostFeed feed = new PostFeed();
    private final Map<Long, PostCard> feedCards = new HashMap<>();

    private final JPanel onlineUsersPanel = new JPanel();
    private final JPanel messagesHost = new JPanel(new BorderLayout());
    private final JPanel studyGroupsHost = new JPanel(new BorderLayout());
    private Runnable studyGroupsPageListener;
    private final JPanel documentsHost = new JPanel(new BorderLayout());
    private Runnable documentsPageListener;
    private SidebarMenuButton messagesMenuButton;
    private Runnable messagesPageListener;
    private final JPanel moderationHost = new JPanel(new BorderLayout());
    private SidebarMenuButton moderationMenuButton;
    private Runnable moderationPageListener;
    private Runnable nexoraPageListener;
    /** Trang Học tập (Giai đoạn 5): chỉ hiện khi Server có tính năng AI_LEARNING. */
    private final JPanel learningHost = new JPanel(new BorderLayout());
    /** Mục "Nexora AI" gom Trò chuyện và Học tập (tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý, thống kê) — spec §37. */
    private SidebarMenuButton nexoraMenuButton;
    private final CardLayout nexoraLayout = new CardLayout();
    private final JPanel nexoraDeck = new JPanel(nexoraLayout);
    private final JPanel nexoraTabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JToggleButton nexoraChatTab = new JToggleButton("Trò chuyện");
    private final JToggleButton nexoraLearningTab = new JToggleButton("Học tập");
    private String nexoraSection = "ai-asian";
    private Runnable learningPageListener;
    private com.studyconnect.client.view.learning.LearningPage learningPage;
    private final JPanel restrictionBanner = new JPanel(new BorderLayout(10, 0));
    private final JLabel restrictionText = new JLabel();
    private final Timer restrictionTimer = new Timer(60_000, event -> refreshRestrictionBanner());

    private final MainTheme.SearchField searchField =
            new MainTheme.SearchField("Tìm bạn bè theo họ tên hoặc tên đăng nhập...");
    private final JPanel searchPopupContent = new JPanel(new BorderLayout());
    private final MainTheme.VerticalPanel searchResults = new MainTheme.VerticalPanel();
    private Popup searchPopup;
    private final Timer searchTimer = new Timer(350, event -> fireUserSearch());
    private String pendingSearchQuery;

    private final NotificationPanel notificationPanel = new NotificationPanel();
    private final JPopupMenu notificationPopup = new JPopupMenu();
    private final NotificationButton notificationButton = new NotificationButton();

    private String selectedSubject;

    private Consumer<PostDTO> commentListener;
    private BiConsumer<Long, Boolean> likeListener;
    private Consumer<PostDTO> editPostListener;
    private Consumer<PostDTO> deletePostListener;
    private LongConsumer profileOpenListener;
    private Consumer<String> userSearchListener;
    private Runnable notificationsOpenListener;
    private Runnable logoutListener;

    private static final int MAX_ATTACHMENTS = 5;
    private final List<File> selectedAttachments = new ArrayList<>();
    private final Map<File, JProgressBar> uploadProgressBars = new HashMap<>();
    private final Map<File, JLabel> uploadNameLabels = new HashMap<>();
    private final JPanel attachmentPreviewPanel  = new JPanel();
    private final JButton selectImageButton =
            composerAction(
                    MainTheme.IconType.IMAGE,
                    "Ảnh",
                    MainTheme.TEAL
            );

    private final JButton selectDocumentButton =
            composerAction(
                    MainTheme.IconType.DOCUMENT,
                    "Tài liệu",
                    MainTheme.INFO
            );



    public void setNexoraQuestionSender(
            AiAsianPanel.QuestionSender sender
    )
    {
        nexoraPanel.setQuestionSender(
                sender
        );
    }
    public void setNexoraAiPdfUploader (AiAsianPanel.AiPdfUploader uploader) {
        nexoraPanel.setAiPdfUploader(uploader);
    }
    public void showNexoraReply(String conversationId,String answer) {
        if(nexoraPanel != null) {
            nexoraPanel.addAssistantReply(
                    conversationId,answer
            );
        }
    }
    /** Mở Nexora AI với một tài liệu thư viện (chỉ khi Server có Nexora AI v3). */
    public void openNexoraWithLibraryDocument(com.studyconnect.common.dto.DocumentDTO document) {
        if (document == null || nexoraPanel == null) return;
        if (!nexoraPanel.openLibraryDocumentChat(document.getId(), document.getTitle())) return;
        showCard("ai-asian");
        if (nexoraPageListener != null) nexoraPageListener.run();
    }

    public void openNexoraWithDocument(PostAttachmentDTO attachmentDTO) {
        if(attachmentDTO == null ||  nexoraPanel  == null) {
            return;
        }

        nexoraPanel.openDocumentChat(attachmentDTO);
        showCard("ai-asian");
        if (nexoraPageListener != null) nexoraPageListener.run();
    }

    public MainFrame(FileTransferClient fileTransferClient) {
        if (fileTransferClient == null) {
            throw new IllegalArgumentException(
                    "FileTransferClient không được null"
            );
        }
        this.fileTransferClient = fileTransferClient;
        this.profilePanel = new ProfilePanel();
        setTitle("StudyConnect - Kết nối tri thức");
        setSize(1440, 900);
        setMinimumSize(new Dimension(1180, 720));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        AuthTheme.installFrameIcon(this);
        initializeUI();
    }

    private void initializeUI() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(MainTheme.BACKGROUND);
        root.add(createSidebar(), BorderLayout.WEST);
        JPanel application = new JPanel(new BorderLayout());
        application.setOpaque(false);
        JPanel north = new JPanel();
        north.setOpaque(false);
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.add(createTopBar());
        north.add(createRestrictionBanner());
        application.add(north, BorderLayout.NORTH);
        contentDeck.setOpaque(false);
        contentDeck.add(createFeedPage(), "feed");
        messagesHost.setOpaque(false);
        messagesHost.add(createPlaceholder(
                "Tin nhắn",
                "Đang khởi tạo chức năng nhắn tin...",
                MainTheme.IconType.CHAT
        ), BorderLayout.CENTER);
        contentDeck.add(messagesHost, "messages");
        studyGroupsHost.setOpaque(false);
        studyGroupsHost.add(createPlaceholder(
                "Nhóm học tập",
                "Đang khởi tạo chức năng nhóm học tập...",
                MainTheme.IconType.GROUP
        ), BorderLayout.CENTER);
        contentDeck.add(studyGroupsHost, "groups");
        documentsHost.setOpaque(false);
        documentsHost.add(createPlaceholder(
                "Tài liệu",
                "Đang khởi tạo thư viện tài liệu...",
                MainTheme.IconType.DOCUMENT
        ), BorderLayout.CENTER);
        contentDeck.add(documentsHost, "documents");
        nexoraPanel = new AiAsianPanel();
        learningHost.setOpaque(false);
        contentDeck.add(createNexoraPage(), "nexora");
        moderationHost.setOpaque(false);
        contentDeck.add(moderationHost, "moderation");
        contentDeck.add(profilePanel, "profile");
        profilePanel.setPostCardFactory(this::createPostCard);
        profilePanel.setUserOpenListener(this::openProfile);
        profilePanel.setOpenFeedAction(() -> {
            showCard("feed");
            postTitleField.requestFocusInWindow();
        });
        application.add(contentDeck, BorderLayout.CENTER);
        root.add(application, BorderLayout.CENTER);
        setContentPane(root);
    }

    private JComponent createSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.setBackground(MainTheme.SURFACE);
        sidebar.setPreferredSize(new Dimension(272, 0));
        sidebar.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, MainTheme.BORDER));
        JPanel upper = new JPanel();
        upper.setOpaque(false);
        upper.setLayout(new BoxLayout(upper, BoxLayout.Y_AXIS));
        upper.setBorder(new EmptyBorder(25, 15, 0, 15));
        upper.add(createBrand());
        upper.add(Box.createVerticalStrut(38));
        addMenu(upper, "Bảng tin", MainTheme.IconType.HOME, null, "feed", true);
        messagesMenuButton = addMenu(
                upper, "Tin nhắn", MainTheme.IconType.CHAT,
                null, "messages", false
        );
        addMenu(upper, "Nhóm học tập", MainTheme.IconType.GROUP, null, "groups", false);
        addMenu(upper, "Tài liệu", MainTheme.IconType.DOCUMENT, null, "documents", false);
        nexoraMenuButton = addMenu(upper, "Nexora AI", MainTheme.IconType.SPARKLES, null, "nexora", false);
        addMenu(upper, "Hồ sơ", MainTheme.IconType.USER, null, "profile", false);
        moderationMenuButton = addMenu(upper, "Kiểm duyệt", MainTheme.IconType.FLAG, null, "moderation", false);
        moderationMenuButton.setVisible(false);
        sidebar.add(upper, BorderLayout.NORTH);
        // Ảnh trang trí chỉ chiếm phần còn trống dưới menu để không đè lên mục menu khi cửa sổ thấp.
        sidebar.add(new SidebarDecoration(), BorderLayout.CENTER);
        return sidebar;
    }

    private void confirmLogout() {
        if (logoutListener == null) {
            showError("Chức năng đăng xuất chưa sẵn sàng.");
            return;
        }
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc muốn đăng xuất?",
                "Đăng xuất",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (choice == JOptionPane.YES_OPTION) {
            logoutListener.run();
        }
    }

    private JComponent createBrand() {
        JPanel brand = new JPanel(new BorderLayout(10, 0));
        brand.setOpaque(false);
        brand.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 70)
        );

        JLabel logo = new JLabel();
        logo.setHorizontalAlignment(SwingConstants.CENTER);
        logo.setVerticalAlignment(SwingConstants.CENTER);
        logo.setPreferredSize(new Dimension(62, 58));

        URL logoUrl = MainFrame.class.getResource(
                "/images/logo-final-56.png"
        );

        if (logoUrl != null) {
            logo.setIcon(
                    loadSharpPng(logoUrl, 56)
            );
        } else {
            logo.setIcon(
                    MainTheme.svgIcon(
                            MainTheme.IconType.HOME,
                            44,
                            MainTheme.TEAL
                    )
            );
        }

        JPanel words = new JPanel();
        words.setOpaque(false);
        words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));

        JLabel name = new JLabel(
                "<html>"
                        + "<span style='color:" + ThemeHtml.css(MainTheme.NAVY) + "'>Study</span>"
                        + "<span style='color:" + ThemeHtml.css(MainTheme.TEAL) + "'>Connect</span>"
                        + "</html>"
        );
        name.setFont(MainTheme.font(Font.BOLD, 22));

        JLabel slogan = new JLabel(
                "Kết nối tri thức - Cùng nhau tiến bộ"
        );
        slogan.setFont(MainTheme.font(Font.PLAIN, 10));
        slogan.setForeground(MainTheme.MUTED);

        words.add(Box.createVerticalStrut(8));
        words.add(name);
        words.add(Box.createVerticalStrut(3));
        words.add(slogan);

        brand.add(logo, BorderLayout.WEST);
        brand.add(words, BorderLayout.CENTER);

        return brand;
    }

    private ImageIcon loadHighQualityIcon(
            URL imageUrl,
            int targetWidth,
            int targetHeight
    ) {
        try {
            BufferedImage source = ImageIO.read(imageUrl);

            BufferedImage scaled = new BufferedImage(
                    targetWidth,
                    targetHeight,
                    BufferedImage.TYPE_INT_ARGB
            );

            Graphics2D g2 = scaled.createGraphics();

            g2.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );

            g2.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );

            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            g2.setRenderingHint(
                    RenderingHints.KEY_ALPHA_INTERPOLATION,
                    RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY
            );

            double scale = Math.min(
                    (double) targetWidth / source.getWidth(),
                    (double) targetHeight / source.getHeight()
            );

            int drawWidth = (int) Math.round(
                    source.getWidth() * scale
            );

            int drawHeight = (int) Math.round(
                    source.getHeight() * scale
            );

            int x = (targetWidth - drawWidth) / 2;
            int y = (targetHeight - drawHeight) / 2;

            g2.drawImage(
                    source,
                    x,
                    y,
                    drawWidth,
                    drawHeight,
                    null
            );

            g2.dispose();

            return new ImageIcon(scaled);

        } catch (IOException exception) {
            System.err.println(
                    "Không thể đọc logo: " + exception.getMessage()
            );

            return null;
        }
    }

    private ImageIcon loadSharpPng(
            URL imageUrl,
            int targetSize
    ) {
        try {
            BufferedImage source = ImageIO.read(imageUrl);

            source = cropTransparentArea(source);

            while (source.getWidth() / 2 >= targetSize
                    && source.getHeight() / 2 >= targetSize) {

                source = resizeImage(
                        source,
                        source.getWidth() / 2,
                        source.getHeight() / 2
                );
            }

            BufferedImage result = new BufferedImage(
                    targetSize,
                    targetSize,
                    BufferedImage.TYPE_INT_ARGB
            );

            Graphics2D g2 = result.createGraphics();

            g2.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );

            g2.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );

            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            double scale = Math.min(
                    (double) targetSize / source.getWidth(),
                    (double) targetSize / source.getHeight()
            );

            int drawWidth = (int) Math.round(
                    source.getWidth() * scale
            );

            int drawHeight = (int) Math.round(
                    source.getHeight() * scale
            );

            int x = (targetSize - drawWidth) / 2;
            int y = (targetSize - drawHeight) / 2;

            g2.drawImage(
                    source,
                    x,
                    y,
                    drawWidth,
                    drawHeight,
                    null
            );

            g2.dispose();

            return new ImageIcon(result);

        } catch (IOException exception) {
            System.err.println(
                    "Không thể tải logo: " + exception.getMessage()
            );
            return null;
        }
    }

    private BufferedImage resizeImage(
            BufferedImage source,
            int width,
            int height
    ) {
        BufferedImage result = new BufferedImage(
                width,
                height,
                BufferedImage.TYPE_INT_ARGB
        );

        Graphics2D g2 = result.createGraphics();

        g2.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC
        );

        g2.setRenderingHint(
                RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY
        );

        g2.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON
        );

        g2.drawImage(
                source,
                0,
                0,
                width,
                height,
                null
        );

        g2.dispose();

        return result;
    }

    private BufferedImage cropTransparentArea(
            BufferedImage source
    ) {
        int minX = source.getWidth();
        int minY = source.getHeight();
        int maxX = -1;
        int maxY = -1;

        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int alpha = (source.getRGB(x, y) >>> 24) & 0xFF;

                if (alpha > 10) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }

        if (maxX < minX || maxY < minY) {
            return source;
        }

        return source.getSubimage(
                minX,
                minY,
                maxX - minX + 1,
                maxY - minY + 1
        );
    }

    private SidebarMenuButton addMenu(JPanel parent, String label, MainTheme.IconType icon, String badge, String card, boolean active) {
        SidebarMenuButton button = new SidebarMenuButton(label, icon, badge);
        button.setActive(active);
        button.setAlignmentX(Component.CENTER_ALIGNMENT);
        button.addActionListener(event -> {
            if ("profile".equals(card)) {
                openProfile(CurrentUser.getUserId());
                return;
            }
            if ("nexora".equals(card)) {
                openNexoraSection(nexoraSection);
                return;
            }
            showCard(card);
            if ("messages".equals(card) && messagesPageListener != null) {
                messagesPageListener.run();
            }
            if ("groups".equals(card) && studyGroupsPageListener != null) {
                studyGroupsPageListener.run();
            }
            if ("documents".equals(card) && documentsPageListener != null) {
                documentsPageListener.run();
            }
            if ("moderation".equals(card) && moderationPageListener != null) {
                moderationPageListener.run();
            }
        });
        menuButtons.add(button);
        menuCards.add(card);
        parent.add(button); parent.add(Box.createVerticalStrut(5));
        return button;
    }

    private void showCard(String card) {
        String page = card;
        if ("ai-asian".equals(card) || "learning".equals(card)) {
            page = "nexora";
            selectNexoraSection(card);
        }
        for (int index = 0; index < menuButtons.size(); index++) {
            menuButtons.get(index).setActive(page.equals(menuCards.get(index)));
        }
        contentLayout.show(contentDeck, page);
    }

    private JComponent createNexoraPage() {
        JPanel page = new JPanel(new BorderLayout(0, 6));
        page.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        for (JToggleButton tab : new JToggleButton[]{nexoraChatTab, nexoraLearningTab}) {
            tab.putClientProperty("JButton.buttonType", "tab");
            tab.setFont(MainTheme.font(Font.BOLD, 13));
            tab.setForeground(MainTheme.NAVY);
            tab.setFocusable(true);
            group.add(tab);
            nexoraTabs.add(tab);
        }
        nexoraChatTab.setToolTipText("Hỏi đáp với Nexora, đính kèm tài liệu");
        nexoraLearningTab.setToolTipText("Tóm tắt, trắc nghiệm, thẻ ghi nhớ, gợi ý tài liệu và thống kê học tập");
        nexoraChatTab.addActionListener(event -> openNexoraSection("ai-asian"));
        nexoraLearningTab.addActionListener(event -> openNexoraSection("learning"));
        nexoraChatTab.setSelected(true);
        nexoraTabs.setOpaque(false);
        nexoraTabs.setBorder(new EmptyBorder(6, 18, 0, 18));
        // Chỉ có một mục thì không cần thanh chọn; mục Học tập hiện khi Server bật tính năng.
        nexoraLearningTab.setVisible(false);
        nexoraTabs.setVisible(false);
        nexoraDeck.setOpaque(false);
        nexoraDeck.add(nexoraPanel, "ai-asian");
        nexoraDeck.add(learningHost, "learning");
        page.add(nexoraTabs, BorderLayout.NORTH);
        page.add(nexoraDeck, BorderLayout.CENTER);
        return page;
    }

    private void selectNexoraSection(String section) {
        String target = "learning".equals(section) && nexoraLearningTab.isVisible() ? "learning" : "ai-asian";
        nexoraSection = target;
        nexoraLayout.show(nexoraDeck, target);
        ("learning".equals(target) ? nexoraLearningTab : nexoraChatTab).setSelected(true);
    }

    /** Người dùng mở một mục của Nexora AI: hiện trang và tải lại dữ liệu của mục đó. */
    private void openNexoraSection(String section) {
        showCard(section);
        if ("learning".equals(nexoraSection)) {
            if (learningPageListener != null) learningPageListener.run();
        } else if (nexoraPageListener != null) {
            nexoraPageListener.run();
        }
    }

    private JComponent createTopBar() {
        JPanel top = new JPanel(new BorderLayout(20, 0));
        top.setBackground(MainTheme.SURFACE_ALT);
        top.setBorder(new EmptyBorder(12, 24, 11, 22));
        top.setPreferredSize(new Dimension(0, 66));
        configureUserSearch();
        top.add(searchField, BorderLayout.CENTER);

        notificationPopup.setLayout(new BorderLayout());
        notificationPopup.add(notificationPanel, BorderLayout.CENTER);
        notificationPanel.setUnreadCountListener(notificationButton::setUnreadCount);
        notificationButton.addActionListener(event -> toggleNotifications());

        JButton logoutButton = MainTheme.textButton("Đăng xuất", false);
        logoutButton.setFont(MainTheme.font(Font.BOLD, 13));
        logoutButton.setForeground(MainTheme.DANGER);
        logoutButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                new EmptyBorder(8, 14, 8, 14)
        ));
        logoutButton.setToolTipText("Đăng xuất khỏi tài khoản");
        logoutButton.addActionListener(event -> confirmLogout());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        actions.add(createThemeButton());
        actions.add(notificationButton);
        actions.add(logoutButton);
        top.add(actions, BorderLayout.EAST);
        return top;
    }

    /** Nút đổi chế độ Sáng/Tối (spec §36); lựa chọn được lưu cho lần mở sau. */
    private JButton createThemeButton() {
        JButton button = MainTheme.iconButton(MainTheme.IconType.MOON, 20, MainTheme.NAVY, null);
        updateThemeButton(button);
        button.addActionListener(event -> {
            ThemeManager.toggle();
            updateThemeButton(button);
        });
        ThemeManager.track(notificationPopup);
        ThemeManager.track(searchPopupContent);
        return button;
    }

    private static void updateThemeButton(JButton button) {
        boolean dark = DesignTokens.mode() == DesignTokens.Mode.DARK;
        button.setIcon(MainTheme.svgIcon(dark ? MainTheme.IconType.SUN : MainTheme.IconType.MOON, 20, MainTheme.NAVY));
        String text = dark ? "Chuyển sang giao diện Sáng" : "Chuyển sang giao diện Tối";
        button.setToolTipText(text);
        button.getAccessibleContext().setAccessibleName(text);
    }

    private void toggleNotifications() {
        if (notificationPopup.isVisible()) {
            notificationPopup.setVisible(false);
            return;
        }
        notificationPanel.showLoading();
        notificationPopup.show(
                notificationButton,
                notificationButton.getWidth() - notificationPanel.getPreferredSize().width,
                notificationButton.getHeight() + 6
        );
        if (notificationsOpenListener != null) {
            notificationsOpenListener.run();
        }
    }

    public NotificationPanel getNotificationPanel() {
        return notificationPanel;
    }

    public void hideNotifications() {
        runOnEdt(() -> notificationPopup.setVisible(false));
    }

    
    public void setNotificationsOpenListener(Runnable listener) {
        this.notificationsOpenListener = listener;
    }


    private void configureUserSearch() {
        searchTimer.setRepeats(false);
        searchField.setToolTipText("Nhập tên rồi nhấn Enter để tìm người dùng");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
        searchField.addActionListener(event -> {
            searchTimer.stop();
            fireUserSearch();
        });
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hide-search");
        searchField.getActionMap().put("hide-search", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                hideSearchPopup();
            }
        });

        searchResults.setOpaque(true);
        searchResults.setBackground(MainTheme.SURFACE);
        searchResults.setBorder(new EmptyBorder(6, 8, 6, 8));
        JScrollPane scroll = MainTheme.scrollPane(searchResults);
        scroll.setBorder(null);
        scroll.getViewport().setOpaque(true);
        scroll.getViewport().setBackground(MainTheme.SURFACE);
        searchPopupContent.setBackground(MainTheme.SURFACE);
        searchPopupContent.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER, 1, true));
        searchPopupContent.add(scroll, BorderLayout.CENTER);

        AWTEventListener outsideClick = event -> {
            if (searchPopup == null || event.getID() != MouseEvent.MOUSE_PRESSED
                    || !(event.getSource() instanceof Component source)) {
                return;
            }
            if (!SwingUtilities.isDescendingFrom(source, searchPopupContent)
                    && !SwingUtilities.isDescendingFrom(source, searchField)) {
                hideSearchPopup();
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(outsideClick, AWTEvent.MOUSE_EVENT_MASK);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                hideSearchPopup();
                Toolkit.getDefaultToolkit().removeAWTEventListener(outsideClick);
            }

            @Override
            public void windowIconified(WindowEvent event) {
                hideSearchPopup();
            }
        });
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent event) {
                hideSearchPopup();
            }

            @Override
            public void componentResized(ComponentEvent event) {
                hideSearchPopup();
            }
        });
    }

    private void hideSearchPopup() {
        if (searchPopup != null) {
            searchPopup.hide();
            searchPopup = null;
        }
    }

    private void fireUserSearch() {
        String query = searchField.getText().trim();
        if (query.isEmpty()) {
            pendingSearchQuery = null;
            hideSearchPopup();
            return;
        }
        if (query.length() > 100) {
            showSearchMessage("Từ khóa tìm kiếm quá dài.", true);
            return;
        }
        pendingSearchQuery = query;
        showSearchMessage("Đang tìm người dùng...", false);
        if (userSearchListener != null) {
            userSearchListener.accept(query);
        }
    }

    
    public void showUserSearchResults(String query, List<UserDTO> users) {
        runOnEdt(() -> {
            if (query == null || !query.equals(pendingSearchQuery)) {
                return;
            }
            searchResults.removeAll();
            if (users == null || users.isEmpty()) {
                searchResults.add(searchMessageLabel(
                        "Không tìm thấy người dùng phù hợp với “" + query + "”.", false));
            } else {
                for (UserDTO user : users) {
                    if (user == null) continue;
                    searchResults.add(new OnlineUserItem(user, user.isOnline(), () -> {
                        hideSearchPopup();
                        openProfile(user.getId());
                    }));
                    searchResults.add(Box.createVerticalStrut(4));
                }
            }
            showSearchPopup();
        });
    }

    public void showUserSearchError(String query, String message) {
        runOnEdt(() -> {
            if (query != null && query.equals(pendingSearchQuery)) {
                showSearchMessage(normalizeMessage(message, "Không thể tìm kiếm người dùng."), true);
            }
        });
    }

    private void showSearchMessage(String message, boolean error) {
        searchResults.removeAll();
        searchResults.add(searchMessageLabel(message, error));
        showSearchPopup();
    }

    private JLabel searchMessageLabel(String message, boolean error) {
        JLabel label = new JLabel(message);
        label.setFont(MainTheme.font(Font.PLAIN, 13));
        label.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        label.setBorder(new EmptyBorder(10, 8, 10, 8));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private void showSearchPopup() {
        hideSearchPopup();
        if (!searchField.isShowing()) {
            return;
        }
        int height = Math.min(380, searchResults.getPreferredSize().height + 4);
        int width = Math.max(320, Math.min(560, searchField.getWidth()));
        searchPopupContent.setPreferredSize(new Dimension(width, Math.max(48, height)));
        Point location = searchField.getLocationOnScreen();
        searchPopup = PopupFactory.getSharedInstance().getPopup(
                searchField,
                searchPopupContent,
                location.x,
                location.y + searchField.getHeight() + 4
        );
        searchPopup.show();
    }

    private JComponent createFeedPage() {
        JPanel page = new JPanel(new BorderLayout(18, 0));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(7, 22, 14, 12));
        JScrollPane feedScroll = MainTheme.scrollPane(createFeedContent());
        feedScroll.getViewport().setBackground(MainTheme.BACKGROUND);
        page.add(feedScroll, BorderLayout.CENTER);
        JScrollPane sidebarScroll = MainTheme.scrollPane(createRightColumn());
        sidebarScroll.setPreferredSize(new Dimension(350, 0));
        sidebarScroll.getViewport().setBackground(MainTheme.BACKGROUND);
        page.add(sidebarScroll, BorderLayout.EAST);
        return page;
    }

    private JComponent createFeedContent() {
        MainTheme.VerticalPanel feedPanel =
                new MainTheme.VerticalPanel();

        feedPanel.setOpaque(false);
        feedPanel.setBorder(new EmptyBorder(12, 8, 24, 10));

        addFeedComponent(feedPanel, createGreeting());
        addFeedSpacing(feedPanel, 16);

        addFeedComponent(feedPanel, createComposer());
        addFeedSpacing(feedPanel, 16);

        addFeedComponent(feedPanel, createCategories());
        addFeedSpacing(feedPanel, 14);

        postsContainer.setOpaque(false);
        postsContainer.setAlignmentX(Component.LEFT_ALIGNMENT);
        postsContainer.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE)
        );

        configurePostsStatusLabel();
        postsContainer.add(postsStatusLabel);

        addFeedComponent(feedPanel, postsContainer);
        addFeedSpacing(feedPanel, 20);

        return feedPanel;
    }

    private void addFeedComponent(
            MainTheme.VerticalPanel feedPanel,
            JComponent component
    ) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);

        Dimension maximumSize = component.getMaximumSize();

        int maximumHeight = maximumSize != null
                ? maximumSize.height
                : Integer.MAX_VALUE;

        component.setMaximumSize(
                new Dimension(
                        Integer.MAX_VALUE,
                        maximumHeight
                )
        );

        feedPanel.add(component);
    }

    private void addFeedSpacing(
            MainTheme.VerticalPanel feedPanel,
            int height
    ) {
        feedPanel.add(
                Box.createRigidArea(
                        new Dimension(0, height)
                )
        );
    }

    private JComponent createGreeting() {
        JPanel greeting = new JPanel(new BorderLayout(16, 0));
        greeting.setOpaque(false);
        greeting.setMaximumSize(new Dimension(Integer.MAX_VALUE, 82));
        greeting.setAlignmentX(Component.LEFT_ALIGNMENT);
        greeting.add(new JLabel(new SunIcon(58)), BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setOpaque(false); text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        greetingTitle.setText("Chào " + greetingPeriod() + ", " + displayName + "!");
        greetingTitle.setFont(MainTheme.font(Font.BOLD, 25)); greetingTitle.setForeground(MainTheme.NAVY);
        JLabel subtitle = new JLabel("Hôm nay cũng là một ngày tuyệt vời để học hỏi và kết nối!");
        subtitle.setFont(MainTheme.font(Font.PLAIN, 14)); subtitle.setForeground(MainTheme.MUTED);
        text.add(Box.createVerticalStrut(7)); text.add(greetingTitle); text.add(Box.createVerticalStrut(5)); text.add(subtitle);
        greeting.add(text, BorderLayout.CENTER);
        return greeting;
    }

    private JComponent createComposer() {
        MainTheme.RoundedPanel composer =
                new MainTheme.RoundedPanel(18);

        composer.setLayout(new BorderLayout(13, 10));
        composer.setBorder(new EmptyBorder(14, 16, 14, 18));
        composer.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 420)
        );
        composer.setAlignmentX(Component.LEFT_ALIGNMENT);

        AvatarView avatar = createCurrentUserAvatar(48);

        JPanel avatarWrapper = new JPanel(
                new FlowLayout(
                        FlowLayout.CENTER,
                        0,
                        0
                )
        );

        avatarWrapper.setOpaque(false);

        Dimension avatarWrapperSize =
                new Dimension(58, 58);

        avatarWrapper.setPreferredSize(
                avatarWrapperSize
        );

        avatarWrapper.setMinimumSize(
                avatarWrapperSize
        );

        avatarWrapper.setMaximumSize(
                avatarWrapperSize
        );

        avatarWrapper.add(avatar);

        postTitleField.setFont(MainTheme.font(Font.BOLD, 14));
        postTitleField.setForeground(MainTheme.TEXT);
        postTitleField.setBackground(MainTheme.SURFACE);
        postTitleField.setCaretColor(MainTheme.TEAL);
        postTitleField.setPreferredSize(new Dimension(100, 42));
        postTitleField.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 42)
        );
        postTitleField.putClientProperty(
                "JTextField.placeholderText",
                "Tiêu đề bài viết (tối đa 200 ký tự)"
        );
        postTitleField.putClientProperty(
                "FlatLaf.style",
                """
                arc: 14;
                borderWidth: 1;
                focusWidth: 1;
                innerFocusWidth: 0;
                margin: 0,12,0,12;
                """
        );

        postContentArea.setFont(MainTheme.font(Font.PLAIN, 14));
        postContentArea.setForeground(MainTheme.TEXT);
        postContentArea.setBackground(MainTheme.SURFACE);
        postContentArea.setCaretColor(MainTheme.TEAL);
        postContentArea.setLineWrap(true);
        postContentArea.setWrapStyleWord(true);
        postContentArea.setRows(3);
        postContentArea.setMargin(new Insets(9, 11, 9, 11));
        postContentArea.putClientProperty(
                "JTextArea.placeholderText",
                "Nội dung bạn muốn chia sẻ..."
        );

        JScrollPane contentScroll = new JScrollPane(postContentArea);
        contentScroll.setPreferredSize(new Dimension(100, 82));
        contentScroll.setMinimumSize(new Dimension(100, 72));
        contentScroll.setBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER, 1, true)
        );
        contentScroll.getViewport().setBackground(MainTheme.SURFACE);
        contentScroll.setHorizontalScrollBarPolicy(
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );
        contentScroll.putClientProperty(
                "JScrollPane.smoothScrolling",
                true
        );

        JPanel fields = new JPanel();
        fields.setOpaque(false);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.add(postTitleField);
        fields.add(Box.createVerticalStrut(8));
        fields.add(contentScroll);

        attachmentPreviewPanel.setOpaque(false);
        attachmentPreviewPanel.setLayout(
                new BoxLayout(
                        attachmentPreviewPanel,
                        BoxLayout.Y_AXIS
                )
        );
        attachmentPreviewPanel.setVisible(false);

        fields.add(Box.createVerticalStrut(8));
        fields.add(attachmentPreviewPanel);

        postTitleField.addActionListener(
                event -> postContentArea.requestFocusInWindow()
        );

        JPanel inputRow = new JPanel(
                new BorderLayout(12, 0)
        );

        inputRow.setOpaque(false);

        inputRow.add(
                avatarWrapper,
                BorderLayout.WEST
        );

        inputRow.add(
                fields,
                BorderLayout.CENTER
        );

        composer.add(inputRow, BorderLayout.CENTER);

        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);

        JPanel types = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 12, 0)
        );
        types.setOpaque(false);

        selectImageButton.addActionListener(
                event -> chooseAttachments(true)
        );

        selectDocumentButton.addActionListener(
                event -> chooseAttachments(false)
        );

        types.add(selectImageButton);
        types.add(selectDocumentButton);

        actions.add(types, BorderLayout.CENTER);

        createPostButton.setIcon(
                MainTheme.svgIcon(
                        MainTheme.IconType.SEND,
                        20,
                        MainTheme.ON_PRIMARY
                )
        );

        createPostButton.setIconTextGap(8);

        actions.add(createPostButton, BorderLayout.EAST);
        composer.add(actions, BorderLayout.SOUTH);

        return composer;
    }

    private void chooseAttachments(boolean imagesOnly) {
        JFileChooser chooser = new JFileChooser();

        chooser.setMultiSelectionEnabled(true);
        chooser.setAcceptAllFileFilterUsed(false);

        if (imagesOnly) {
            chooser.setDialogTitle("Chọn hình ảnh");
            chooser.setFileFilter(
                    new FileNameExtensionFilter(
                            "Hình ảnh (*.png, *.jpg, *.jpeg, *.gif, *.webp)",
                            "png",
                            "jpg",
                            "jpeg",
                            "gif",
                            "webp"
                    )
            );
        } else {
            chooser.setDialogTitle("Chọn tài liệu");
            chooser.setFileFilter(
                    new FileNameExtensionFilter(
                            "Tài liệu",
                            "pdf",
                            "doc",
                            "docx",
                            "xls",
                            "xlsx",
                            "ppt",
                            "pptx",
                            "txt"
                    )
            );
        }

        if (chooser.showOpenDialog(this)
                != JFileChooser.APPROVE_OPTION) {
            return;
        }

        for (File file : chooser.getSelectedFiles()) {
            if (selectedAttachments.size()
                    >= MAX_ATTACHMENTS) {
                showError(
                        "Mỗi bài viết chỉ được đính kèm tối đa "
                                + MAX_ATTACHMENTS
                                + " tệp."
                );
                break;
            }

            if (!selectedAttachments.contains(file)) {
                selectedAttachments.add(file);
            }
        }

        refreshAttachmentPreview();
    }

    private void refreshAttachmentPreview() {
        attachmentPreviewPanel.removeAll();
        uploadProgressBars.clear();
        uploadNameLabels.clear();

        for (File file :
                new ArrayList<>(selectedAttachments)) {

            JPanel row = new JPanel(
                    new BorderLayout(8, 0)
            );
            row.setOpaque(false);
            row.setBorder(
                    new EmptyBorder(4, 8, 4, 8)
            );

            JLabel nameLabel = new JLabel(
                    attachmentText(file)
            );

            nameLabel.setFont(
                    MainTheme.font(Font.PLAIN, 12)
            );
            nameLabel.setForeground(MainTheme.TEXT);

            JProgressBar progressBar = new JProgressBar(0, 100);
            progressBar.setPreferredSize(new Dimension(140, 8));
            progressBar.setForeground(MainTheme.TEAL);
            progressBar.setVisible(false);

            JButton removeButton = new JButton("×");
            removeButton.setToolTipText("Xóa tệp");
            removeButton.setContentAreaFilled(false);
            removeButton.setFocusPainted(false);
            removeButton.setBorder(
                    new EmptyBorder(2, 8, 2, 8)
            );
            removeButton.setEnabled(createPostButton.isEnabled());

            removeButton.addActionListener(event -> {
                selectedAttachments.remove(file);
                refreshAttachmentPreview();
            });

            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            east.setOpaque(false);
            east.add(progressBar);
            east.add(removeButton);

            row.add(nameLabel, BorderLayout.CENTER);
            row.add(east, BorderLayout.EAST);

            uploadProgressBars.put(file, progressBar);
            uploadNameLabels.put(file, nameLabel);
            attachmentPreviewPanel.add(row);
        }

        attachmentPreviewPanel.setVisible(
                !selectedAttachments.isEmpty()
        );

        attachmentPreviewPanel.revalidate();
        attachmentPreviewPanel.repaint();
    }

    private String attachmentText(File file) {
        return file.getName()
                + "  •  "
                + PostCard.formatAttachmentSize(file.length());
    }

    
    public void setAttachmentUploadProgress(File file, int percent) {
        runOnEdt(() -> {
            JProgressBar bar = uploadProgressBars.get(file);
            JLabel label = uploadNameLabels.get(file);
            if (bar == null || label == null) {
                return;
            }
            int value = Math.max(0, Math.min(100, percent));
            bar.setVisible(true);
            bar.setValue(value);
            label.setText(attachmentText(file)
                    + (value >= 100 ? "  •  Đã tải lên" : "  •  Đang tải lên " + value + "%"));
        });
    }

    
    public void resetAttachmentUploadProgress() {
        runOnEdt(this::refreshAttachmentPreview);
    }

    public List<File> getSelectedAttachments() {
        return new ArrayList<>(selectedAttachments);
    }

    private JButton composerAction(MainTheme.IconType icon, String text, Color color) {
        JButton button = new JButton(text, MainTheme.svgIcon(icon, 21, color));
        button.setFont(MainTheme.font(Font.PLAIN, 13)); button.setForeground(MainTheme.TEXT);
        button.setBorder(new EmptyBorder(7, 7, 7, 7)); button.setContentAreaFilled(false);
        button.setFocusPainted(false); button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    private JComponent createCategories() {
        JPanel categories = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        categories.setOpaque(false); categories.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        categories.setAlignmentX(Component.LEFT_ALIGNMENT);
        List<CategoryChip> chips = new ArrayList<>();
        for (String name : List.of("Tất cả", "Lập trình", "AI", "Toán", "Tiếng Nhật")) {
            CategoryChip chip = new CategoryChip(name);
            chip.addActionListener(event -> {
                for (CategoryChip item : chips) {
                    item.setActive(item == chip);
                }

                selectedSubject = "Tất cả".equalsIgnoreCase(name)
                        ? null
                        : name;

                notifyCategorySelected(selectedSubject);
            });
            chips.add(chip); categories.add(chip);
        }
        chips.get(0).setActive(true);
        return categories;
    }

    private JComponent createRightColumn() {
        MainTheme.VerticalPanel right = new MainTheme.VerticalPanel();
        right.setBorder(new EmptyBorder(0, 0, 15, 4));
        right.add(createProfileCard()); right.add(Box.createVerticalStrut(12));
        right.add(createOnlineCard());
        return right;
    }

    public void setMessagesPanel(MessagesPanel panel) {
        if (panel == null) {
            throw new IllegalArgumentException("MessagesPanel không được null");
        }
        runOnEdt(() -> {
            messagesHost.removeAll();
            messagesHost.add(panel, BorderLayout.CENTER);
            messagesHost.revalidate();
            messagesHost.repaint();
        });
    }

    public void setMessagesPageListener(Runnable listener) {
        this.messagesPageListener = listener;
    }


    public void showMessagesPage() {
        runOnEdt(() -> {
            showCard("messages");
            if (messagesPageListener != null) messagesPageListener.run();
        });
    }

    public void setStudyGroupsPanel(JComponent panel) {
        if (panel == null) throw new IllegalArgumentException("Panel nhóm học tập không được null");
        runOnEdt(() -> {
            studyGroupsHost.removeAll();
            studyGroupsHost.add(panel, BorderLayout.CENTER);
            studyGroupsHost.revalidate();
            studyGroupsHost.repaint();
        });
    }

    public void setStudyGroupsPageListener(Runnable listener) {
        this.studyGroupsPageListener = listener;
    }

    public void setDocumentsPanel(JComponent panel) {
        if (panel == null) throw new IllegalArgumentException("Panel tài liệu không được null");
        runOnEdt(() -> {
            documentsHost.removeAll();
            documentsHost.add(panel, BorderLayout.CENTER);
            documentsHost.revalidate();
            documentsHost.repaint();
        });
    }

    public void setDocumentsPageListener(Runnable listener) {
        this.documentsPageListener = listener;
    }

    /** Gọi mỗi khi mở trang Nexora AI (tải lại lịch sử hội thoại từ Server). */
    public void setNexoraPageListener(Runnable listener) {
        this.nexoraPageListener = listener;
    }

    public AiAsianPanel getNexoraPanel() {
        return nexoraPanel;
    }

    public void setModerationPanel(JComponent panel) {
        if (panel == null) throw new IllegalArgumentException("Panel kiểm duyệt không được null");
        runOnEdt(() -> {
            moderationHost.removeAll();
            moderationHost.add(panel, BorderLayout.CENTER);
            moderationHost.revalidate();
            moderationHost.repaint();
        });
    }

    public void setLearningPage(com.studyconnect.client.view.learning.LearningPage page) {
        if (page == null) throw new IllegalArgumentException("Trang học tập không được null");
        runOnEdt(() -> {
            learningPage = page;
            learningHost.removeAll();
            learningHost.add(page, BorderLayout.CENTER);
            learningHost.revalidate();
            learningHost.repaint();
        });
    }

    public void setLearningPageListener(Runnable listener) {
        this.learningPageListener = listener;
    }

    /** Mục "Học tập" trong Nexora AI chỉ hiện khi Server hỗ trợ; Server tắt tính năng khi đang mở thì về Trò chuyện. */
    public void setLearningMenuVisible(boolean visible) {
        runOnEdt(() -> {
            nexoraLearningTab.setVisible(visible);
            nexoraTabs.setVisible(visible);
            if (!visible && "learning".equals(nexoraSection)) selectNexoraSection("ai-asian");
            nexoraTabs.revalidate();
        });
    }

    public boolean isLearningMenuVisible() {
        return nexoraLearningTab.isVisible();
    }

    /** Mở trang Học tập và hộp thoại tạo nội dung với nguồn chọn sẵn (tài liệu thư viện, cuộc trò chuyện Nexora). */
    public void openLearning(String kind, com.studyconnect.common.dto.LearningSourceDTO source) {
        runOnEdt(() -> {
            if (learningPage == null || !isLearningMenuVisible()) return;
            showCard("learning");
            if (learningPageListener != null) learningPageListener.run();
            learningPage.openGenerator(kind, source);
        });
    }

    public void setModerationPageListener(Runnable listener) {
        this.moderationPageListener = listener;
    }

    /** Menu "Kiểm duyệt" chỉ hiện với người có quyền; mất quyền khi đang mở thì quay về Bảng tin. */
    public void setModerationMenuVisible(boolean visible) {
        runOnEdt(() -> {
            if (moderationMenuButton == null) return;
            if (!visible && moderationMenuButton.isActive()) showCard("feed");
            moderationMenuButton.setVisible(visible);
            moderationMenuButton.getParent().revalidate();
        });
    }

    public boolean isModerationMenuVisible() {
        return moderationMenuButton != null && moderationMenuButton.isVisible();
    }

    public void setModerationQueueCount(long count) {
        runOnEdt(() -> {
            if (moderationMenuButton != null) {
                moderationMenuButton.setBadge(count <= 0 ? null : String.valueOf(Math.min(count, 99)));
            }
        });
    }

    private JComponent createRestrictionBanner() {
        restrictionBanner.setBackground(MainTheme.DANGER_SOFT);
        restrictionBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, MainTheme.DANGER),
                new EmptyBorder(9, 24, 9, 22)));
        restrictionBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        restrictionText.setFont(MainTheme.font(Font.PLAIN, 13));
        restrictionText.setForeground(MainTheme.DANGER);
        restrictionText.setIcon(MainTheme.svgIcon(MainTheme.IconType.FLAG, 16, MainTheme.DANGER));
        restrictionText.setIconTextGap(8);
        restrictionBanner.add(restrictionText, BorderLayout.CENTER);
        restrictionBanner.setVisible(false);
        restrictionTimer.setRepeats(true);
        return restrictionBanner;
    }

    /** Hiện các hạn chế quyền đang hiệu lực (kèm lý do, thời gian còn lại); tự ẩn khi hết hạn. */
    public void refreshRestrictionBanner() {
        runOnEdt(() -> {
            long now = System.currentTimeMillis();
            List<RestrictionDTO> active = CurrentUser.activeRestrictions();
            if (active.isEmpty()) {
                restrictionBanner.setVisible(false);
                restrictionTimer.stop();
                return;
            }
            StringBuilder html = new StringBuilder("<html>");
            for (int index = 0; index < active.size(); index++) {
                if (index > 0) html.append("<br>");
                html.append(escapeHtml(active.get(index).message(now)));
            }
            restrictionText.setText(html.append("</html>").toString());
            restrictionBanner.setVisible(true);
            if (!restrictionTimer.isRunning()) restrictionTimer.start();
            restrictionBanner.revalidate();
        });
    }

    private static String escapeHtml(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public void setMessageUnreadCount(int count) {
        runOnEdt(() -> {
            if (messagesMenuButton != null) {
                messagesMenuButton.setBadge(
                        count <= 0 ? null : String.valueOf(Math.min(count, 99))
                );
            }
        });
    }

    private AvatarView createCurrentUserAvatar(int size) {
        UserDTO user = CurrentUser.getUser();
        AvatarView avatar = new AvatarView(displayName, size);
        avatar.setOnline(user != null && user.isOnline());
        avatar.setAvatar(
                user == null ? 0L : user.getId(),
                user == null ? null : user.getAvatarUrl()
        );
        return avatar;
    }

    private JComponent createProfileCard() {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setLayout(new BorderLayout(12, 8)); card.setBorder(new EmptyBorder(16, 18, 14, 18));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 155)); card.setFill(MainTheme.SURFACE_ALT);
        AvatarView avatar = createCurrentUserAvatar(72);
        JPanel identity = new JPanel(); identity.setOpaque(false); identity.setLayout(new BoxLayout(identity, BoxLayout.Y_AXIS));
        profileCardName.setFont(MainTheme.font(Font.BOLD, 18)); profileCardName.setForeground(MainTheme.NAVY);
        profileCardAccount.setFont(MainTheme.font(Font.PLAIN, 13)); profileCardAccount.setForeground(MainTheme.MUTED);
        updateProfileCardText();
        JLabel online = new JLabel("●  Trực tuyến"); online.setFont(MainTheme.font(Font.BOLD, 12)); online.setForeground(MainTheme.SUCCESS);
        identity.add(profileCardName); identity.add(Box.createVerticalStrut(4)); identity.add(profileCardAccount); identity.add(Box.createVerticalStrut(3)); identity.add(online);
        card.add(avatar, BorderLayout.WEST); card.add(identity, BorderLayout.CENTER);
        JButton open = new JButton("Trang cá nhân", MainTheme.svgIcon(MainTheme.IconType.USER, 16, MainTheme.NAVY));
        open.setFont(MainTheme.font(Font.PLAIN, 12)); open.setFocusPainted(false); open.setBackground(MainTheme.SURFACE);
        open.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(MainTheme.BORDER), new EmptyBorder(6, 10, 6, 10)));
        open.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        open.addActionListener(event -> openProfile(CurrentUser.getUserId()));
        card.add(open, BorderLayout.SOUTH);
        return card;
    }

    private void updateProfileCardText() {
        UserDTO user = CurrentUser.getUser();
        profileCardName.setText(displayName);
        profileCardAccount.setText(user == null || user.getUsername() == null
                ? ""
                : "@" + user.getUsername());
    }

    private JComponent createOnlineCard() {
        MainTheme.RoundedPanel card =
                sectionCard(
                        "Đang trực tuyến"
                );

        onlineUsersPanel.setOpaque(false);
        onlineUsersPanel.setLayout(
                new BoxLayout(
                        onlineUsersPanel,
                        BoxLayout.Y_AXIS
                )
        );

        JLabel loadingLabel =
                new JLabel("Đang tải...");

        loadingLabel.setFont(
                MainTheme.font(
                        Font.PLAIN,
                        12
                )
        );

        loadingLabel.setForeground(
                MainTheme.MUTED
        );

        onlineUsersPanel.add(loadingLabel);

        card.add(
                onlineUsersPanel,
                BorderLayout.CENTER
        );

        return card;
    }

    public void displayOnlineUsers(
            List<UserDTO> users
    ) {
        List<UserDTO> safeUsers =
                users == null
                        ? Collections.emptyList()
                        : new ArrayList<>(users);

        runOnEdt(() -> {
            onlineUsersPanel.removeAll();

            UserDTO currentUser =
                    CurrentUser.getUser();

            safeUsers.removeIf(user ->
                    user == null
                            || (currentUser != null
                            && user.getId()
                            == currentUser.getId())
            );

            if (safeUsers.isEmpty()) {
                JLabel emptyLabel =
                        new JLabel(
                                "Chưa có người dùng khác online"
                        );

                emptyLabel.setFont(
                        MainTheme.font(
                                Font.PLAIN,
                                12
                        )
                );

                emptyLabel.setForeground(
                        MainTheme.MUTED
                );

                emptyLabel.setBorder(
                        new EmptyBorder(
                                12,
                                0,
                                12,
                                0
                        )
                );

                onlineUsersPanel.add(emptyLabel);

            } else {
                for (int index = 0;
                     index < safeUsers.size();
                     index++) {

                    UserDTO user = safeUsers.get(index);
                    onlineUsersPanel.add(
                            new OnlineUserItem(
                                    user,
                                    true,
                                    () -> openProfile(user.getId())
                            )
                    );

                    if (index
                            < safeUsers.size() - 1) {
                        onlineUsersPanel.add(
                                Box.createVerticalStrut(7)
                        );
                    }
                }
            }

            onlineUsersPanel.revalidate();
            onlineUsersPanel.repaint();
        });
    }

    public void showOnlineUsersError(String message) {
        runOnEdt(() -> {
            onlineUsersPanel.removeAll();
            JLabel label = new JLabel(normalizeMessage(message, "Không thể tải danh sách online."));
            label.setFont(MainTheme.font(Font.PLAIN, 12));
            label.setForeground(MainTheme.DANGER);
            label.setBorder(new EmptyBorder(12, 0, 12, 0));
            onlineUsersPanel.add(label);
            onlineUsersPanel.revalidate();
            onlineUsersPanel.repaint();
        });
    }

    private MainTheme.RoundedPanel sectionCard(String title) {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setLayout(new BorderLayout(0, 10)); card.setBorder(new EmptyBorder(13, 17, 15, 17));
        JPanel header = new JPanel(new BorderLayout()); header.setOpaque(false);
        JLabel heading = new JLabel(title); heading.setFont(MainTheme.font(Font.BOLD, 17)); heading.setForeground(MainTheme.NAVY);
        header.add(heading, BorderLayout.WEST); card.add(header, BorderLayout.NORTH);
        return card;
    }

    private JComponent createPlaceholder(String title, String description, MainTheme.IconType icon) {
        JPanel page = new JPanel(new GridBagLayout()); page.setOpaque(false);
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(22);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS)); card.setBorder(new EmptyBorder(38, 70, 38, 70));
        JLabel symbol = new JLabel(MainTheme.svgIcon(icon, 52, MainTheme.TEAL)); symbol.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel heading = new JLabel(title); heading.setFont(MainTheme.font(Font.BOLD, 24)); heading.setForeground(MainTheme.NAVY); heading.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel detail = new JLabel(description); detail.setFont(MainTheme.font(Font.PLAIN, 14)); detail.setForeground(MainTheme.MUTED); detail.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(symbol); card.add(Box.createVerticalStrut(18)); card.add(heading); card.add(Box.createVerticalStrut(8)); card.add(detail);
        page.add(card); return page;
    }

    private String greetingPeriod() {
        int hour = LocalTime.now().getHour();
        if (hour < 11) return "buổi sáng";
        if (hour < 14) return "buổi trưa";
        if (hour < 18) return "buổi chiều";
        return "buổi tối";
    }

    private static String resolveDisplayName() {
        UserDTO user = CurrentUser.getUser();
        if (user == null) return "Bạn";
        if (user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        if (user.getUsername() != null && !user.getUsername().isBlank()) return user.getUsername().trim();
        return "Bạn";
    }


    public ProfilePanel getProfilePanel() {
        return profilePanel;
    }

    
    public void openProfile(long userId) {
        runOnEdt(() -> {
            hideNotifications();
            showCard("profile");
            long target = userId > 0 ? userId : CurrentUser.getUserId();
            if (profileOpenListener != null && target > 0) {
                profileOpenListener.accept(target);
            }
        });
    }

    
    public void setProfileOpenListener(LongConsumer listener) {
        this.profileOpenListener = listener;
    }

    public boolean isProfilePageVisible() {
        return profilePanel.isShowing();
    }

    
    public void refreshCurrentUser() {
        runOnEdt(() -> {
            UserDTO user = CurrentUser.getUser();
            displayName = resolveDisplayName();
            greetingTitle.setText("Chào " + greetingPeriod() + ", " + displayName + "!");
            updateProfileCardText();
            if (user == null) {
                return;
            }
            AvatarView.refreshUser(user.getId(), user.getAvatarUrl());
            for (PostCard card : feedCards.values()) {
                if (card.getAuthorId() == user.getId()) {
                    card.setAuthor(displayName, user.getAvatarUrl());
                }
            }
            profilePanel.updateCurrentUser(user);
        });
    }

    
    public void refreshPostPermissions() {
        runOnEdt(() -> {
            feedCards.values().forEach(PostCard::refreshPermissions);
            profilePanel.refreshPostPermissions();
        });
    }

    public void setLogoutListener(Runnable listener) {
        this.logoutListener = listener;
    }

    public void setUserSearchListener(Consumer<String> listener) {
        this.userSearchListener = listener;
    }

    public void setEditPostListener(Consumer<PostDTO> listener) {
        this.editPostListener = listener;
    }

    public void setDeletePostListener(Consumer<PostDTO> listener) {
        this.deletePostListener = listener;
    }

    
    public void openPostComments(PostDTO post) {
        runOnEdt(() -> {
            if (post != null && commentListener != null) {
                commentListener.accept(post);
            }
        });
    }


    public void addOrUpdatePost(PostDTO post) {
        if (post == null || post.getId() <= 0) return;

        runOnEdt(() -> {
            profilePanel.addOrUpdatePost(post);

            PostDTO existing = feed.get(post.getId());
            if (!isPostVisibleInSelectedSubject(post)) {
                if (existing != null) {
                    removeFromFeed(post.getId());
                }
                return;
            }

            PostDTO merged = PostFeed.mergeUpdate(existing, post);
            feed.upsert(merged);
            PostCard card = feedCards.get(post.getId());
            if (card != null) {
                card.updatePost(merged);
            }
            renderFeed();
        });
    }

    
    public void removePost(long postId) {
        runOnEdt(() -> {
            profilePanel.removePost(postId);
            removeFromFeed(postId);
        });
    }

    private void removeFromFeed(long postId) {
        if (feed.remove(postId) >= 0) {
            feedCards.remove(postId);
            renderFeed();
        }
    }

    
    public PostDTO findPost(long postId) {
        PostDTO post = feed.get(postId);
        return post != null ? post : profilePanel.findPost(postId);
    }

    public void setPostDeleting(long postId, boolean deleting) {
        runOnEdt(() -> {
            PostCard card = feedCards.get(postId);
            if (card != null) {
                card.setDeleting(deleting);
            }
            profilePanel.setPostDeleting(postId, deleting);
        });
    }

    private boolean isPostVisibleInSelectedSubject(
            PostDTO post
    ) {
        if (selectedSubject == null || selectedSubject.isBlank()) {
            return true;
        }

        String postSubject = post.getSubject();

        return postSubject != null && selectedSubject.trim().equalsIgnoreCase(
                postSubject.trim()
        );
    }

    public void addCreatePostListener(ActionListener listener) {
        if (listener != null) {
            createPostButton.addActionListener(listener);
        }
    }

    public void addCategoryListener(Consumer<String> listener) {
        if (listener != null) {
            categoryListeners.add(listener);
        }
    }

    public CreatePostDTO getCreatePostData() {
        String title = postTitleField.getText().trim();
        String content = postContentArea.getText().trim();

        if (title.isBlank()) {
            showError("Vui lòng nhập tiêu đề bài viết.");
            postTitleField.requestFocusInWindow();
            return null;
        }

        if (title.length() > 200) {
            showError("Tiêu đề không được vượt quá 200 ký tự.");
            postTitleField.requestFocusInWindow();
            return null;
        }

        if (content.isBlank()) {
            showError("Vui lòng nhập nội dung bài viết.");
            postContentArea.requestFocusInWindow();
            return null;
        }

        String subject = selectedSubject == null
                ? "Chung"
                : selectedSubject;

        CreatePostDTO dto = new CreatePostDTO();
        dto.setTitle(title);
        dto.setContent(content);
        dto.setSubject(subject);
        return dto;
    }

    public void clearPostInput() {
        runOnEdt(() -> {
            postTitleField.setText("");
            postContentArea.setText("");

            selectedAttachments.clear();
            refreshAttachmentPreview();

            postTitleField.requestFocusInWindow();
        });
    }

    public void setCreatePostLoading(boolean loading) {
        runOnEdt(() -> {
            createPostButton.setEnabled(!loading);
            postTitleField.setEnabled(!loading);
            postContentArea.setEnabled(!loading);
            selectImageButton.setEnabled(!loading);
            selectDocumentButton.setEnabled(!loading);
            createPostButton.setText(
                    loading ? "Đang đăng..." : "Tạo bài viết"
            );
            if (!loading) {
                refreshAttachmentPreview();
            }
        });
    }

    public void setFeedLoading(boolean loading) {
        runOnEdt(() -> {
            if (!loading) {
                return;
            }

            feed.clear();
            feedCards.clear();
            postsContainer.removeAll();
            postsStatusLabel.setText("Đang tải bài viết...");
            postsStatusLabel.setForeground(MainTheme.MUTED);
            postsStatusLabel.setVisible(true);
            postsContainer.add(postsStatusLabel);
            refreshPostsContainer();
        });
    }

    public void displayPosts(List<PostDTO> posts) {
        List<PostDTO> safePosts = posts == null
                ? Collections.emptyList()
                : new ArrayList<>(posts);

        runOnEdt(() -> {
            feed.setAll(safePosts);
            feedCards.clear();
            renderFeed();
        });
    }

    
    public void showFeedError(String message) {
        runOnEdt(() -> {
            feed.clear();
            feedCards.clear();
            postsContainer.removeAll();

            JPanel errorPanel = new JPanel(new BorderLayout(0, 8));
            errorPanel.setOpaque(false);
            errorPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
            errorPanel.setBorder(new EmptyBorder(24, 18, 24, 18));
            JLabel label = new JLabel(normalizeMessage(message, "Không thể tải bài viết."), SwingConstants.CENTER);
            label.setFont(MainTheme.font(Font.PLAIN, 14));
            label.setForeground(MainTheme.DANGER);
            JButton retry = MainTheme.textButton("Thử lại", false);
            retry.addActionListener(event -> notifyCategorySelected(selectedSubject));
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
            buttons.setOpaque(false);
            buttons.add(retry);
            errorPanel.add(label, BorderLayout.CENTER);
            errorPanel.add(buttons, BorderLayout.SOUTH);
            errorPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, errorPanel.getPreferredSize().height));
            postsContainer.add(errorPanel);
            refreshPostsContainer();
        });
    }

    
    private void renderFeed() {
        postsContainer.removeAll();

        if (feed.isEmpty()) {
            postsStatusLabel.setText(
                    selectedSubject == null
                            ? "Chưa có bài viết nào. Hãy là người đăng bài đầu tiên!"
                            : "Chưa có bài viết thuộc chủ đề này."
            );
            postsStatusLabel.setForeground(MainTheme.MUTED);
            postsStatusLabel.setVisible(true);
            postsContainer.add(postsStatusLabel);
        } else {
            postsStatusLabel.setVisible(false);
            List<PostDTO> posts = feed.getPosts();
            for (int index = 0; index < posts.size(); index++) {
                PostDTO post = posts.get(index);
                PostCard card = feedCards.computeIfAbsent(post.getId(), id -> createPostCard(post));
                addFeedComponent(postsContainer, card);

                if (index < posts.size() - 1) {
                    addFeedSpacing(postsContainer, 14);
                }
            }
        }

        refreshPostsContainer();
    }

    public String getSelectedSubject() {
        return selectedSubject;
    }

    public void showSuccess(String message) {
        runOnEdt(() -> JOptionPane.showMessageDialog(
                this,
                normalizeMessage(message, "Thao tác thành công."),
                "Thành công",
                JOptionPane.INFORMATION_MESSAGE
        ));
    }

    public void showError(String message) {
        runOnEdt(() -> JOptionPane.showMessageDialog(
                this,
                normalizeMessage(message, "Đã xảy ra lỗi."),
                "Lỗi",
                JOptionPane.ERROR_MESSAGE
        ));
    }

    private void configurePostsStatusLabel() {
        postsStatusLabel.setFont(MainTheme.font(Font.PLAIN, 14));
        postsStatusLabel.setForeground(MainTheme.MUTED);
        postsStatusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        postsStatusLabel.setBorder(new EmptyBorder(28, 18, 28, 18));
        postsStatusLabel.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, 90)
        );
    }

    
    private PostCard createPostCard(PostDTO post) {
        if (post == null) {
            throw new IllegalArgumentException("PostDTO không được null");
        }

        PostCard card = new PostCard(post, fileTransferClient);

        card.addCommentListener(event -> {
            if (commentListener != null) {
                commentListener.accept(card.getPost());
            }
        });

        card.addLikeListener(event -> {
            if (likeListener != null) {
                card.setLikeLoading(true);
                likeListener.accept(card.getPostId(), !card.isLiked());
            }
        });
        card.setEditListener(current -> {
            if (editPostListener != null) editPostListener.accept(current);
        });
        card.setDeleteListener(current -> {
            if (deletePostListener != null) deletePostListener.accept(current);
        });
        card.setAuthorListener(this::openProfile);
        card.setAskAiListener(this::openNexoraWithDocument);
        return card;
    }

    private void notifyCategorySelected(String subject) {
        for (Consumer<String> listener :
                new ArrayList<>(categoryListeners)) {
            listener.accept(subject);
        }
    }

    private void refreshPostsContainer() {
        postsContainer.revalidate();
        postsContainer.repaint();
    }

    public void setCommentListener(
            Consumer<PostDTO> commentListener
    ) {
        this.commentListener = commentListener;
    }

    public void setLikeListener(
            BiConsumer<Long, Boolean> likeListener
    ) {
        this.likeListener = likeListener;
    }

    public void updatePostLikeState(
            long postId,
            int likeCount,
            Boolean likedByCurrentUser
    ) {
        runOnEdt(() -> {
            profilePanel.updatePostLikeState(
                    postId,
                    likeCount,
                    likedByCurrentUser
            );
            PostCard card = feedCards.get(postId);
            if (card == null) {
                return;
            }
            if (likedByCurrentUser == null) {
                card.setLikeCount(likeCount);
            } else {
                card.setLikeState(likedByCurrentUser, likeCount);
            }
            card.setLikeLoading(false);
        });
    }

    public void setPostLikeLoading(long postId, boolean loading) {
        runOnEdt(() -> {
            profilePanel.setPostLikeLoading(postId, loading);
            PostCard card = feedCards.get(postId);
            if (card != null) {
                card.setLikeLoading(loading);
            }
        });
    }

    public void updatePostCommentCount(
            long postId,
            int commentCount
    ) {
        runOnEdt(() -> {
            profilePanel.updatePostCommentCount(postId, commentCount);
            PostCard card = feedCards.get(postId);
            if (card != null) {
                card.setCommentCount(commentCount);
            }
        });
    }

    private String normalizeMessage(String message, String fallback) {
        return message == null || message.isBlank() ? fallback : message;
    }

    private void runOnEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    
    private static class NotificationButton extends JButton {
        private int unreadCount;

        NotificationButton() {
            setIcon(MainTheme.svgIcon(MainTheme.IconType.BELL, 25, MainTheme.NAVY));
            setPreferredSize(new Dimension(58, 42)); setBorder(null); setContentAreaFilled(false); setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); setToolTipText("Thông báo");
        }

        void setUnreadCount(int count) {
            unreadCount = Math.max(0, count);
            setToolTipText(unreadCount > 0 ? "Thông báo (" + unreadCount + " chưa đọc)" : "Thông báo");
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            String text = NotificationBadge.badgeText(unreadCount);
            if (text != null) {
                NotificationBadge.drawBadge((Graphics2D) graphics, text, getWidth() - 20, 1, 18);
            }
        }
    }

    private static class SunIcon implements Icon {
        private final int size;
        SunIcon(int size) { this.size = size; }
        public int getIconWidth() { return size; }
        public int getIconHeight() { return size; }
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.translate(x, y);
            g.setColor(new Color(251, 183, 54)); g.fillOval(17, 17, 25, 25); // token-exempt: màu vàng minh họa mặt trời, giữ nguyên ở cả hai chế độ như một hình vẽ
            g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                int x1 = 29 + (int) (19 * Math.cos(angle)); int y1 = 29 + (int) (19 * Math.sin(angle));
                int x2 = 29 + (int) (26 * Math.cos(angle)); int y2 = 29 + (int) (26 * Math.sin(angle));
                g.drawLine(x1, y1, x2, y2);
            }
            g.dispose();
        }
    }

    private static class SidebarDecoration extends JComponent {
        private static final int MIN_VISIBLE_HEIGHT = 140;

        private final Image backgroundImage;

        SidebarDecoration() {
            setPreferredSize(new Dimension(272, 340));
            setMinimumSize(new Dimension(0, 0));
            setOpaque(false);

            var imageUrl = SidebarDecoration.class.getResource(
                    "/images/background-sidebar.png"
            );

            if (imageUrl == null) {
                backgroundImage = null;
                System.err.println(
                        "Không tìm thấy ảnh: /images/background-sidebar.png"
                );
            } else {
                backgroundImage = new ImageIcon(imageUrl).getImage();
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);

            Graphics2D g2 = (Graphics2D) graphics.create();

            g2.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
            );
            g2.setRenderingHint(
                    RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY
            );
            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            if (backgroundImage != null && getHeight() >= MIN_VISIBLE_HEIGHT) {
                int componentWidth = getWidth();
                int componentHeight = getHeight();

                int imageWidth = backgroundImage.getWidth(this);
                int imageHeight = backgroundImage.getHeight(this);

                double scale = Math.min(
                        (double) componentWidth / imageWidth,
                        (double) componentHeight / imageHeight
                );

                int drawWidth = (int) (imageWidth * scale);
                int drawHeight = (int) (imageHeight * scale);

                int x = (componentWidth - drawWidth) / 2;
                int y = componentHeight - drawHeight;

                g2.drawImage(
                        backgroundImage,
                        x,
                        y,
                        drawWidth,
                        drawHeight,
                        this
                );
                // Mép trên ảnh (nền trời sáng) hòa dần vào nền sidebar; ở chế độ Tối ảnh được làm dịu để không chói.
                int fade = drawHeight * 2 / 5;
                g2.setPaint(new GradientPaint(0, y, MainTheme.SURFACE, 0, y + fade,
                        DesignTokens.alpha(MainTheme.SURFACE, 0)));
                g2.fillRect(x, y, drawWidth, fade);
                if (DesignTokens.mode() == DesignTokens.Mode.DARK) {
                    g2.setColor(DesignTokens.alpha(MainTheme.SURFACE, 70));
                    g2.fillRect(x, y, drawWidth, drawHeight);
                }
            }

            g2.dispose();
        }
    }
}
