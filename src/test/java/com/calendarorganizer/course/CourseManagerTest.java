package com.calendarorganizer.course;

import com.calendarorganizer.service.AppExecutors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseManagerTest {

    private Path coursesRoot;
    private CourseManager manager;

    @BeforeEach
    void setUp(@TempDir Path tempDir) {
        coursesRoot = tempDir.resolve("courses");
        manager = new CourseManager(coursesRoot);
    }

    @AfterEach
    void tearDown() {
        AppExecutors.shutdown();
    }

    @Test
    void createsCourseFoldersAndSortsByCourseNumber() throws IOException {
        manager.createCourse("CMPT 1000");
        manager.createCourse("General");
        manager.createCourse("STAT 201");
        manager.createCourse("CMPT 201");
        manager.createCourse("MATH 99");

        assertTrue(Files.isDirectory(coursesRoot.resolve("CMPT-201/lectures")));
        assertTrue(Files.isDirectory(coursesRoot.resolve("CMPT-201/notes")));
        assertTrue(Files.isDirectory(coursesRoot.resolve("CMPT-201/coursework")));

        List<Course> sorted = manager.listCourses();
        assertEquals(List.of("MATH 99", "CMPT 201", "STAT 201", "CMPT 1000", "General"),
                sorted.stream().map(Course::getDisplayName).toList());
    }

    @Test
    void managesMarkdownItemsWithNaturalOrderingAndAutoNumbering() throws IOException {
        Course cmpt = manager.createCourse("CMPT 201");
        CourseItem first = manager.createItem(cmpt, CourseSection.LECTURES, "", "# Lecture 1\nIntro");
        assertEquals("lecture-01.md", first.getFileName());
        assertEquals("courses/CMPT-201/lectures/lecture-01.md", first.getRelativeDisplayPath());

        manager.createItem(cmpt, CourseSection.LECTURES, "lecture-10", "# Ten");
        manager.createItem(cmpt, CourseSection.LECTURES, "lecture-2", "# Two");

        List<CourseItem> lectures = manager.listItems(cmpt, CourseSection.LECTURES);
        assertEquals(List.of("lecture-01.md", "lecture-2.md", "lecture-10.md"),
                lectures.stream().map(CourseItem::getFileName).toList());

        manager.saveItem(first, "# Updated Lecture 1");
        assertEquals("# Updated Lecture 1", manager.readItem(first));

        manager.deleteItem(first);
        assertFalse(Files.exists(first.getFilePath()));
    }

    @Test
    void importsExternalPdfAndPowerPointFilesIntoCourseSection(@TempDir Path tempDir) throws IOException {
        Course cmpt = manager.createCourse("CMPT 201");
        Path samplePdf = tempDir.resolve("Week 01 Slides.pdf");
        Path samplePptx = tempDir.resolve("Lecture_02.pptx");
        Files.writeString(samplePdf, "%PDF-1.7 sample");
        Files.writeString(samplePptx, "PK-pptx-sample");

        CourseItem pdfItem = manager.importExternalFile(cmpt, CourseSection.LECTURES, samplePdf);
        CourseItem pptxItem = manager.importExternalFile(cmpt, CourseSection.LECTURES, samplePptx);

        assertFalse(pdfItem.isMarkdown());
        assertFalse(pptxItem.isMarkdown());
        assertEquals("Week-01-Slides.pdf", pdfItem.getFileName());
        assertEquals("Lecture_02.pptx", pptxItem.getFileName());
        assertTrue(Files.exists(coursesRoot.resolve("CMPT-201/lectures/Week-01-Slides.pdf")));
        assertTrue(Files.exists(coursesRoot.resolve("CMPT-201/lectures/Lecture_02.pptx")));

        List<CourseItem> items = manager.listItems(cmpt, CourseSection.LECTURES);
        assertEquals(2, items.size());
    }

    @Test
    void rejectsPathTraversalInCourseAndItemNames() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> manager.createCourse("../escape"));
        assertThrows(IllegalArgumentException.class, () -> manager.createCourse("a/b"));

        Course cmpt = manager.createCourse("CMPT 201");
        assertThrows(IllegalArgumentException.class,
                () -> manager.createItem(cmpt, CourseSection.NOTES, "../secret", "x"));
    }

    @Test
    void sortsLargeNumericPrefixesWithoutOverflowAndRejectsInvalidExternalImports(@TempDir Path tempDir) throws IOException {
        Course cmpt = manager.createCourse("CMPT 201");
        Path fileA = tempDir.resolve("2026112012345678901234502_slides.pdf");
        Path fileB = tempDir.resolve("2026112012345678901234510_slides.pdf");
        Path fileC = tempDir.resolve("202611201234567890123451_slides.pdf");
        Files.writeString(fileA, "a");
        Files.writeString(fileB, "b");
        Files.writeString(fileC, "c");

        manager.importExternalFile(cmpt, CourseSection.LECTURES, fileB);
        manager.importExternalFile(cmpt, CourseSection.LECTURES, fileA);
        manager.importExternalFile(cmpt, CourseSection.LECTURES, fileC);

        List<CourseItem> items = manager.listItems(cmpt, CourseSection.LECTURES);
        assertEquals(List.of(
                "202611201234567890123451_slides.pdf",
                "2026112012345678901234502_slides.pdf",
                "2026112012345678901234510_slides.pdf"
        ), items.stream().map(CourseItem::getFileName).toList());

        Path missing = tempDir.resolve("missing.pdf");
        assertThrows(IllegalArgumentException.class,
                () -> manager.importExternalFile(cmpt, CourseSection.LECTURES, missing));

        Path dir = Files.createDirectory(tempDir.resolve("slides-folder"));
        assertThrows(IllegalArgumentException.class,
                () -> manager.importExternalFile(cmpt, CourseSection.LECTURES, dir));

        Path hidden = tempDir.resolve(".hidden.pdf");
        Files.writeString(hidden, "hidden");
        assertThrows(IllegalArgumentException.class,
                () -> manager.importExternalFile(cmpt, CourseSection.LECTURES, hidden));
    }

    @Test
    void sortsCourseItemsAlphabeticallyAndByImportTiming(@TempDir Path tempDir) throws IOException {
        Course cmpt = manager.createCourse("CMPT 201");
        Path lec1 = tempDir.resolve("lecture-01.pdf");
        Path lec2 = tempDir.resolve("lecture-02.pdf");
        Path appendix = tempDir.resolve("appendix.pdf");
        Files.writeString(lec1, "l1");
        Files.writeString(lec2, "l2");
        Files.writeString(appendix, "app");
        Files.setLastModifiedTime(appendix, FileTime.fromMillis(1_000_000L));

        manager.importExternalFile(cmpt, CourseSection.LECTURES, lec1);
        manager.importExternalFile(cmpt, CourseSection.LECTURES, lec2);
        manager.importExternalFile(cmpt, CourseSection.LECTURES, appendix);

        assertEquals(List.of("appendix.pdf", "lecture-01.pdf", "lecture-02.pdf"),
                manager.listItems(cmpt, CourseSection.LECTURES, CourseSortOrder.NAME_ASC)
                        .stream().map(CourseItem::getFileName).toList());
        assertEquals(List.of("lecture-02.pdf", "lecture-01.pdf", "appendix.pdf"),
                manager.listItems(cmpt, CourseSection.LECTURES, CourseSortOrder.NAME_DESC)
                        .stream().map(CourseItem::getFileName).toList());
        assertEquals(List.of("lecture-01.pdf", "lecture-02.pdf", "appendix.pdf"),
                manager.listItems(cmpt, CourseSection.LECTURES, CourseSortOrder.OLDEST_FIRST)
                        .stream().map(CourseItem::getFileName).toList());
        assertEquals(List.of("appendix.pdf", "lecture-02.pdf", "lecture-01.pdf"),
                manager.listItems(cmpt, CourseSection.LECTURES, CourseSortOrder.NEWEST_FIRST)
                        .stream().map(CourseItem::getFileName).toList());
    }

    @Test
    void executesAsyncCrudAndPreservesPerPathWriteOrdering() throws Exception {
        Course course = manager.createCourseAsync("CMPT 310").get(5, TimeUnit.SECONDS);
        List<Course> courses = manager.listCoursesAsync().get(5, TimeUnit.SECONDS);
        assertEquals(1, courses.size());

        CourseItem item = manager.createItemAsync(course, CourseSection.NOTES, "async-note", "init")
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, manager.listItemsAsync(course, CourseSection.NOTES, CourseSortOrder.NAME_ASC)
                .get(5, TimeUnit.SECONDS).size());

        List<CompletableFuture<Void>> saves = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            saves.add(manager.saveItemAsync(item, "version-" + i));
        }
        CompletableFuture.allOf(saves.toArray(new CompletableFuture[0])).get(5, TimeUnit.SECONDS);

        String content = manager.readItemAsync(item).get(5, TimeUnit.SECONDS);
        assertEquals("version-10", content);

        manager.deleteItemAsync(item).get(5, TimeUnit.SECONDS);
        assertFalse(Files.exists(item.getFilePath()));

        manager.deleteCourseAsync(course).get(5, TimeUnit.SECONDS);
        assertFalse(Files.exists(course.getDirectory()));
    }

    @Test
    void enqueuePathAsyncPropagatesExecutorRejectionToResultInsteadOfHanging(@TempDir Path tempDir) throws Exception {
        Path key = tempDir.resolve("queued.md").toAbsolutePath().normalize();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<String> first = manager.enqueuePathAsync(key, () -> {
            started.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out");
            }
            return "first-ok";
        }, AppExecutors.ioExecutor());

        assertTrue(started.await(5, TimeUnit.SECONDS));

        Executor rejectingExecutor = cmd -> {
            throw new RejectedExecutionException("executor shut down");
        };
        CompletableFuture<String> second = manager.enqueuePathAsync(key, () -> "should-not-run", rejectingExecutor);

        release.countDown();
        assertEquals("first-ok", first.get(5, TimeUnit.SECONDS));

        ExecutionException ex = assertThrows(ExecutionException.class, () -> second.get(5, TimeUnit.SECONDS));
        assertTrue(ex.getCause() instanceof RejectedExecutionException);

        String recovered = manager.enqueuePathAsync(key, () -> "recovered", AppExecutors.ioExecutor())
                .get(5, TimeUnit.SECONDS);
        assertEquals("recovered", recovered);
    }

    @Test
    void deleteCourseAsyncDrainsPendingFileChainsBeforeDeletingDirectory() throws Exception {
        Course course = manager.createCourse("PHYS 301");
        CourseItem note = manager.createItem(course, CourseSection.NOTES, "draft", "# Draft");
        Path key = note.getFilePath().toAbsolutePath().normalize();

        CountDownLatch saveStarted = new CountDownLatch(1);
        CountDownLatch releaseSave = new CountDownLatch(1);

        CompletableFuture<Void> inFlightSave = manager.enqueuePathAsync(key, () -> {
            saveStarted.countDown();
            if (!releaseSave.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release save");
            }
            manager.saveItem(note, "# Updated while deleting");
            return null;
        }, AppExecutors.ioExecutor());

        assertTrue(saveStarted.await(5, TimeUnit.SECONDS));

        CompletableFuture<Void> deleteFuture = manager.deleteCourseAsync(course);
        Thread.sleep(60);
        assertFalse(deleteFuture.isDone(), "deleteCourseAsync must wait for pending file chains under course dir");

        releaseSave.countDown();
        inFlightSave.get(5, TimeUnit.SECONDS);
        deleteFuture.get(5, TimeUnit.SECONDS);
        assertFalse(Files.exists(course.getDirectory()), "Course directory should be deleted after draining pending file chains");
    }
}
