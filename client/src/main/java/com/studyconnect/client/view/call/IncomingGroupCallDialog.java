package com.studyconnect.client.view.call;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.GroupCallDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;


public class IncomingGroupCallDialog extends JDialog {
    private final String callId;
    private final long groupId;
    private boolean answered;

    public IncomingGroupCallDialog(Window owner, GroupCallDTO call, Runnable onJoin, Runnable onDecline) {
        super(owner, "Cuộc gọi nhóm", ModalityType.MODELESS);
        this.callId = call.getCallId();
        this.groupId = call.getGroupId();
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBorder(new EmptyBorder(20, 24, 18, 24));
        root.setBackground(MainTheme.SURFACE);

        String starter = call.getStartedByName() == null ? "Một thành viên" : call.getStartedByName();
        String group = call.getGroupName() == null ? "nhóm" : call.getGroupName();
        JLabel title = new JLabel("<html><b>" + escape(starter) + "</b> đang "
                + (call.isVideo() ? "gọi video" : "gọi thoại") + " trong nhóm <b>" + escape(group) + "</b></html>");
        title.setFont(MainTheme.font(Font.PLAIN, 15));
        JLabel detail = new JLabel(call.joinedCount() + "/" + call.getMaxParticipants() + " người đang tham gia");
        detail.setFont(MainTheme.font(Font.PLAIN, 13));
        detail.setForeground(MainTheme.MUTED);
        JPanel text = new JPanel(new GridLayout(2, 1, 0, 6));
        text.setOpaque(false);
        text.add(title);
        text.add(detail);
        root.add(text, BorderLayout.CENTER);

        JButton join = new JButton("Tham gia");
        join.setBackground(MainTheme.SUCCESS_SOLID);
        join.setForeground(MainTheme.ON_PRIMARY);
        JButton decline = new JButton("Từ chối");
        decline.setBackground(MainTheme.DANGER_SOLID);
        decline.setForeground(MainTheme.ON_PRIMARY);
        join.addActionListener(event -> answer(onJoin));
        decline.addActionListener(event -> answer(onDecline));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        actions.add(decline);
        actions.add(join);
        root.add(actions, BorderLayout.SOUTH);
        setContentPane(root);

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent event) {
                answer(onDecline);
            }
        });
        pack();
        setMinimumSize(new Dimension(380, getHeight()));
        setLocationRelativeTo(owner);
    }

    public String getCallId() {
        return callId;
    }

    public long getGroupId() {
        return groupId;
    }

    private void answer(Runnable action) {
        if (answered) return;
        answered = true;
        dispose();
        if (action != null) action.run();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
