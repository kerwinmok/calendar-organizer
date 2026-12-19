package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class WeekGridBenchmarkTest {

    @Test
    void benchmarksUnpooledVsPooledWeekGridRenders() {
        LocalDate weekA = LocalDate.of(2026, 5, 4);
        LocalDate weekB = weekA.plusWeeks(1);
        List<CalendarEvent> eventsA = createWeekEvents(weekA, 50, "A");
        List<CalendarEvent> eventsB = createWeekEvents(weekB, 50, "B");

        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = new WeekGridView();
            // Warm up JavaFX control classloading
            for (int w = 0; w < 5; w++) {
                grid.setWeekData(weekA, eventsA, null);
                grid.setWeekData(weekB, eventsB, null);
            }

            int iters = 30;
            long unpooledStart = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                grid.clearCardPoolForBenchmark();
                grid.setWeekData(weekA, eventsA, null);
                grid.clearCardPoolForBenchmark();
                grid.setWeekData(weekB, eventsB, null);
            }
            double unpooledUs = ((System.nanoTime() - unpooledStart) / (double) (iters * 2)) / 1000.0;

            // Seed pool once
            grid.setWeekData(weekA, eventsA, null);
            long pooledStart = System.nanoTime();
            for (int i = 0; i < iters; i++) {
                grid.setWeekData(weekB, eventsB, null);
                grid.setWeekData(weekA, eventsA, null);
            }
            double pooledUs = ((System.nanoTime() - pooledStart) / (double) (iters * 2)) / 1000.0;

            double speedup = unpooledUs / Math.max(0.001, pooledUs);
            System.out.printf("BENCHMARK_WEEK_GRID_RENDER: unpooled=%.2f us, pooled=%.2f us, speedup=%.2fx (50 events/week)%n",
                    unpooledUs, pooledUs, speedup);
            assertTrue(pooledUs < unpooledUs,
                    "Expected pooled WeekGridView render to be faster than unpooled: pooled=" + pooledUs + " unpooled=" + unpooledUs);
        });
    }

    private static List<CalendarEvent> createWeekEvents(LocalDate weekStart, int count, String tag) {
        List<CalendarEvent> list = new ArrayList<>(count);
        EventColor[] colors = EventColor.layerPalette();
        for (int i = 0; i < count; i++) {
            LocalDate day = weekStart.plusDays(i % 7);
            int hour = 7 + (i % 14);
            list.add(new CalendarEvent(
                    i + 1L,
                    "uid-" + tag + "-" + i,
                    "Event " + tag + " " + i,
                    LocalDateTime.of(day, LocalTime.of(hour, 0)),
                    LocalDateTime.of(day, LocalTime.of(hour, 45)),
                    EventCategory.STUDY,
                    EventSource.MANUAL,
                    "Notes " + i,
                    1L,
                    colors[i % colors.length]
            ));
        }
        return list;
    }
}
