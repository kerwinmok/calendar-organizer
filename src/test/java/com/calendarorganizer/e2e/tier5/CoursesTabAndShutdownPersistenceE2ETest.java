package com.calendarorganizer.e2e.tier5;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.ui.CourseTabView;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.NotesWorkspacePane;
import com.calendarorganizer.ui.UiTheme;
import com.calendarorganizer.workspace.WorkspaceLayoutConfig;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

@Tag("e2e")
@Tag("tier5")
public class CoursesTabAndShutdownPersistenceE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;

    private Stage localStage;

    @AfterEach
    void tearDown() {
        if (localStage != null) {
            Stage stageToClose = localStage;
            localStage = null;
            FxTestHarness.runOnFxAndWait(stageToClose::close);
        }
        AppExecutors.shutdown();
    }

    @Test
    void c1_g2_c2_g4_coursesNonMarkdownPreviewsReloadCleanlyAcrossTabRoundTrips(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-g2"), "CMPT 212");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> findCourseItemList(root).getItems().size() >= 3,
                    TIMEOUT_MS, "Courses Lectures list loaded");

            // 1. IMAGE round-trip: Courses -> Calendar -> Courses
            selectCourseItem(root, "avl-diagram.png");
            FxTestHarness.waitUntilOnFx(() -> hasVisibleLoadedImage(root), TIMEOUT_MS, "Initial PNG preview loaded");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> hasVisibleLoadedImage(root),
                    TIMEOUT_MS, "PNG preview reloaded cleanly after Calendar round-trip");

            // 2. PDF round-trip: Courses -> Calendar -> Courses (capped to 3 preview pages)
            selectCourseItem(root, "lecture-01-trees.pdf");
            FxTestHarness.waitUntilOnFx(() -> getVisibleCoursePdfCount(root) == 3, TIMEOUT_MS, "Initial PDF preview loaded");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> getVisibleCoursePdfCount(root) == 3
                            && FxSceneLookup.tryFindButton(root, null, "Next >").map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "PDF preview and nav bar reloaded cleanly after Calendar round-trip");

            // 3. PPTX round-trip: Courses -> Calendar -> Courses
            selectCourseItem(root, "slides-02-heaps.pptx");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Binary Heap Invariants"),
                    TIMEOUT_MS, "Initial PPTX preview loaded");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Binary Heap Invariants"),
                    TIMEOUT_MS, "PPTX preview reloaded cleanly after Calendar round-trip");

            // 4. DOCX & TXT round-trip: Courses -> Calendar -> Courses
            FxSceneLookup.clickButton(root, null, "Coursework");
            FxTestHarness.waitUntilOnFx(() -> findCourseItemList(root).getItems().size() >= 2,
                    TIMEOUT_MS, "Coursework items loaded");
            selectCourseItem(root, "syllabus.docx");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Course Syllabus"),
                    TIMEOUT_MS, "Initial DOCX preview loaded");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Course Syllabus"),
                    TIMEOUT_MS, "DOCX preview reloaded cleanly after Calendar round-trip");

            selectCourseItem(root, "reading-list.txt");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Chapter 1: Asymptotics"),
                    TIMEOUT_MS, "Initial TXT preview loaded");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Chapter 1: Asymptotics"),
                    TIMEOUT_MS, "TXT preview reloaded cleanly after Calendar round-trip");

            // 5. Render-paused PDF -> Calendar -> Close Render in Calendar -> Courses
            FxSceneLookup.clickButton(root, null, "Lectures");
            selectCourseItem(root, "lecture-01-trees.pdf");
            FxTestHarness.waitUntilOnFx(() -> getVisibleCoursePdfCount(root) == 3, TIMEOUT_MS, "PDF ready before Render");
            FxSceneLookup.clickButton(root, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> hasVisiblePreviewText(root, "Viewing in the Render pane"),
                    TIMEOUT_MS, "CourseTabView shows paused notice while Render open");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "closeRenderBtn", "Close Render");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> getVisibleCoursePdfCount(root) == 3,
                    TIMEOUT_MS, "PDF preview reloads after closing Render in Calendar and returning to Courses");
        }
    }

    @Test
    void c1_g3_c2_g1_shutdownPersistsUnsavedCoursesMarkdownUnderSaturatedIoPool(@TempDir Path tempDir)
            throws Exception {
        Path courseNotePath;
        String expectedCourseText = "# Updated Course Note On Shutdown\n- Saved cleanly";

        // Dirty CourseTabView edit + saturated ioExecutor -> MainWindow.shutdown()
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir.resolve("s1"), s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 213");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "course-note", "# Initial Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Course course = session.getCourseManager().listCourses().get(0);
            courseNotePath = session.getCourseManager().listItems(course, CourseSection.NOTES).get(0).getFilePath();

            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindButton(root, null, "Notes")
                    .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "Courses Notes button visible");
            FxSceneLookup.clickButton(root, null, "Notes");
            selectCourseItem(root, "course-note.md");
            FxTestHarness.waitUntilOnFx(() -> {
                TextArea ed = findEditableCourseEditor(root);
                return !ed.isDisabled() && ed.getText().contains("Initial Course");
            }, TIMEOUT_MS, "Course note loaded");

            FxTestHarness.runOnFxAndWait(() -> findEditableCourseEditor(root).setText(expectedCourseText));
            saturateIoExecutor(120L);
            FxTestHarness.runOnFxAndWait(root::shutdown);
        }
        assertEquals(expectedCourseText, Files.readString(courseNotePath, StandardCharsets.UTF_8));
    }

    @Test
    void c1_g5_notesWorkspacePanePreservesMidLoadTypingWhenReadCompletes(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CountDownLatch reloadReadEntered = new CountDownLatch(1);
        CountDownLatch releaseReloadRead = new CountDownLatch(1);
        CountDownLatch reloadReadReturned = new CountDownLatch(1);
        CountDownLatch reloadReadAsyncCompleted = new CountDownLatch(1);
        AtomicBoolean delaySecondRead = new AtomicBoolean(false);

        CourseManager slowManager = new CourseManager(tempDir.resolve("courses")) {
            @Override
            public String readItem(CourseItem item) throws IOException {
                if (delaySecondRead.get()) {
                    reloadReadEntered.countDown();
                    try {
                        releaseReloadRead.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                    try {
                        return super.readItem(item);
                    } finally {
                        reloadReadReturned.countDown();
                    }
                }
                return super.readItem(item);
            }

            @Override
            public CompletableFuture<String> readItemAsync(CourseItem item) {
                boolean trackingReload = delaySecondRead.get();
                CompletableFuture<String> cf = super.readItemAsync(item);
                if (trackingReload) {
                    return cf.whenComplete((content, err) -> Platform.runLater(reloadReadAsyncCompleted::countDown));
                }
                return cf;
            }
        };
        Course course = slowManager.createCourse("CMPT 215");
        slowManager.createItem(course, CourseSection.NOTES, "midload", "# Disk Content");

        NotesWorkspacePane[] paneRef = new NotesWorkspacePane[1];
        FxTestHarness.runOnFxAndWait(() -> {
            NotesWorkspacePane pane = new NotesWorkspacePane(
                    slowManager,
                    new WorkspaceLayoutConfig.PaneState(WorkspacePaneType.NOTES),
                    null, null
            );
            paneRef[0] = pane;
            Scene scene = new Scene(pane, 620, 480);
            UiTheme.CHARCOAL.applyToRoot(pane, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
            pane.refreshCourses(List.of(course), course);
        });

        FxTestHarness.waitUntilOnFx(() -> {
            TextArea ed = FxSceneLookup.tryFindTextArea(paneRef[0], null, "workspace-editor").orElse(null);
            return ed != null && !ed.isDisabled() && "# Disk Content".equals(ed.getText());
        }, TIMEOUT_MS, "Initial note loaded in NotesWorkspacePane");

        delaySecondRead.set(true);
        FxTestHarness.runOnFxAndWait(() -> paneRef[0].reloadActiveNoteIfChanged());
        assertTrue(reloadReadEntered.await(5, TimeUnit.SECONDS), "Delayed readItem should enter");

        String typed = "# User Typed Mid-Load";
        FxTestHarness.runOnFxAndWait(() -> {
            TextArea ed = FxSceneLookup.tryFindTextArea(paneRef[0], null, "workspace-editor").orElseThrow();
            ed.setText(typed);
        });

        releaseReloadRead.countDown();
        assertTrue(reloadReadReturned.await(5, TimeUnit.SECONDS), "Delayed readItem should return");
        assertTrue(reloadReadAsyncCompleted.await(5, TimeUnit.SECONDS), "Delayed readItemAsync FX callback pulse should complete");
        FxTestHarness.pumpFxEvents(3);

        FxTestHarness.runOnFxAndWait(() -> {
            TextArea ed = FxSceneLookup.tryFindTextArea(paneRef[0], null, "workspace-editor").orElseThrow();
            assertEquals(typed, ed.getText(), "Mid-load typing must not be overwritten by completing readItemAsync");
            assertTrue(FxSceneLookup.tryFindLabelWithText(paneRef[0], "Unsaved").isPresent(),
                    "Unsaved state must remain intact after mid-load read completion");
            paneRef[0].shutdown();
        });
    }

    @Test
    void c1_g6_courseTabSyncWithDiskPreservesDirtyTypingWhenDiskItemsChange(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 216");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "first", "# First Note");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Course course = session.getCourseManager().listCourses().get(0);

            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindButton(root, null, "Notes")
                    .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "Courses Notes button visible");
            FxSceneLookup.clickButton(root, null, "Notes");
            selectCourseItem(root, "first.md");
            FxTestHarness.waitUntilOnFx(() -> {
                TextArea ed = findEditableCourseEditor(root);
                return !ed.isDisabled() && ed.getText().contains("First Note");
            }, TIMEOUT_MS, "First note loaded");

            // Add a 2nd note on disk so syncWithDiskOnTabActivated() updates itemListView
            session.getCourseManager().createItem(course, CourseSection.NOTES, "second", "# Second Note");

            String unsavedEdit = "# Unsaved Course Typing Preserved";
            FxTestHarness.runOnFxAndWait(() -> {
                CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                        .map(CourseTabView.class::cast).findFirst().orElseThrow();
                ctv.syncWithDiskOnTabActivated();
                findEditableCourseEditor(root).setText(unsavedEdit);
            });

            FxTestHarness.waitUntilOnFx(() -> findCourseItemList(root).getItems().size() == 2,
                    TIMEOUT_MS, "Course itemListView synced new file on disk");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertEquals(unsavedEdit, findEditableCourseEditor(root).getText(),
                        "syncWithDiskOnTabActivated must preserve dirty typing when itemListView refreshes");
                assertTrue(FxSceneLookup.tryFindLabelWithText(root, "Unsaved").isPresent(),
                        "Unsaved indicator must remain visible");
            });
        }
    }

    private static void saturateIoExecutor(long taskMillis) {
        for (int i = 0; i < 4; i++) {
            AppExecutors.ioExecutor().execute(() -> {
                try {
                    Thread.sleep(taskMillis);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static ListView<CourseItem> findCourseItemList(Parent root) {
        CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                .map(CourseTabView.class::cast).findFirst().orElseThrow();
        Node rail = FxSceneLookup.tryFindCoursesRail(root).orElse(null);
        return FxSceneLookup.findAll(ctv, n -> n instanceof ListView<?> lv
                        && !lv.getStyleClass().contains("pdf-pages-list")
                        && (rail == null || !isDescendantOf(lv, rail)))
                .stream()
                .map(n -> (ListView<CourseItem>) n)
                .findFirst()
                .orElseThrow();
    }

    private static void selectCourseItem(Parent root, String fileName) {
        FxTestHarness.waitUntilOnFx(() -> findCourseItemList(root).getItems().stream()
                .anyMatch(i -> fileName.equals(i.getFileName())), TIMEOUT_MS, "item " + fileName + " listed");
        FxTestHarness.runOnFxAndWait(() -> {
            ListView<CourseItem> lv = findCourseItemList(root);
            lv.getItems().stream()
                    .filter(i -> fileName.equals(i.getFileName()))
                    .findFirst()
                    .ifPresent(i -> lv.getSelectionModel().select(i));
        });
    }

    private static boolean hasVisibleLoadedImage(Parent root) {
        CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                .map(CourseTabView.class::cast).findFirst().orElse(null);
        if (ctv == null || !FxSceneLookup.isEffectivelyVisible(ctv)) {
            return false;
        }
        return FxSceneLookup.findAll(ctv, ImageView.class::isInstance).stream()
                .map(ImageView.class::cast)
                .anyMatch(iv -> FxSceneLookup.isEffectivelyVisible(iv)
                        && iv.getImage() != null && !iv.getImage().isError() && iv.getImage().getWidth() > 0);
    }

    private static int getVisibleCoursePdfCount(Parent root) {
        CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                .map(CourseTabView.class::cast).findFirst().orElse(null);
        if (ctv == null || !FxSceneLookup.isEffectivelyVisible(ctv)) {
            return 0;
        }
        return FxSceneLookup.tryFindListViewWithStyle(ctv, "pdf-pages-list")
                .filter(FxSceneLookup::isEffectivelyVisible)
                .map(lv -> lv.getItems().size())
                .orElse(0);
    }

    private static boolean hasVisiblePreviewText(Parent root, String expectedSubstring) {
        CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                .map(CourseTabView.class::cast).findFirst().orElse(null);
        if (ctv == null || !FxSceneLookup.isEffectivelyVisible(ctv)) {
            return false;
        }
        return FxSceneLookup.findAll(ctv, TextArea.class::isInstance).stream()
                .map(TextArea.class::cast)
                .anyMatch(ta -> !ta.isEditable() && FxSceneLookup.isEffectivelyVisible(ta)
                        && ta.getText() != null && ta.getText().contains(expectedSubstring));
    }

    private static TextArea findEditableCourseEditor(Parent root) {
        CourseTabView ctv = FxSceneLookup.findAll(root, CourseTabView.class::isInstance).stream()
                .map(CourseTabView.class::cast).findFirst().orElseThrow();
        return FxSceneLookup.findAll(ctv, TextArea.class::isInstance).stream()
                .map(TextArea.class::cast)
                .filter(TextArea::isEditable)
                .findFirst()
                .orElseThrow();
    }

    private static TextArea findWorkspaceEditor(Parent root) {
        return FxSceneLookup.tryFindTextArea(root, null, "workspace-editor").orElse(null);
    }

    private static boolean isDescendantOf(Node candidate, Node ancestor) {
        Node cursor = candidate;
        while (cursor != null) {
            if (cursor == ancestor) {
                return true;
            }
            cursor = cursor.getParent();
        }
        return false;
    }
}
