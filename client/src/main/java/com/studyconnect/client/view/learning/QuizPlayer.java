package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.QuizAttemptDTO;
import com.studyconnect.common.dto.QuizQuestionDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Làm bài và xem kết quả một lần làm bài. Đáp án đúng chỉ có khi Server đã trả về (sau khi nộp bài ở chế độ kiểm tra,
 * hoặc sau khi trả lời từng câu ở chế độ luyện tập); Client không tự chấm.
 */
final class QuizPlayer extends JPanel {
    private static final Color CORRECT_FILL = new Color(220, 252, 231);
    private static final Color WRONG_FILL = new Color(254, 226, 226);

    private final LearningPage page;
    private final Runnable back;
    private final CardLayout cards = new CardLayout();

    private final JLabel playTitle = LearningUi.title(" ", 17);
    private final JLabel playMeta = LearningUi.muted(" ");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel questionNumber = new JLabel(" ");
    private final JLabel questionText = new JLabel(" ");
    private final JPanel options = new JPanel();
    private final JLabel feedback = new JLabel(" ");
    private final JPanel navigator = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
    private final JButton previous = MainTheme.textButton("Câu trước", false);
    private final JButton next = MainTheme.textButton("Câu sau", false);
    private final JButton submit = MainTheme.textButton("Nộp bài", true);
    private final JButton exit = MainTheme.textButton("Để sau", false);
    private final List<JRadioButton> optionButtons = new ArrayList<>();

    private final JLabel resultTitle = LearningUi.title(" ", 17);
    private final JLabel score = new JLabel(" ");
    private final JLabel resultMeta = LearningUi.muted(" ");
    private final MainTheme.VerticalPanel review = new MainTheme.VerticalPanel();
    private final JButton retryExam = MainTheme.textButton("Làm lại (kiểm tra)", true);
    private final JButton retryPractice = MainTheme.textButton("Luyện tập", false);
    private final JCheckBox wrongOnly = new JCheckBox("Chỉ xem câu sai");

    private QuizAttemptDTO attempt;
    private int index;
    private boolean busy;

    QuizPlayer(LearningPage page, Runnable back) {
        this.page = page;
        this.back = back;
        setLayout(cards);
        setOpaque(false);
        add(playView(), "play");
        add(resultView(), "result");
        installKeys();
    }

    private JComponent playView() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 12));
        JPanel header = new JPanel(new BorderLayout(10, 4));
        header.setOpaque(false);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        titles.setOpaque(false);
        titles.add(playTitle);
        titles.add(playMeta);
        header.add(titles, BorderLayout.CENTER);
        exit.setToolTipText("Bài làm được lưu trên Server, có thể làm tiếp sau");
        exit.addActionListener(event -> back.run());
        header.add(exit, BorderLayout.EAST);
        progress.setForeground(MainTheme.TEAL);
        progress.setStringPainted(true);
        header.add(progress, BorderLayout.SOUTH);
        card.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        questionNumber.setFont(MainTheme.font(Font.BOLD, 13));
        questionNumber.setForeground(MainTheme.TEAL_DARK);
        questionText.setFont(MainTheme.font(Font.BOLD, 16));
        questionText.setForeground(MainTheme.TEXT);
        options.setOpaque(false);
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        feedback.setFont(MainTheme.font(Font.PLAIN, 13));
        for (JComponent component : new JComponent[]{questionNumber, questionText, options, feedback}) {
            component.setAlignmentX(LEFT_ALIGNMENT);
            body.add(component);
            body.add(Box.createVerticalStrut(10));
        }
        card.add(MainTheme.scrollPane(body), BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(10, 6));
        south.setOpaque(false);
        navigator.setOpaque(false);
        south.add(navigator, BorderLayout.CENTER);
        JPanel buttons = LearningUi.row(FlowLayout.RIGHT, 6);
        previous.addActionListener(event -> go(index - 1));
        next.addActionListener(event -> go(index + 1));
        submit.addActionListener(event -> confirmSubmit());
        buttons.add(previous);
        buttons.add(next);
        buttons.add(submit);
        south.add(buttons, BorderLayout.SOUTH);
        card.add(south, BorderLayout.SOUTH);
        return card;
    }

    private JComponent resultView() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 12));
        JPanel header = new JPanel(new BorderLayout(10, 4));
        header.setOpaque(false);
        JPanel titles = new JPanel(new GridLayout(3, 1, 0, 2));
        titles.setOpaque(false);
        score.setFont(MainTheme.font(Font.BOLD, 26));
        score.setForeground(MainTheme.TEAL_DARK);
        titles.add(resultTitle);
        titles.add(score);
        titles.add(resultMeta);
        header.add(titles, BorderLayout.CENTER);
        JPanel buttons = LearningUi.row(FlowLayout.RIGHT, 6);
        JButton backButton = MainTheme.textButton("Về danh sách đề", false);
        backButton.addActionListener(event -> back.run());
        retryExam.addActionListener(event -> restart(LearningCommandDTO.QUIZ_EXAM));
        retryPractice.addActionListener(event -> restart(LearningCommandDTO.QUIZ_PRACTICE));
        wrongOnly.setOpaque(false);
        wrongOnly.addActionListener(event -> renderReview());
        buttons.add(wrongOnly);
        buttons.add(backButton);
        buttons.add(retryPractice);
        buttons.add(retryExam);
        header.add(buttons, BorderLayout.SOUTH);
        card.add(header, BorderLayout.NORTH);
        review.setOpaque(false);
        review.setBorder(new EmptyBorder(0, 0, 0, 6));
        card.add(MainTheme.scrollPane(review), BorderLayout.CENTER);
        return card;
    }

    /** Phím tắt khi làm bài: 1–6 chọn đáp án, ←/→ chuyển câu. */
    private void installKeys() {
        InputMap input = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();
        for (int i = 1; i <= 6; i++) {
            int choice = i - 1;
            input.put(KeyStroke.getKeyStroke(Character.forDigit(i, 10)), "choose" + i);
            actions.put("choose" + i, new AbstractAction() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent event) {
                    if (isPlaying() && choice < optionButtons.size() && optionButtons.get(choice).isEnabled()) {
                        optionButtons.get(choice).doClick();
                    }
                }
            });
        }
        input.put(KeyStroke.getKeyStroke("LEFT"), "previous");
        input.put(KeyStroke.getKeyStroke("RIGHT"), "next");
        actions.put("previous", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (isPlaying()) go(index - 1);
            }
        });
        actions.put("next", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (isPlaying()) go(index + 1);
            }
        });
    }

    private boolean isPlaying() {
        return isShowing() && attempt != null && !attempt.submitted();
    }

    /** Hiển thị lần làm bài (đang làm hoặc đã nộp). Giữ câu đang xem khi cùng một lần làm bài được cập nhật. */
    void show(QuizAttemptDTO value) {
        boolean same = attempt != null && value != null && attempt.getId() == value.getId();
        attempt = value;
        busy = false;
        if (value == null) return;
        if (value.submitted()) {
            renderResult();
            cards.show(this, "result");
            return;
        }
        if (!same) index = firstUnanswered();
        renderQuestion();
        cards.show(this, "play");
    }

    void setBusy(boolean value) {
        busy = value;
        submit.setEnabled(!value);
        for (JRadioButton button : optionButtons) button.setEnabled(!value && canAnswer(current()));
    }

    QuizAttemptDTO attempt() {
        return attempt;
    }

    private boolean practice() {
        return LearningCommandDTO.QUIZ_PRACTICE.equals(attempt.getMode());
    }

    private int firstUnanswered() {
        List<QuizQuestionDTO> questions = attempt.getQuestions();
        for (int i = 0; i < questions.size(); i++) {
            QuizAttemptDTO.Answer answer = attempt.answerFor(questions.get(i).getId());
            if (answer == null || answer.getSelectedIndex() == null) return i;
        }
        return 0;
    }

    private QuizQuestionDTO current() {
        List<QuizQuestionDTO> questions = attempt == null ? List.of() : attempt.getQuestions();
        return index >= 0 && index < questions.size() ? questions.get(index) : null;
    }

    private boolean canAnswer(QuizQuestionDTO question) {
        if (question == null || attempt == null || attempt.submitted()) return false;
        if (!practice()) return true;
        QuizAttemptDTO.Answer answer = attempt.answerFor(question.getId());
        return answer == null || answer.getSelectedIndex() == null;
    }

    private void go(int target) {
        if (attempt == null || target < 0 || target >= attempt.getQuestions().size()) return;
        index = target;
        renderQuestion();
    }

    private int answeredCount() {
        int count = 0;
        for (QuizQuestionDTO question : attempt.getQuestions()) {
            QuizAttemptDTO.Answer answer = attempt.answerFor(question.getId());
            if (answer != null && answer.getSelectedIndex() != null) count++;
        }
        return count;
    }

    private void renderQuestion() {
        List<QuizQuestionDTO> questions = attempt.getQuestions();
        int total = questions.size();
        QuizQuestionDTO question = current();
        playTitle.setText(LearningUi.wrap(attempt.getQuizTitle(), 600));
        playMeta.setText((practice() ? "Luyện tập: xem đáp án ngay sau mỗi câu" : "Kiểm tra: đáp án hiện sau khi nộp bài")
                + " • Bắt đầu " + LearningUi.dateTime(attempt.getStartedAt()));
        int answered = answeredCount();
        progress.setMaximum(Math.max(1, total));
        progress.setValue(answered);
        progress.setString("Đã trả lời " + answered + "/" + total);
        options.removeAll();
        optionButtons.clear();
        feedback.setText(" ");
        if (question == null) {
            questionNumber.setText(" ");
            questionText.setText("Đề không có câu hỏi.");
            options.revalidate();
            return;
        }
        questionNumber.setText(LearningUi.meta("Câu " + (index + 1) + "/" + total,
                LearningCommandDTO.difficultyLabel(question.getDifficulty()),
                question.getSourcePage() == null ? null : "Trang " + question.getSourcePage()));
        questionText.setText(LearningUi.wrap(question.getQuestion(), 620));
        QuizAttemptDTO.Answer answer = attempt.answerFor(question.getId());
        Integer selected = answer == null ? null : answer.getSelectedIndex();
        Integer correct = question.getCorrectIndex();
        boolean enabled = canAnswer(question) && !busy;
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < question.getOptions().size(); i++) {
            int choice = i;
            JRadioButton button = new JRadioButton(LearningUi.wrap((char) ('A' + i) + ". " + question.getOptions().get(i),
                    580));
            button.setFont(MainTheme.font(Font.PLAIN, 14));
            button.setForeground(MainTheme.TEXT);
            button.setBorder(new EmptyBorder(8, 10, 8, 10));
            button.setOpaque(true);
            button.setBackground(Color.WHITE);
            if (correct != null && correct == i) button.setBackground(CORRECT_FILL);
            else if (correct != null && selected != null && selected == i) button.setBackground(WRONG_FILL);
            button.setSelected(selected != null && selected == i);
            button.setEnabled(enabled);
            button.setAlignmentX(LEFT_ALIGNMENT);
            button.setMaximumSize(new Dimension(Integer.MAX_VALUE, button.getPreferredSize().height));
            button.addActionListener(event -> choose(question, choice));
            group.add(button);
            optionButtons.add(button);
            options.add(button);
            options.add(Box.createVerticalStrut(4));
        }
        if (correct != null && selected != null) {
            boolean right = correct.intValue() == selected.intValue();
            String explanation = question.getExplanation() == null || question.getExplanation().isBlank()
                    ? "" : " " + question.getExplanation();
            feedback.setText(LearningUi.wrap((right ? "Chính xác!" : "Chưa đúng. Đáp án đúng là "
                    + (char) ('A' + correct) + ".") + explanation, 620));
            feedback.setForeground(right ? MainTheme.SUCCESS : MainTheme.DANGER);
        } else if (!practice() && selected != null) {
            feedback.setText("Đã lưu lựa chọn. Bạn có thể đổi đáp án trước khi nộp bài.");
            feedback.setForeground(MainTheme.MUTED);
        }
        previous.setEnabled(index > 0);
        next.setEnabled(index < total - 1);
        submit.setEnabled(!busy);
        renderNavigator();
        options.revalidate();
        options.repaint();
    }

    private void renderNavigator() {
        navigator.removeAll();
        List<QuizQuestionDTO> questions = attempt.getQuestions();
        for (int i = 0; i < questions.size(); i++) {
            int target = i;
            QuizAttemptDTO.Answer answer = attempt.answerFor(questions.get(i).getId());
            boolean answered = answer != null && answer.getSelectedIndex() != null;
            JToggleButton button = LearningUi.pill(String.valueOf(i + 1));
            button.setSelected(i == index);
            button.setBorder(new EmptyBorder(4, 9, 4, 9));
            if (answered) {
                button.putClientProperty(LearningUi.PILL_COLOR,
                        Boolean.FALSE.equals(answer.getCorrect()) ? MainTheme.DANGER : MainTheme.TEAL_DARK);
            }
            button.setToolTipText(answered ? "Đã trả lời" : "Chưa trả lời");
            button.getAccessibleContext().setAccessibleName("Câu " + (i + 1) + (answered ? ", đã trả lời" : ", chưa trả lời"));
            button.addActionListener(event -> go(target));
            navigator.add(button);
        }
        navigator.revalidate();
        navigator.repaint();
    }

    private void choose(QuizQuestionDTO question, int choice) {
        if (attempt == null || page.actions() == null || !canAnswer(question)) return;
        QuizAttemptDTO.Answer answer = attempt.answerFor(question.getId());
        if (answer != null && answer.getSelectedIndex() != null && answer.getSelectedIndex() == choice) return;
        setBusy(true);
        page.actions().answer(attempt.getId(), question.getId(), choice);
    }

    private void confirmSubmit() {
        if (attempt == null || page.actions() == null || busy) return;
        int missing = attempt.getQuestions().size() - answeredCount();
        String message = missing > 0
                ? "Còn " + missing + " câu chưa trả lời (tính là sai). Nộp bài?"
                : "Nộp bài? Sau khi nộp không thể đổi đáp án.";
        if (!LearningUi.confirm(this, message, "Nộp bài")) return;
        setBusy(true);
        page.actions().submit(attempt.getId());
    }

    private void restart(String mode) {
        if (attempt != null && page.actions() != null) page.actions().startQuiz(attempt.getQuizId(), mode);
    }

    private void renderResult() {
        resultTitle.setText(LearningUi.wrap(attempt.getQuizTitle(), 600));
        Integer percent = attempt.percent();
        int value = attempt.getScore() == null ? 0 : attempt.getScore();
        score.setText(value + "/" + attempt.getTotal() + (percent == null ? "" : " (" + percent + "%)"));
        score.setForeground(percent != null && percent >= 50 ? MainTheme.TEAL_DARK : MainTheme.DANGER);
        String duration = attempt.getDurationSeconds() == null ? "" : " • Thời gian " + duration(attempt.getDurationSeconds());
        resultMeta.setText((practice() ? "Luyện tập" : "Kiểm tra") + " • Nộp lúc "
                + LearningUi.dateTime(attempt.getSubmittedAt() == null ? 0 : attempt.getSubmittedAt()) + duration);
        renderReview();
    }

    private void renderReview() {
        review.removeAll();
        List<QuizQuestionDTO> questions = attempt.getQuestions();
        for (int i = 0; i < questions.size(); i++) {
            QuizQuestionDTO question = questions.get(i);
            QuizAttemptDTO.Answer answer = attempt.answerFor(question.getId());
            boolean right = answer != null && Boolean.TRUE.equals(answer.getCorrect());
            if (wrongOnly.isSelected() && right) continue;
            review.add(reviewItem(i, question, answer, right));
            review.add(Box.createVerticalStrut(8));
        }
        if (review.getComponentCount() == 0) {
            JLabel all = LearningUi.muted("Bạn trả lời đúng tất cả các câu.");
            all.setAlignmentX(LEFT_ALIGNMENT);
            review.add(all);
        }
        review.revalidate();
        review.repaint();
    }

    private JComponent reviewItem(int number, QuizQuestionDTO question, QuizAttemptDTO.Answer answer, boolean right) {
        MainTheme.RoundedPanel item = new MainTheme.RoundedPanel(14);
        item.setFill(right ? new Color(240, 253, 244) : new Color(254, 242, 242));
        item.setLayout(new BoxLayout(item, BoxLayout.Y_AXIS));
        item.setBorder(new EmptyBorder(10, 12, 12, 14));
        item.setAlignmentX(LEFT_ALIGNMENT);
        JLabel head = new JLabel(LearningUi.wrap("Câu " + (number + 1) + ". " + question.getQuestion(), 600));
        head.setFont(MainTheme.font(Font.BOLD, 14));
        head.setForeground(MainTheme.TEXT);
        item.add(head);
        Integer selected = answer == null ? null : answer.getSelectedIndex();
        Integer correct = question.getCorrectIndex();
        String yours = selected == null ? "Chưa trả lời"
                : (char) ('A' + selected) + ". " + option(question, selected);
        JLabel mine = new JLabel(LearningUi.wrap("Bạn chọn: " + yours, 600));
        mine.setFont(MainTheme.font(Font.PLAIN, 13));
        mine.setForeground(right ? MainTheme.SUCCESS : MainTheme.DANGER);
        item.add(Box.createVerticalStrut(4));
        item.add(mine);
        if (!right && correct != null) {
            JLabel answerLabel = new JLabel(LearningUi.wrap("Đáp án đúng: " + (char) ('A' + correct) + ". "
                    + option(question, correct), 600));
            answerLabel.setFont(MainTheme.font(Font.BOLD, 13));
            answerLabel.setForeground(MainTheme.SUCCESS);
            item.add(answerLabel);
        }
        if (question.getExplanation() != null && !question.getExplanation().isBlank()) {
            JLabel explanation = LearningUi.muted(LearningUi.wrap("Giải thích: " + question.getExplanation()
                    + (question.getSourcePage() == null ? "" : " (trang " + question.getSourcePage() + ")"), 600));
            item.add(Box.createVerticalStrut(4));
            item.add(explanation);
        }
        return item;
    }

    private static String option(QuizQuestionDTO question, int index) {
        return index >= 0 && index < question.getOptions().size() ? question.getOptions().get(index) : "";
    }

    static String duration(int seconds) {
        if (seconds < 60) return seconds + " giây";
        int minutes = seconds / 60;
        return minutes < 60 ? minutes + " phút " + (seconds % 60) + " giây" : (minutes / 60) + " giờ " + (minutes % 60) + " phút";
    }

    // Kiểm thử
    String progressText() {
        return progress.getString();
    }

    String feedbackText() {
        return feedback.getText().replaceAll("<[^>]+>", "");
    }

    String scoreText() {
        return score.getText();
    }

    int currentIndex() {
        return index;
    }

    List<JRadioButton> optionButtons() {
        return optionButtons;
    }

    int reviewCount() {
        int count = 0;
        for (Component component : review.getComponents()) if (component instanceof MainTheme.RoundedPanel) count++;
        return count;
    }

    void showWrongOnly(boolean value) {
        wrongOnly.setSelected(value);
        renderReview();
    }

    void goTo(int target) {
        go(target);
    }
}
