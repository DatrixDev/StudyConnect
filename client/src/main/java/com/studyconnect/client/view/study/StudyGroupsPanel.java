package com.studyconnect.client.view.study;

import com.studyconnect.client.view.component.AvatarView;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.common.dto.StudyGroupPostDTO;
import com.studyconnect.common.dto.StudyGroupRequestDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;


public class StudyGroupsPanel extends JPanel {
    public static final int PAGE_SIZE = 20;
    public static final int POST_PAGE_SIZE = 20;

    
    public interface Actions {
        void search(String query, boolean mineOnly, String groupType, int offset);
        void select(StudyGroupDTO group);
        void create();
        void edit(StudyGroupDTO group);
        void join(StudyGroupDTO group);
        void cancelRequest(StudyGroupDTO group);
        void respondInvite(StudyGroupDTO group, boolean accept);
        void openConversation(StudyGroupDTO group);
        void invite(StudyGroupDTO group);
        void leave(StudyGroupDTO group);
        void loadPosts(StudyGroupDTO group, Long beforePostId);
        void createPost(StudyGroupDTO group, long parentPostId, String content);
        void deletePost(StudyGroupDTO group, StudyGroupPostDTO post);
        void loadMembers(StudyGroupDTO group);
        void setRole(StudyGroupDTO group, GroupMemberDTO member, String role);
        void removeMember(StudyGroupDTO group, GroupMemberDTO member);
        void transferOwnership(StudyGroupDTO group, GroupMemberDTO member);
        void loadRequests(StudyGroupDTO group);
        void decide(StudyGroupDTO group, StudyGroupRequestDTO request, boolean approve);
        void openInbox();
    }

    private static final String CARD_LIST = "list";
    private static final String CARD_LOADING = "loading";
    private static final String CARD_EMPTY = "empty";
    private static final String CARD_ERROR = "error";
    private static final String CARD_DETAIL = "detail";
    private static final String CARD_UNAVAILABLE = "unavailable";

    private final long currentUserId;
    private Actions actions;

    private final MainTheme.SearchField searchField = new MainTheme.SearchField("Tìm theo tên, môn học, chủ đề...");
    private final JComboBox<String> scopeBox = new JComboBox<>(new String[]{"Tất cả nhóm", "Nhóm của tôi"});
    private final JComboBox<String> typeBox = new JComboBox<>(new String[]{"Mọi loại", "Môn học", "Lớp học", "Chủ đề"});
    private final DefaultListModel<StudyGroupDTO> groupModel = new DefaultListModel<>();
    private final JList<StudyGroupDTO> groupList = new JList<>(groupModel);
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHost = new JPanel(listCards);
    private final JLabel listMessage = new JLabel("", SwingConstants.CENTER);
    private final JLabel listError = new JLabel("", SwingConstants.CENTER);
    private final JButton moreGroupsButton = MainTheme.textButton("Tải thêm nhóm", false);
    private final JButton inboxButton = MainTheme.textButton("Lời mời & yêu cầu", false);
    private final JButton createButton = MainTheme.textButton("Tạo nhóm", true);
    private final Timer searchTimer;

    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailHost = new JPanel(detailCards);
    private final JLabel detailMessage = new JLabel("", SwingConstants.CENTER);
    private final JLabel nameLabel = new JLabel();
    private final JLabel metaLabel = new JLabel();
    private final JTextArea descriptionArea = new JTextArea();
    private final JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private final JTabbedPane tabs = new JTabbedPane();
    private final MainTheme.VerticalPanel postList = new MainTheme.VerticalPanel();
    private final JTextArea composer = new JTextArea(3, 30);
    private final JButton postButton = MainTheme.textButton("Đăng bài", true);
    private final JButton olderPostsButton = MainTheme.textButton("Xem bài cũ hơn", false);
    private final JLabel postsStatus = new JLabel(" ");
    private final MainTheme.VerticalPanel memberList = new MainTheme.VerticalPanel();
    private final JLabel membersStatus = new JLabel(" ");
    private final MainTheme.VerticalPanel requestList = new MainTheme.VerticalPanel();
    private final JLabel requestsStatus = new JLabel(" ");
    private final JPanel requestsTab;
    private final JPanel documentsTabHost = new JPanel(new BorderLayout());

    private StudyGroupDTO selected;
    private java.util.function.Consumer<StudyGroupDTO> selectionListener;
    private boolean hasMoreGroups;
    private long oldestPostId;
    private boolean suppressSelection;

    public StudyGroupsPanel(long currentUserId) {
        super(new BorderLayout());
        this.currentUserId = currentUserId;
        setBackground(MainTheme.BACKGROUND);
        setBorder(new EmptyBorder(18, 22, 18, 22));
        searchTimer = new Timer(350, event -> fireSearch(0));
        searchTimer.setRepeats(false);

        add(createListColumn(), BorderLayout.WEST);
        add(createDetailColumn(), BorderLayout.CENTER);
        requestsTab = createRequestsTab();
        clearDetail();
    }

    public void setActions(Actions actions) {
        this.actions = actions;
    }



    private JComponent createListColumn() {
        JPanel column = new JPanel(new BorderLayout(0, 10));
        column.setOpaque(false);
        column.setPreferredSize(new Dimension(340, 0));
        column.setBorder(new EmptyBorder(0, 0, 0, 16));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);
        JLabel title = new JLabel("Nhóm học tập");
        title.setFont(MainTheme.font(Font.BOLD, 22));
        title.setForeground(MainTheme.TEXT);
        titleRow.add(title, BorderLayout.WEST);
        createButton.addActionListener(event -> { if (actions != null) actions.create(); });
        titleRow.add(createButton, BorderLayout.EAST);
        titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(titleRow);
        top.add(Box.createVerticalStrut(10));
        searchField.setAlignmentX(Component.LEFT_ALIGNMENT);
        searchField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        searchField.getAccessibleContext().setAccessibleName("Tìm nhóm học tập");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            @Override public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
        top.add(searchField);
        top.add(Box.createVerticalStrut(8));
        JPanel filters = new JPanel(new GridLayout(1, 2, 8, 0));
        filters.setOpaque(false);
        filters.setAlignmentX(Component.LEFT_ALIGNMENT);
        filters.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        scopeBox.addActionListener(event -> fireSearch(0));
        typeBox.addActionListener(event -> fireSearch(0));
        filters.add(scopeBox);
        filters.add(typeBox);
        top.add(filters);
        top.add(Box.createVerticalStrut(8));
        inboxButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        inboxButton.addActionListener(event -> { if (actions != null) actions.openInbox(); });
        top.add(inboxButton);
        column.add(top, BorderLayout.NORTH);

        groupList.setCellRenderer(new GroupRenderer());
        groupList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupList.setFixedCellHeight(-1);
        groupList.getAccessibleContext().setAccessibleName("Danh sách nhóm học tập");
        groupList.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || suppressSelection) return;
            StudyGroupDTO group = groupList.getSelectedValue();
            if (group != null && actions != null) actions.select(group);
        });
        JPanel listCard = new JPanel(new BorderLayout(0, 6));
        listCard.setOpaque(false);
        listCard.add(MainTheme.scrollPane(groupList), BorderLayout.CENTER);
        moreGroupsButton.setVisible(false);
        moreGroupsButton.addActionListener(event -> fireSearch(groupModel.size()));
        listCard.add(moreGroupsButton, BorderLayout.SOUTH);
        listHost.setOpaque(false);
        listHost.add(listCard, CARD_LIST);
        listHost.add(centered(new JLabel("Đang tải nhóm học tập...", SwingConstants.CENTER)), CARD_LOADING);
        listMessage.setForeground(MainTheme.MUTED);
        listHost.add(centered(listMessage), CARD_EMPTY);
        listError.setForeground(MainTheme.DANGER);
        JPanel errorCard = new JPanel(new BorderLayout(0, 8));
        errorCard.setOpaque(false);
        errorCard.add(listError, BorderLayout.CENTER);
        JButton retry = MainTheme.textButton("Thử lại", false);
        retry.addActionListener(event -> fireSearch(0));
        errorCard.add(retry, BorderLayout.SOUTH);
        listHost.add(centered(errorCard), CARD_ERROR);
        JLabel unavailable = new JLabel("<html><center>Máy chủ chưa hỗ trợ nhóm học tập.<br>"
                + "Hãy cập nhật Server StudyConnect.</center></html>", SwingConstants.CENTER);
        unavailable.setForeground(MainTheme.MUTED);
        listHost.add(centered(unavailable), CARD_UNAVAILABLE);
        column.add(listHost, BorderLayout.CENTER);
        return column;
    }

    private void fireSearch(int offset) {
        if (actions == null) return;
        actions.search(searchField.getText(), scopeBox.getSelectedIndex() == 1, selectedType(), offset);
    }

    private String selectedType() {
        return switch (typeBox.getSelectedIndex()) {
            case 1 -> StudyGroupDTO.TYPE_SUBJECT;
            case 2 -> StudyGroupDTO.TYPE_CLASS;
            case 3 -> StudyGroupDTO.TYPE_TOPIC;
            default -> null;
        };
    }

    public void refreshSearch() {
        fireSearch(0);
    }

    public void setAvailable(boolean available) {
        createButton.setEnabled(available);
        inboxButton.setEnabled(available);
        searchField.setEnabled(available);
        if (!available) {
            listCards.show(listHost, CARD_UNAVAILABLE);
            clearDetail();
        }
    }

    public void setGroupsLoading() {
        listCards.show(listHost, CARD_LOADING);
    }

    public void setGroupsError(String message) {
        listError.setText("<html><center>" + escape(message) + "</center></html>");
        listCards.show(listHost, CARD_ERROR);
    }

    
    public void setGroups(List<StudyGroupDTO> groups, int offset) {
        suppressSelection = true;
        try {
            long selectedId = selected == null ? 0 : selected.getId();
            if (offset == 0) groupModel.clear();
            for (StudyGroupDTO group : groups) groupModel.addElement(group);
            hasMoreGroups = groups.size() >= PAGE_SIZE;
            moreGroupsButton.setVisible(hasMoreGroups);
            for (int index = 0; index < groupModel.size(); index++) {
                if (groupModel.get(index).getId() == selectedId) groupList.setSelectedIndex(index);
            }
        } finally {
            suppressSelection = false;
        }
        if (groupModel.isEmpty()) {
            boolean filtered = !searchField.getText().isBlank() || typeBox.getSelectedIndex() > 0;
            listMessage.setText(scopeBox.getSelectedIndex() == 1 && !filtered
                    ? "<html><center>Bạn chưa tham gia nhóm học tập nào.<br>Hãy tìm nhóm hoặc tạo nhóm mới.</center></html>"
                    : filtered ? "Không tìm thấy nhóm phù hợp."
                    : "<html><center>Chưa có nhóm học tập công khai.<br>Hãy tạo nhóm đầu tiên.</center></html>");
            listCards.show(listHost, CARD_EMPTY);
        } else {
            listCards.show(listHost, CARD_LIST);
        }
    }

    
    public void replaceGroup(StudyGroupDTO group) {
        for (int index = 0; index < groupModel.size(); index++) {
            if (groupModel.get(index).getId() == group.getId()) {
                suppressSelection = true;
                try {
                    groupModel.set(index, group);
                } finally {
                    suppressSelection = false;
                }
                return;
            }
        }
    }

    public void setInboxCount(int count) {
        inboxButton.setText(count > 0 ? "Lời mời & yêu cầu (" + count + ")" : "Lời mời & yêu cầu");
    }

    public int groupCount() {
        return groupModel.size();
    }



    private JComponent createDetailColumn() {
        detailHost.setOpaque(false);
        detailMessage.setForeground(MainTheme.MUTED);
        detailMessage.setFont(MainTheme.font(Font.PLAIN, 15));
        detailHost.add(centered(detailMessage), CARD_EMPTY);
        detailHost.add(centered(new JLabel("Đang tải thông tin nhóm...", SwingConstants.CENTER)), CARD_LOADING);

        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(18);
        card.setFill(Color.WHITE);
        card.setLayout(new BorderLayout(0, 12));
        card.setBorder(new EmptyBorder(18, 20, 18, 20));
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        nameLabel.setFont(MainTheme.font(Font.BOLD, 22));
        nameLabel.setForeground(MainTheme.TEXT);
        metaLabel.setFont(MainTheme.font(Font.PLAIN, 13));
        metaLabel.setForeground(MainTheme.MUTED);
        descriptionArea.setEditable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setOpaque(false);
        descriptionArea.setFont(MainTheme.font(Font.PLAIN, 14));
        descriptionArea.setForeground(MainTheme.TEXT);
        descriptionArea.setBorder(null);
        actionBar.setOpaque(false);
        for (JComponent component : new JComponent[]{nameLabel, metaLabel, descriptionArea, actionBar}) {
            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            header.add(component);
            header.add(Box.createVerticalStrut(6));
        }
        card.add(header, BorderLayout.NORTH);

        tabs.addTab("Thảo luận", createPostsTab());
        tabs.addTab("Thành viên", createMembersTab());
        documentsTabHost.setOpaque(false);
        JLabel noDocs = new JLabel("Tài liệu của nhóm có trong mục Tài liệu.", SwingConstants.CENTER);
        noDocs.setForeground(MainTheme.MUTED);
        documentsTabHost.add(noDocs, BorderLayout.CENTER);
        tabs.addChangeListener(event -> loadCurrentTab());
        card.add(tabs, BorderLayout.CENTER);
        detailHost.add(card, CARD_DETAIL);
        return detailHost;
    }

    
    public JPanel getDocumentsTabHost() {
        return documentsTabHost;
    }

    
    public void setSelectionListener(java.util.function.Consumer<StudyGroupDTO> listener) {
        this.selectionListener = listener;
    }

    private void notifySelection() {
        if (selectionListener != null) selectionListener.accept(selected);
    }

    public void setDocumentsTabVisible(boolean visible) {
        int index = tabs.indexOfComponent(documentsTabHost);
        if (visible && index < 0) tabs.addTab("Tài liệu", documentsTabHost);
        else if (!visible && index >= 0) tabs.removeTabAt(index);
    }

    private JComponent createPostsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(10, 4, 4, 4));
        JPanel composerRow = new JPanel(new BorderLayout(8, 0));
        composerRow.setOpaque(false);
        composer.setLineWrap(true);
        composer.setWrapStyleWord(true);
        composer.setFont(MainTheme.font(Font.PLAIN, 14));
        composer.getAccessibleContext().setAccessibleName("Nội dung bài thảo luận");
        JScrollPane composerScroll = new JScrollPane(composer);
        composerScroll.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER));
        composerRow.add(composerScroll, BorderLayout.CENTER);
        postButton.addActionListener(event -> submitPost(0, composer.getText()));
        composerRow.add(postButton, BorderLayout.EAST);
        panel.add(composerRow, BorderLayout.NORTH);
        JPanel listWrap = new JPanel(new BorderLayout(0, 6));
        listWrap.setOpaque(false);
        listWrap.add(postList, BorderLayout.NORTH);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        postsStatus.setForeground(MainTheme.MUTED);
        bottom.add(postsStatus, BorderLayout.CENTER);
        olderPostsButton.setVisible(false);
        olderPostsButton.addActionListener(event -> {
            if (actions != null && selected != null) actions.loadPosts(selected, oldestPostId);
        });
        bottom.add(olderPostsButton, BorderLayout.EAST);
        listWrap.add(bottom, BorderLayout.CENTER);
        panel.add(MainTheme.scrollPane(listWrap), BorderLayout.CENTER);
        return panel;
    }

    private void submitPost(long parentId, String text) {
        if (actions == null || selected == null) return;
        String content = text == null ? "" : text.strip();
        if (content.isEmpty()) {
            showError("Hãy nhập nội dung bài viết.");
            return;
        }
        actions.createPost(selected, parentId, content);
    }

    private JComponent createMembersTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(10, 4, 4, 4));
        membersStatus.setForeground(MainTheme.MUTED);
        panel.add(membersStatus, BorderLayout.NORTH);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(memberList, BorderLayout.NORTH);
        panel.add(MainTheme.scrollPane(wrap), BorderLayout.CENTER);
        return panel;
    }

    private JPanel createRequestsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(10, 4, 4, 4));
        requestsStatus.setForeground(MainTheme.MUTED);
        panel.add(requestsStatus, BorderLayout.NORTH);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(requestList, BorderLayout.NORTH);
        panel.add(MainTheme.scrollPane(wrap), BorderLayout.CENTER);
        return panel;
    }

    private void loadCurrentTab() {
        if (actions == null || selected == null || !selected.isMember()) return;
        Component current = tabs.getSelectedComponent();
        if (current == requestsTab) actions.loadRequests(selected);
        else if (tabs.getSelectedIndex() == 1) actions.loadMembers(selected);
    }

    public StudyGroupDTO getSelectedGroup() {
        return selected;
    }

    public void clearDetail() {
        selected = null;
        detailMessage.setText("<html><center>Chọn một nhóm để xem thảo luận, thành viên và tài liệu.<br>"
                + "Nhóm học tập dành cho môn học, lớp hoặc chủ đề; trò chuyện nhanh vẫn ở mục Tin nhắn.</center></html>");
        detailCards.show(detailHost, CARD_EMPTY);
        notifySelection();
    }

    public void setDetailLoading() {
        detailCards.show(detailHost, CARD_LOADING);
    }

    public void setDetailError(String message) {
        selected = null;
        detailMessage.setText("<html><center>" + escape(message) + "</center></html>");
        detailCards.show(detailHost, CARD_EMPTY);
        notifySelection();
    }

    
    public void showGroup(StudyGroupDTO group) {
        boolean sameGroup = selected != null && selected.getId() == group.getId();
        selected = group;
        replaceGroup(group);
        nameLabel.setText(group.getName());
        StringBuilder meta = new StringBuilder();
        meta.append(StudyGroupDTO.typeLabel(group.getGroupType())).append(": ").append(group.getSubject());
        meta.append("  •  ").append(group.isPrivate() ? "Riêng tư" : "Công khai");
        meta.append("  •  ").append(StudyGroupDTO.joinPolicyLabel(group.getJoinPolicy()));
        meta.append("  •  ").append(group.getMemberCount());
        if (group.getMaxMembers() > 0) meta.append("/").append(group.getMaxMembers());
        meta.append(" thành viên  •  Chủ nhóm: ").append(group.getOwnerName() == null ? "" : group.getOwnerName());
        if (group.isMember()) meta.append("  •  Vai trò của bạn: ").append(roleLabel(group.getMyRole()));
        metaLabel.setText(meta.toString());
        String description = group.getDescription();
        descriptionArea.setText(description == null || description.isBlank() ? "Chưa có mô tả." : description);
        rebuildActions(group);

        int requestsIndex = tabs.indexOfComponent(requestsTab);
        if (group.isManager() && requestsIndex < 0) {
            tabs.insertTab("Yêu cầu", null, requestsTab, null, Math.min(2, tabs.getTabCount()));
        } else if (!group.isManager() && requestsIndex >= 0) {
            tabs.removeTabAt(requestsIndex);
        }
        requestsIndex = tabs.indexOfComponent(requestsTab);
        if (requestsIndex >= 0) {
            tabs.setTitleAt(requestsIndex, group.getPendingRequestCount() > 0
                    ? "Yêu cầu (" + group.getPendingRequestCount() + ")" : "Yêu cầu");
        }
        tabs.setVisible(group.isMember());
        if (!group.isMember()) {
            postList.removeAll();
            memberList.removeAll();
        } else if (!sameGroup) {
            tabs.setSelectedIndex(0);
            postList.removeAll();
            postsStatus.setText("Đang tải bài thảo luận...");
            composer.setText("");
        }
        detailCards.show(detailHost, CARD_DETAIL);
        revalidate();
        repaint();
        notifySelection();
    }

    private void rebuildActions(StudyGroupDTO group) {
        actionBar.removeAll();
        if (group.isMember()) {
            addAction("Mở trò chuyện nhóm", true, () -> actions.openConversation(group));
            if (group.isManager()) {
                addAction("Mời thành viên", false, () -> actions.invite(group));
                addAction("Chỉnh sửa", false, () -> actions.edit(group));
            }
            addAction("Rời nhóm", false, () -> actions.leave(group));
        } else if (StudyGroupRequestDTO.KIND_INVITE.equals(group.getMyPendingKind())) {
            addAction("Nhận lời mời", true, () -> actions.respondInvite(group, true));
            addAction("Từ chối", false, () -> actions.respondInvite(group, false));
        } else if (StudyGroupRequestDTO.KIND_REQUEST.equals(group.getMyPendingKind())) {
            JLabel waiting = new JLabel("Đã gửi yêu cầu, chờ quản lý nhóm duyệt.");
            waiting.setForeground(MainTheme.MUTED);
            actionBar.add(waiting);
            addAction("Hủy yêu cầu", false, () -> actions.cancelRequest(group));
        } else if (StudyGroupDTO.JOIN_OPEN.equals(group.getJoinPolicy())) {
            addAction("Tham gia nhóm", true, () -> actions.join(group));
        } else if (StudyGroupDTO.JOIN_APPROVAL.equals(group.getJoinPolicy())) {
            addAction("Gửi yêu cầu tham gia", true, () -> actions.join(group));
        } else {
            JLabel inviteOnly = new JLabel("Nhóm chỉ nhận thành viên qua lời mời.");
            inviteOnly.setForeground(MainTheme.MUTED);
            actionBar.add(inviteOnly);
        }
        if (!group.isMember()) {
            JLabel note = new JLabel("  Bài thảo luận và tài liệu chỉ hiển thị cho thành viên.");
            note.setForeground(MainTheme.MUTED);
            actionBar.add(note);
        }
        actionBar.revalidate();
        actionBar.repaint();
    }

    private void addAction(String text, boolean primary, Runnable action) {
        JButton button = MainTheme.textButton(text, primary);
        button.addActionListener(event -> { if (actions != null) action.run(); });
        actionBar.add(button);
    }

    public void setBusy(boolean busy) {
        for (Component component : actionBar.getComponents()) component.setEnabled(!busy);
        postButton.setEnabled(!busy);
        createButton.setEnabled(!busy);
        setCursor(busy ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor());
    }



    public void setPostsLoading(boolean append) {
        postsStatus.setText(append ? "Đang tải bài cũ hơn..." : "Đang tải bài thảo luận...");
        olderPostsButton.setEnabled(false);
    }

    public void setPostsError(String message) {
        postsStatus.setText("Không tải được bài thảo luận: " + message);
        olderPostsButton.setEnabled(true);
    }

    public void setPosts(StudyGroupDTO group, List<StudyGroupPostDTO> posts, boolean append) {
        if (selected == null || selected.getId() != group.getId()) return;
        if (!append) postList.removeAll();
        for (StudyGroupPostDTO post : posts) {
            postList.add(createPostCard(post));
            postList.add(Box.createVerticalStrut(10));
            oldestPostId = post.getId();
        }
        if (!append && posts.isEmpty()) oldestPostId = 0;
        olderPostsButton.setVisible(posts.size() >= POST_PAGE_SIZE);
        olderPostsButton.setEnabled(true);
        postsStatus.setText(postList.getComponentCount() == 0
                ? "Chưa có bài thảo luận. Hãy mở đầu bằng một câu hỏi hoặc chia sẻ." : " ");
        postList.revalidate();
        postList.repaint();
    }

    public void postCreated(boolean reply) {
        if (!reply) composer.setText("");
    }

    private JComponent createPostCard(StudyGroupPostDTO post) {
        MainTheme.RoundedPanel card = new MainTheme.RoundedPanel(14);
        card.setFill(MainTheme.MINT);
        card.setLayout(new BorderLayout(0, 6));
        card.setBorder(new EmptyBorder(10, 12, 10, 12));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(postHeader(post, true), BorderLayout.NORTH);
        card.add(postBody(post.getContent()), BorderLayout.CENTER);

        JPanel replies = new JPanel();
        replies.setOpaque(false);
        replies.setLayout(new BoxLayout(replies, BoxLayout.Y_AXIS));
        for (StudyGroupPostDTO reply : post.getReplies()) {
            JPanel row = new JPanel(new BorderLayout(0, 2));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(6, 24, 0, 0));
            row.add(postHeader(reply, false), BorderLayout.NORTH);
            row.add(postBody(reply.getContent()), BorderLayout.CENTER);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            replies.add(row);
        }
        if (post.getReplyCount() > post.getReplies().size()) {
            JLabel more = new JLabel("    … còn " + (post.getReplyCount() - post.getReplies().size()) + " trả lời cũ hơn");
            more.setForeground(MainTheme.MUTED);
            replies.add(more);
        }
        JPanel replyRow = new JPanel(new BorderLayout(6, 0));
        replyRow.setOpaque(false);
        replyRow.setBorder(new EmptyBorder(6, 24, 0, 0));
        JTextField replyField = new JTextField();
        replyField.getAccessibleContext().setAccessibleName("Trả lời bài viết");
        JButton replyButton = MainTheme.textButton("Trả lời", false);
        Runnable send = () -> {
            submitPost(post.getId(), replyField.getText());
        };
        replyButton.addActionListener(event -> send.run());
        replyField.addActionListener(event -> send.run());
        replyRow.add(replyField, BorderLayout.CENTER);
        replyRow.add(replyButton, BorderLayout.EAST);
        replyRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        replies.add(replyRow);
        card.add(replies, BorderLayout.SOUTH);
        return card;
    }

    private JComponent postHeader(StudyGroupPostDTO post, boolean topLevel) {
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        AvatarView avatar = new AvatarView(post.getAuthorName() == null ? "?" : post.getAuthorName(), topLevel ? 30 : 24);
        avatar.setAvatar(post.getAuthorId(), post.getAuthorAvatarUrl());
        header.add(avatar, BorderLayout.WEST);
        JLabel author = new JLabel("<html><b>" + escape(post.getAuthorName()) + "</b>  <span style='color:#718096'>"
                + formatTime(post.getCreatedAt()) + "</span></html>");
        author.setFont(MainTheme.font(Font.PLAIN, 13));
        header.add(author, BorderLayout.CENTER);
        if (post.isCanDelete()) {
            JButton delete = MainTheme.textButton("Xóa", false);
            delete.setForeground(MainTheme.DANGER);
            delete.addActionListener(event -> {
                if (actions != null && selected != null && confirm("Xóa bài viết này?")) actions.deletePost(selected, post);
            });
            header.add(delete, BorderLayout.EAST);
        }
        return header;
    }

    private static JComponent postBody(String content) {
        JTextArea body = new JTextArea(content == null ? "" : content);
        body.setEditable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setOpaque(false);
        body.setFont(MainTheme.font(Font.PLAIN, 14));
        body.setForeground(MainTheme.TEXT);
        body.setBorder(new EmptyBorder(2, 38, 0, 0));
        return body;
    }



    public void setMembersLoading() {
        membersStatus.setText("Đang tải thành viên...");
    }

    public void setMembersError(String message) {
        membersStatus.setText("Không tải được thành viên: " + message);
    }

    public void setMembers(StudyGroupDTO group, List<GroupMemberDTO> members) {
        if (selected == null || selected.getId() != group.getId()) return;
        memberList.removeAll();
        for (GroupMemberDTO member : members) {
            memberList.add(createMemberRow(member));
            memberList.add(Box.createVerticalStrut(6));
        }
        membersStatus.setText(members.size() + " thành viên");
        memberList.revalidate();
        memberList.repaint();
    }

    private JComponent createMemberRow(GroupMemberDTO member) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        String name = member.getFullName() != null && !member.getFullName().isBlank()
                ? member.getFullName() : member.getUsername();
        AvatarView avatar = new AvatarView(name == null ? "?" : name, 32);
        avatar.setAvatar(member.getUserId(), member.getAvatarUrl());
        avatar.setOnline(member.isOnline());
        row.add(avatar, BorderLayout.WEST);
        JLabel label = new JLabel("<html><b>" + escape(name) + "</b>" + (member.getUserId() == currentUserId ? " (bạn)" : "")
                + "<br><span style='color:#718096'>" + roleLabel(member.getRole())
                + (member.isOnline() ? " • đang online" : "") + "</span></html>");
        row.add(label, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.setOpaque(false);
        StudyGroupDTO group = selected;
        if (group != null && member.getUserId() != currentUserId && !GroupMemberDTO.OWNER.equals(member.getRole())) {
            if (group.isOwner()) {
                boolean admin = GroupMemberDTO.ADMIN.equals(member.getRole());
                addMemberButton(buttons, admin ? "Gỡ quản trị viên" : "Đặt quản trị viên",
                        () -> actions.setRole(group, member, admin ? GroupMemberDTO.MEMBER : GroupMemberDTO.ADMIN));
                addMemberButton(buttons, "Chuyển quyền chủ nhóm", () -> {
                    if (confirm("Chuyển quyền chủ nhóm cho " + name + "? Bạn sẽ trở thành thành viên thường.")) {
                        actions.transferOwnership(group, member);
                    }
                });
            }
            boolean canRemove = group.isOwner()
                    || group.isManager() && GroupMemberDTO.MEMBER.equals(member.getRole());
            if (canRemove) {
                addMemberButton(buttons, "Xóa khỏi nhóm", () -> {
                    if (confirm("Xóa " + name + " khỏi nhóm? Người này mất quyền xem thảo luận và tài liệu ngay.")) {
                        actions.removeMember(group, member);
                    }
                });
            }
        }
        row.add(buttons, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        return row;
    }

    private void addMemberButton(JPanel parent, String text, Runnable action) {
        JButton button = MainTheme.textButton(text, false);
        button.setFont(MainTheme.font(Font.BOLD, 12));
        button.addActionListener(event -> { if (actions != null) action.run(); });
        parent.add(button);
    }



    public void setRequestsLoading() {
        requestsStatus.setText("Đang tải yêu cầu...");
    }

    public void setRequestsError(String message) {
        requestsStatus.setText("Không tải được yêu cầu: " + message);
    }

    public void setRequests(StudyGroupDTO group, List<StudyGroupRequestDTO> requests) {
        if (selected == null || selected.getId() != group.getId()) return;
        requestList.removeAll();
        int waiting = 0;
        for (StudyGroupRequestDTO request : requests) {
            JPanel row = new JPanel(new BorderLayout(10, 0));
            row.setOpaque(false);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            String text = request.isInvite()
                    ? "<html><b>" + escape(request.getUserName()) + "</b><br><span style='color:#718096'>Đã được "
                    + escape(request.getCreatedByName()) + " mời • " + formatTime(request.getCreatedAt()) + "</span></html>"
                    : "<html><b>" + escape(request.getUserName()) + "</b> xin tham gia<br><span style='color:#718096'>"
                    + formatTime(request.getCreatedAt())
                    + (request.getMessage() == null ? "" : " • “" + escape(request.getMessage()) + "”") + "</span></html>";
            row.add(new JLabel(text), BorderLayout.CENTER);
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            buttons.setOpaque(false);
            if (request.isInvite()) {
                addMemberButton(buttons, "Thu hồi lời mời", () -> actions.decide(group, request, false));
            } else {
                waiting++;
                JButton approve = MainTheme.textButton("Duyệt", true);
                approve.addActionListener(event -> { if (actions != null) actions.decide(group, request, true); });
                buttons.add(approve);
                addMemberButton(buttons, "Từ chối", () -> actions.decide(group, request, false));
            }
            row.add(buttons, BorderLayout.EAST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
            requestList.add(row);
            requestList.add(Box.createVerticalStrut(6));
        }
        requestsStatus.setText(requests.isEmpty() ? "Không có yêu cầu hoặc lời mời đang chờ."
                : waiting + " yêu cầu chờ duyệt, " + (requests.size() - waiting) + " lời mời chưa trả lời");
        int index = tabs.indexOfComponent(requestsTab);
        if (index >= 0) tabs.setTitleAt(index, waiting > 0 ? "Yêu cầu (" + waiting + ")" : "Yêu cầu");
        requestList.revalidate();
        requestList.repaint();
    }

    
    public void reloadCurrentTab() {
        if (selected == null || !selected.isMember() || actions == null) return;
        if (tabs.getSelectedIndex() == 0) actions.loadPosts(selected, null);
        else loadCurrentTab();
    }



    public void showError(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "Nhóm học tập",
                JOptionPane.ERROR_MESSAGE);
    }

    public void showInfo(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "Nhóm học tập",
                JOptionPane.INFORMATION_MESSAGE);
    }

    public boolean confirm(String message) {
        return JOptionPane.showConfirmDialog(SwingUtilities.getWindowAncestor(this), message, "Nhóm học tập",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    public static String roleLabel(String role) {
        if (GroupMemberDTO.OWNER.equals(role)) return "Chủ nhóm";
        if (GroupMemberDTO.ADMIN.equals(role)) return "Quản trị viên";
        return "Thành viên";
    }

    static String formatTime(long millis) {
        if (millis <= 0) return "";
        return new SimpleDateFormat("HH:mm dd/MM/yyyy").format(new Date(millis));
    }

    static String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JComponent centered(JComponent component) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.add(component);
        return panel;
    }

    int visiblePostCount() {
        int count = 0;
        for (Component component : postList.getComponents()) if (component instanceof MainTheme.RoundedPanel) count++;
        return count;
    }

    List<String> actionLabels() {
        List<String> labels = new ArrayList<>();
        for (Component component : actionBar.getComponents()) {
            if (component instanceof AbstractButton button) labels.add(button.getText());
        }
        return labels;
    }

    private final class GroupRenderer extends JPanel implements ListCellRenderer<StudyGroupDTO> {
        private final JLabel title = new JLabel();
        private final JLabel detail = new JLabel();

        GroupRenderer() {
            super(new BorderLayout(0, 3));
            setBorder(new EmptyBorder(10, 12, 10, 12));
            title.setFont(MainTheme.font(Font.BOLD, 14));
            detail.setFont(MainTheme.font(Font.PLAIN, 12));
            add(title, BorderLayout.NORTH);
            add(detail, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends StudyGroupDTO> list, StudyGroupDTO group,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            title.setText(group.getName() + (group.isPrivate() ? "  (riêng tư)" : ""));
            String status = group.isMember() ? roleLabel(group.getMyRole())
                    : StudyGroupRequestDTO.KIND_INVITE.equals(group.getMyPendingKind()) ? "Được mời"
                    : StudyGroupRequestDTO.KIND_REQUEST.equals(group.getMyPendingKind()) ? "Đang chờ duyệt" : "Chưa tham gia";
            detail.setText(StudyGroupDTO.typeLabel(group.getGroupType()) + ": " + group.getSubject() + "  •  "
                    + group.getMemberCount() + " thành viên  •  " + status);
            setBackground(isSelected ? MainTheme.MINT : Color.WHITE);
            title.setForeground(MainTheme.TEXT);
            detail.setForeground(MainTheme.MUTED);
            getAccessibleContext().setAccessibleName(group.getName() + ", " + detail.getText());
            return this;
        }
    }
}
