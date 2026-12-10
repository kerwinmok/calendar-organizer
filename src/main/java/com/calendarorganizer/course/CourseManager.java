package com.calendarorganizer.course;

import com.calendarorganizer.service.AppExecutors;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

public class CourseManager {

    private final Path coursesRoot;
    private final AtomicLong lastImportStamp = new AtomicLong(0L);
    private final ConcurrentHashMap<Path, CompletableFuture<Void>> pendingFileChains = new ConcurrentHashMap<>();

    public CourseManager(Path coursesRoot) {
        this.coursesRoot = coursesRoot.toAbsolutePath().normalize();
    }

    public List<Course> listCourses() throws IOException {
        Files.createDirectories(coursesRoot);
        List<Course> courses = new ArrayList<>();
        try (Stream<Path> stream = Files.list(coursesRoot)) {
            List<Path> dirs = stream.filter(Files::isDirectory).toList();
            for (Path dir : dirs) {
                String name = dir.getFileName().toString();
                if (!name.startsWith(".")) {
                    courses.add(Course.fromDirectory(dir));
                }
            }
        }
        Collections.sort(courses);
        return courses;
    }

    public Course createCourse(String rawName) throws IOException {
        String folderName = normalizeCourseFolderName(rawName);
        Path courseDir = resolveSafeChild(coursesRoot, folderName);
        for (CourseSection section : CourseSection.values()) {
            Files.createDirectories(courseDir.resolve(section.getFolderName()));
        }
        return Course.fromDirectory(courseDir);
    }

    public void deleteCourse(Course course) throws IOException {
        Path target = course.getDirectory().toAbsolutePath().normalize();
        if (!target.startsWith(coursesRoot) || target.equals(coursesRoot)) {
            throw new IllegalArgumentException("Course path outside courses root");
        }
        if (!Files.exists(target)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(target)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    public List<CourseItem> listItems(Course course, CourseSection section) throws IOException {
        return listItems(course, section, CourseSortOrder.NAME_ASC);
    }

    public List<CourseItem> listItems(Course course, CourseSection section, CourseSortOrder sortOrder) throws IOException {
        Path sectionDir = course.getDirectory().resolve(section.getFolderName());
        if (!Files.isDirectory(sectionDir)) {
            return List.of();
        }
        List<CourseItem> items = new ArrayList<>();
        try (Stream<Path> stream = Files.list(sectionDir)) {
            List<Path> files = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .toList();
            for (Path file : files) {
                long modifiedMillis = readModifiedMillis(file);
                items.add(new CourseItem(course, section, file.getFileName().toString(), file, modifiedMillis));
            }
        }
        CourseSortOrder effectiveOrder = sortOrder;
        if (effectiveOrder == null) {
            effectiveOrder = CourseSortOrder.NAME_ASC;
        }
        CourseSortOrder orderToUse = effectiveOrder;
        items.sort((a, b) -> compareItems(a, b, orderToUse));
        return items;
    }

    public CourseItem importExternalFile(Course course,
                                         CourseSection section,
                                         Path sourceFile) throws IOException {
        if (sourceFile == null || !Files.exists(sourceFile)) {
            throw new IllegalArgumentException("Source file does not exist");
        }
        if (Files.isDirectory(sourceFile)) {
            throw new IllegalArgumentException("Folders cannot be imported directly; drop files instead");
        }
        if (!Files.isRegularFile(sourceFile)) {
            throw new IllegalArgumentException("Source file does not exist");
        }
        Path sectionDir = course.getDirectory().resolve(section.getFolderName());
        Files.createDirectories(sectionDir);

        String rawName = sourceFile.getFileName().toString();
        String safeName = sanitizeAttachmentFileName(rawName);
        Path target = resolveSafeChild(sectionDir, safeName);
        Files.copy(sourceFile, target, StandardCopyOption.REPLACE_EXISTING);
        long stamp = nextImportTimestamp();
        Files.setLastModifiedTime(target, FileTime.fromMillis(stamp));
        return new CourseItem(course, section, safeName, target, stamp);
    }

    private long nextImportTimestamp() {
        long now = System.currentTimeMillis();
        return lastImportStamp.updateAndGet(prev -> {
            if (now > prev) {
                return now;
            }
            return prev + 1L;
        });
    }

    private long readModifiedMillis(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    private int compareItems(CourseItem a, CourseItem b, CourseSortOrder order) {
        switch (order) {
            case NAME_DESC:
                return compareNatural(b.getFileName(), a.getFileName());
            case NEWEST_FIRST:
                int newestCmp = Long.compare(b.getLastModifiedMillis(), a.getLastModifiedMillis());
                if (newestCmp != 0) {
                    return newestCmp;
                }
                return compareNatural(a.getFileName(), b.getFileName());
            case OLDEST_FIRST:
                int oldestCmp = Long.compare(a.getLastModifiedMillis(), b.getLastModifiedMillis());
                if (oldestCmp != 0) {
                    return oldestCmp;
                }
                return compareNatural(a.getFileName(), b.getFileName());
            default:
                return compareNatural(a.getFileName(), b.getFileName());
        }
    }

    public CourseItem createItem(Course course,
                                 CourseSection section,
                                 String rawTitle,
                                 String initialContent) throws IOException {
        Path sectionDir = course.getDirectory().resolve(section.getFolderName());
        Files.createDirectories(sectionDir);

        String fileName;
        if (rawTitle == null || rawTitle.isBlank()) {
            fileName = nextNumberedFileName(sectionDir, section.getDefaultPrefix());
        } else {
            fileName = normalizeMarkdownFileName(rawTitle);
        }

        Path target = resolveSafeChild(sectionDir, fileName);
        String body = initialContent;
        if (body == null) {
            String heading = fileName.substring(0, fileName.length() - 3).replace('-', ' ');
            body = "# " + heading + "\n\n";
        }
        Files.writeString(target, body, StandardCharsets.UTF_8);
        return new CourseItem(course, section, fileName, target);
    }

    public String readItem(CourseItem item) throws IOException {
        return Files.readString(item.getFilePath(), StandardCharsets.UTF_8);
    }

    public void saveItem(CourseItem item, String content) throws IOException {
        Path parent = item.getFilePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String text = content;
        if (text == null) {
            text = "";
        }
        Files.writeString(item.getFilePath(), text, StandardCharsets.UTF_8);
    }

    public void deleteItem(CourseItem item) throws IOException {
        Path target = item.getFilePath().toAbsolutePath().normalize();
        if (!target.startsWith(coursesRoot)) {
            throw new IllegalArgumentException("Item path outside courses root");
        }
        Files.deleteIfExists(target);
    }

    public CompletableFuture<List<Course>> listCoursesAsync() {
        return supplyIoAsync(this::listCourses);
    }

    public CompletableFuture<Course> createCourseAsync(String rawName) {
        return supplyIoAsync(() -> createCourse(rawName));
    }

    public CompletableFuture<Void> deleteCourseAsync(Course course) {
        if (course == null || course.getDirectory() == null) {
            return CompletableFuture.completedFuture(null);
        }
        Path target = course.getDirectory().toAbsolutePath().normalize();
        if (!target.startsWith(coursesRoot) || target.equals(coursesRoot)) {
            CompletableFuture<Void> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalArgumentException("Course path outside courses root"));
            return failed;
        }
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (var entry : pendingFileChains.entrySet()) {
            if (entry.getKey().startsWith(target)) {
                pending.add(entry.getValue().exceptionally(ex -> null));
            }
        }
        CompletableFuture<Void> drained = pending.isEmpty()
                ? CompletableFuture.completedFuture(null)
                : CompletableFuture.allOf(pending.toArray(new CompletableFuture[0]));
        return drained.thenRunAsync(() -> {
            List<CompletableFuture<Void>> extra = new ArrayList<>();
            for (var entry : pendingFileChains.entrySet()) {
                if (entry.getKey().startsWith(target)) {
                    extra.add(entry.getValue().exceptionally(ex -> null));
                }
            }
            if (!extra.isEmpty()) {
                CompletableFuture.allOf(extra.toArray(new CompletableFuture[0])).join();
            }
            try {
                deleteCourse(course);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }, AppExecutors.ioExecutor());
    }

    public CompletableFuture<List<CourseItem>> listItemsAsync(Course course,
                                                              CourseSection section,
                                                              CourseSortOrder sortOrder) {
        return supplyIoAsync(() -> listItems(course, section, sortOrder));
    }

    public CompletableFuture<CourseItem> createItemAsync(Course course,
                                                         CourseSection section,
                                                         String rawTitle,
                                                         String initialContent) {
        return supplyIoAsync(() -> createItem(course, section, rawTitle, initialContent));
    }

    public CompletableFuture<String> readItemAsync(CourseItem item) {
        Path key = normalizeItemPath(item);
        return enqueuePathAsync(key, () -> readItem(item));
    }

    public CompletableFuture<Void> saveItemAsync(CourseItem item, String content) {
        Path key = normalizeItemPath(item);
        return enqueuePathAsync(key, () -> {
            saveItem(item, content);
            return null;
        });
    }

    public CompletableFuture<Void> deleteItemAsync(CourseItem item) {
        Path key = normalizeItemPath(item);
        return enqueuePathAsync(key, () -> {
            deleteItem(item);
            return null;
        });
    }

    public void awaitPendingWrites(long timeout, TimeUnit unit) {
        if (pendingFileChains.isEmpty()) {
            return;
        }
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (CompletableFuture<Void> future : pendingFileChains.values()) {
            if (future != null && !future.isDone()) {
                pending.add(future.exceptionally(ex -> null));
            }
        }
        if (!pending.isEmpty()) {
            try {
                CompletableFuture.allOf(pending.toArray(new CompletableFuture[0]))
                        .get(timeout, unit);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
            }
        }
    }

    public CompletableFuture<CourseItem> importExternalFileAsync(Course course,
                                                                 CourseSection section,
                                                                 Path sourceFile) {
        return supplyIoAsync(() -> importExternalFile(course, section, sourceFile));
    }

    private Path normalizeItemPath(CourseItem item) {
        if (item == null || item.getFilePath() == null) {
            return coursesRoot;
        }
        return item.getFilePath().toAbsolutePath().normalize();
    }

    private <T> CompletableFuture<T> supplyIoAsync(Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.call();
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }, AppExecutors.ioExecutor());
    }

    private <T> CompletableFuture<T> enqueuePathAsync(Path normalizedPath, Callable<T> task) {
        return enqueuePathAsync(normalizedPath, task, AppExecutors.ioExecutor());
    }

    <T> CompletableFuture<T> enqueuePathAsync(Path normalizedPath, Callable<T> task, Executor executor) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            pendingFileChains.compute(normalizedPath, (path, prev) -> {
                CompletableFuture<Void> base = prev == null ? CompletableFuture.completedFuture(null) : prev;
                CompletableFuture<Void> next = base.handleAsync((ignored, err) -> {
                    try {
                        result.complete(task.call());
                    } catch (IOException ex) {
                        result.completeExceptionally(new UncheckedIOException(ex));
                    } catch (Throwable ex) {
                        result.completeExceptionally(ex);
                    }
                    return null;
                }, executor);
                next.whenComplete((v, err) -> {
                    if (err != null) {
                        result.completeExceptionally(err);
                    }
                    pendingFileChains.remove(path, next);
                });
                return next;
            });
        } catch (Throwable rejected) {
            result.completeExceptionally(rejected);
        }
        return result;
    }

    public String normalizeCourseFolderName(String rawName) {
        validateRawSegment(rawName);
        String cleaned = rawName.trim().replaceAll("\\s+", "-").replaceAll("-{2,}", "-");
        while (cleaned.startsWith("-")) {
            cleaned = cleaned.substring(1);
        }
        while (cleaned.endsWith("-")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("Course name cannot be empty");
        }
        return cleaned;
    }

    private String normalizeMarkdownFileName(String rawTitle) {
        validateRawSegment(rawTitle);
        String cleaned = rawTitle.trim().toLowerCase(Locale.ROOT);
        if (cleaned.endsWith(".md")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3);
        }
        cleaned = cleaned.replaceAll("[^a-z0-9\\-_\\s]", "");
        cleaned = cleaned.trim().replaceAll("\\s+", "-").replaceAll("-{2,}", "-");
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("File name must contain letters or digits");
        }
        return cleaned + ".md";
    }

    private String sanitizeAttachmentFileName(String rawFileName) {
        validateRawSegment(rawFileName);
        String cleaned = rawFileName.trim().replaceAll("[^A-Za-z0-9._\\-\\s]", "");
        cleaned = cleaned.trim().replaceAll("\\s+", "-").replaceAll("-{2,}", "-");
        if (cleaned.isEmpty() || cleaned.startsWith(".")) {
            throw new IllegalArgumentException("Invalid attachment file name");
        }
        return cleaned;
    }

    private void validateRawSegment(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Name cannot be blank");
        }
        String trimmed = raw.trim();
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains(":")) {
            throw new IllegalArgumentException("Invalid path characters in name: " + raw);
        }
        if (trimmed.startsWith(".")) {
            throw new IllegalArgumentException("Name cannot start with a dot");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isISOControl(trimmed.charAt(i))) {
                throw new IllegalArgumentException("Control characters are not allowed");
            }
        }
    }

    private Path resolveSafeChild(Path parent, String childName) {
        Path resolved = parent.resolve(childName).normalize();
        if (!resolved.startsWith(parent.normalize()) || resolved.equals(parent.normalize())) {
            throw new IllegalArgumentException("Unsafe path: " + childName);
        }
        return resolved;
    }

    private String nextNumberedFileName(Path sectionDir, String prefix) {
        int index = 1;
        while (true) {
            String candidate = String.format("%s-%02d.md", prefix, index);
            if (!Files.exists(sectionDir.resolve(candidate))) {
                return candidate;
            }
            index++;
        }
    }

    private int compareNatural(String a, String b) {
        //compares embedded numeric sequences without integer overflow
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int iEnd = i;
                while (iEnd < a.length() && Character.isDigit(a.charAt(iEnd))) {
                    iEnd++;
                }
                int jEnd = j;
                while (jEnd < b.length() && Character.isDigit(b.charAt(jEnd))) {
                    jEnd++;
                }
                int iNonZero = i;
                while (iNonZero < iEnd && a.charAt(iNonZero) == '0') {
                    iNonZero++;
                }
                int jNonZero = j;
                while (jNonZero < jEnd && b.charAt(jNonZero) == '0') {
                    jNonZero++;
                }
                int lenCmp = Integer.compare(iEnd - iNonZero, jEnd - jNonZero);
                if (lenCmp != 0) {
                    return lenCmp;
                }
                for (int k = 0; k < iEnd - iNonZero; k++) {
                    int digitCmp = Character.compare(a.charAt(iNonZero + k), b.charAt(jNonZero + k));
                    if (digitCmp != 0) {
                        return digitCmp;
                    }
                }
                int rawLenCmp = Integer.compare(iEnd - i, jEnd - j);
                if (rawLenCmp != 0) {
                    return rawLenCmp;
                }
                i = iEnd;
                j = jEnd;
            } else {
                int charCmp = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
                if (charCmp != 0) {
                    return charCmp;
                }
                i++;
                j++;
            }
        }
        return Integer.compare(a.length(), b.length());
    }
}
