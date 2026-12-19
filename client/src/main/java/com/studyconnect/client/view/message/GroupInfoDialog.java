package com.studyconnect.client.view.message;

import com.studyconnect.client.view.component.AvatarView;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.ConversationDTO;
import com.studyconnect.common.dto.GroupDetailDTO;
import com.studyconnect.common.dto.GroupMemberDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;


public class GroupInfoDialog extends JDialog {
    private final long currentUserId;
    private final JLabel nameLabel = new JLabel();
    private final JLabel countLabel = new JLabel();
    private final JLabel policyLabel = new JLabel();
    private final JPanel memberList = new JPanel();
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton renameButton = MainTheme.textButton("Đổi tên", false);
    private final JButton addButton = MainTheme.textButton("Thêm thành viên", false);
    private final JButton leaveButton = MainTheme.textButton("Rời nhóm", false);
    private GroupDetailDTO detail;
    private Consumer<String> renameListener;
    private Runnable addMembersListener;
    private Consumer<GroupMemberDTO> removeListener;
    private Consumer<GroupMemberDTO> transferListener;
    private LongConsumer leaveListener;

    public GroupInfoDialog(Window owner, long currentUserId) {
        super(owner, "Thông tin nhóm", ModalityType.MODELESS);
        this.currentUserId = currentUserId;
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        nameLabel.setFont(MainTheme.font(Font.BOLD, 18));
        nameLabel.setForeground(MainTheme.NAVY);
        countLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        countLabel.setForeground(MainTheme.MUTED);
        policyLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        policyLabel.setForeground(MainTheme.MUTED);
        JPanel nameRow = new JPanel(new BorderLayout(8, 0));
        nameRow.setOpaque(false);
        nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        nameRow.add(nameLabel, BorderLayout.CENTER);
        nameRow.add(renameButton, BorderLayout.EAST);
        header.add(nameRow);
        countLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        policyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(countLabel);
        header.add(Box.createVerticalStrut(6));
        header.add(policyLabel);
        header.add(Box.createVerticalStrut(10));

        memberList.setLayout(new BoxLayout(memberList, BoxLayout.Y_AXIS));
        memberList.setBackground(Color.WHITE);
        JScrollPane scroll = MainTheme.scrollPane(memberList);
        scroll.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER, 1, true));
        scroll.getViewport().setBackground(Color.WHITE);
        scroll.setPreferredSize(new Dimension(420, 320));

        statusLabel.setFont(MainTheme.font(Font.PLAIN, 12));
        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setBackground(Color.WHITE);
        body.setBorder(new EmptyBorder(18, 22, 6, 22));
        body.add(header, BorderLayout.NORTH);
        body.add(scroll, BorderLayout.CENTER);
        body.add(statusLabel, BorderLayout.SOUTH);

        renameButton.addActionListener(event -> askRename());
        addButton.addActionListener(event -> {
            if (addMembersListener != null) addMembersListener.run();
        });
        leaveButton.setForeground(MainTheme.DANGER);
        leaveButton.addActionListener(event -> askLeave());
        JButton close = MainTheme.textButton("Đóng", true);
        close.addActionListener(event -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setBackground(Color.WHITE);
        buttons.setBorder(new EmptyBorder(4, 22, 18, 22));
        buttons.add(leaveButton);
        buttons.add(addButton);
        buttons.add(close);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);
        root.add(body, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        pack();
        setMinimumSize(new Dimension(500, 520));
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        showLoading();
    }

    public void showLoading() {
        memberList.removeAll();
        memberList.add(note("Đang tải thông tin nhóm..."));
        memberList.revalidate();
        memberList.repaint();
        renameButton.setVisible(false);
        addButton.setVisible(false);
    }

    public long getGroupId() {
        return detail == null || detail.getConversation() == null ? 0 : detail.getConversation().getGroupId();
    }

    public void setDetail(GroupDetailDTO value) {
        this.detail = value;
        ConversationDTO conversation = value.getConversation();
        String myRole = myRole();
        boolean manager = GroupMemberDTO.OWNER.equals(myRole) || GroupMemberDTO.ADMIN.equals(myRole);
        nameLabel.setText(conversation == null || conversation.getGroupName() == null ? "Nhóm"
                : conversation.getGroupName());
        countLabel.setText(value.getMembers().size() + "/" + value.getMaxMembers() + " thành viên");
        policyLabel.setText("<html>" + escape(value.getHistoryPolicy() == null ? "" : value.getHistoryPolicy())
                + "</html>");
        renameButton.setVisible(manager);
        addButton.setVisible(manager);
        addButton.setEnabled(value.getMembers().size() < value.getMaxMembers());
        memberList.removeAll();
        for (GroupMemberDTO member : value.getMembers()) memberList.add(memberRow(member, myRole));
        memberList.revalidate();
        memberList.repaint();
        setTitle("Thông tin nhóm – " + nameLabel.getText());
    }

    private String myRole() {
        if (detail == null) return null;
        for (GroupMemberDTO member : detail.getMembers()) {
            if (member.getUserId() == currentUserId) return member.getRole();
        }
        return null;
    }

    private JComponent memberRow(GroupMemberDTO member, String myRole) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setBackground(Color.WHITE);
        row.setBorder(new EmptyBorder(6, 10, 6, 10));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));
        AvatarView avatar = new AvatarView(member.displayName(), 32);
        avatar.setOnline(member.isOnline());
        String url = member.getAvatarUrl();
        if (url == null || url.isBlank()) avatar.setAvatarResource(AvatarView.DEFAULT_AVATAR);
        else if (url.startsWith("/")) avatar.setAvatarResource(url);
        else avatar.setAvatarUrl(url);
        row.add(avatar, BorderLayout.WEST);
        String role = roleText(member.getRole());
        String you = member.getUserId() == currentUserId ? " (bạn)" : "";
        JLabel text = new JLabel("<html><b>" + escape(member.displayName()) + you + "</b><br>"
                + "<span style='color:#718096'>" + (role.isEmpty() ? "Thành viên" : role)
                + (member.isOnline() ? " · đang trực tuyến" : "") + "</span></html>");
        text.setFont(MainTheme.font(Font.PLAIN, 12));
        row.add(text, BorderLayout.CENTER);

        boolean isOwner = GroupMemberDTO.OWNER.equals(myRole);
        boolean isAdmin = GroupMemberDTO.ADMIN.equals(myRole);
        boolean self = member.getUserId() == currentUserId;
        boolean canRemove = !self && !member.isOwner()
                && (isOwner || (isAdmin && GroupMemberDTO.MEMBER.equals(member.getRole())));
        boolean canTransfer = !self && isOwner;
        if (canRemove || canTransfer) {
            JButton more = MainTheme.iconButton(MainTheme.IconType.MORE, 16, MainTheme.NAVY,
                    "Thao tác với " + member.displayName());
            more.getAccessibleContext().setAccessibleName("Thao tác với " + member.displayName());
            JPopupMenu menu = new JPopupMenu();
            if (canTransfer) {
                JMenuItem transfer = new JMenuItem("Chuyển quyền chủ nhóm");
                transfer.addActionListener(event -> confirmTransfer(member));
                menu.add(transfer);
            }
            if (canRemove) {
                JMenuItem remove = new JMenuItem("Xóa khỏi nhóm");
                remove.setForeground(MainTheme.DANGER);
                remove.addActionListener(event -> confirmRemove(member));
                menu.add(remove);
            }
            more.addActionListener(event -> menu.show(more, 0, more.getHeight()));
            row.add(more, BorderLayout.EAST);
        }
        return row;
    }

    private static String roleText(String role) {
        if (GroupMemberDTO.OWNER.equals(role)) return "Chủ nhóm";
        if (GroupMemberDTO.ADMIN.equals(role)) return "Quản trị viên";
        return "";
    }

    private void askRename() {
        String current = nameLabel.getText();
        Object value = JOptionPane.showInputDialog(this, "Tên nhóm mới:", "Đổi tên nhóm",
                JOptionPane.PLAIN_MESSAGE, null, null, current);
        if (value == null) return;
        String name = value.toString().trim();
        if (name.isEmpty()) {
            showError("Tên nhóm không được để trống.");
            return;
        }
        if (!name.equals(current) && renameListener != null) renameListener.accept(name);
    }

    private void confirmRemove(GroupMemberDTO member) {
        int answer = JOptionPane.showConfirmDialog(this,
                "Xóa " + member.displayName() + " khỏi nhóm?\nNgười này sẽ không xem được hội thoại nhóm nữa.",
                "Xóa thành viên", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer == JOptionPane.OK_OPTION && removeListener != null) removeListener.accept(member);
    }

    private void confirmTransfer(GroupMemberDTO member) {
        int answer = JOptionPane.showConfirmDialog(this,
                "Chuyển quyền chủ nhóm cho " + member.displayName() + "?\nBạn sẽ trở thành thành viên thường.",
                "Chuyển quyền chủ nhóm", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.OK_OPTION && transferListener != null) transferListener.accept(member);
    }

    private void askLeave() {
        if (detail == null) return;
        List<GroupMemberDTO> others = detail.getMembers().stream()
                .filter(member -> member.getUserId() != currentUserId).toList();
        long successor = 0;
        if (GroupMemberDTO.OWNER.equals(myRole()) && !others.isEmpty()) {
            JComboBox<Object> choice = new JComboBox<>();
            choice.addItem("Tự động (quản trị viên hoặc thành viên tham gia sớm nhất)");
            for (GroupMemberDTO member : others) choice.addItem(new MemberChoice(member));
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.add(new JLabel("Bạn là chủ nhóm. Chọn người nhận quyền chủ nhóm:"), BorderLayout.NORTH);
            panel.add(choice, BorderLayout.CENTER);
            int answer = JOptionPane.showConfirmDialog(this, panel, "Rời nhóm",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) return;
            if (choice.getSelectedItem() instanceof MemberChoice selected) successor = selected.member().getUserId();
        } else {
            String extra = others.isEmpty() ? "\nBạn là người cuối cùng, nhóm sẽ được giải tán." : "";
            int answer = JOptionPane.showConfirmDialog(this,
                    "Rời nhóm này? Bạn sẽ không xem được hội thoại nhóm nữa." + extra,
                    "Rời nhóm", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) return;
        }
        if (leaveListener != null) leaveListener.accept(successor);
    }

    private record MemberChoice(GroupMemberDTO member) {
        @Override public String toString() {
            return member.displayName() + (GroupMemberDTO.ADMIN.equals(member.getRole()) ? " (quản trị viên)" : "");
        }
    }

    public void setBusy(boolean busy, String text) {
        renameButton.setEnabled(!busy);
        addButton.setEnabled(!busy && detail != null && detail.getMembers().size() < detail.getMaxMembers());
        leaveButton.setEnabled(!busy);
        statusLabel.setForeground(MainTheme.MUTED);
        statusLabel.setText(busy && text != null ? text : " ");
    }

    public void showError(String message) {
        statusLabel.setForeground(MainTheme.DANGER);
        statusLabel.setText(message == null || message.isBlank() ? "Đã xảy ra lỗi." : message);
    }

    public void setRenameListener(Consumer<String> listener) { this.renameListener = listener; }
    public void setAddMembersListener(Runnable listener) { this.addMembersListener = listener; }
    public void setRemoveListener(Consumer<GroupMemberDTO> listener) { this.removeListener = listener; }
    public void setTransferListener(Consumer<GroupMemberDTO> listener) { this.transferListener = listener; }
    public void setLeaveListener(LongConsumer listener) { this.leaveListener = listener; }

    private JLabel note(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(MainTheme.font(Font.PLAIN, 12));
        label.setForeground(MainTheme.MUTED);
        label.setBorder(new EmptyBorder(16, 8, 16, 8));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
