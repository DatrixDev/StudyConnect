package com.studyconnect.client.view.document;

import com.studyconnect.client.view.component.MainTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.IntConsumer;

/**
 * Trang "Tài liệu học tập": Thư viện, Đóng góp của tôi, Bảng xếp hạng.
 * Khi Server chưa hỗ trợ thống kê, chỉ hiện Thư viện (không có tab dẫn tới màn hình không dùng được).
 */
public class DocumentsPage extends JPanel {
    public static final int TAB_LIBRARY = 0;
    public static final int TAB_CONTRIBUTION = 1;
    public static final int TAB_LEADERBOARD = 2;

    private final DocumentLibraryPanel library;
    private final ContributionPanel contribution;
    private final LeaderboardPanel leaderboard;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel body = new JPanel(new BorderLayout());
    private final JLabel subtitle = new JLabel(" ");
    private IntConsumer tabListener;
    private boolean statsAvailable;

    public DocumentsPage(DocumentLibraryPanel library, ContributionPanel contribution, LeaderboardPanel leaderboard) {
        super(new BorderLayout(0, 10));
        this.library = library;
        this.contribution = contribution;
        this.leaderboard = leaderboard;
        setBackground(MainTheme.BACKGROUND);
        setBorder(new EmptyBorder(18, 22, 18, 22));
        library.useEmbeddedLayout(true);

        JPanel header = new JPanel(new GridLayout(2, 1, 0, 2));
        header.setOpaque(false);
        JLabel title = new JLabel("Tài liệu học tập");
        title.setFont(MainTheme.font(Font.BOLD, 22));
        title.setForeground(MainTheme.TEXT);
        subtitle.setFont(MainTheme.font(Font.PLAIN, 12));
        subtitle.setForeground(MainTheme.MUTED);
        header.add(title);
        header.add(subtitle);
        add(header, BorderLayout.NORTH);

        tabs.setFont(MainTheme.font(Font.BOLD, 13));
        contribution.setBorder(new EmptyBorder(10, 0, 0, 0));
        leaderboard.setBorder(new EmptyBorder(10, 0, 0, 0));
        tabs.addChangeListener(event -> {
            if (tabListener != null && statsAvailable) tabListener.accept(tabs.getSelectedIndex());
        });
        body.setOpaque(false);
        add(body, BorderLayout.CENTER);
        setStatsAvailable(false);
    }

    public void setTabListener(IntConsumer listener) {
        this.tabListener = listener;
    }

    /** Server có FEATURE_DOCUMENT_STATS: hiện thêm hai tab thống kê. */
    public void setStatsAvailable(boolean available) {
        if (available == statsAvailable && body.getComponentCount() > 0) return;
        statsAvailable = available;
        body.removeAll();
        tabs.removeAll();
        if (available) {
            tabs.addTab("Thư viện", library);
            tabs.addTab("Đóng góp của tôi", contribution);
            tabs.addTab("Bảng xếp hạng", leaderboard);
            body.add(tabs, BorderLayout.CENTER);
            subtitle.setText("Chia sẻ, tìm và tải tài liệu; theo dõi đóng góp và bảng xếp hạng.");
        } else {
            body.add(library, BorderLayout.CENTER);
            subtitle.setText("Chia sẻ, tìm và tải tài liệu học tập.");
        }
        body.revalidate();
        body.repaint();
    }

    public boolean isStatsAvailable() {
        return statsAvailable;
    }

    public int getSelectedTab() {
        return statsAvailable ? tabs.getSelectedIndex() : TAB_LIBRARY;
    }

    public void selectTab(int index) {
        if (statsAvailable && index >= 0 && index < tabs.getTabCount()) tabs.setSelectedIndex(index);
    }

    public int tabCount() {
        return statsAvailable ? tabs.getTabCount() : 1;
    }

    public DocumentLibraryPanel library() {
        return library;
    }

    public ContributionPanel contribution() {
        return contribution;
    }

    public LeaderboardPanel leaderboard() {
        return leaderboard;
    }
}
