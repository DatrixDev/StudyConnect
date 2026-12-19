package com.studyconnect.client.view.profile;

import com.studyconnect.client.model.CurrentUser;
import com.studyconnect.client.view.component.AvatarView;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.client.view.component.OnlineUserItem;
import com.studyconnect.client.view.component.PostCard;
import com.studyconnect.client.view.component.PostFeed;
import com.studyconnect.common.dto.FollowDTO;
import com.studyconnect.common.dto.PostDTO;
import com.studyconnect.common.dto.UserDTO;
import com.studyconnect.common.dto.UserProfileDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongConsumer;


public class ProfilePanel extends JPanel {
    private static final Color SOFT_BACKGROUND = new Color(245, 251, 250);
    private static final Color CHIP_BACKGROUND = new Color(232, 247, 244);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private enum Tab { POSTS, FOLLOWERS, FOLLOWING }

    private final MainTheme.VerticalPanel pageContent = new MainTheme.VerticalPanel();
    private final ProfileHeader header = new ProfileHeader();
    private final JPanel contentHost = new JPanel(new BorderLayout());
    private final MainTheme.VerticalPanel postsColumn = new MainTheme.VerticalPanel();
    private final Map<Tab, JToggleButton> tabButtons = new HashMap<>();
    private final PostFeed posts = new PostFeed();
    private final Map<Long, PostCard> postCards = new HashMap<>();

    private UserProfileDTO profile;
    private long profileUserId;
    private Tab activeTab = Tab.POSTS;
    private boolean postsLoaded;
    private String postsError;

    private Function<PostDTO, PostCard> postCardFactory;
    private LongConsumer profileRequestListener;
    private BiConsumer<Long, Boolean> followListener;
    private BiConsumer<Long, Boolean> followListRequestListener;
    private LongConsumer userOpenListener;
    private Runnable editProfileAction;
    private Runnable changePasswordAction;
    private Runnable changeAvatarAction;
    private Runnable openFeedAction;

    public ProfilePanel() {
        super(new BorderLayout());
        setOpaque(false);

        pageContent.setOpaque(false);
        pageContent.setBorder(new EmptyBorder(16, 22, 28, 22));
        addFullWidth(pageContent, header);
        pageContent.add(Box.createVerticalStrut(12));
        addFullWidth(pageContent, createTabs());
        pageContent.add(Box.createVerticalStrut(14));

        contentHost.setOpaque(false);
        contentHost.setAlignmentX(Component.LEFT_ALIGNMENT);
        contentHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        pageContent.add(contentHost);

        postsColumn.setOpaque(false);
        postsColumn.setAlignmentX(Component.LEFT_ALIGNMENT);

        JScrollPane scrollPane = MainTheme.scrollPane(pageContent);
        scrollPane.getViewport().setBackground(SOFT_BACKGROUND);
        scrollPane.setBorder(null);
        add(scrollPane, BorderLayout.CENTER);

        showContent(createStateCard("Hồ sơ", "Chọn \"Hồ sơ\" để xem trang cá nhân.", false));
    }


    
    public void showLoading(long userId) {
        if (userId != profileUserId) {
            profile = null;
            posts.clear();
            postCards.clear();
            activeTab = Tab.POSTS;
            updateTabButtons();
        }
        profileUserId = userId;
        postsLoaded = false;
        postsError = null;
        header.showProfile(profile);
        if (profile == null) {
            showContent(createStateCard("Đang tải hồ sơ...", "Vui lòng chờ trong giây lát.", false));
        } else {
            renderActiveTab();
        }
    }

    public void showProfile(UserProfileDTO loaded) {
        if (loaded == null || loaded.getUser() == null || loaded.getUser().getId() != profileUserId) {
            return;
        }
        profile = loaded;
        header.showProfile(profile);
        renderActiveTab();
    }

    public void showProfileError(long userId, String message) {
        if (userId != profileUserId) {
            return;
        }
        if (profile != null) {
            JOptionPane.showMessageDialog(this, message, "Hồ sơ", JOptionPane.ERROR_MESSAGE);
            return;
        }
        header.showProfile(null);
        JComponent state = createStateCard("Không thể tải hồ sơ", message, true);
        showContent(state);
    }

    public long getProfileUserId() {
        return profileUserId;
    }

    public UserProfileDTO getProfile() {
        return profile;
    }

    public boolean isOwnProfile() {
        return profileUserId > 0 && profileUserId == CurrentUser.getUserId();
    }


    public void setPosts(long userId, List<PostDTO> loadedPosts) {
        if (userId != profileUserId) {
            return;
        }
        posts.setAll(loadedPosts);
        postCards.clear();
        postsLoaded = true;
        postsError = null;
        if (profile != null && activeTab == Tab.POSTS) {
            renderPosts();
        }
    }

    public void showPostsError(long userId, String message) {
        if (userId != profileUserId) {
            return;
        }
        postsLoaded = false;
        postsError = message == null || message.isBlank() ? "Không thể tải bài viết." : message;
        if (profile != null && activeTab == Tab.POSTS) {
            renderPosts();
        }
    }

    
    public void addOrUpdatePost(PostDTO post) {
        if (post == null || post.getId() <= 0 || !postsLoaded || post.getAuthorId() != profileUserId) {
            return;
        }
        PostDTO existing = posts.get(post.getId());
        PostDTO merged = PostFeed.mergeUpdate(existing, post);
        posts.upsert(merged);
        PostCard card = postCards.get(post.getId());
        if (card != null) {
            card.updatePost(merged);
        }
        if (existing == null && profile != null) {
            profile.setPostCount(profile.getPostCount() + 1);
            header.showProfile(profile);
        }
        if (activeTab == Tab.POSTS && profile != null) {
            renderPosts();
        }
    }

    public void removePost(long postId) {
        if (posts.remove(postId) < 0) {
            return;
        }
        postCards.remove(postId);
        if (profile != null) {
            profile.setPostCount(Math.max(0, profile.getPostCount() - 1));
            header.showProfile(profile);
        }
        if (activeTab == Tab.POSTS && profile != null) {
            renderPosts();
        }
    }

    public PostDTO findPost(long postId) {
        return posts.get(postId);
    }

    public void updatePostLikeState(long postId, int count, Boolean liked) {
        PostCard card = postCards.get(postId);
        if (card == null) return;
        if (liked == null) {
            card.setLikeCount(count);
        } else {
            card.setLikeState(liked, count);
        }
        card.setLikeLoading(false);
    }

    public void setPostLikeLoading(long postId, boolean loading) {
        PostCard card = postCards.get(postId);
        if (card != null) card.setLikeLoading(loading);
    }

    public void updatePostCommentCount(long postId, int count) {
        PostCard card = postCards.get(postId);
        if (card != null) card.setCommentCount(count);
    }

    public void setPostDeleting(long postId, boolean deleting) {
        PostCard card = postCards.get(postId);
        if (card != null) card.setDeleting(deleting);
    }

    
    public void refreshPostPermissions() {
        postCards.values().forEach(PostCard::refreshPermissions);
    }

    
    public void updateCurrentUser(UserDTO user) {
        if (user == null) {
            return;
        }
        for (PostCard card : postCards.values()) {
            if (card.getAuthorId() == user.getId()) {
                card.setAuthor(OnlineUserItem.resolveName(user), user.getAvatarUrl());
            }
        }
        if (profile != null && profileUserId == user.getId()) {
            UserDTO current = profile.getUser();
            current.setFullName(user.getFullName());
            if (user.getEmail() != null) current.setEmail(user.getEmail());
            current.setAvatarUrl(user.getAvatarUrl());
            header.showProfile(profile);
            if (activeTab == Tab.POSTS) {
                renderPosts();
            }
        }
    }


    
    public void applyFollow(FollowDTO follow) {
        if (follow == null || profile == null) {
            return;
        }
        long currentUserId = CurrentUser.getUserId();
        boolean changed = false;
        if (follow.getFollowingId() == profileUserId) {
            profile.setFollowerCount(Math.max(0, follow.getFollowerCount()));
            if (follow.getFollowerId() == currentUserId) {
                profile.setFollowedByCurrentUser(follow.isFollowing());
            }
            changed = true;
        }
        if (follow.getFollowerId() == profileUserId) {
            profile.setFollowingCount(Math.max(0, follow.getFollowingCount()));
            changed = true;
        }
        if (changed) {
            header.showProfile(profile);
            if ((activeTab == Tab.FOLLOWERS && follow.getFollowingId() == profileUserId)
                    || (activeTab == Tab.FOLLOWING && follow.getFollowerId() == profileUserId)) {
                requestFollowList();
            }
        }
    }

    public void setFollowLoading(boolean loading) {
        header.setFollowLoading(loading);
    }

    public void showFollowUsers(long userId, boolean followers, List<UserDTO> users) {
        if (userId != profileUserId || activeTab != (followers ? Tab.FOLLOWERS : Tab.FOLLOWING)) {
            return;
        }
        showContent(createUsersPage(followers, users, null));
    }

    public void showFollowUsersError(long userId, boolean followers, String message) {
        if (userId != profileUserId || activeTab != (followers ? Tab.FOLLOWERS : Tab.FOLLOWING)) {
            return;
        }
        showContent(createUsersPage(followers, null, message));
    }


    public void setAvatarUploading(boolean uploading) {
        header.setAvatarUploading(uploading);
    }

    public void setAvatarUploadProgress(int percent) {
        header.setAvatarUploadProgress(percent);
    }


    public void setPostCardFactory(Function<PostDTO, PostCard> factory) {
        this.postCardFactory = factory;
    }

    
    public void setProfileRequestListener(LongConsumer listener) {
        this.profileRequestListener = listener;
    }

    
    public void setFollowListener(BiConsumer<Long, Boolean> listener) {
        this.followListener = listener;
    }

    
    public void setFollowListRequestListener(BiConsumer<Long, Boolean> listener) {
        this.followListRequestListener = listener;
    }

    public void setUserOpenListener(LongConsumer listener) {
        this.userOpenListener = listener;
    }

    public void setEditProfileAction(Runnable action) {
        this.editProfileAction = action;
    }

    public void setChangePasswordAction(Runnable action) {
        this.changePasswordAction = action;
    }

    public void setChangeAvatarAction(Runnable action) {
        this.changeAvatarAction = action;
    }

    public void setOpenFeedAction(Runnable action) {
        this.openFeedAction = action;
    }


    private JComponent createTabs() {
        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        tabs.setOpaque(false);
        tabs.setBorder(new EmptyBorder(0, 4, 0, 4));
        tabs.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        addTab(tabs, Tab.POSTS, "Bài viết", MainTheme.IconType.DOCUMENT);
        addTab(tabs, Tab.FOLLOWERS, "Người theo dõi", MainTheme.IconType.GROUP);
        addTab(tabs, Tab.FOLLOWING, "Đang theo dõi", MainTheme.IconType.USER);
        updateTabButtons();
        return tabs;
    }

    private void addTab(JPanel parent, Tab tab, String text, MainTheme.IconType icon) {
        JToggleButton button = new JToggleButton(text, MainTheme.svgIcon(icon, 17, MainTheme.MUTED));
        button.setFont(MainTheme.font(Font.BOLD, 13));
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(10, 15, 10, 15));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.putClientProperty("JButton.buttonType", "borderless");
        button.putClientProperty("JButton.selectedBackground", CHIP_BACKGROUND);
        button.putClientProperty("profile.icon", icon);
        button.addActionListener(event -> selectTab(tab));
        tabButtons.put(tab, button);
        parent.add(button);
    }

    private void selectTab(Tab tab) {
        activeTab = tab;
        updateTabButtons();
        if (profile != null) {
            renderActiveTab();
        }
    }

    private void updateTabButtons() {
        tabButtons.forEach((tab, button) -> {
            boolean active = tab == activeTab;
            button.setSelected(active);
            button.setForeground(active ? MainTheme.TEAL_DARK : MainTheme.MUTED);
            Object icon = button.getClientProperty("profile.icon");
            if (icon instanceof MainTheme.IconType type) {
                button.setIcon(MainTheme.svgIcon(type, 17, active ? MainTheme.TEAL_DARK : MainTheme.MUTED));
            }
        });
    }

    private void renderActiveTab() {
        if (profile == null) {
            return;
        }
        switch (activeTab) {
            case POSTS -> renderPosts();
            case FOLLOWERS, FOLLOWING -> {
                showContent(createUsersPage(activeTab == Tab.FOLLOWERS, null, null));
                requestFollowList();
            }
        }
    }

    private void requestFollowList() {
        if (followListRequestListener != null && profileUserId > 0) {
            followListRequestListener.accept(profileUserId, activeTab == Tab.FOLLOWERS);
        }
    }

    private void renderPosts() {
        JPanel page = new JPanel(new BorderLayout(16, 0));
        page.setOpaque(false);
        page.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel left = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(310, super.getPreferredSize().height);
            }
        };
        left.setOpaque(false);
        left.add(createAboutCard(), BorderLayout.NORTH);

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));
        if (isOwnProfile()) {
            right.add(createQuickComposer());
            right.add(Box.createVerticalStrut(14));
        }

        postsColumn.removeAll();
        if (postsError != null) {
            postsColumn.add(createPostsMessage(postsError, true));
        } else if (!postsLoaded) {
            postsColumn.add(createPostsMessage("Đang tải bài viết...", false));
        } else if (posts.isEmpty()) {
            postsColumn.add(createPostsMessage(isOwnProfile()
                    ? "Bạn chưa có bài viết nào."
                    : "Người dùng này chưa có bài viết nào.", false));
        } else {
            List<PostDTO> ordered = posts.getPosts();
            for (int index = 0; index < ordered.size(); index++) {
                PostCard card = cardFor(ordered.get(index));
                if (card == null) {
                    continue;
                }
                card.setAlignmentX(Component.LEFT_ALIGNMENT);
                card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
                postsColumn.add(card);
                if (index < ordered.size() - 1) {
                    postsColumn.add(Box.createVerticalStrut(14));
                }
            }
        }
        right.add(postsColumn);

        page.add(left, BorderLayout.WEST);
        page.add(right, BorderLayout.CENTER);
        showContent(page);
    }

    private PostCard cardFor(PostDTO post) {
        PostCard card = postCards.get(post.getId());
        if (card == null && postCardFactory != null) {
            card = postCardFactory.apply(post);
            postCards.put(post.getId(), card);
        }
        return card;
    }

    private JComponent createPostsMessage(String text, boolean error) {
        JPanel holder = new JPanel(new BorderLayout(0, 8));
        holder.setOpaque(false);
        holder.setAlignmentX(Component.LEFT_ALIGNMENT);
        holder.setBorder(new EmptyBorder(30, 18, 30, 18));
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(MainTheme.font(Font.PLAIN, 13));
        label.setForeground(error ? MainTheme.DANGER : MainTheme.MUTED);
        holder.add(label, BorderLayout.CENTER);
        if (error) {
            JButton retry = MainTheme.textButton("Thử lại", false);
            retry.addActionListener(event -> requestProfile());
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
            buttons.setOpaque(false);
            buttons.add(retry);
            holder.add(buttons, BorderLayout.SOUTH);
        }
        holder.setMaximumSize(new Dimension(Integer.MAX_VALUE, holder.getPreferredSize().height));
        return holder;
    }

    private JComponent createUsersPage(boolean followers, List<UserDTO> users, String error) {
        MainTheme.RoundedPanel card = createCard();
        card.setLayout(new BorderLayout(0, 12));

        String title = followers ? "Người theo dõi" : "Đang theo dõi";
        card.add(sectionTitle(title, followers ? MainTheme.IconType.GROUP : MainTheme.IconType.USER),
                BorderLayout.NORTH);

        JPanel list = new JPanel();
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        if (error != null) {
            JLabel label = mutedLabel(error);
            label.setForeground(MainTheme.DANGER);
            list.add(label);
            JButton retry = MainTheme.textButton("Thử lại", false);
            retry.setAlignmentX(Component.LEFT_ALIGNMENT);
            retry.addActionListener(event -> requestFollowList());
            list.add(retry);
        } else if (users == null) {
            list.add(mutedLabel("Đang tải danh sách..."));
        } else if (users.isEmpty()) {
            list.add(mutedLabel(followers
                    ? (isOwnProfile() ? "Chưa có ai theo dõi bạn." : "Chưa có ai theo dõi người dùng này.")
                    : (isOwnProfile() ? "Bạn chưa theo dõi ai." : "Người dùng này chưa theo dõi ai.")));
        } else {
            for (UserDTO user : users) {
                if (user == null) continue;
                list.add(new OnlineUserItem(user, user.isOnline(), () -> {
                    if (userOpenListener != null) userOpenListener.accept(user.getId());
                }));
                list.add(Box.createVerticalStrut(6));
            }
        }
        card.add(list, BorderLayout.CENTER);

        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.add(card, BorderLayout.NORTH);
        return wrapper;
    }

    private JComponent createAboutCard() {
        MainTheme.RoundedPanel card = createCard();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        UserDTO user = profile.getUser();
        card.add(sectionTitle("Giới thiệu", MainTheme.IconType.USER));
        card.add(Box.createVerticalStrut(14));
        card.add(infoRow(MainTheme.IconType.USER, "@" + valueOrDefault(user.getUsername(), "studyconnect")));
        if (isOwnProfile() && user.getEmail() != null && !user.getEmail().isBlank()) {
            card.add(Box.createVerticalStrut(11));
            card.add(infoRow(MainTheme.IconType.CHAT, user.getEmail()));
        }
        card.add(Box.createVerticalStrut(11));
        card.add(infoRow(MainTheme.IconType.GROUP, roleText(profile.getUser(), profile.getRole())));
        if (profile.getCreatedAt() > 0) {
            card.add(Box.createVerticalStrut(11));
            card.add(infoRow(MainTheme.IconType.CALENDAR, "Tham gia từ " + formatDate(profile.getCreatedAt())));
        }
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
        return card;
    }

    private JComponent createQuickComposer() {
        MainTheme.RoundedPanel card = createCard();
        card.setLayout(new BorderLayout(10, 0));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 78));

        UserDTO user = CurrentUser.getUser();
        AvatarView avatar = new AvatarView(OnlineUserItem.resolveName(user), 40);
        avatar.setAvatar(user == null ? 0L : user.getId(), user == null ? null : user.getAvatarUrl());
        card.add(avatar, BorderLayout.WEST);

        JButton prompt = new JButton("Bạn đang nghĩ gì? Viết bài trên Bảng tin");
        prompt.setHorizontalAlignment(SwingConstants.LEFT);
        prompt.setFont(MainTheme.font(Font.PLAIN, 13));
        prompt.setForeground(MainTheme.MUTED);
        prompt.setBackground(new Color(246, 249, 251));
        prompt.setFocusPainted(false);
        prompt.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        prompt.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                new EmptyBorder(10, 14, 10, 14)
        ));
        prompt.addActionListener(event -> {
            if (openFeedAction != null) {
                openFeedAction.run();
            }
        });
        card.add(prompt, BorderLayout.CENTER);
        return card;
    }

    private JComponent createStateCard(String title, String description, boolean retry) {
        JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.setOpaque(false);
        wrapper.setBorder(new EmptyBorder(40, 0, 60, 0));

        MainTheme.RoundedPanel card = createCard();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(28, 60, 28, 60));

        JLabel heading = new JLabel(title);
        heading.setFont(MainTheme.font(Font.BOLD, 18));
        heading.setForeground(retry ? MainTheme.DANGER : MainTheme.NAVY);
        heading.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel detail = new JLabel("<html><div style='text-align:center;width:360px'>"
                + escapeHtml(description) + "</div></html>");
        detail.setFont(MainTheme.font(Font.PLAIN, 12));
        detail.setForeground(MainTheme.MUTED);
        detail.setAlignmentX(Component.CENTER_ALIGNMENT);

        card.add(heading);
        card.add(Box.createVerticalStrut(8));
        card.add(detail);
        if (retry) {
            JButton button = MainTheme.textButton("Thử lại", true);
            button.setAlignmentX(Component.CENTER_ALIGNMENT);
            button.addActionListener(event -> requestProfile());
            card.add(Box.createVerticalStrut(14));
            card.add(button);
        }
        wrapper.add(card);
        return wrapper;
    }

    private void requestProfile() {
        if (profileRequestListener != null && profileUserId > 0) {
            profileRequestListener.accept(profileUserId);
        }
    }

    private void showContent(JComponent component) {
        contentHost.removeAll();
        contentHost.add(component, BorderLayout.CENTER);
        contentHost.revalidate();
        contentHost.repaint();
    }

    private MainTheme.RoundedPanel createCard() {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setBorder(new EmptyBorder(16, 18, 16, 18));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        return card;
    }

    private JComponent sectionTitle(String text, MainTheme.IconType iconType) {
        JPanel title = new JPanel(new FlowLayout(FlowLayout.LEFT, 9, 0));
        title.setOpaque(false);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        title.add(new JLabel(MainTheme.svgIcon(iconType, 19, MainTheme.NAVY)));
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.BOLD, 16));
        label.setForeground(MainTheme.NAVY);
        title.add(label);
        return title;
    }

    private JComponent infoRow(MainTheme.IconType iconType, String text) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel icon = new JLabel(MainTheme.svgIcon(iconType, 17, MainTheme.MUTED));
        JLabel label = new JLabel("<html><div style='width:210px'>"
                + escapeHtml(text) + "</div></html>");
        label.setFont(MainTheme.font(Font.PLAIN, 12));
        label.setForeground(MainTheme.TEXT);
        row.add(icon, BorderLayout.WEST);
        row.add(label, BorderLayout.CENTER);
        return row;
    }

    private JLabel mutedLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(MainTheme.font(Font.PLAIN, 13));
        label.setForeground(MainTheme.MUTED);
        label.setBorder(new EmptyBorder(8, 4, 8, 4));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    /** Hồ sơ của mình hiện đủ vai trò Server gửi (có cả Kiểm duyệt viên); hồ sơ người khác dùng vai trò cũ. */
    private static String roleText(UserDTO user, String role) {
        if (user != null && user.getId() == CurrentUser.getUserId() && CurrentUser.isAccessKnown()) {
            return CurrentUser.rolesText();
        }
        return "ADMIN".equalsIgnoreCase(role) ? "Quản trị viên" : "Thành viên";
    }

    private static String formatDate(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE);
    }

    private static String displayName(UserDTO user) {
        return OnlineUserItem.resolveName(user);
    }

    private void addFullWidth(JPanel panel, JComponent component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        Dimension maximum = component.getMaximumSize();
        component.setMaximumSize(new Dimension(
                Integer.MAX_VALUE,
                maximum == null ? Integer.MAX_VALUE : maximum.height
        ));
        panel.add(component);
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private void shareProfile() {
        if (profile == null) {
            return;
        }
        UserDTO user = profile.getUser();
        String text = "StudyConnect - " + displayName(user) + " (@" + valueOrDefault(user.getUsername(), "") + ")";
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(text), null);
            JOptionPane.showMessageDialog(
                    this,
                    "Đã sao chép thông tin hồ sơ.",
                    "Chia sẻ hồ sơ",
                    JOptionPane.INFORMATION_MESSAGE
            );
        } catch (IllegalStateException exception) {
            JOptionPane.showMessageDialog(
                    this,
                    "Không thể truy cập clipboard lúc này.",
                    "Chia sẻ hồ sơ",
                    JOptionPane.WARNING_MESSAGE
            );
        }
    }

    private static JLabel statValue(int value) {
        JLabel label = new JLabel(String.valueOf(Math.max(0, value)), SwingConstants.CENTER);
        label.setFont(MainTheme.font(Font.BOLD, 21));
        label.setForeground(MainTheme.NAVY);
        return label;
    }

    
    private final class ProfileHeader extends MainTheme.RoundedPanel {
        private final CoverBanner cover = new CoverBanner();
        private final JProgressBar avatarProgress = new JProgressBar(0, 100);
        private JComponent avatar = new JPanel();
        private JComponent avatarButton = new JPanel();
        private JComponent identity = new JPanel();
        private JComponent actions = new JPanel();
        private JComponent stats = new JPanel();
        private JButton followButton;
        private boolean avatarUploading;

        private ProfileHeader() {
            super(22);
            setLayout(null);
            setPreferredSize(new Dimension(920, 262));
            setMinimumSize(new Dimension(760, 262));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 262));
            avatarProgress.setStringPainted(true);
            avatarProgress.setVisible(false);
            add(cover);
            add(avatarProgress);
            showProfile(null);
        }

        @Override
        public void doLayout() {
            int width = getWidth();
            cover.setBounds(0, 0, Math.max(0, width - 4), 128);
            avatar.setBounds(28, 86, 108, 108);
            avatarButton.setBounds(22, 200, 122, 30);
            avatarProgress.setBounds(26, 204, 114, 20);
            int right = Math.max(400, width - 440);
            identity.setBounds(150, 137, Math.max(200, right - 160), 110);
            int rightWidth = Math.max(300, width - right - 16);
            actions.setBounds(right, 140, rightWidth, 44);
            stats.setBounds(right, 196, rightWidth, 52);
        }

        private void showProfile(UserProfileDTO current) {
            remove(avatar);
            remove(avatarButton);
            remove(identity);
            remove(actions);
            remove(stats);
            followButton = null;

            if (current == null) {
                avatar = new AvatarView("", 98);
                ((AvatarView) avatar).setAvatarResource(AvatarView.DEFAULT_AVATAR);
                JLabel loading = new JLabel("Đang tải hồ sơ...");
                loading.setFont(MainTheme.font(Font.BOLD, 18));
                loading.setForeground(MainTheme.MUTED);
                JPanel identityPanel = new JPanel(new BorderLayout());
                identityPanel.setOpaque(false);
                identityPanel.add(loading, BorderLayout.NORTH);
                identity = identityPanel;
                avatarButton = emptyPanel();
                actions = emptyPanel();
                stats = emptyPanel();
            } else {
                UserDTO user = current.getUser();
                AvatarView view = new AvatarView(displayName(user), 98);
                view.setOnline(user.isOnline());
                view.setAvatar(user.getId(), user.getAvatarUrl());
                avatar = view;
                avatarButton = isOwnProfile() ? createAvatarButton() : emptyPanel();
                identity = createIdentity(current);
                actions = createActions(current);
                stats = createStats(current);
            }

            add(avatar);
            add(avatarButton);
            add(identity);
            add(actions);
            add(stats);
            setComponentZOrder(cover, getComponentCount() - 1);
            setComponentZOrder(avatarProgress, 0);
            avatarButton.setVisible(!avatarUploading);
            revalidate();
            doLayout();
            repaint();
        }

        private JPanel emptyPanel() {
            JPanel panel = new JPanel();
            panel.setOpaque(false);
            return panel;
        }

        private JComponent createAvatarButton() {
            JButton button = MainTheme.textButton("Đổi ảnh đại diện", false);
            button.setFont(MainTheme.font(Font.BOLD, 11));
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                    new EmptyBorder(4, 6, 4, 6)
            ));
            button.setOpaque(true);
            button.setBackground(Color.WHITE);
            button.addActionListener(event -> {
                if (changeAvatarAction != null) changeAvatarAction.run();
            });
            return button;
        }

        private JPanel createIdentity(UserProfileDTO current) {
            UserDTO user = current.getUser();
            JPanel panel = new JPanel();
            panel.setOpaque(false);
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

            JLabel name = new JLabel(displayName(user));
            name.setFont(MainTheme.font(Font.BOLD, 23));
            name.setForeground(MainTheme.NAVY);

            JLabel account = new JLabel("@" + valueOrDefault(user.getUsername(), "studyconnect")
                    + "  ·  " + roleText(user, current.getRole()));
            account.setFont(MainTheme.font(Font.PLAIN, 12));
            account.setForeground(MainTheme.MUTED);

            panel.add(name);
            panel.add(Box.createVerticalStrut(2));
            panel.add(account);
            if (isOwnProfile() && user.getEmail() != null && !user.getEmail().isBlank()) {
                JLabel email = new JLabel(user.getEmail());
                email.setFont(MainTheme.font(Font.PLAIN, 12));
                email.setForeground(MainTheme.TEXT);
                panel.add(Box.createVerticalStrut(3));
                panel.add(email);
            }

            JLabel online = new JLabel("●  " + (user.isOnline() ? "Đang trực tuyến" : "Ngoại tuyến"));
            online.setFont(MainTheme.font(Font.BOLD, 11));
            online.setForeground(user.isOnline() ? MainTheme.SUCCESS : MainTheme.MUTED);
            panel.add(Box.createVerticalStrut(3));
            panel.add(online);
            return panel;
        }

        private JPanel createActions(UserProfileDTO current) {
            JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            panel.setOpaque(false);

            if (isOwnProfile()) {
                JButton edit = MainTheme.textButton("Chỉnh sửa hồ sơ", true);
                edit.setIcon(MainTheme.svgIcon(MainTheme.IconType.EDIT, 16, Color.WHITE));
                edit.setIconTextGap(7);
                edit.addActionListener(event -> {
                    if (editProfileAction != null) editProfileAction.run();
                });
                JButton password = outlineButton("Đổi mật khẩu");
                password.addActionListener(event -> {
                    if (changePasswordAction != null) changePasswordAction.run();
                });
                panel.add(edit);
                panel.add(password);
            } else {
                boolean following = current.isFollowedByCurrentUser();
                followButton = following ? outlineButton("Đang theo dõi") : MainTheme.textButton("Theo dõi", true);
                if (following) {
                    followButton.setToolTipText("Nhấn để bỏ theo dõi");
                }
                followButton.addActionListener(event -> {
                    if (followListener == null) return;
                    if (following && JOptionPane.showConfirmDialog(
                            ProfilePanel.this,
                            "Bỏ theo dõi " + displayName(current.getUser()) + "?",
                            "Bỏ theo dõi",
                            JOptionPane.YES_NO_OPTION
                    ) != JOptionPane.YES_OPTION) {
                        return;
                    }
                    followListener.accept(current.getUser().getId(), !following);
                });
                panel.add(followButton);
            }

            JButton share = outlineButton("Chia sẻ");
            share.setIcon(MainTheme.svgIcon(MainTheme.IconType.SHARE, 16, MainTheme.NAVY));
            share.setToolTipText("Sao chép tên và tên đăng nhập");
            share.addActionListener(event -> shareProfile());
            panel.add(share);
            return panel;
        }

        private JButton outlineButton(String text) {
            JButton button = MainTheme.textButton(text, false);
            button.setForeground(MainTheme.NAVY);
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(MainTheme.BORDER, 1, true),
                    new EmptyBorder(8, 13, 8, 13)
            ));
            return button;
        }

        private JPanel createStats(UserProfileDTO current) {
            JPanel panel = new JPanel(new GridLayout(1, 3, 0, 0));
            panel.setOpaque(false);
            panel.add(statItem(current.getPostCount(), "Bài viết", Tab.POSTS));
            panel.add(statItem(current.getFollowerCount(), "Người theo dõi", Tab.FOLLOWERS));
            panel.add(statItem(current.getFollowingCount(), "Đang theo dõi", Tab.FOLLOWING));
            return panel;
        }

        private JComponent statItem(int count, String labelText, Tab tab) {
            JPanel panel = new JPanel();
            panel.setOpaque(false);
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            JLabel value = statValue(count);
            value.setAlignmentX(Component.CENTER_ALIGNMENT);
            JLabel label = new JLabel(labelText);
            label.setFont(MainTheme.font(Font.PLAIN, 11));
            label.setForeground(MainTheme.MUTED);
            label.setAlignmentX(Component.CENTER_ALIGNMENT);
            panel.add(value);
            panel.add(Box.createVerticalStrut(2));
            panel.add(label);
            panel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            panel.setToolTipText("Xem " + labelText.toLowerCase());
            panel.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    selectTab(tab);
                }
            });
            return panel;
        }

        private void setFollowLoading(boolean loading) {
            if (followButton != null) {
                followButton.setEnabled(!loading);
                if (loading) followButton.setText("Đang cập nhật...");
            }
            if (!loading && profile != null) {
                showProfile(profile);
            }
        }

        private void setAvatarUploading(boolean uploading) {
            avatarUploading = uploading;
            avatarProgress.setValue(0);
            avatarProgress.setString(uploading ? "0%" : "");
            avatarProgress.setVisible(uploading);
            avatarButton.setVisible(!uploading);
            repaint();
        }

        private void setAvatarUploadProgress(int percent) {
            int value = Math.max(0, Math.min(100, percent));
            avatarProgress.setValue(value);
            avatarProgress.setString(value + "%");
        }
    }

    private static final class CoverBanner extends JComponent {
        private CoverBanner() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);

            Shape clip = new RoundRectangle2D.Double(
                    0, 0, getWidth(), getHeight() + 22, 22, 22
            );
            g.setClip(clip);
            g.setPaint(new GradientPaint(
                    0, 0, new Color(211, 251, 239),
                    getWidth(), getHeight(), new Color(189, 230, 249)
            ));
            g.fillRect(0, 0, getWidth(), getHeight());

            paintMountain(g, new Color(132, 218, 203, 115), 0.60, 0.40);
            paintMountain(g, new Color(91, 185, 184, 95), 0.76, 0.22);

            g.setColor(new Color(255, 255, 255, 145));
            g.fillOval(getWidth() - 190, 18, 82, 38);
            g.fillOval(getWidth() - 145, 8, 100, 48);
            g.dispose();
        }

        private void paintMountain(
                Graphics2D g,
                Color color,
                double baseline,
                double peak
        ) {
            int width = getWidth();
            int height = getHeight();
            Path2D path = new Path2D.Double();
            path.moveTo(0, height);
            path.lineTo(0, height * baseline);
            path.curveTo(
                    width * .18, height * peak,
                    width * .28, height * .86,
                    width * .46, height * .50
            );
            path.curveTo(
                    width * .62, height * .20,
                    width * .76, height * .82,
                    width, height * .42
            );
            path.lineTo(width, height);
            path.closePath();
            g.setColor(color);
            g.fill(path);
        }
    }
}
