package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningSourceDTO;
import com.studyconnect.common.dto.LearningStatusDTO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;

/**
 * Trang "Học tập với Nexora": Tóm tắt, Trắc nghiệm, Thẻ ghi nhớ, Gợi ý tài liệu, Thống kê.
 * Trang chỉ hiển thị; mọi thao tác đi qua {@link Actions} (controller gọi Server ở luồng nền rồi gọi lại panel).
 */
public class LearningPage extends JPanel {
    public static final int TAB_SUMMARY = 0;
    public static final int TAB_QUIZ = 1;
    public static final int TAB_FLASHCARD = 2;
    public static final int TAB_RECOMMEND = 3;
    public static final int TAB_STATS = 4;

    /** Thao tác của trang; controller thực hiện ở luồng nền. */
    public interface Actions {
        void tabShown(int tab);

        /** kind = LearningCommandDTO.KIND_SUMMARY/QUIZ/FLASHCARD; upload != null: tải tệp lên làm nguồn trước. */
        void generate(String kind, LearningCommandDTO command, File upload);

        void cancel(String kind, long id);

        void openSummary(long id);

        void deleteSummary(long id);

        void openQuiz(long id);

        void renameQuiz(long id, String title);

        void deleteQuiz(long id);

        void startQuiz(long quizId, String mode);

        void answer(long attemptId, long questionId, int selectedIndex);

        void submit(long attemptId);

        void openAttempt(long attemptId);

        void openDeck(long id);

        void createDeck(LearningCommandDTO command);

        void renameDeck(long id, String title);

        void deleteDeck(long id);

        void saveCard(LearningCommandDTO command);

        void deleteCard(long deckId, long cardId);

        void review(long cardId, String result);

        void loadRecommendations();

        void savePreferences(boolean useHistory, String interests);

        void previewDocument(long documentId);

        void searchDocuments(String query, Consumer<List<DocumentDTO>> target);

        void loadConversations(Consumer<List<AiConversationDTO>> target);
    }

    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel quota = LearningUi.muted(" ");
    private final JLabel notice = new JLabel(" ");
    private final SummaryPanel summaries = new SummaryPanel(this);
    private final QuizPanel quizzes = new QuizPanel(this);
    private final FlashcardPanel flashcards = new FlashcardPanel(this);
    private final RecommendationPanel recommendations = new RecommendationPanel(this);
    private final LearningStatsPanel stats = new LearningStatsPanel();
    private Actions actions;
    private LearningStatusDTO status;
    /** Yêu cầu mở hộp thoại trước khi có trạng thái Server: mở ngay khi trạng thái về. */
    private String pendingKind;
    private LearningSourceDTO pendingSource;
    private final Timer noticeTimer = new Timer(6000, event -> notice.setText(" "));

    public LearningPage() {
        super(new BorderLayout(0, 10));
        setBackground(MainTheme.BACKGROUND);
        setBorder(new EmptyBorder(18, 22, 18, 22));
        noticeTimer.setRepeats(false);

        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        titles.setOpaque(false);
        titles.add(LearningUi.title("Học tập với Nexora", 22));
        titles.add(LearningUi.muted("Tóm tắt tài liệu, luyện trắc nghiệm, ôn thẻ ghi nhớ và nhận gợi ý tài liệu phù hợp."));
        header.add(titles, BorderLayout.CENTER);
        JPanel right = new JPanel(new GridLayout(2, 1, 0, 2));
        right.setOpaque(false);
        quota.setHorizontalAlignment(SwingConstants.RIGHT);
        notice.setFont(MainTheme.font(Font.BOLD, 12));
        notice.setHorizontalAlignment(SwingConstants.RIGHT);
        right.add(quota);
        right.add(notice);
        header.add(right, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        tabs.setFont(MainTheme.font(Font.BOLD, 13));
        for (JComponent tab : new JComponent[]{summaries, quizzes, flashcards, recommendations, stats}) {
            tab.setBorder(new EmptyBorder(10, 0, 0, 0));
        }
        tabs.addTab("Tóm tắt", summaries);
        tabs.addTab("Trắc nghiệm", quizzes);
        tabs.addTab("Thẻ ghi nhớ", flashcards);
        tabs.addTab("Gợi ý tài liệu", recommendations);
        tabs.addTab("Thống kê", stats);
        tabs.addChangeListener(event -> {
            if (actions != null) actions.tabShown(tabs.getSelectedIndex());
        });
        add(tabs, BorderLayout.CENTER);
    }

    public void setActions(Actions actions) {
        this.actions = actions;
    }

    Actions actions() {
        return actions;
    }

    public int getSelectedTab() {
        return tabs.getSelectedIndex();
    }

    public void selectTab(int tab) {
        if (tab >= 0 && tab < tabs.getTabCount()) tabs.setSelectedIndex(tab);
    }

    public SummaryPanel summaries() {
        return summaries;
    }

    public QuizPanel quizzes() {
        return quizzes;
    }

    public FlashcardPanel flashcards() {
        return flashcards;
    }

    public RecommendationPanel recommendations() {
        return recommendations;
    }

    public LearningStatsPanel stats() {
        return stats;
    }

    /** Trạng thái Server: tính năng nào đã cấu hình, số lượt AI đã dùng hôm nay. */
    public void showStatus(LearningStatusDTO value) {
        status = value;
        if (value == null) {
            quota.setText(" ");
            return;
        }
        String used = value.getDailyLimit() > 0
                ? "Lượt AI hôm nay: " + value.getUsedToday() + "/" + value.getDailyLimit() : "Không giới hạn lượt AI mỗi ngày";
        quota.setText(value.getMessage() == null || value.getMessage().isBlank() ? used : used + " • " + value.getMessage());
        summaries.setGeneratorAvailable(value.isSummaryAvailable());
        quizzes.setGeneratorAvailable(value.isQuizAvailable());
        flashcards.setGeneratorAvailable(value.isFlashcardAvailable());
        if (pendingKind != null) {
            String kind = pendingKind;
            LearningSourceDTO source = pendingSource;
            pendingKind = null;
            pendingSource = null;
            SwingUtilities.invokeLater(() -> openGenerator(kind, source));
        }
    }

    public LearningStatusDTO getStatus() {
        return status;
    }

    public void showNotice(String text, boolean error) {
        notice.setText(text == null ? " " : text);
        notice.setForeground(error ? MainTheme.DANGER : MainTheme.TEAL_DARK);
        noticeTimer.restart();
    }

    public String noticeText() {
        return notice.getText();
    }

    public String quotaText() {
        return quota.getText();
    }

    /** Mở hộp thoại tạo nội dung (có thể kèm nguồn chọn sẵn, ví dụ tài liệu thư viện hoặc cuộc trò chuyện). */
    public void openGenerator(String kind, LearningSourceDTO preset) {
        selectTab(LearningCommandDTO.KIND_SUMMARY.equals(kind) ? TAB_SUMMARY
                : LearningCommandDTO.KIND_QUIZ.equals(kind) ? TAB_QUIZ : TAB_FLASHCARD);
        if (actions == null) return;
        if (status == null) {
            pendingKind = kind;
            pendingSource = preset;
            showNotice("Đang kiểm tra trạng thái Nexora...", false);
            return;
        }
        if (!generatorAvailable(kind)) {
            showNotice("Tính năng này chưa được cấu hình trên Server.", true);
            return;
        }
        LearningGenerateDialog dialog = new LearningGenerateDialog(SwingUtilities.getWindowAncestor(this), kind,
                preset, actions, status);
        dialog.setVisible(true);
        LearningGenerateDialog.Result result = dialog.result();
        if (result != null) actions.generate(kind, result.command(), result.upload());
    }

    boolean generatorAvailable(String kind) {
        if (status == null) return false;
        return switch (kind) {
            case LearningCommandDTO.KIND_SUMMARY -> status.isSummaryAvailable();
            case LearningCommandDTO.KIND_QUIZ -> status.isQuizAvailable();
            case LearningCommandDTO.KIND_FLASHCARD -> status.isFlashcardAvailable();
            default -> false;
        };
    }
}
