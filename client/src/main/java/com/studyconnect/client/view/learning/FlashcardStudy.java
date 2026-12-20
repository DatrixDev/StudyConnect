package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.FlashcardDTO;
import com.studyconnect.common.dto.FlashcardDeckDTO;
import com.studyconnect.common.dto.LearningCommandDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Một phiên ôn thẻ: lật thẻ, tự đánh giá "Đã nhớ"/"Chưa nhớ". Kết quả gửi Server; Server tính lịch ôn tiếp theo
 * (lặp lại ngắt quãng). Thẻ chưa nhớ có thể ôn lại ngay trong phiên.
 */
final class FlashcardStudy extends JPanel {
    static final String MODE_DUE = "DUE";
    static final String MODE_ALL = "ALL";
    static final String MODE_FORGOT = "FORGOT";

    private final LearningPage page;
    private final Runnable back;
    private final CardLayout cards = new CardLayout();
    private final JLabel title = LearningUi.title(" ", 17);
    private final JProgressBar progress = new JProgressBar();
    private final JLabel side = new JLabel(" ");
    private final JLabel face = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel hint = LearningUi.muted(" ");
    private final JButton flip = MainTheme.textButton("Lật thẻ (Space)", true);
    private final JButton forgot = MainTheme.textButton("Chưa nhớ (1)", false);
    private final JButton remembered = MainTheme.textButton("Đã nhớ (2)", true);
    private final JLabel summary = LearningUi.title(" ", 20);
    private final JLabel summaryDetail = LearningUi.muted(" ");
    private final JButton retryForgot = MainTheme.textButton("Ôn lại thẻ chưa nhớ", true);

    private final Deque<FlashcardDTO> queue = new ArrayDeque<>();
    private final List<FlashcardDTO> forgotten = new ArrayList<>();
    private FlashcardDeckDTO deck;
    private FlashcardDTO current;
    private boolean flipped;
    private boolean busy;
    private int total;
    private int done;
    private int rememberedCount;

    FlashcardStudy(LearningPage page, Runnable back) {
        this.page = page;
        this.back = back;
        setLayout(cards);
        setOpaque(false);
        add(studyView(), "study");
        add(summaryView(), "summary");
        installKeys();
    }

    private JComponent studyView() {
        MainTheme.RoundedPanel card = LearningUi.card(new BorderLayout(0, 14));
        JPanel header = new JPanel(new BorderLayout(10, 6));
        header.setOpaque(false);
        header.add(title, BorderLayout.CENTER);
        JButton exit = MainTheme.textButton("Kết thúc", false);
        exit.addActionListener(event -> finish());
        header.add(exit, BorderLayout.EAST);
        progress.setForeground(MainTheme.TEAL);
        progress.setStringPainted(true);
        header.add(progress, BorderLayout.SOUTH);
        card.add(header, BorderLayout.NORTH);

        MainTheme.RoundedPanel flashcard = new MainTheme.RoundedPanel(22);
        flashcard.setFill(MainTheme.MINT);
        flashcard.setLayout(new BorderLayout(0, 8));
        flashcard.setBorder(new EmptyBorder(18, 24, 22, 26));
        side.setFont(MainTheme.font(Font.BOLD, 12));
        side.setForeground(MainTheme.TEAL_DARK);
        face.setFont(MainTheme.font(Font.BOLD, 20));
        face.setForeground(MainTheme.TEXT);
        flashcard.add(side, BorderLayout.NORTH);
        flashcard.add(face, BorderLayout.CENTER);
        flashcard.add(hint, BorderLayout.SOUTH);
        flashcard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        flashcard.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                toggle();
            }
        });
        flashcard.getAccessibleContext().setAccessibleName("Thẻ ghi nhớ, bấm để lật");
        card.add(flashcard, BorderLayout.CENTER);

        JPanel buttons = LearningUi.row(FlowLayout.CENTER, 10);
        flip.addActionListener(event -> toggle());
        forgot.setForeground(MainTheme.DANGER);
        forgot.addActionListener(event -> rate(LearningCommandDTO.REVIEW_FORGOT));
        remembered.addActionListener(event -> rate(LearningCommandDTO.REVIEW_REMEMBERED));
        buttons.add(flip);
        buttons.add(forgot);
        buttons.add(remembered);
        card.add(buttons, BorderLayout.SOUTH);
        return card;
    }

    private JComponent summaryView() {
        MainTheme.RoundedPanel card = LearningUi.card(new GridBagLayout());
        JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        summary.setAlignmentX(CENTER_ALIGNMENT);
        summaryDetail.setAlignmentX(CENTER_ALIGNMENT);
        body.add(summary);
        body.add(Box.createVerticalStrut(8));
        body.add(summaryDetail);
        body.add(Box.createVerticalStrut(16));
        JPanel buttons = LearningUi.row(FlowLayout.CENTER, 8);
        JButton backButton = MainTheme.textButton("Về bộ thẻ", false);
        backButton.addActionListener(event -> back.run());
        retryForgot.addActionListener(event -> {
            List<FlashcardDTO> again = new ArrayList<>(forgotten);
            begin(deck, again);
        });
        buttons.add(backButton);
        buttons.add(retryForgot);
        buttons.setAlignmentX(CENTER_ALIGNMENT);
        body.add(buttons);
        card.add(body);
        return card;
    }

    private void installKeys() {
        InputMap input = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();
        bind(input, actions, "SPACE", "flip", this::toggle);
        bind(input, actions, "1", "forgot", () -> rate(LearningCommandDTO.REVIEW_FORGOT));
        bind(input, actions, "2", "remembered", () -> rate(LearningCommandDTO.REVIEW_REMEMBERED));
    }

    private void bind(InputMap input, ActionMap actions, String key, String name, Runnable action) {
        input.put(KeyStroke.getKeyStroke(key), name);
        actions.put(name, new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (isShowing() && current != null) action.run();
            }
        });
    }

    /** Chọn thẻ cho phiên theo chế độ (đến hạn, tất cả, đã quên lần trước). */
    static List<FlashcardDTO> select(FlashcardDeckDTO deck, String mode, long now) {
        List<FlashcardDTO> result = new ArrayList<>();
        if (deck == null || deck.getCards() == null) return result;
        for (FlashcardDTO card : deck.getCards()) {
            boolean due = card.getDueAt() == null || card.getDueAt() <= now;
            boolean wasForgotten = LearningCommandDTO.REVIEW_FORGOT.equals(card.getLastResult());
            if (MODE_ALL.equals(mode) || (MODE_DUE.equals(mode) && due) || (MODE_FORGOT.equals(mode) && wasForgotten)) {
                result.add(card);
            }
        }
        return result;
    }

    /** Bắt đầu phiên với danh sách thẻ; trả về false nếu không có thẻ nào. */
    boolean begin(FlashcardDeckDTO value, List<FlashcardDTO> selection) {
        if (selection == null || selection.isEmpty()) return false;
        deck = value;
        queue.clear();
        queue.addAll(selection);
        forgotten.clear();
        total = selection.size();
        done = 0;
        rememberedCount = 0;
        busy = false;
        title.setText(LearningUi.wrap(deck.getTitle(), 600));
        next();
        cards.show(this, "study");
        return true;
    }

    private void next() {
        current = queue.pollFirst();
        flipped = false;
        if (current == null) {
            finish();
            return;
        }
        render();
    }

    private void render() {
        progress.setMaximum(Math.max(1, total));
        progress.setValue(done);
        progress.setString(done + "/" + total + " thẻ • đã nhớ " + rememberedCount);
        side.setText(flipped ? "MẶT SAU" : "MẶT TRƯỚC"
                + (current.getTopic() == null || current.getTopic().isBlank() ? "" : " • " + current.getTopic()));
        face.setText(LearningUi.wrap(flipped ? current.getBack() : current.getFront(), 560)
                .replace("<div style", "<div align='center' style"));
        hint.setText(flipped ? "Bạn có nhớ đúng không? Chọn \"Chưa nhớ\" hoặc \"Đã nhớ\"."
                : "Nhớ lại câu trả lời rồi bấm vào thẻ hoặc nhấn Space để lật.");
        flip.setText(flipped ? "Xem mặt trước" : "Lật thẻ (Space)");
        forgot.setEnabled(flipped && !busy);
        remembered.setEnabled(flipped && !busy);
    }

    private void toggle() {
        if (current == null || busy) return;
        flipped = !flipped;
        render();
    }

    private void rate(String result) {
        if (current == null || !flipped || busy || page.actions() == null) return;
        busy = true;
        render();
        page.actions().review(current.getId(), result);
    }

    /** Server đã ghi kết quả ôn thẻ. */
    void reviewed(FlashcardDTO updated) {
        if (current == null || updated == null || updated.getId() != current.getId()) return;
        busy = false;
        done++;
        if (LearningCommandDTO.REVIEW_REMEMBERED.equals(updated.getLastResult())) rememberedCount++;
        else forgotten.add(updated);
        next();
    }

    void reviewFailed() {
        busy = false;
        if (current != null) render();
    }

    private void finish() {
        current = null;
        summary.setText(done == 0 ? "Chưa ôn thẻ nào" : "Đã ôn " + done + " thẻ");
        summaryDetail.setText(done == 0 ? "Bạn có thể quay lại bất cứ lúc nào."
                : "Đã nhớ " + rememberedCount + " • Chưa nhớ " + forgotten.size()
                + ". Lịch ôn tiếp theo đã được lưu trên Server.");
        retryForgot.setVisible(!forgotten.isEmpty());
        cards.show(this, "summary");
    }

    boolean active() {
        return current != null;
    }

    // Kiểm thử
    String faceText() {
        return face.getText().replaceAll("<[^>]+>", "");
    }

    String progressText() {
        return progress.getString();
    }

    String summaryText() {
        return summary.getText() + " — " + summaryDetail.getText();
    }

    boolean rateEnabled() {
        return remembered.isEnabled() && forgot.isEnabled();
    }

    void flipCard() {
        toggle();
    }

    void rateCard(String result) {
        rate(result);
    }

    Long currentCardId() {
        return current == null ? null : current.getId();
    }
}
