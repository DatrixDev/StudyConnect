package com.studyconnect.client.view.learning;

import com.studyconnect.client.view.component.BarChart;
import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.LearningStatsDTO;
import com.studyconnect.common.ui.StateView;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** Tab "Thống kê": số liệu học tập của chính người dùng do Server đếm bằng SQL (không ước lượng bằng AI). */
public class LearningStatsPanel extends JPanel {
    private static final Color QUIZ_COLOR = MainTheme.INFO;

    private final CardLayout cards = new CardLayout();
    private final JPanel host = new JPanel(cards);
    private final StateView stateView = new StateView();
    private final LearningUi.Tile streak = new LearningUi.Tile("Ngày học liên tiếp");
    private final LearningUi.Tile reviews = new LearningUi.Tile("Lượt ôn thẻ (7 ngày)");
    private final LearningUi.Tile accuracy = new LearningUi.Tile("Nhớ đúng (7 ngày)");
    private final LearningUi.Tile due = new LearningUi.Tile("Thẻ cần ôn hôm nay");
    private final LearningUi.Tile quizzes = new LearningUi.Tile("Đề trắc nghiệm");
    private final LearningUi.Tile attempts = new LearningUi.Tile("Lần nộp bài");
    private final LearningUi.Tile average = new LearningUi.Tile("Điểm trung bình");
    private final LearningUi.Tile best = new LearningUi.Tile("Điểm cao nhất");
    private final LearningUi.Tile decks = new LearningUi.Tile("Bộ thẻ");
    private final LearningUi.Tile cardsTile = new LearningUi.Tile("Thẻ ghi nhớ");
    private final LearningUi.Tile mastered = new LearningUi.Tile("Thẻ đã thuộc");
    private final LearningUi.Tile summaries = new LearningUi.Tile("Bản tóm tắt");
    private final BarChart chart = new BarChart();

    LearningStatsPanel() {
        super(new BorderLayout());
        setOpaque(false);
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(false);
        JPanel tiles = new JPanel(new GridLayout(3, 4, 10, 10));
        tiles.setOpaque(false);
        for (LearningUi.Tile tile : new LearningUi.Tile[]{streak, reviews, accuracy, due, quizzes, attempts, average, best,
                decks, cardsTile, mastered, summaries}) {
            tiles.add(tile);
        }
        content.add(tiles, BorderLayout.NORTH);
        MainTheme.RoundedPanel chartCard = LearningUi.card(new BorderLayout(0, 8));
        chartCard.add(LearningUi.title("Hoạt động 7 ngày gần đây", 15), BorderLayout.NORTH);
        chart.setEmptyText("Chưa có hoạt động trong 7 ngày gần đây.");
        chart.getAccessibleContext().setAccessibleName("Hoạt động học tập 7 ngày gần đây");
        chartCard.add(chart, BorderLayout.CENTER);
        content.add(chartCard, BorderLayout.CENTER);
        host.setOpaque(false);
        host.add(content, "content");
        host.add(stateView, "state");
        add(host, BorderLayout.CENTER);
        stateView.showEmpty("Chưa tải thống kê.", null);
        showState();
    }

    public void showLoading() {
        if (streak.value().equals("--")) {
            stateView.showLoading("Đang tải thống kê...");
            showState();
        }
    }

    public void showError(String text) {
        stateView.showError(text == null ? "Không tải được thống kê." : text, reloadAction());
        showState();
    }

    /** "Thử lại" mở lại tab Thống kê như khi người dùng chọn tab (null khi chưa nằm trong trang Học tập). */
    private Runnable reloadAction() {
        LearningPage page = (LearningPage) SwingUtilities.getAncestorOfClass(LearningPage.class, this);
        if (page == null || page.actions() == null) return null;
        return () -> {
            if (page.actions() != null) page.actions().tabShown(LearningPage.TAB_STATS);
        };
    }

    public void setStats(LearningStatsDTO stats) {
        if (stats == null) {
            showError("Server không trả về thống kê.");
            return;
        }
        streak.set(String.valueOf(stats.getActiveDaysStreak()));
        reviews.set(String.valueOf(stats.getReviewsLast7Days()));
        accuracy.set(percent(stats.getAccuracyLast7Days()));
        due.set(String.valueOf(stats.getDueCards()));
        quizzes.set(String.valueOf(stats.getQuizzes()));
        attempts.set(String.valueOf(stats.getQuizAttempts()));
        average.set(percent(stats.getAveragePercent()));
        best.set(percent(stats.getBestPercent()));
        decks.set(String.valueOf(stats.getDecks()));
        cardsTile.set(String.valueOf(stats.getCards()));
        mastered.set(String.valueOf(stats.getMasteredCards()));
        summaries.set(String.valueOf(stats.getSummaries()));
        List<LearningStatsDTO.Day> days = stats.getDays() == null ? List.of() : stats.getDays();
        boolean any = days.stream().anyMatch(day -> day.getReviews() > 0 || day.getQuizAttempts() > 0);
        if (any) {
            chart.setData(BarChart.labels(days, LearningStatsDTO.Day::getLabel), List.of(
                    new BarChart.Series("Lượt ôn thẻ", MainTheme.TEAL, BarChart.values(days, LearningStatsDTO.Day::getReviews)),
                    new BarChart.Series("Nhớ đúng", MainTheme.SUCCESS, BarChart.values(days, LearningStatsDTO.Day::getRemembered)),
                    new BarChart.Series("Bài trắc nghiệm", QUIZ_COLOR,
                            BarChart.values(days, LearningStatsDTO.Day::getQuizAttempts))));
        } else {
            chart.setData(List.of(), List.of());
        }
        cards.show(host, "content");
    }

    private static String percent(Integer value) {
        return value == null ? "--" : value + "%";
    }

    private void showState() {
        cards.show(host, "state");
    }

    // Kiểm thử
    List<String> tileValues() {
        List<String> values = new ArrayList<>();
        for (LearningUi.Tile tile : new LearningUi.Tile[]{streak, reviews, accuracy, due, quizzes, attempts, average, best,
                decks, cardsTile, mastered, summaries}) {
            values.add(tile.value());
        }
        return values;
    }

    BarChart chart() {
        return chart;
    }
}
