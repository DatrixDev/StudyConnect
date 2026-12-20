package com.studyconnect.server.service;

import com.studyconnect.common.dto.StatsPointDTO;
import com.studyconnect.server.model.dao.DocumentStatsStore;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Chia số liệu theo ngày/tuần (thứ Hai)/tháng theo múi giờ của Server. */
public final class StatsTimeline {
    public enum Granularity { DAY, WEEK, MONTH }

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MM/yyyy");

    private StatsTimeline() {
    }

    /** count cột liên tiếp, cột cuối chứa thời điểm now. */
    public static List<StatsPointDTO> buckets(Granularity granularity, int count, ZoneId zone, long nowMillis) {
        if (count < 1) throw new IllegalArgumentException("Số cột phải lớn hơn 0");
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate();
        LocalDate last = start(granularity, today);
        List<StatsPointDTO> points = new ArrayList<>(count);
        for (int i = count - 1; i >= 0; i--) {
            LocalDate start = switch (granularity) {
                case DAY -> last.minusDays(i);
                case WEEK -> last.minusWeeks(i);
                case MONTH -> last.minusMonths(i);
            };
            String label = granularity == Granularity.MONTH ? MONTH_LABEL.format(start) : DAY_LABEL.format(start);
            points.add(new StatsPointDTO(label, start.atStartOfDay(zone).toInstant().toEpochMilli()));
        }
        return points;
    }

    /** Số giây từ đầu cột đầu tiên tới now (cửa sổ truy vấn). */
    public static long windowSeconds(List<StatsPointDTO> points, long nowMillis) {
        if (points.isEmpty()) return 0L;
        return Math.max(1L, (nowMillis - points.get(0).getStartMillis()) / 1000L + 1L);
    }

    public static int offsetSeconds(ZoneId zone, long nowMillis) {
        return zone.getRules().getOffset(Instant.ofEpochMilli(nowMillis)).getTotalSeconds();
    }

    /** Cộng số liệu theo ngày (dayIndex theo giờ Server) vào cột tương ứng; ngày ngoài khoảng bị bỏ qua. */
    public static void add(List<StatsPointDTO> points, Granularity granularity, ZoneId zone,
                           List<DocumentStatsStore.DayCount> days,
                           BiConsumer<StatsPointDTO, DocumentStatsStore.DayCount> adder) {
        if (points.isEmpty() || days == null) return;
        List<LocalDate> starts = new ArrayList<>(points.size());
        for (StatsPointDTO point : points) {
            starts.add(Instant.ofEpochMilli(point.getStartMillis()).atZone(zone).toLocalDate());
        }
        for (DocumentStatsStore.DayCount day : days) {
            LocalDate date = LocalDate.ofEpochDay(day.dayIndex());
            LocalDate bucket = start(granularity, date);
            int index = starts.indexOf(bucket);
            if (index >= 0) adder.accept(points.get(index), day);
        }
    }

    private static LocalDate start(Granularity granularity, LocalDate date) {
        return switch (granularity) {
            case DAY -> date;
            case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> date.withDayOfMonth(1);
        };
    }
}
