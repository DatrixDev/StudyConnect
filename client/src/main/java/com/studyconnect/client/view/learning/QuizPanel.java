package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** Tab "Trắc nghiệm": danh sách đề, chi tiết và lịch sử làm bài; chuyển sang màn làm bài / kết quả khi bắt đầu. */
public class QuizPanel extends JPanel {
    private final LearningPage page;
    private final CardLayout screens = new CardLayout();
    private final QuizPlayer player;

    private final DefaultListModel<QuizDTO> model = new DefaultListModel<>();
    private final JList<QuizDTO> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final CardLayout listCards = new CardLayout();
    private final JPanel listHost = new JPanel(listCards);
    private final StateView listState = new StateView();
    private final JButton createButton = MainTheme.textButton("Tạo đề mới", true);

    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailHost = new JPanel(detailCards);
    private final LearningUi.Message detailMessage = new LearningUi.Message();
    private final JLabel title = LearningUi.title(" ", 17);
    private final JLabel meta = LearningUi.muted(" ");
    private final JLabel state = new JLabel(" ");
    private final LearningUi.Tile attemptsTile = new LearningUi.Tile("Lần làm bài");
    private final LearningUi.Tile bestTile = new LearningUi.Tile("Điểm cao nhất");
    private final LearningUi.Tile lastTile = new LearningUi.Tile("Lần gần nhất");
    private final JButton examButton = MainTheme.textButton("Làm bài kiểm tra", true);
    private final JButton practiceButton = MainTheme.textButton("Luyện tập", false);
    private final JButton resumeButton = MainTheme.textButton("Làm tiếp", true);
    private final JButton renameButton = MainTheme.textButton("Đổi tên", false);
    private final JButton cancelButton = MainTheme.textButton("Hủy tạo đề", false);
    private final JButton deleteButton = MainTheme.textButton("Xóa", false);
    private final DefaultListModel<QuizAttemptDTO> history = new DefaultListModel<>();
    private final JList<QuizAttemptDTO> historyList = new JList<>(history);
    private final JLabel historyEmpty = LearningUi.muted("Chưa có lần làm bài nào.");
    private QuizDTO current;
    private boolean suppressSelection;

    QuizPanel(LearningPage page) {
        this.page = page;
        this.player = new QuizPlayer(page, this::showLibrary);
        setLayout(screens);
        setOpaque(false);
        JPanel library = new JPanel(new BorderLayout(14, 0));
        library.setOpaque(false);
        library.add(listCard(), BorderLayout.WEST);
        library.add(detailCard(), BorderLayout.CENTER);
        add(library, "library");
        add(player, "player");
        listState.showEmpty("Chưa tải danh sách đề.", null);
        showListState();
        showDetailMessage("Chọn một đề để làm bài, hoặc bấm \"Tạo đề mới\".");
    }

    private JComponent listCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 10));
        card.setPreferredSize(new Dimension(330, 0));
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.add(LearningUi.title("Đề trắc nghiệm", 15), BorderLayout.CENTER);
        createButton.addActionListener(event -> page.openGenerator(LearningCommandDTO.KIND_QUIZ, null));
        header.add(createButton, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);
        list.setCellRenderer(new Renderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Danh sách đề trắc nghiệm");
        list.addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || suppressSelection) return;
            QuizDTO selected = list.getSelectedValue();
            if (selected != null && page.actions() != null) {
                current = selected;
                render(selected);
                page.actions().openQuiz(selected.getId());
            }
        });
        listHost.setOpaque(false);
        listHost.add(MainTheme.scrollPane(list), "list");
        listState.setTextWidth(240);
        listHost.add(listState, "state");
        card.add(listHost, BorderLayout.CENTER);
        return card;
    }

    private JComponent detailCard() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout());
        JPanel view = new JPanel(new BorderLayout(0, 12));
        view.setOpaque(false);
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        state.setFont(MainTheme.font(Font.BOLD, 12));
        for (JComponent component : new JComponent[]{title, meta, state}) {
            component.setAlignmentX(LEFT_ALIGNMENT);
            top.add(component);
            top.add(Box.createVerticalStrut(4));
        }
        JPanel tiles = new JPanel(new GridLayout(1, 3, 10, 0));
        tiles.setOpaque(false);
        tiles.setAlignmentX(LEFT_ALIGNMENT);
        tiles.add(attemptsTile);
        tiles.add(bestTile);
        tiles.add(lastTile);
        tiles.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        top.add(Box.createVerticalStrut(6));
        top.add(tiles);
        top.add(Box.createVerticalStrut(8));
        JPanel buttons = LearningUi.row(FlowLayout.LEFT, 6);
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        resumeButton.addActionListener(event -> {
            if (current != null && current.getOpenAttemptId() != null && page.actions() != null) {
                page.actions().openAttempt(current.getOpenAttemptId());
            }
        });
        examButton.setToolTipText("Đáp án và giải thích hiện sau khi nộp bài; có thể đổi đáp án trước khi nộp");
        examButton.addActionListener(event -> start(LearningCommandDTO.QUIZ_EXAM));
        practiceButton.setToolTipText("Xem đáp án và giải thích ngay sau mỗi câu");
        practiceButton.addActionListener(event -> start(LearningCommandDTO.QUIZ_PRACTICE));
        renameButton.addActionListener(event -> {
            if (current == null || page.actions() == null) return;
            String value = LearningUi.askTitle(this, "Tên đề:", current.getTitle(), LearningCommandDTO.MAX_TITLE_LENGTH);
            if (value != null) page.actions().renameQuiz(current.getId(), value);
        });
        cancelButton.addActionListener(event -> {
            if (current != null && page.actions() != null) page.actions().cancel(LearningCommandDTO.KIND_QUIZ, current.getId());
        });
        deleteButton.setForeground(MainTheme.DANGER);
        deleteButton.addActionListener(event -> {
            if (current == null || page.actions() == null) return;
            if (LearningUi.confirm(this, "Xóa đề \"" + current.getTitle() + "\" và toàn bộ lịch sử làm bài?",
                    "Xóa đề trắc nghiệm")) {
                page.actions().deleteQuiz(current.getId());
            }
        });
        for (JButton button : new JButton[]{resumeButton, examButton, practiceButton, renameButton, cancelButton,
                deleteButton}) {
            buttons.add(button);
        }
        top.add(buttons);
        view.add(top, BorderLayout.NORTH);

        JPanel historyPanel = new JPanel(new BorderLayout(0, 6));
        historyPanel.setOpaque(false);
        historyPanel.add(LearningUi.title("Lịch sử làm bài", 14), BorderLayout.NORTH);
        historyList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> source, Object value, int index, boolean selected,
                                                          boolean focused) {
                Component component = super.getListCellRendererComponent(source, describe((QuizAttemptDTO) value), index,
                        selected, focused);
                setBorder(new EmptyBorder(6, 8, 6, 8));
                setFont(MainTheme.font(Font.PLAIN, 13));
                return component;
            }
        });
        historyList.setToolTipText("Bấm đúp để xem lại bài làm");
        historyList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                QuizAttemptDTO attempt = historyList.getSelectedValue();
                if (event.getClickCount() == 2 && attempt != null && page.actions() != null) {
                    page.actions().openAttempt(attempt.getId());
                }
            }
        });
        JPanel historyBody = new JPanel(new BorderLayout());
        historyBody.setOpaque(false);
        historyBody.add(MainTheme.scrollPane(historyList), BorderLayout.CENTER);
        historyBody.add(historyEmpty, BorderLayout.SOUTH);
        historyPanel.add(historyBody, BorderLayout.CENTER);
        view.add(historyPanel, BorderLayout.CENTER);

        detailHost.setOpaque(false);
        detailHost.add(view, "view");
        detailHost.add(detailMessage, "message");
        card.add(detailHost, BorderLayout.CENTER);
        return card;
    }

    private void start(String mode) {
        if (current != null && page.actions() != null) page.actions().startQuiz(current.getId(), mode);
    }

    void setGeneratorAvailable(boolean available) {
        createButton.setEnabled(available);
        createButton.setToolTipText(available ? null : "Server chưa cấu hình workflow tạo đề (NEXORA_QUIZ_URL)");
    }

    public void showLoading() {
        if (model.isEmpty()) {
            listState.showLoading("Đang tải đề trắc nghiệm...");
            showListState();
        }
    }

    public void showError(String text) {
        if (model.isEmpty()) {
            listState.showError(text, page.actions() == null ? null : this::reload);
            showListState();
        } else {
            page.showNotice(text, true);
        }
    }

    /** "Thử lại": tải lại danh sách như khi mở tab Trắc nghiệm. */
    private void reload() {
        if (page.actions() != null) page.actions().tabShown(LearningPage.TAB_QUIZ);
    }

    public void setQuizzes(List<QuizDTO> quizzes) {
        suppressSelection = true;
        try {
            model.clear();
            if (quizzes != null) for (QuizDTO quiz : quizzes) model.addElement(quiz);
            if (current != null) select(current.getId());
        } finally {
            suppressSelection = false;
        }
        if (model.isEmpty()) {
            showEmptyList();
        } else {
            listCards.show(listHost, "list");
        }
    }

    private void showEmptyList() {
        listState.showEmpty("Chưa có đề nào.",
                "Tạo đề từ tài liệu, tệp trên máy, chủ đề hoặc cuộc trò chuyện Nexora.");
        showListState();
    }

    private void select(long id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == id) {
                list.setSelectedIndex(i);
                return;
            }
        }
    }

    /** Chi tiết đề (không có đáp án) và lịch sử làm bài của đề. */
    public void showQuiz(QuizDTO quiz, List<QuizAttemptDTO> attempts) {
        if (quiz == null) return;
        current = quiz;
        suppressSelection = true;
        try {
            for (int i = 0; i < model.size(); i++) if (model.get(i).getId() == quiz.getId()) model.set(i, quiz);
            select(quiz.getId());
        } finally {
            suppressSelection = false;
        }
        render(quiz);
        history.clear();
        if (attempts != null) for (QuizAttemptDTO attempt : attempts) history.addElement(attempt);
        historyEmpty.setVisible(history.isEmpty());
    }

    private void render(QuizDTO quiz) {
        title.setText(LearningUi.wrap(quiz.getTitle(), 560));
        meta.setText(LearningUi.wrap(LearningUi.meta(LearningUi.sourceText(quiz.getSource(), quiz.getTopic()),
                quiz.getScope() == null || quiz.getScope().isBlank() ? null : "Phạm vi: " + quiz.getScope(),
                LearningCommandDTO.difficultyLabel(quiz.getDifficulty()), LearningCommandDTO.languageLabel(quiz.getLanguage()),
                LearningUi.dateTime(quiz.getCreatedAt())), 560));
        boolean ready = LearningUi.READY.equals(quiz.getStatus());
        boolean pending = LearningUi.PENDING.equals(quiz.getStatus());
        String stateText;
        if (ready) {
            stateText = quiz.getQuestionCount() + " câu hỏi" + (quiz.getQuestionCount() < quiz.getRequestedCount()
                    ? " (yêu cầu " + quiz.getRequestedCount() + "; Server đã loại câu không hợp lệ)" : "");
        } else if (pending) {
            stateText = "Nexora đang soạn đề... Đề sẽ tự cập nhật khi xong.";
        } else {
            stateText = quiz.getErrorMessage() == null ? LearningUi.statusText(quiz.getStatus(), null) : quiz.getErrorMessage();
        }
        state.setText(LearningUi.wrap(stateText, 560));
        state.setForeground(ready ? MainTheme.TEAL_DARK : LearningUi.statusColor(quiz.getStatus()));
        attemptsTile.set(String.valueOf(quiz.getAttempts()));
        bestTile.set(quiz.getBestPercent() == null ? "--" : quiz.getBestPercent() + "%");
        lastTile.set(quiz.getLastPercent() == null ? "--" : quiz.getLastPercent() + "%");
        boolean open = quiz.getOpenAttemptId() != null;
        resumeButton.setVisible(ready && open);
        examButton.setVisible(ready && !open);
        practiceButton.setVisible(ready && !open);
        renameButton.setVisible(!pending);
        cancelButton.setVisible(pending);
        detailCards.show(detailHost, "view");
    }

    public void quizRemoved(long id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).getId() == id) {
                model.remove(i);
                break;
            }
        }
        if (current != null && current.getId() == id) {
            current = null;
            history.clear();
            showDetailMessage("Đã xóa đề.");
            showLibrary();
        }
        if (model.isEmpty()) showEmptyList();
    }

    /** Hiển thị lần làm bài (bắt đầu, sau mỗi câu trả lời, sau khi nộp, hoặc khi mở lại từ lịch sử). */
    public void showAttempt(QuizAttemptDTO attempt) {
        if (attempt == null) return;
        player.show(attempt);
        screens.show(this, "player");
    }

    /** Lưu đáp án / nộp bài thất bại: mở khóa màn làm bài. */
    public void attemptFailed(String message) {
        player.setBusy(false);
        page.showNotice(message, true);
    }

    public void showLibrary() {
        screens.show(this, "library");
        if (current != null && page.actions() != null) page.actions().openQuiz(current.getId());
    }

    public Long currentId() {
        return current == null ? null : current.getId();
    }

    public Long activeAttemptId() {
        QuizAttemptDTO attempt = player.attempt();
        return player.isShowing() && attempt != null ? attempt.getId() : null;
    }

    static String describe(QuizAttemptDTO attempt) {
        String mode = LearningCommandDTO.QUIZ_PRACTICE.equals(attempt.getMode()) ? "Luyện tập" : "Kiểm tra";
        if (!attempt.submitted()) return LearningUi.dateTime(attempt.getStartedAt()) + " • " + mode + " • Đang làm";
        Integer percent = attempt.percent();
        return LearningUi.dateTime(attempt.getSubmittedAt() == null ? attempt.getStartedAt() : attempt.getSubmittedAt())
                + " • " + mode + " • " + (attempt.getScore() == null ? 0 : attempt.getScore()) + "/" + attempt.getTotal()
                + (percent == null ? "" : " (" + percent + "%)")
                + (attempt.getDurationSeconds() == null ? "" : " • " + QuizPlayer.duration(attempt.getDurationSeconds()));
    }

    static String describe(QuizDTO quiz) {
        return quiz.getTitle() + " — " + (LearningUi.READY.equals(quiz.getStatus())
                ? quiz.getQuestionCount() + " câu" : LearningUi.statusText(quiz.getStatus(), quiz.getJobStatus()))
                + (quiz.getBestPercent() == null ? "" : " — cao nhất " + quiz.getBestPercent() + "%");
    }

    private void showListState() {
        listCards.show(listHost, "state");
    }

    private void showDetailMessage(String text) {
        detailMessage.show(text, false);
        detailCards.show(detailHost, "message");
    }

    // Kiểm thử
    QuizPlayer player() {
        return player;
    }

    List<String> rows() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) rows.add(describe(model.get(i)));
        return rows;
    }

    List<String> historyRows() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) rows.add(describe(history.get(i)));
        return rows;
    }

    String stateText() {
        return state.getText().replaceAll("<[^>]+>", "");
    }

    boolean startVisible() {
        return examButton.isVisible() && practiceButton.isVisible();
    }

    boolean resumeVisible() {
        return resumeButton.isVisible();
    }

    private static final class Renderer extends JPanel implements ListCellRenderer<QuizDTO> {
        private final JLabel name = new JLabel();
        private final JLabel sub = new JLabel();
        private final JLabel badge = new JLabel();

        Renderer() {
            super(new BorderLayout(8, 2));
            setBorder(new EmptyBorder(8, 8, 8, 8));
            name.setFont(MainTheme.font(Font.BOLD, 13));
            name.setForeground(MainTheme.TEXT);
            sub.setFont(MainTheme.font(Font.PLAIN, 12));
            sub.setForeground(MainTheme.MUTED);
            badge.setFont(MainTheme.font(Font.BOLD, 11));
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(name);
            text.add(sub);
            add(text, BorderLayout.CENTER);
            add(badge, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends QuizDTO> source, QuizDTO quiz, int index,
                                                      boolean selected, boolean focused) {
            name.setText(quiz.getTitle());
            boolean ready = LearningUi.READY.equals(quiz.getStatus());
            sub.setText(LearningUi.meta(ready ? quiz.getQuestionCount() + " câu" : null,
                    LearningCommandDTO.difficultyLabel(quiz.getDifficulty()), LearningUi.dateTime(quiz.getCreatedAt())));
            if (ready) {
                badge.setText(quiz.getBestPercent() == null ? "Chưa làm" : quiz.getBestPercent() + "%");
                badge.setForeground(quiz.getBestPercent() == null ? MainTheme.MUTED : MainTheme.TEAL_DARK);
            } else {
                badge.setText(LearningUi.statusText(quiz.getStatus(), quiz.getJobStatus()));
                badge.setForeground(LearningUi.statusColor(quiz.getStatus()));
            }
            setBackground(selected ? MainTheme.MINT : MainTheme.SURFACE);
            setOpaque(true);
            getAccessibleContext().setAccessibleName(describe(quiz));
            return this;
        }
    }
}
