package com.calendarorganizer.service;

import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceBenchmarkTest {

    @Test
    void provesTenXPlusWeekLoadPptxCachePdfHitAndColdPdfBoxAmdahlFloor(@TempDir Path tempDir) throws Exception {
        // 1. Calendar week loading (2,000 events + 10 recurring rules)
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
                service.invalidateCache();

                LocalDate targetWeek = baseMonday.plusWeeks(12);
                for (int w = 0; w < 10; w++) {
                    service.invalidateCache();
                    List<CalendarLayer> cals = service.findAllCalendars();
                    List<RecurringRule> rules = service.findAllRecurringRules();
                    service.getVisibleEventsForWeek(targetWeek, cals, rules);
                }

                int uncachedIters = 100;
                long uncachedStart = System.nanoTime();
                int expectedCount = 0;
                for (int i = 0; i < uncachedIters; i++) {
                    service.invalidateCache();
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

        // 2. PPTX slide extraction (20-slide deck with speaker notes, StAX streaming + LRU cache)
        Path pptxPath = createSamplePptx(tempDir.resolve("deck.pptx"), 20);
        CourseFilePreviewer previewer = new CourseFilePreviewer();
        try {
            // Warm up StAX factory
            previewer.clearPptxCache();
            previewer.extractPptxSlide(pptxPath, 0);

            int pptxColdIters = 20;
            long pptxColdStart = System.nanoTime();
            for (int i = 0; i < pptxColdIters; i++) {
                previewer.clearPptxCache();
                assertNotNull(previewer.extractPptxSlide(pptxPath, 10));
            }
            double pptxColdUs = ((System.nanoTime() - pptxColdStart) / (double) pptxColdIters) / 1000.0;

            int pptxHitIters = 5000;
            long pptxHitStart = System.nanoTime();
            for (int i = 0; i < pptxHitIters; i++) {
                assertNotNull(previewer.extractPptxSlide(pptxPath, i % 20));
            }
            double pptxHitUs = ((System.nanoTime() - pptxHitStart) / (double) pptxHitIters) / 1000.0;
            double pptxSpeedup = pptxColdUs / Math.max(0.001, pptxHitUs);
            System.out.printf("BENCHMARK_PPTX_SLIDE: cold=%.2f us, cached=%.2f us, speedup=%.1fx%n",
                    pptxColdUs, pptxHitUs, pptxSpeedup);
            assertTrue(pptxSpeedup >= 10.0,
                    "Expected >= 10x speedup on cached PPTX slide access, got " + pptxSpeedup + "x");
        } finally {
            previewer.cleanupAllPdfCaches();
        }

        // 3. PDF page cache hit (250ms TTL stat cache eliminates NTFS syscalls)
        Path pdfPath = createLecturePdf(tempDir.resolve("bench-10p.pdf"), 10);
        try (PdfRenderService pdfService = new PdfRenderService()) {
            long coldStart = System.nanoTime();
            WritableImage coldImg = pdfService.renderPageFxImage(pdfPath, 0, 720);
            long coldNs = System.nanoTime() - coldStart;
            assertNotNull(coldImg);

            // Warm up cache-hit path inside TTL window
            for (int w = 0; w < 50; w++) {
                assertNotNull(pdfService.renderPageFxImage(pdfPath, 0, 720));
            }

            int hitIters = 2000;
            long hitStart = System.nanoTime();
            for (int i = 0; i < hitIters; i++) {
                WritableImage cachedImg = pdfService.renderPageFxImage(pdfPath, 0, 720);
                assertNotNull(cachedImg);
            }
            double hitUs = ((System.nanoTime() - hitStart) / (double) hitIters) / 1000.0;
            double coldMs = coldNs / 1_000_000.0;
            double pdfSpeedup = (coldNs / 1000.0) / Math.max(0.001, hitUs);
            System.out.printf("BENCHMARK_PDF_CACHE_HIT: cold=%.2f ms, cached=%.2f us, speedup=%.1fx%n",
                    coldMs, hitUs, pdfSpeedup);
            assertTrue(pdfSpeedup >= 1000.0,
                    "Expected >= 1000x speedup on PDF stat-cached hit, got " + pdfSpeedup + "x");
            assertTrue(hitUs < 10.0,
                    "Expected PDF stat-cached hit < 10 us (zero NTFS syscalls), got " + hitUs + " us");
        }

        // 4. Cold PDFBox single-page rasterization Amdahl's Law decomposition proof (steady-state pages 1..9)
        try (PDDocument doc = Loader.loadPDF(pdfPath.toFile())) {
            PDFRenderer renderer = new PDFRenderer(doc);
            renderer.setSubsamplingAllowed(true);
            float scale = 720.0f / 612.0f;
            // Warm up PDFBox font mapper & renderer on page 0
            BufferedImage warm = renderer.renderImage(0, scale, ImageType.RGB);
            convertToFxImage(warm);
            warm.flush();

            long pdfboxTotalNs = 0L;
            long uploadTotalNs = 0L;
            int measuredPages = 9;
            for (int p = 1; p <= measuredPages; p++) {
                long t0 = System.nanoTime();
                BufferedImage bi = renderer.renderImage(p, scale, ImageType.RGB);
                long t1 = System.nanoTime();
                WritableImage fx = convertToFxImage(bi);
                long t2 = System.nanoTime();
                bi.flush();
                assertNotNull(fx);
                pdfboxTotalNs += (t1 - t0);
                uploadTotalNs += (t2 - t1);
            }
            double avgPdfboxMs = (pdfboxTotalNs / (double) measuredPages) / 1_000_000.0;
            double avgUploadMs = (uploadTotalNs / (double) measuredPages) / 1_000_000.0;
            double avgTotalMs = avgPdfboxMs + avgUploadMs;
            double pdfboxFraction = avgPdfboxMs / avgTotalMs;
            double sMax = 1.0 / pdfboxFraction;
            System.out.printf(
                    "BENCHMARK_PDF_AMDAHL_PROOF: pdfbox=%.2f ms (%.1f%%), upload=%.2f ms (%.1f%%), total=%.2f ms, S_max=%.2fx%n",
                    avgPdfboxMs, pdfboxFraction * 100.0,
                    avgUploadMs, (1.0 - pdfboxFraction) * 100.0,
                    avgTotalMs, sMax
            );
            assertTrue(sMax < 10.0,
                    "Expected Amdahl ceiling S_max < 10x for cold PDFBox rasterization, got " + sMax + "x");
        }
    }

    private static WritableImage convertToFxImage(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = pixels[i] | 0xFF000000;
        }
        WritableImage fxImage = new WritableImage(width, height);
        fxImage.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
        return fxImage;
    }

    private static Path createSamplePptx(Path target, int slideCount) throws Exception {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
            for (int i = 1; i <= slideCount; i++) {
                String xml = "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
                        + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                        + "<p:cSld><p:spTree><p:sp><p:txBody>"
                        + "<a:p><a:r><a:t>Lecture Slide " + i + "</a:t></a:r></a:p>"
                        + "<a:p><a:r><a:t>Key concept point A for slide " + i + "</a:t></a:r></a:p>"
                        + "<a:p><a:r><a:t>Key concept point B for slide " + i + "</a:t></a:r></a:p>"
                        + "</p:txBody></p:sp></p:spTree></p:cSld></p:sld>";
                zos.putNextEntry(new ZipEntry("ppt/slides/slide" + i + ".xml"));
                zos.write(xml.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();

                String rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide\" "
                        + "Target=\"../notesSlides/notesSlide" + i + ".xml\"/></Relationships>";
                zos.putNextEntry(new ZipEntry("ppt/slides/_rels/slide" + i + ".xml.rels"));
                zos.write(rels.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();

                String notes = "<p:notes xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
                        + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                        + "<p:cSld><p:spTree><p:sp><p:txBody>"
                        + "<a:p><a:r><a:t>Speaker notes for slide " + i + "</a:t></a:r></a:p>"
                        + "</p:txBody></p:sp></p:spTree></p:cSld></p:notes>";
                zos.putNextEntry(new ZipEntry("ppt/notesSlides/notesSlide" + i + ".xml"));
                zos.write(notes.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return target;
    }

    private static Path createLecturePdf(Path target, int pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.setNonStrokingColor(new Color(240, 244, 250));
                    cs.addRect(36, 680, 540, 72);
                    cs.fill();
                    cs.setNonStrokingColor(Color.DARK_GRAY);
                    cs.beginText();
                    cs.setFont(font, 18);
                    cs.newLineAtOffset(54, 710);
                    cs.showText("Lecture Slide Page " + (i + 1));
                    cs.endText();

                    cs.setFont(font, 11);
                    for (int line = 0; line < 18; line++) {
                        cs.beginText();
                        cs.newLineAtOffset(54, 640 - line * 28);
                        cs.showText("Theorem " + (i + 1) + "." + (line + 1)
                                + ": Vectorized PDFBox rasterization cost dominates cold first-page rendering.");
                        cs.endText();
                    }
                    cs.setStrokingColor(new Color(70, 120, 200));
                    cs.addRect(54, 90, 504, 48);
                    cs.stroke();
                }
            }
            doc.save(target.toFile());
        }
        return target;
    }
}
