package com.calendarorganizer.course;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class LectureRenderModel {

    public enum Scope {
        ALL_IN_COURSE("All in Course"),
        CURRENT_SECTION("Current Section"),
        SELECTED_FILE("Selected File");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum EntryKind {
        FILE_HEADER,
        PDF_PAGE,
        PPTX_SLIDE,
        IMAGE,
        TEXT_DOC,
        UNSUPPORTED,
        DEFERRED_FILE
    }

    public record RenderLoadProgress(int completedUnits, int totalUnits, String currentLabel) {
    }

    public static final class RenderEntry {
        private final CourseItem courseItem;
        private final EntryKind entryKind;
        private final int indexInFile;
        private final int totalInFile;
        private final double aspectRatio;
        private final String title;
        private final String detailText;
        private final long fileLastModifiedMillis;

        public RenderEntry(CourseItem courseItem,
                           EntryKind entryKind,
                           int indexInFile,
                           int totalInFile,
                           double aspectRatio,
                           String title,
                           String detailText) {
            this(courseItem, entryKind, indexInFile, totalInFile, aspectRatio, title, detailText, 0L);
        }

        public RenderEntry(CourseItem courseItem,
                           EntryKind entryKind,
                           int indexInFile,
                           int totalInFile,
                           double aspectRatio,
                           String title,
                           String detailText,
                           long fileLastModifiedMillis) {
            this.courseItem = courseItem;
            this.entryKind = entryKind;
            this.indexInFile = indexInFile;
            this.totalInFile = totalInFile;
            this.aspectRatio = aspectRatio;
            this.title = title;
            this.detailText = detailText;
            this.fileLastModifiedMillis = fileLastModifiedMillis;
        }

        public CourseItem getCourseItem() {
            return courseItem;
        }

        public EntryKind getEntryKind() {
            return entryKind;
        }

        public int getIndexInFile() {
            return indexInFile;
        }

        public int getTotalInFile() {
            return totalInFile;
        }

        public double getAspectRatio() {
            return aspectRatio;
        }

        public String getTitle() {
            return title;
        }

        public String getDetailText() {
            return detailText;
        }

        public long getFileLastModifiedMillis() {
            return fileLastModifiedMillis;
        }
    }

    public static final class RenderBuildResult {
        private final List<CourseItem> pickerItems;
        private final List<RenderEntry> entries;
        private final Map<CourseItem, Integer> itemStartIndices;
        private final int totalContentUnits;
        private final boolean cancelled;

        public RenderBuildResult(List<CourseItem> pickerItems,
                                 List<RenderEntry> entries,
                                 Map<CourseItem, Integer> itemStartIndices,
                                 int totalContentUnits) {
            this(pickerItems, entries, itemStartIndices, totalContentUnits, false);
        }

        public RenderBuildResult(List<CourseItem> pickerItems,
                                 List<RenderEntry> entries,
                                 Map<CourseItem, Integer> itemStartIndices,
                                 int totalContentUnits,
                                 boolean cancelled) {
            this.pickerItems = pickerItems;
            this.entries = entries;
            this.itemStartIndices = itemStartIndices;
            this.totalContentUnits = totalContentUnits;
            this.cancelled = cancelled;
        }

        public List<CourseItem> getPickerItems() {
            return pickerItems;
        }

        public List<RenderEntry> getEntries() {
            return entries;
        }

        public Map<CourseItem, Integer> getItemStartIndices() {
            return itemStartIndices;
        }

        public int getTotalContentUnits() {
            return totalContentUnits;
        }

        public boolean isCancelled() {
            return cancelled;
        }
    }

    private LectureRenderModel() {
    }

    public static List<CourseItem> collectRenderableItems(CourseManager courseManager,
                                                          Course course,
                                                          CourseSection currentSection,
                                                          CourseItem selectedItem,
                                                          CourseSortOrder sortOrder,
                                                          Scope scope) throws IOException {
        if (course == null || courseManager == null) {
            return List.of();
        }
        Scope effectiveScope = scope != null ? scope : Scope.ALL_IN_COURSE;
        CourseSortOrder effectiveSort = sortOrder != null ? sortOrder : CourseSortOrder.NAME_ASC;

        switch (effectiveScope) {
            case SELECTED_FILE:
                if (selectedItem != null && Files.isRegularFile(selectedItem.getFilePath())) {
                    return List.of(selectedItem);
                }
                return List.of();
            case CURRENT_SECTION:
                if (currentSection == null) {
                    return List.of();
                }
                return courseManager.listItems(course, currentSection, effectiveSort);
            case ALL_IN_COURSE:
            default:
                List<CourseItem> all = new ArrayList<>();
                for (CourseSection section : CourseSection.values()) {
                    all.addAll(courseManager.listItems(course, section, effectiveSort));
                }
                return all;
        }
    }

    public static RenderBuildResult buildEntriesForItems(List<CourseItem> items, CourseFilePreviewer previewer) {
        return buildEntriesInternal(items, previewer, null, false, -1L, null, null);
    }

    public static RenderBuildResult buildLazyEntriesForItems(List<CourseItem> items,
                                                             CourseFilePreviewer previewer,
                                                             CourseItem preferredItem,
                                                             BiConsumer<Integer, Integer> progressCallback,
                                                             BooleanSupplier cancelled) {
        Consumer<RenderLoadProgress> listener = progressCallback == null
                ? null
                : progress -> progressCallback.accept(progress.completedUnits(), progress.totalUnits());
        return buildLazyEntriesForItems(items, previewer, preferredItem, listener, cancelled);
    }

    public static RenderBuildResult buildLazyEntriesForItems(List<CourseItem> items,
                                                             CourseFilePreviewer previewer,
                                                             CourseItem preferredItem,
                                                             Consumer<RenderLoadProgress> progressListener,
                                                             BooleanSupplier cancelled) {
        long expectedGen = previewer != null ? previewer.getPdfRenderService().getRenderGeneration() : -1L;
        return buildLazyEntriesForItems(items, previewer, preferredItem, expectedGen, progressListener, cancelled);
    }

    public static RenderBuildResult buildLazyEntriesForItems(List<CourseItem> items,
                                                             CourseFilePreviewer previewer,
                                                             CourseItem preferredItem,
                                                             long expectedPdfGeneration,
                                                             Consumer<RenderLoadProgress> progressListener,
                                                             BooleanSupplier cancelled) {
        return buildEntriesInternal(
                items,
                previewer,
                preferredItem,
                true,
                expectedPdfGeneration,
                progressListener,
                cancelled
        );
    }

    public static List<RenderEntry> expandItemEntries(CourseItem item,
                                                      CourseFilePreviewer previewer,
                                                      BooleanSupplier cancelled) {
        long expectedGen = previewer != null ? previewer.getPdfRenderService().getRenderGeneration() : -1L;
        return expandItemEntries(item, previewer, expectedGen, cancelled);
    }

    public static List<RenderEntry> expandItemEntries(CourseItem item,
                                                      CourseFilePreviewer previewer,
                                                      long expectedPdfGeneration,
                                                      BooleanSupplier cancelled) {
        if (item == null || previewer == null || (cancelled != null && cancelled.getAsBoolean())) {
            return List.of();
        }
        Path path = item.getFilePath();
        if (path == null || !Files.isRegularFile(path)) {
            return List.of();
        }
        List<RenderEntry> expanded = new ArrayList<>();
        if (item.isMarkdown()) {
            expanded.add(new RenderEntry(
                    item,
                    EntryKind.TEXT_DOC,
                    0,
                    1,
                    0.0,
                    item.getFileName(),
                    null
            ));
            return expanded;
        }
        CourseFilePreviewer.PreviewKind kind = previewer.detectKind(path);
        switch (kind) {
            case PDF:
                if (appendPdfEntries(item, path, previewer, expanded, expectedPdfGeneration, cancelled) < 0) {
                    return List.of();
                }
                break;
            case PPTX:
                appendPptxEntries(item, path, previewer, expanded);
                break;
            case IMAGE:
                expanded.add(new RenderEntry(item, EntryKind.IMAGE, 0, 1, 0.75, item.getFileName(), null));
                break;
            case TEXT:
                expanded.add(new RenderEntry(item, EntryKind.TEXT_DOC, 0, 1, 0.0, item.getFileName(), null));
                break;
            default:
                expanded.add(new RenderEntry(
                        item,
                        EntryKind.UNSUPPORTED,
                        0,
                        1,
                        0.0,
                        item.getFileName(),
                        buildUnsupportedSummary(path)
                ));
                break;
        }
        return expanded;
    }

    private static RenderBuildResult buildEntriesInternal(List<CourseItem> items,
                                                          CourseFilePreviewer previewer,
                                                          CourseItem preferredItem,
                                                          boolean lazyUnrequested,
                                                          long expectedPdfGeneration,
                                                          Consumer<RenderLoadProgress> progressListener,
                                                          BooleanSupplier cancelled) {
        if (items == null || items.isEmpty()) {
            return new RenderBuildResult(List.of(), List.of(), Map.of(), 0, false);
        }

        CourseItem activeTarget = lazyUnrequested ? resolveActiveTarget(items, preferredItem) : null;
        int total = items.size();
        int completed = 0;
        if (progressListener != null) {
            progressListener.accept(new RenderLoadProgress(0, total, ""));
        }

        List<CourseItem> pickerItems = new ArrayList<>(total);
        List<RenderEntry> entries = new ArrayList<>();
        Map<CourseItem, Integer> startIndices = new LinkedHashMap<>();
        int totalUnits = 0;

        for (CourseItem item : items) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                return new RenderBuildResult(List.of(), List.of(), Map.of(), 0, true);
            }
            Path path = item != null ? item.getFilePath() : null;
            if (path == null || !Files.isRegularFile(path)) {
                completed++;
                if (progressListener != null) {
                    progressListener.accept(new RenderLoadProgress(completed, total, item != null ? item.getFileName() : ""));
                }
                continue;
            }
            pickerItems.add(item);
            startIndices.put(item, entries.size());
            entries.add(new RenderEntry(
                    item,
                    EntryKind.FILE_HEADER,
                    0,
                    1,
                    0.0,
                    item.getFileName(),
                    item.getSection().getLabel()
            ));

            if (item.isMarkdown()) {
                entries.add(new RenderEntry(
                        item,
                        EntryKind.TEXT_DOC,
                        0,
                        1,
                        0.0,
                        item.getFileName(),
                        null
                ));
                totalUnits++;
            } else {
                CourseFilePreviewer.PreviewKind kind = previewer.detectKind(path);
                switch (kind) {
                    case PDF:
                        if (!lazyUnrequested || item.equals(activeTarget)) {
                            int added = appendPdfEntries(
                                    item,
                                    path,
                                    previewer,
                                    entries,
                                    expectedPdfGeneration,
                                    cancelled
                            );
                            if (added < 0) {
                                return new RenderBuildResult(List.of(), List.of(), Map.of(), 0, true);
                            }
                            totalUnits += added;
                        } else {
                            entries.add(new RenderEntry(
                                    item,
                                    EntryKind.DEFERRED_FILE,
                                    0,
                                    1,
                                    0.75,
                                    item.getFileName(),
                                    kind.name(),
                                    readModifiedMillis(path)
                            ));
                            totalUnits++;
                        }
                        break;
                    case PPTX:
                        if (!lazyUnrequested || item.equals(activeTarget)) {
                            totalUnits += appendPptxEntries(item, path, previewer, entries);
                        } else {
                            entries.add(new RenderEntry(
                                    item,
                                    EntryKind.DEFERRED_FILE,
                                    0,
                                    1,
                                    0.75,
                                    item.getFileName(),
                                    kind.name(),
                                    readModifiedMillis(path)
                            ));
                            totalUnits++;
                        }
                        break;
                    case IMAGE:
                        entries.add(new RenderEntry(item, EntryKind.IMAGE, 0, 1, 0.75, item.getFileName(), null));
                        totalUnits++;
                        break;
                    case TEXT:
                        entries.add(new RenderEntry(item, EntryKind.TEXT_DOC, 0, 1, 0.0, item.getFileName(), null));
                        totalUnits++;
                        break;
                    default:
                        entries.add(new RenderEntry(
                                item,
                                EntryKind.UNSUPPORTED,
                                0,
                                1,
                                0.0,
                                item.getFileName(),
                                buildUnsupportedSummary(path)
                        ));
                        totalUnits++;
                        break;
                }
            }

            completed++;
            if (progressListener != null) {
                progressListener.accept(new RenderLoadProgress(completed, total, item.getFileName()));
            }
        }

        if (cancelled != null && cancelled.getAsBoolean()) {
            return new RenderBuildResult(List.of(), List.of(), Map.of(), 0, true);
        }
        return new RenderBuildResult(pickerItems, entries, startIndices, totalUnits, false);
    }

    private static CourseItem resolveActiveTarget(List<CourseItem> items, CourseItem preferredItem) {
        if (preferredItem != null && preferredItem.getFilePath() != null && Files.isRegularFile(preferredItem.getFilePath())) {
            for (CourseItem item : items) {
                if (preferredItem.equals(item)) {
                    return item;
                }
            }
        }
        for (CourseItem item : items) {
            if (item != null && item.getFilePath() != null && Files.isRegularFile(item.getFilePath())) {
                return item;
            }
        }
        return null;
    }

    private static int appendPdfEntries(CourseItem item,
                                        Path path,
                                        CourseFilePreviewer previewer,
                                        List<RenderEntry> entries,
                                        long expectedPdfGeneration,
                                        BooleanSupplier cancelled) {
        try {
            PdfRenderService.PdfMetadata meta = (expectedPdfGeneration >= 0L || cancelled != null)
                    ? previewer.inspectPdf(path, expectedPdfGeneration, cancelled)
                    : previewer.inspectPdf(path);
            if (meta == null) {
                return -1;
            }
            int total = meta.getPageCount();
            for (int i = 0; i < total; i++) {
                entries.add(new RenderEntry(
                        item,
                        EntryKind.PDF_PAGE,
                        i,
                        total,
                        meta.getAspectRatio(i),
                        item.getFileName() + " — Page " + (i + 1) + " / " + total,
                        null,
                        meta.getLastModifiedMillis()
                ));
            }
            return total;
        } catch (IOException ex) {
            entries.add(new RenderEntry(
                    item,
                    EntryKind.UNSUPPORTED,
                    0,
                    1,
                    0.0,
                    item.getFileName(),
                    "Could not inspect PDF (" + ex.getMessage() + "). Click Open Externally."
            ));
            return 1;
        }
    }

    private static int appendPptxEntries(CourseItem item,
                                         Path path,
                                         CourseFilePreviewer previewer,
                                         List<RenderEntry> entries) {
        try {
            int total = previewer.countPptxSlides(path);
            long mtime = readModifiedMillis(path);
            for (int i = 0; i < total; i++) {
                entries.add(new RenderEntry(
                        item,
                        EntryKind.PPTX_SLIDE,
                        i,
                        total,
                        0.0,
                        item.getFileName() + " — Slide " + (i + 1) + " / " + total,
                        null,
                        mtime
                ));
            }
            return total;
        } catch (IOException ex) {
            entries.add(new RenderEntry(
                    item,
                    EntryKind.UNSUPPORTED,
                    0,
                    1,
                    0.0,
                    item.getFileName(),
                    "Could not read presentation (" + ex.getMessage() + "). Click Open Externally."
            ));
            return 1;
        }
    }

    private static long readModifiedMillis(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    private static String buildUnsupportedSummary(Path path) {
        try {
            long kb = Math.max(1L, Math.round(Files.size(path) / 1024.0));
            return "File size: " + kb + " KB — click Open Externally to view in default app.";
        } catch (IOException ex) {
            return "Click Open Externally to view in default app.";
        }
    }
}
