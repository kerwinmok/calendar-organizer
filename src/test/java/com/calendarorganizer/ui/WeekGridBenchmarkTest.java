package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeekGridBenchmarkTest {

    private static final int EVENT_COUNT = 50;
    private static final int WARMUP_ROUNDS = 40;
    private static final int MEASURED_ROUNDS = 101;

    @Test
    void benchmarksUnpooledVsPooledWeekGridRenders() {
        LocalDate week = LocalDate.of(2026, 5, 4);
        List<CalendarEvent> events = createWeekEvents(week, EVENT_COUNT, "A");

        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = new WeekGridView();
            Set<Node> previousCards = renderFromEmptyWeek(grid, week, events, false).cards();
            assertEquals(EVENT_COUNT, previousCards.size());

            long[] unpooledNanos = new long[MEASURED_ROUNDS];
            long[] pooledNanos = new long[MEASURED_ROUNDS];
            // Alternating the two cases spreads JIT warm-up, GC, and background load evenly over both.
            for (int i = -WARMUP_ROUNDS; i < MEASURED_ROUNDS; i++) {
                Render unpooled = renderFromEmptyWeek(grid, week, events, false);
                assertTrue(Collections.disjoint(previousCards, unpooled.cards()), "Unpooled render must build new cards");
                Render pooled = renderFromEmptyWeek(grid, week, events, true);
                assertEquals(unpooled.cards(), pooled.cards(), "Pooled render must reuse the same cards");
                previousCards = pooled.cards();
                if (i >= 0) {
                    unpooledNanos[i] = unpooled.nanos();
                    pooledNanos[i] = pooled.nanos();
                }
            }

            double unpooledUs = medianMicros(unpooledNanos);
            double pooledUs = medianMicros(pooledNanos);
            System.out.printf("BENCHMARK_WEEK_GRID_RENDER: unpooled=%.2f us, pooled=%.2f us, speedup=%.2fx (%d events/week)%n",
                    unpooledUs, pooledUs, unpooledUs / Math.max(0.001, pooledUs), EVENT_COUNT);
            assertTrue(pooledUs < unpooledUs,
                    "Expected pooled WeekGridView render to be faster than unpooled: pooled=" + pooledUs + " unpooled=" + unpooledUs);
        });
    }

    private record Render(long nanos, Set<Node> cards) {
    }

    /**
     * Shows an empty week first so every card is back in the pool. Clearing the pool while cards are still
     * on the grid would not stop reuse, because each day returns its old cards just before drawing new ones.
     */
    private static Render renderFromEmptyWeek(WeekGridView grid, LocalDate week, List<CalendarEvent> events, boolean pooled) {
        grid.setWeekData(week, List.of(), null);
        if (!pooled) {
            grid.clearCardPoolForBenchmark();
        }
        long start = System.nanoTime();
        grid.setWeekData(week, events, null);
        long nanos = System.nanoTime() - start;
        Set<Node> cards = Collections.newSetFromMap(new IdentityHashMap<>());
        ScrollPane scroll = (ScrollPane) grid.lookup(".week-grid-scroll");
        cards.addAll(scroll.getContent().lookupAll(".event-block"));
        return new Render(nanos, cards);
    }

    private static double medianMicros(long[] nanos) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2] / 1000.0;
    }

    private static List<CalendarEvent> createWeekEvents(LocalDate weekStart, int count, String tag) {
        List<CalendarEvent> list = new ArrayList<>(count);
        EventColor[] colors = EventColor.layerPalette();
        for (int i = 0; i < count; i++) {
            LocalDate day = weekStart.plusDays(i % 7);
            // One event per slot: overlapping events collapse into stack cards, which are never pooled.
            int hour = 7 + (i / 7);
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
