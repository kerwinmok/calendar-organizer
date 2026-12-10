package com.calendarorganizer.course;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LectureRenderModelTest {

    private final CourseFilePreviewer previewer = new CourseFilePreviewer();

    @AfterEach
    void tearDown() {
        previewer.cleanupAllPdfCaches();
    }

    @Test
    void collectsAndBuildsEntriesAcrossCourseScopes(@TempDir Path tempDir) throws IOException {
        CourseManager manager = new CourseManager(tempDir);
        Course course = manager.createCourse("CMPT 201");

        Path srcPdf = createSamplePdf(tempDir.resolve("lec01.pdf"), 3);
        Path srcPptx = createSamplePptx(tempDir.resolve("slides02.pptx"), List.of("Intro Slide", "Topic Slide"));
        CourseItem pdfItem = manager.importExternalFile(course, CourseSection.LECTURES, srcPdf);
        CourseItem pptxItem = manager.importExternalFile(course, CourseSection.LECTURES, srcPptx);
        CourseItem noteItem = manager.createItem(course, CourseSection.NOTES, "summary", "# Summary\n\nKey ideas.");

        List<CourseItem> allItems = LectureRenderModel.collectRenderableItems(
                manager,
                course,
                CourseSection.LECTURES,
                pdfItem,
                CourseSortOrder.NAME_ASC,
                LectureRenderModel.Scope.ALL_IN_COURSE
        );
        assertEquals(3, allItems.size());

        List<CourseItem> lectureOnly = LectureRenderModel.collectRenderableItems(
                manager,
                course,
                CourseSection.LECTURES,
                pdfItem,
                CourseSortOrder.NAME_ASC,
                LectureRenderModel.Scope.CURRENT_SECTION
        );
        assertEquals(2, lectureOnly.size());

        List<CourseItem> selectedOnly = LectureRenderModel.collectRenderableItems(
                manager,
                course,
                CourseSection.LECTURES,
                noteItem,
                CourseSortOrder.NAME_ASC,
                LectureRenderModel.Scope.SELECTED_FILE
        );
        assertEquals(List.of(noteItem), selectedOnly);

        LectureRenderModel.RenderBuildResult built = LectureRenderModel.buildEntriesForItems(allItems, previewer);
        assertEquals(3, built.getPickerItems().size());
        assertEquals(6, built.getTotalContentUnits()); // 3 pdf pages + 2 pptx slides + 1 md note
        assertEquals(9, built.getEntries().size()); // 3 headers + 6 content entries
        assertEquals(0, built.getItemStartIndices().get(pdfItem));
        assertTrue(built.getItemStartIndices().get(pptxItem) > 0);
        assertTrue(built.getItemStartIndices().get(noteItem) > built.getItemStartIndices().get(pptxItem));
        assertEquals(LectureRenderModel.EntryKind.FILE_HEADER, built.getEntries().get(0).getEntryKind());
        assertEquals(LectureRenderModel.EntryKind.PDF_PAGE, built.getEntries().get(1).getEntryKind());
        assertEquals(LectureRenderModel.EntryKind.TEXT_DOC, built.getEntries().get(built.getEntries().size() - 1).getEntryKind());
    }

    @Test
    void lazyBuildDefersUnrequestedPdfAndPptxAndSupportsExpandOnDemand(@TempDir Path tempDir) throws IOException {
        CourseManager manager = new CourseManager(tempDir);
        Course course = manager.createCourse("CMPT 301");

        CourseItem pdf1 = manager.importExternalFile(course, CourseSection.LECTURES,
                createSamplePdf(tempDir.resolve("a-first.pdf"), 3));
        CourseItem pdf2 = manager.importExternalFile(course, CourseSection.LECTURES,
                createSamplePdf(tempDir.resolve("b-second.pdf"), 2));
        CourseItem pptx = manager.importExternalFile(course, CourseSection.LECTURES,
                createSamplePptx(tempDir.resolve("c-slides.pptx"), List.of("Slide A", "Slide B")));
        CourseItem note = manager.createItem(course, CourseSection.NOTES, "d-note", "# Note");

        List<CourseItem> items = List.of(pdf1, pdf2, pptx, note);
        List<LectureRenderModel.RenderLoadProgress> progressEvents = new ArrayList<>();
        LectureRenderModel.RenderBuildResult lazy = LectureRenderModel.buildLazyEntriesForItems(
                items,
                previewer,
                pdf1,
                p -> progressEvents.add(p),
                () -> false
        );

        assertFalse(lazy.isCancelled());
        assertEquals(4, lazy.getPickerItems().size());
        assertEquals(6, lazy.getTotalContentUnits()); // 3 pdf1 pages + 1 deferred pdf2 + 1 deferred pptx + 1 md
        assertFalse(progressEvents.isEmpty());
        assertEquals(4, progressEvents.get(progressEvents.size() - 1).completedUnits());

        long deferredCount = lazy.getEntries().stream()
                .filter(e -> e.getEntryKind() == LectureRenderModel.EntryKind.DEFERRED_FILE)
                .count();
        assertEquals(2, deferredCount);

        List<LectureRenderModel.RenderEntry> expandedPdf2 = LectureRenderModel.expandItemEntries(pdf2, previewer, () -> false);
        assertEquals(2, expandedPdf2.size());
        assertTrue(expandedPdf2.stream().allMatch(e -> e.getEntryKind() == LectureRenderModel.EntryKind.PDF_PAGE));

        List<LectureRenderModel.RenderEntry> expandedPptx = LectureRenderModel.expandItemEntries(pptx, previewer, () -> false);
        assertEquals(2, expandedPptx.size());
        assertTrue(expandedPptx.stream().allMatch(e -> e.getEntryKind() == LectureRenderModel.EntryKind.PPTX_SLIDE));
        assertTrue(expandedPptx.stream().allMatch(e -> e.getDetailText() == null));
    }

    @Test
    void lazyBuildReportsIncrementalProgressAndStopsOnCancellation(@TempDir Path tempDir) throws IOException {
        CourseManager manager = new CourseManager(tempDir);
        Course course = manager.createCourse("CMPT 401");

        CourseItem item1 = manager.createItem(course, CourseSection.LECTURES, "note1", "1");
        CourseItem item2 = manager.createItem(course, CourseSection.LECTURES, "note2", "2");
        CourseItem item3 = manager.createItem(course, CourseSection.LECTURES, "note3", "3");
        CourseItem item4 = manager.createItem(course, CourseSection.LECTURES, "note4", "4");

        List<CourseItem> items = List.of(item1, item2, item3, item4);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        List<Integer> completedSteps = new ArrayList<>();

        LectureRenderModel.RenderBuildResult result = LectureRenderModel.buildLazyEntriesForItems(
                items,
                previewer,
                item1,
                (completed, total) -> {
                    completedSteps.add(completed);
                    if (completed >= 2) {
                        cancelled.set(true);
                    }
                },
                cancelled::get
        );

        assertTrue(result.isCancelled());
        assertTrue(result.getEntries().isEmpty());
        assertEquals(List.of(0, 1, 2), completedSteps);
    }

    @Test
    void staleExpectedPdfGenerationAbortsLazyBuildAndExpandWithoutCaching(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir);
        Course course = manager.createCourse("CMPT 499");
        CourseItem pdfItem = manager.importExternalFile(
                course,
                CourseSection.LECTURES,
                createSamplePdf(tempDir.resolve("stale.pdf"), 3)
        );

        long staleGen = previewer.getPdfRenderService().getRenderGeneration();
        previewer.clearPdfMemoryAsync().get(5, TimeUnit.SECONDS);

        LectureRenderModel.RenderBuildResult buildResult = LectureRenderModel.buildLazyEntriesForItems(
                List.of(pdfItem),
                previewer,
                pdfItem,
                staleGen,
                null,
                () -> false
        );
        assertTrue(buildResult.isCancelled());
        assertTrue(buildResult.getEntries().isEmpty());
        assertEquals(0, previewer.getPdfRenderService().getMetadataCacheCount());
        assertEquals(0, previewer.getPdfRenderService().getOpenDocsCount());

        List<LectureRenderModel.RenderEntry> expanded = LectureRenderModel.expandItemEntries(
                pdfItem,
                previewer,
                staleGen,
                () -> false
        );
        assertTrue(expanded.isEmpty());
        assertEquals(0, previewer.getPdfRenderService().getMetadataCacheCount());
        assertEquals(0, previewer.getPdfRenderService().getOpenDocsCount());
    }

    private Path createSamplePdf(Path target, int pages) throws IOException {
        List<String> objs = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(3 + i).append(" 0 R");
        }
        int contentId = 3 + pages;
        int fontId = contentId + 1;
        objs.add("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n");
        objs.add("2 0 obj << /Type /Pages /Kids [" + kids + "] /Count " + pages + " >> endobj\n");
        for (int i = 0; i < pages; i++) {
            objs.add((3 + i) + " 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                    + "/Contents " + contentId + " 0 R /Resources << /Font << /F1 " + fontId + " 0 R >> >> >> endobj\n");
        }
        objs.add(contentId + " 0 obj << /Length 44 >> stream\nBT /F1 18 Tf 72 700 Td (Lecture Page) Tj ET\nendstream endobj\n");
        objs.add(fontId + " 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n");

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (String obj : objs) {
            offsets.add(pdf.length());
            pdf.append(obj);
        }
        int xrefPos = pdf.length();
        pdf.append("xref\n0 ").append(objs.size() + 1).append("\n0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer << /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                .append(xrefPos).append("\n%%EOF\n");
        Files.writeString(target, pdf.toString(), StandardCharsets.US_ASCII);
        return target;
    }

    private Path createSamplePptx(Path target, List<String> slideTexts) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
            for (int i = 0; i < slideTexts.size(); i++) {
                String xml = "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
                        + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                        + "<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>"
                        + slideTexts.get(i)
                        + "</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>";
                zos.putNextEntry(new ZipEntry("ppt/slides/slide" + (i + 1) + ".xml"));
                zos.write(xml.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return target;
    }
}
