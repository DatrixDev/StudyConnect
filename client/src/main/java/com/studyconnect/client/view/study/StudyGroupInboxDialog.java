package com.studyconnect.client.view.study;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.StudyGroupRequestDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;


public class StudyGroupInboxDialog extends JDialog {
    private final MainTheme.VerticalPanel rows = new MainTheme.VerticalPanel();
    private final JLabel status = new JLabel("Đang tải...");
    private BiConsumer<StudyGroupRequestDTO, Boolean> respondListener;
    private Consumer<StudyGroupRequestDTO> cancelListener;
    private Consumer<StudyGroupRequestDTO> openListener;

    public StudyGroupInboxDialog(Window owner) {
        super(owner, "Lời mời & yêu cầu nhóm học tập", ModalityType.MODELESS);
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(14, 18, 14, 18));
        status.setForeground(MainTheme.MUTED);
        root.add(status, BorderLayout.NORTH);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(rows, BorderLayout.NORTH);
        root.add(MainTheme.scrollPane(wrap), BorderLayout.CENTER);
        JButton close = MainTheme.textButton("Đóng", false);
        close.addActionListener(event -> dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.setOpaque(false);
        bottom.add(close);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(560, 420);
        setLocationRelativeTo(owner);
    }

    public void setRespondListener(BiConsumer<StudyGroupRequestDTO, Boolean> listener) {
        this.respondListener = listener;
    }

    public void setCancelListener(Consumer<StudyGroupRequestDTO> listener) {
        this.cancelListener = listener;
    }

    public void setOpenListener(Consumer<StudyGroupRequestDTO> listener) {
        this.openListener = listener;
    }

    public void setError(String message) {
        status.setForeground(MainTheme.DANGER);
        status.setText("Không tải được: " + message);
    }

    public void setItems(List<StudyGroupRequestDTO> items) {
        rows.removeAll();
        status.setForeground(MainTheme.MUTED);
        status.setText(items.isEmpty() ? "Không có lời mời hay yêu cầu nào đang chờ." : items.size() + " mục đang chờ");
        for (StudyGroupRequestDTO item : items) {
            JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(6, 0, 6, 0));
            String text = item.isInvite()
                    ? "<html><b>" + StudyGroupsPanel.escape(item.getGroupName()) + "</b> — "
                    + StudyGroupsPanel.escape(item.getSubject()) + "<br><span style='color:#718096'>"
                    + StudyGroupsPanel.escape(item.getCreatedByName()) + " mời bạn • "
                    + StudyGroupsPanel.formatTime(item.getCreatedAt()) + "</span></html>"
                    : "<html><b>" + StudyGroupsPanel.escape(item.getGroupName()) + "</b> — "
                    + StudyGroupsPanel.escape(item.getSubject()) + "<br><span style='color:#718096'>Bạn đã xin tham gia • "
                    + StudyGroupsPanel.formatTime(item.getCreatedAt()) + "</span></html>";
            JLabel label = new JLabel(text);
            label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            label.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                    if (openListener != null) openListener.accept(item);
                }
            });
            row.add(label, BorderLayout.CENTER);
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            buttons.setOpaque(false);
            if (item.isInvite()) {
                JButton accept = MainTheme.textButton("Nhận lời", true);
                accept.addActionListener(event -> { if (respondListener != null) respondListener.accept(item, true); });
                JButton decline = MainTheme.textButton("Từ chối", false);
                decline.addActionListener(event -> { if (respondListener != null) respondListener.accept(item, false); });
                buttons.add(accept);
                buttons.add(decline);
            } else {
                JButton cancel = MainTheme.textButton("Hủy yêu cầu", false);
                cancel.addActionListener(event -> { if (cancelListener != null) cancelListener.accept(item); });
                buttons.add(cancel);
            }
            row.add(buttons, BorderLayout.EAST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
            rows.add(row);
        }
        rows.revalidate();
        rows.repaint();
    }
}
