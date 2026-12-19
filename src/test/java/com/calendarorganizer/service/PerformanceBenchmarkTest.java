package com.calendarorganizer.service;

import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import javafx.scene.image.WritableImage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceBenchmarkTest {

    @Test
    void provesTenXPlusWeekLoadSpeedupAndPdfCacheFloor(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("bench.db");
        try (DatabaseManager db = new DatabaseManager(dbPath)) {
            db.initialize();
            CalendarRepository repo = new CalendarRepository(db);
            try (CalendarService service = new CalendarService(repo)) {
                LocalDate baseMonday = service.weekStartOf(LocalDate.of(2026, 5, 4));
                List<CalendarEvent> seedEvents = new ArrayList<>(2000);
                for (int i = 0; i < 2000; i++) {
                    LocalDate day = baseMonday.plusWeeks(i % 52).plusDays(i % 7);
                    int startHour = 8 + (i % 10);
                    seedEvents.add(new CalendarEvent(
                            0L,
                            "bench-" + i,
                            "Bench Event " + i,
                            LocalDateTime.of(day, LocalTime.of(startHour, 0)),
                            LocalDateTime.of(day, LocalTime.of(startHour + 1, 0)),
                            EventCategory.WORK,
                            EventSource.MANUAL,
                            "Notes " + i,
                            1L,
                            EventColor.BLUE
                    ));
                }
                repo.saveEvents(seedEvents);

                List<RecurringRule> seedRules = new ArrayList<>(10);
                for (int r = 0; r < 10; r++) {
                    seedRules.add(new RecurringRule(
                            0L,
                            "Weekly " + r,
                            EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                            LocalTime.of(9 + (r % 5), 0),
                            LocalTime.of(10 + (r % 5), 0),
                            EventCategory.STUDY,
                            baseMonday.minusWeeks(4),
                            baseMonday.plusWeeks(60),
                            1L,
                            EventColor.TEAL,
                            ""
                    ));
                }
                repo.saveRecurringRules(seedRules);
                service.invalidateCacheForTest();

                LocalDate targetWeek = baseMonday.plusWeeks(12);
                for (int w = 0; w < 10; w++) {
                    service.invalidateCacheForTest();
                    List<CalendarLayer> cals = service.findAllCalendars();
                    List<RecurringRule> rules = service.findAllRecurringRules();
                    service.getVisibleEventsForWeek(targetWeek, cals, rules);
                }

                int uncachedIters = 100;
                long uncachedStart = System.nanoTime();
                int expectedCount = 0;
                for (int i = 0; i < uncachedIters; i++) {
                    service.invalidateCacheForTest();
                    List<CalendarLayer> cals = service.findAllCalendars();
                    List<RecurringRule> rules = service.findAllRecurringRules();
                    List<CalendarEvent> events = service.getVisibleEventsForWeek(targetWeek, cals, rules);
                    expectedCount = events.size();
                }
                long uncachedElapsedNs = System.nanoTime() - uncachedStart;

                int cachedIters = 5000;
                long cachedStart = System.nanoTime();
                for (int i = 0; i < cachedIters; i++) {
                    List<CalendarLayer> cals = service.findAllCalendars();
                    List<RecurringRule> rules = service.findAllRecurringRules();
                    List<CalendarEvent> events = service.getVisibleEventsForWeek(targetWeek, cals, rules);
                    assertEquals(expectedCount, events.size());
                }
                long cachedElapsedNs = System.nanoTime() - cachedStart;

                double uncachedUs = (uncachedElapsedNs / (double) uncachedIters) / 1000.0;
                double cachedUs = (cachedElapsedNs / (double) cachedIters) / 1000.0;
                double speedup = uncachedUs / Math.max(0.001, cachedUs);
                System.out.printf("BENCHMARK_WEEK_LOAD: uncached=%.2f us, cached=%.2f us, speedup=%.1fx, events=%d%n",
                        uncachedUs, cachedUs, speedup, expectedCount);
                assertTrue(speedup >= 10.0,
                        "Expected >= 10x speedup for cached week loading, got " + speedup + "x");
            }
        }

        Path pdfPath = createSamplePdf(tempDir.resolve("bench.pdf"), 3);
        try (PdfRenderService pdfService = new PdfRenderService()) {
            long coldStart = System.nanoTime();
            WritableImage coldImg = pdfService.renderPageFxImage(pdfPath, 0, 720);
            long coldNs = System.nanoTime() - coldStart;
            assertNotNull(coldImg);

            int hitIters = 500;
            long hitStart = System.nanoTime();
            for (int i = 0; i < hitIters; i++) {
                WritableImage cachedImg = pdfService.renderPageFxImage(pdfPath, 0, 720);
                assertNotNull(cachedImg);
            }
            long hitNs = (System.nanoTime() - hitStart) / hitIters;

            double coldMs = coldNs / 1_000_000.0;
            double hitUs = hitNs / 1_000.0;
            double pdfSpeedup = (coldNs / 1000.0) / Math.max(0.001, hitUs);
            System.out.printf("BENCHMARK_PDF_RENDER: cold=%.2f ms, cached=%.2f us, speedup=%.1fx%n",
                    coldMs, hitUs, pdfSpeedup);
            assertTrue(pdfSpeedup >= 50.0,
                    "Expected >= 50x speedup on PDF page cache hit, got " + pdfSpeedup + "x");
        }
    }

    private static Path createSamplePdf(Path target, int pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 14);
                    cs.newLineAtOffset(72, 700);
                    cs.showText("Benchmark Page " + (i + 1));
                    cs.endText();
                }
            }
            doc.save(target.toFile());
        }
        return target;
    }
}
