package com.studyconnect.server.view;

import javax.swing.*;
import java.awt.*;
import java.util.Map;


public class InfoCardPanel extends JPanel {
    private final JPanel rows = new JPanel(new GridBagLayout());
    /** Chú thích tự xuống dòng theo độ rộng thẻ, để không bị cắt chữ khi cửa sổ hẹp hoặc phóng to (spec §38). */
    private final JTextArea note = new JTextArea(" ");

    public InfoCardPanel(String title) {
        setLayout(new BorderLayout(0, 10));
        setBackground(ServerTheme.BACKGROUND);
        JPanel card = ServerTheme.card(new BorderLayout(0, 12));
        JLabel heading = new JLabel(title);
        heading.setFont(ServerTheme.font(Font.BOLD, 16));
        heading.setForeground(ServerTheme.NAVY);
        rows.setOpaque(false);
        note.setFont(ServerTheme.font(Font.PLAIN, 12));
        note.setForeground(ServerTheme.MUTED);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setEditable(false);
        note.setFocusable(false);
        note.setOpaque(false);
        note.setBorder(null);
        card.add(heading, BorderLayout.NORTH);
        card.add(rows, BorderLayout.CENTER);
        card.add(note, BorderLayout.SOUTH);
        add(card, BorderLayout.NORTH);
    }

    public void setValues(Map<String, String> values) {
        rows.removeAll();
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(4, 0, 4, 24);
        int row = 0;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            constraints.gridy = row++;
            constraints.gridx = 0;
            constraints.weightx = 0;
            JLabel key = new JLabel(entry.getKey());
            key.setFont(ServerTheme.font(Font.PLAIN, 13));
            key.setForeground(ServerTheme.MUTED);
            rows.add(key, constraints);
            constraints.gridx = 1;
            constraints.weightx = 1;
            JLabel value = new JLabel(entry.getValue());
            value.setFont(ServerTheme.font(Font.BOLD, 13));
            value.setForeground(ServerTheme.TEXT);
            rows.add(value, constraints);
        }
        rows.revalidate();
        rows.repaint();
    }

    public void setNote(String text) {
        note.setText(text == null || text.isBlank() ? " " : text);
    }
}
