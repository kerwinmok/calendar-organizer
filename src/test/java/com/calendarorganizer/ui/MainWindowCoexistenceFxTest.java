package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.service.AppExecutors;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainWindowCoexistenceFxTest {

    private FxTestSupport.TestEnv env;
    private MainWindow mainWindow;
    private Stage stage;

    @AfterEach
    void tearDown() {
        FxTestSupport.closeStageSafely(stage);
        stage = null;
        if (mainWindow != null) {
            FxTestSupport.runOnFx(() -> mainWindow.shutdown());
            mainWindow = null;
        }
        if (env != null) {
            env.close();
            env = null;
        }
        AppExecutors.shutdown();
    }

    private void showMainWindow(Path tempDir) throws Exception {
        env = FxTestSupport.createTestEnv(tempDir);
        FxTestSupport.runOnFx(() -> {
            mainWindow = new MainWindow(env.calendarService, env.courseManager, env.courseExporter);
            Scene scene = new Scene(mainWindow, 1240, 780);
            scene.setFill(mainWindow.getResolvedBackgroundColor());
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
        });
        FxTestSupport.flushFxPulse();
    }

    @Test
    void renderAndCalendarCoexistenceKeepsRenderOpenAndSidebarToggleClickable(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        Course courseA = env.courseManager.createCourse("CS 101");
        env.courseManager.importExternalFile(
                courseA,
                CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("slides.pdf"), 1)
        );

        FxTestSupport.runOnFx(() -> {
            assertNotNull(mainWindow.getScene().lookup("#calendarPrevWeekBtn"));
            assertNotNull(mainWindow.getScene().lookup("#calendarTodayBtn"));
            assertNotNull(mainWindow.getScene().lookup("#calendarNextWeekBtn"));
            assertNotNull(mainWindow.getScene().lookup("#calendarWeekLabel"));
            assertNotNull(mainWindow.getScene().lookup("#inspectorPane"));
            assertTrue(mainWindow.getCalendarTabView().isInspectorVisible());

            Button coursesNav = (Button) mainWindow.getScene().lookup("#navCoursesBtn");
            coursesNav.fire();
        });

        FxTestSupport.awaitCondition(
                "CourseTabView selects courseA",
                () -> mainWindow.getCourseTabView() != null
                        && courseA.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );

        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.getCourseTabView().isRailVisible());
            Button renderBtn = (Button) mainWindow.getScene().lookup("#renderBtn");
            renderBtn.fire();
        });

        FxTestSupport.awaitCondition(
                "Render opens and collapses coursesRail",
                () -> mainWindow.isRenderPaneOpen()
                        && mainWindow.getWorkspaceSplit().getItems().size() == 2
                        && !mainWindow.getCourseTabView().isRailVisible(),
                4000
        );

        FxTestSupport.runOnFx(() -> {
            Button closeRenderBtn = (Button) mainWindow.getScene().lookup("#closeRenderBtn");
            Button renderCourseBtn = (Button) mainWindow.getScene().lookup("#renderCourseBtn");
            assertTrue(closeRenderBtn.isVisible() && closeRenderBtn.isManaged());
            assertFalse(renderCourseBtn.isVisible());

            Button calendarNav = (Button) mainWindow.getScene().lookup("#navCalendarBtn");
            calendarNav.fire();
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.isRenderPaneOpen(), "Render must remain open in Calendar mode");
            assertEquals(2, mainWindow.getWorkspaceSplit().getItems().size());
            assertFalse(mainWindow.getCalendarTabView().isInspectorVisible(), "Calendar inspector must collapse when Render is open");

            Button closeRenderBtn = (Button) mainWindow.getScene().lookup("#closeRenderBtn");
            assertTrue(closeRenderBtn.isVisible() && closeRenderBtn.isManaged());

            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            assertFalse(sidebarToggle.isDisabled(), "sidebarToggleBtn must remain clickable in Calendar while Render is open");
            sidebarToggle.fire();

            assertTrue(mainWindow.isRenderPaneOpen(), "Clicking sidebarToggleBtn must keep Render open");
            assertFalse(mainWindow.getCalendarTabView().isInspectorVisible(), "Clicking sidebarToggleBtn must keep inspector closed");
            assertFalse(sidebarToggle.getStyleClass().contains("lc-segment-active"));
            assertTrue(mainWindow.getStatusLabel().getText().contains("Close Render"));

            // Switch back to Courses while Render is open: Render stays open and CourseTabView PDF stays paused.
            Button coursesNav = (Button) mainWindow.getScene().lookup("#navCoursesBtn");
            coursesNav.fire();
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.isRenderPaneOpen());
            var coursePdfList = mainWindow.getCourseTabView().lookup(".pdf-pages-list");
            assertFalse(coursePdfList != null && coursePdfList.isVisible(),
                    "CourseTabView PDF preview must stay paused while Render is open");

            Button calendarNav = (Button) mainWindow.getScene().lookup("#navCalendarBtn");
            calendarNav.fire();
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            Button closeRenderBtn = (Button) mainWindow.getScene().lookup("#closeRenderBtn");
            closeRenderBtn.fire();
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            assertFalse(mainWindow.isRenderPaneOpen());
            assertNull(mainWindow.getLectureRenderPane());
            assertEquals(1, mainWindow.getWorkspaceSplit().getItems().size());
            Button closeRenderBtn = (Button) mainWindow.getScene().lookup("#closeRenderBtn");
            assertFalse(closeRenderBtn.isVisible());

            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            sidebarToggle.fire();
            assertTrue(mainWindow.getCalendarTabView().isInspectorVisible());
            assertTrue(sidebarToggle.getStyleClass().contains("lc-segment-active"));
        });
    }

    @Test
    void clusterClickWhileRenderOpenUsesContextMenuAndNeverOpensInspector(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        Course course = env.courseManager.createCourse("MATH 240");
        env.courseManager.createItem(course, CourseSection.NOTES, "notes", "# Notes");

        LocalDate today = LocalDate.now();
        CalendarEvent ev1 = env.calendarService.saveManualEvent(new CalendarEvent(
                0, "uid-1", "Lecture A",
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 10, 0),
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 11, 0),
                EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE
        ));
        CalendarEvent ev2 = env.calendarService.saveManualEvent(new CalendarEvent(
                0, "uid-2", "Lab B",
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 10, 15),
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 11, 15),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.TEAL
        ));

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Course selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse()),
                4000
        );

        FxTestSupport.runOnFx(() -> {
            ((Button) mainWindow.getScene().lookup("#renderCourseBtn")).fire();
            ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire();
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.isRenderPaneOpen());
            assertFalse(mainWindow.getCalendarTabView().isInspectorVisible());
            mainWindow.getCalendarTabView().onEventGroupClicked(List.of(ev1, ev2), mainWindow.getCalendarTabView());

            assertFalse(mainWindow.getCalendarTabView().isInspectorVisible(), "Cluster click must NOT open inspector when Render is open");
            assertNotNull(mainWindow.getCalendarTabView().getClusterContextMenu());
            assertTrue(mainWindow.getCalendarTabView().getClusterContextMenu().isShowing());

            ((Button) mainWindow.getScene().lookup("#closeRenderBtn")).fire();
            assertNull(mainWindow.getCalendarTabView().getClusterContextMenu());
        });
    }

    @Test
    void deletingRenderedCourseClosesRenderWhileDeletingOtherCourseKeepsItOpenAndWorkspaceClosesRender(@TempDir Path tempDir)
            throws Exception {
        showMainWindow(tempDir);
        Course courseA = env.courseManager.createCourse("BIO 101");
        Course courseB = env.courseManager.createCourse("CHEM 102");
        env.courseManager.importExternalFile(
                courseA,
                CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("bio.pdf"), 1)
        );
        env.courseManager.importExternalFile(
                courseB,
                CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("chem.pdf"), 1)
        );

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Courses loaded",
                () -> mainWindow.getCourseTabView() != null
                        && courseA.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Render opened for BIO 101",
                () -> mainWindow.isRenderPaneOpen()
                        && courseA.equals(mainWindow.getLectureRenderPane().getCurrentCourse()),
                4000
        );

        // Delete unrelated Course B while Course A is rendered -> Render must stay open.
        FxTestSupport.runOnFx(() -> mainWindow.getCourseTabView().performDeleteCourse(courseB));
        FxTestSupport.awaitCondition(
                "Deleted courseB directory should be removed",
                () -> !Files.exists(courseB.getDirectory()),
                4000
        );
        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.isRenderPaneOpen(), "Deleting unrelated course must keep Render open");
            assertEquals(courseA, mainWindow.getLectureRenderPane().getCurrentCourse());
        });

        // Delete active rendered Course A -> Render must close and Windows PDF locks must be released.
        FxTestSupport.runOnFx(() -> mainWindow.getCourseTabView().performDeleteCourse(courseA));
        FxTestSupport.awaitCondition(
                "Rendered courseA directory should be cleanly deleted",
                () -> !Files.exists(courseA.getDirectory()) && !mainWindow.isRenderPaneOpen(),
                4000
        );
        FxTestSupport.runOnFx(() -> {
            assertFalse(mainWindow.isRenderPaneOpen(), "Deleting rendered course must close Render");
            assertNull(mainWindow.getLectureRenderPane());
            assertFalse(mainWindow.getScene().lookup("#closeRenderBtn").isVisible());
        });

        // Re-create & render Course C, then verify Workspace closes Render cleanly.
        Course courseC = env.courseManager.createCourse("HIST 201");
        env.courseManager.createItem(courseC, CourseSection.NOTES, "lec", "# History");
        FxTestSupport.runOnFx(() -> mainWindow.getCourseTabView().refreshCourses());
        FxTestSupport.awaitCondition(
                "Course C selected",
                () -> courseC.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition("Render opened for Course C", () -> mainWindow.isRenderPaneOpen(), 4000);

        FxTestSupport.runOnFx(() -> {
            // Toggling sidebarToggleBtn in Courses re-opens rail without closing Render.
            ((Button) mainWindow.getScene().lookup("#sidebarToggleBtn")).fire();
            assertTrue(mainWindow.getCourseTabView().isRailVisible());
            assertTrue(mainWindow.isRenderPaneOpen());

            // Switching to Calendar keeps Render open cleanly.
            ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire();
            assertTrue(mainWindow.isRenderPaneOpen());
            assertNotNull(mainWindow.getLectureRenderPane());
            assertNull(mainWindow.getScene().lookup("#navWorkspaceBtn"));
        });
    }

    @Test
    void fxIdsAreUniquePerSceneAcrossModes(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        Course course = env.courseManager.createCourse("ENG 100");
        env.courseManager.createItem(course, CourseSection.NOTES, "intro", "# Intro");

        List<String> ids = List.of(
                "#navCalendarBtn",
                "#navCoursesBtn",
                "#sidebarToggleBtn",
                "#renderBtn",
                "#renderCourseBtn",
                "#closeRenderBtn",
                "#renderPaneCloseBtn",
                "#renderProgressBar",
                "#inspectorPane",
                "#calendarPrevWeekBtn",
                "#calendarTodayBtn",
                "#calendarNextWeekBtn",
                "#calendarWeekLabel"
        );

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Course selected",
                () -> mainWindow.getCourseTabView() != null
                        && mainWindow.getCourseTabView().hasSelectedCourse()
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition("Render open", () -> mainWindow.isRenderPaneOpen(), 4000);

        FxTestSupport.runOnFx(() -> {
            Scene scene = mainWindow.getScene();
            for (String selector : ids) {
                assertTrue(scene.getRoot().lookupAll(selector).size() <= 1, "Duplicate FX ID in Courses+Render: " + selector);
            }
            ((Button) scene.lookup("#navCalendarBtn")).fire();
        });
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            Scene scene = mainWindow.getScene();
            for (String selector : ids) {
                assertTrue(scene.getRoot().lookupAll(selector).size() <= 1, "Duplicate FX ID in Calendar+Render: " + selector);
            }
        });
    }

    @Test
    void switchToCoursesImmediatelyFollowedByShutdownClosesDbAndLeavesNoOpenConnection(@TempDir Path tempDir)
            throws Exception {
        showMainWindow(tempDir);
        Course course = env.courseManager.createCourse("CS 310");
        env.courseManager.createItem(course, CourseSection.NOTES, "lec", "# Courses Shutdown Test");

        FxTestSupport.runOnFx(() -> {
            ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire();
            mainWindow.shutdown();
        });
        FxTestSupport.flushFxPulse();

        assertFalse(env.db.isConnectionOpen(), "SQLite connection must remain closed after switchToCourses + shutdown");
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (!thread.isAlive()) {
                continue;
            }
            String name = thread.getName();
            assertFalse(name.startsWith("calendar-io-") || name.startsWith("calendar-render-"),
                    "Executor thread still alive after shutdown: " + name);
        }
    }

    @Test
    void doubleClickSelectedNotesSavesDescriptionToDatabase(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        LocalDate today = LocalDate.now();
        CalendarEvent ev = env.calendarService.saveManualEvent(new CalendarEvent(
                0, "uid-notes-edit", "Seminar",
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 14, 0),
                LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 15, 0),
                EventCategory.STUDY, EventSource.MANUAL, "Initial notes", 1L, EventColor.BLUE
        ));

        FxTestSupport.runOnFx(() -> {
            mainWindow.getCalendarTabView().refreshView();
            mainWindow.getCalendarTabView().onEventGroupClicked(List.of(ev), null);
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            TextArea notesArea = (TextArea) mainWindow.getScene().lookup("#selectedNotesArea");
            assertNotNull(notesArea);
            assertEquals("Initial notes", notesArea.getText());
            assertFalse(notesArea.isEditable());

            notesArea.fireEvent(new MouseEvent(
                    MouseEvent.MOUSE_CLICKED,
                    10, 10, 10, 10,
                    MouseButton.PRIMARY,
                    2,
                    false, false, false, false,
                    true, false, false, true, false, true, null
            ));

            HBox editBar = (HBox) mainWindow.getScene().lookup("#selectedNotesEditBar");
            assertNotNull(editBar);
            assertTrue(editBar.isVisible());
            assertTrue(notesArea.isEditable());

            notesArea.setText("Updated seminar description");
            Button saveBtn = (Button) mainWindow.getScene().lookup("#saveNotesBtn");
            assertNotNull(saveBtn);
            saveBtn.fire();
        });

        FxTestSupport.awaitCondition(
                "Updated description saved to SQLite",
                () -> {
                    List<CalendarEvent> events = env.calendarService.getEventsForWeek(
                            env.calendarService.weekStartOf(today));
                    for (CalendarEvent item : events) {
                        if (item.getId() == ev.getId()
                                && "Updated seminar description".equals(item.getNotes())) {
                            return true;
                        }
                    }
                    return false;
                },
                4000
        );
    }

    @Test
    void timeFormatToggleUpdatesGridGutterLabelsAndPersistsPreference(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);

        FxTestSupport.runOnFx(() -> {
            assertEquals("14:00", findGutterLabelText(14));
            SettingsDialog dialog = new SettingsDialog(
                    stage,
                    env.calendarService,
                    UiTheme.CHARCOAL,
                    () -> true,
                    t -> { },
                    true,
                    mainWindow::applyTimeFormat,
                    () -> { },
                    s -> { }
            );
            dialog.show();
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();
            try {
                CheckBox toggle = (CheckBox) dialog.getDialogPane().lookup("#timeFormatToggle");
                assertNotNull(toggle);
                assertTrue(toggle.isSelected());
                toggle.setSelected(false);
                assertEquals("2 PM", findGutterLabelText(14));
            } finally {
                dialog.close();
            }
        });

        FxTestSupport.awaitCondition(
                "12-hour preference persisted to SQLite",
                () -> !env.calendarService.loadUse24HourFormat(),
                4000
        );
    }

    private String findGutterLabelText(int hourIndex) {
        List<Label> labels = mainWindow.getScene().getRoot().lookupAll(".time-gutter-label")
                .stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .toList();
        assertEquals(24, labels.size());
        return labels.get(hourIndex).getText();
    }

    @Test
    void twoOverlappingEventsRenderSideBySideWhileThreeCollapseToStack(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        LocalDate monday = env.calendarService.weekStartOf(LocalDate.now());
        LocalDate tuesday = monday.plusDays(1);
        LocalDate wednesday = monday.plusDays(2);

        env.calendarService.saveManualEvent(new CalendarEvent(
                0L, "pair-1", "Pair One",
                LocalDateTime.of(tuesday.getYear(), tuesday.getMonth(), tuesday.getDayOfMonth(), 10, 0),
                LocalDateTime.of(tuesday.getYear(), tuesday.getMonth(), tuesday.getDayOfMonth(), 11, 0),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.BLUE
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0L, "pair-2", "Pair Two",
                LocalDateTime.of(tuesday.getYear(), tuesday.getMonth(), tuesday.getDayOfMonth(), 10, 30),
                LocalDateTime.of(tuesday.getYear(), tuesday.getMonth(), tuesday.getDayOfMonth(), 11, 30),
                EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.GREEN
        ));

        env.calendarService.saveManualEvent(new CalendarEvent(
                0L, "tri-1", "Tri One",
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 13, 0),
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 14, 0),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.BLUE
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0L, "tri-2", "Tri Two",
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 13, 15),
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 14, 15),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.TEAL
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0L, "tri-3", "Tri Three",
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 13, 30),
                LocalDateTime.of(wednesday.getYear(), wednesday.getMonth(), wednesday.getDayOfMonth(), 14, 30),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.AMBER
        ));

        FxTestSupport.runOnFx(() -> mainWindow.getCalendarTabView().refreshView());
        FxTestSupport.awaitCondition(
                "Pair and triple rendered",
                () -> mainWindow.getScene().getRoot().lookupAll(".event-block").size() == 3
                        && mainWindow.getScene().getRoot().lookupAll(".event-stack-block").size() == 1,
                4000
        );

        FxTestSupport.runOnFx(() -> {
            List<Node> nonStackBlocks = mainWindow.getScene().getRoot().lookupAll(".event-block")
                    .stream()
                    .filter(n -> !n.getStyleClass().contains("event-stack-block"))
                    .toList();
            assertEquals(2, nonStackBlocks.size());
            double x0 = nonStackBlocks.get(0).getLayoutX();
            double x1 = nonStackBlocks.get(1).getLayoutX();
            assertTrue(Math.abs(x0 - x1) > 20.0, "2 overlapping events should sit side-by-side in separate lanes");
        });
    }

    @Test
    void eventDialogColorSwatchAndDurationChipSaveExpectedColorAndEndTime(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        LocalDate monday = env.calendarService.weekStartOf(LocalDate.now());
        var resultHolder = new java.util.concurrent.atomic.AtomicReference<java.util.Optional<EventDialog.EventDialogResult>>();

        FxTestSupport.runOnFx(() -> javafx.application.Platform.runLater(() -> {
            java.util.Optional<EventDialog.EventDialogResult> res = EventDialog.showUnifiedEventDialog(
                    stage,
                    UiTheme.CHARCOAL,
                    null,
                    monday,
                    java.time.LocalTime.of(14, 0),
                    java.time.LocalTime.of(15, 0),
                    List.of(),
                    1L
            );
            resultHolder.set(res);
        }));

        FxTestSupport.awaitCondition(
                "EventDialog window showing",
                () -> javafx.stage.Window.getWindows().stream().anyMatch(w -> w != stage && w.isShowing()),
                4000
        );

        FxTestSupport.runOnFx(() -> {
            javafx.stage.Window modal = javafx.stage.Window.getWindows().stream()
                    .filter(w -> w != stage && w.isShowing())
                    .findFirst()
                    .orElseThrow();
            Scene dialogScene = modal.getScene();
            TextField titleField = (TextField) dialogScene.getRoot().lookup(".text-field");
            titleField.setText("Design Review");
            ToggleButton pinkSwatch = (ToggleButton) dialogScene.lookup("#colorSwatch_PINK");
            assertNotNull(pinkSwatch);
            pinkSwatch.setSelected(true);
            Button twoHourChip = (Button) dialogScene.lookup("#durationChip_2h");
            assertNotNull(twoHourChip);
            twoHourChip.fire();

            Button saveBtn = dialogScene.getRoot().lookupAll(".button").stream()
                    .filter(Button.class::isInstance)
                    .map(Button.class::cast)
                    .filter(b -> "Save".equals(b.getText()))
                    .findFirst()
                    .orElseThrow();
            saveBtn.fire();
        });

        FxTestSupport.awaitCondition("EventDialog result captured", () -> resultHolder.get() != null, 4000);
        EventDialog.EventDialogResult res = resultHolder.get().orElseThrow();
        assertFalse(res.isRecurring());
        assertEquals("Design Review", res.getEvent().getTitle());
        assertEquals(EventColor.PINK, res.getEvent().getColor());
        assertEquals(java.time.LocalTime.of(16, 0), res.getEvent().getEndTime().toLocalTime());
    }
}
