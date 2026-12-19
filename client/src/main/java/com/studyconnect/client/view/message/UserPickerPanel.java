package com.studyconnect.client.view.message;

import com.studyconnect.client.view.component.AvatarView;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.UserDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;


public class UserPickerPanel extends JPanel {
    private final MainTheme.SearchField searchField = new MainTheme.SearchField("Tìm theo tên hoặc tên đăng nhập...");
    private final JPanel resultList = new JPanel();
    private final JLabel summary = new JLabel(" ");
    private final Map<Long, UserDTO> selected = new LinkedHashMap<>();
    private final Set<Long> excludedIds;
    private final int maxSelection;
    private final Timer searchTimer;
    private List<UserDTO> results = new ArrayList<>();
    private Consumer<String> searchListener;
    private Runnable selectionListener;
    private String statusText;

    public UserPickerPanel(Set<Long> excludedIds, int maxSelection) {
        super(new BorderLayout(0, 8));
        this.excludedIds = excludedIds == null ? Set.of() : Set.copyOf(excludedIds);
        this.maxSelection = Math.max(1, maxSelection);
        setOpaque(false);
        resultList.setLayout(new BoxLayout(resultList, BoxLayout.Y_AXIS));
        resultList.setBackground(Color.WHITE);
        JScrollPane scroll = MainTheme.scrollPane(resultList);
        scroll.setBorder(BorderFactory.createLineBorder(MainTheme.BORDER, 1, true));
        scroll.getViewport().setBackground(Color.WHITE);
        scroll.setPreferredSize(new Dimension(380, 260));
        summary.setFont(MainTheme.font(Font.PLAIN, 12));
        summary.setForeground(MainTheme.MUTED);
        add(searchField, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(summary, BorderLayout.SOUTH);
        searchTimer = new Timer(350, event -> fireSearch());
        searchTimer.setRepeats(false);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { searchTimer.restart(); }
            public void removeUpdate(DocumentEvent event) { searchTimer.restart(); }
            public void changedUpdate(DocumentEvent event) { searchTimer.restart(); }
        });
        updateSummary();
        render();
    }

    public void setSearchListener(Consumer<String> listener) {
        this.searchListener = listener;
    }

    public void setSelectionListener(Runnable listener) {
        this.selectionListener = listener;
    }


    public void searchNow() {
        searchTimer.stop();
        fireSearch();
    }

    private void fireSearch() {
        if (searchListener == null) return;
        setStatus("Đang tìm kiếm...");
        searchListener.accept(searchField.getText() == null ? "" : searchField.getText().trim());
    }

    public void setResults(List<UserDTO> users) {
        results = new ArrayList<>();
        if (users != null) {
            for (UserDTO user : users) {
                if (user != null && user.getId() > 0 && !excludedIds.contains(user.getId())) results.add(user);
            }
        }
        statusText = results.isEmpty() ? "Không tìm thấy người dùng phù hợp" : null;
        render();
    }

    public void setStatus(String text) {
        statusText = text;
        render();
    }

    public List<Long> getSelectedIds() {
        return new ArrayList<>(selected.keySet());
    }

    public List<UserDTO> getSelectedUsers() {
        return new ArrayList<>(selected.values());
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        searchField.setEnabled(enabled);
        for (Component component : resultList.getComponents()) setEnabledDeep(component, enabled);
    }

    private void setEnabledDeep(Component component, boolean enabled) {
        component.setEnabled(enabled);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) setEnabledDeep(child, enabled);
        }
    }

    private void render() {
        resultList.removeAll();
        List<UserDTO> rows = new ArrayList<>(selected.values());
        for (UserDTO user : results) {
            if (!selected.containsKey(user.getId())) rows.add(user);
        }
        for (UserDTO user : rows) resultList.add(row(user));
        if (statusText != null && !statusText.isBlank()) {
            JLabel label = new JLabel(statusText, SwingConstants.CENTER);
            label.setFont(MainTheme.font(Font.PLAIN, 12));
            label.setForeground(MainTheme.MUTED);
            label.setBorder(new EmptyBorder(16, 8, 16, 8));
            label.setAlignmentX(Component.LEFT_ALIGNMENT);
            label.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
            resultList.add(label);
        }
        resultList.revalidate();
        resultList.repaint();
    }

    private JComponent row(UserDTO user) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setBackground(Color.WHITE);
        row.setBorder(new EmptyBorder(5, 8, 5, 8));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
        JCheckBox check = new JCheckBox();
        check.setOpaque(false);
        check.setSelected(selected.containsKey(user.getId()));
        check.getAccessibleContext().setAccessibleName("Chọn " + name(user));
        check.addActionListener(event -> toggle(user, check));
        AvatarView avatar = new AvatarView(name(user), 30);
        avatar.setOnline(user.isOnline());
        String url = user.getAvatarUrl();
        if (url == null || url.isBlank()) avatar.setAvatarResource(AvatarView.DEFAULT_AVATAR);
        else if (url.startsWith("/")) avatar.setAvatarResource(url);
        else avatar.setAvatarUrl(url);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        left.setOpaque(false);
        left.add(check);
        left.add(avatar);
        JLabel text = new JLabel("<html><b>" + escape(name(user)) + "</b><br><span style='color:#718096'>@"
                + escape(user.getUsername() == null ? "" : user.getUsername())
                + (user.isOnline() ? " · đang trực tuyến" : "") + "</span></html>");
        text.setFont(MainTheme.font(Font.PLAIN, 12));
        row.add(left, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        text.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                if (!check.isEnabled()) return;
                check.setSelected(!check.isSelected());
                toggle(user, check);
            }
        });
        return row;
    }

    private void toggle(UserDTO user, JCheckBox check) {
        if (check.isSelected()) {
            if (selected.size() >= maxSelection) {
                check.setSelected(false);
                Toolkit.getDefaultToolkit().beep();
                summary.setForeground(MainTheme.DANGER);
                summary.setText("Chỉ chọn tối đa " + maxSelection + " người");
                return;
            }
            selected.put(user.getId(), user);
        } else {
            selected.remove(user.getId());
        }
        updateSummary();
        render();
        if (selectionListener != null) selectionListener.run();
    }

    private void updateSummary() {
        summary.setForeground(MainTheme.MUTED);
        summary.setText(selected.isEmpty() ? "Chưa chọn ai (tối đa " + maxSelection + " người)"
                : "Đã chọn " + selected.size() + "/" + maxSelection + ": "
                + String.join(", ", selected.values().stream().map(UserPickerPanel::name).toList()));
    }

    static String name(UserDTO user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        return user.getUsername() == null ? "Người dùng" : user.getUsername();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
