package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.LectureRenderModel;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class M3PolishAndResponsivenessFxTest {

    private FxTestSupport.TestEnv env;
    private MainWindow mainWindow;
    private Stage stage;

    @AfterEach
    void tearDown() {
        FxTestSupport.runOnFx(() -> {
            for (Window w : List.copyOf(Window.getWindows())) {
                if (w != stage && w instanceof Stage extra && extra.isShowing()) {
                    extra.close();
                }
            }
        });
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

    private void showMainWindow(Path tempDir, double width, double height) throws Exception {
        env = FxTestSupport.createTestEnv(tempDir);
        FxTestSupport.runOnFx(() -> {
            mainWindow = new MainWindow(env.calendarService, env.courseManager, env.courseExporter);
            Scene scene = new Scene(mainWindow, width, height);
            scene.setFill(mainWindow.getResolvedBackgroundColor());
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
        });
        FxTestSupport.flushFxPulse();
    }

    @Test
    void zeroCssStyleHelperWarningsAcrossThemesPopupsAndRenderClose(@TempDir Path tempDir) throws Exception {
        List<String> cssWarnings = new CopyOnWriteArrayList<>();
        Handler captureHandler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record != null && record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    String msg = String.valueOf(record.getMessage());
                    if (msg.contains("-lc-") || msg.contains("ClassCastException") || msg.contains("Could not resolve")) {
                        cssWarnings.add(record.getLoggerName() + ": " + msg);
                    }
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger cssLogger = Logger.getLogger("javafx.scene");
        Logger fxCssLogger = Logger.getLogger("javafx.css");
        cssLogger.addHandler(captureHandler);
        fxCssLogger.addHandler(captureHandler);
        try {
            showMainWindow(tempDir, 1240, 780);
            Course courseA = env.courseManager.createCourse("BIO 101");
            env.courseManager.importExternalFile(
                    courseA,
                    CourseSection.LECTURES,
                    FxTestSupport.createSamplePdf(tempDir.resolve("bio.pdf"), 1)
            );
            LocalDate today = LocalDate.now();
            CalendarEvent ev1 = env.calendarService.saveManualEvent(new CalendarEvent(
                    0, "u1", "Morning Lec",
                    LocalDateTime.of(today, LocalTime.of(9, 0)),
                    LocalDateTime.of(today, LocalTime.of(10, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "Notes", 1L, EventColor.BLUE
            ));
            CalendarEvent ev2 = env.calendarService.saveManualEvent(new CalendarEvent(
                    0, "u2", "Lab Overlap",
                    LocalDateTime.of(today, LocalTime.of(9, 15)),
                    LocalDateTime.of(today, LocalTime.of(10, 15)),
                    EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.TEAL
            ));

            for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.MIDNIGHT, UiTheme.CHARCOAL)) {
                FxTestSupport.runOnFx(() -> mainWindow.applyTheme(theme));
                FxTestSupport.flushFxPulse();

                FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
                FxTestSupport.awaitCondition(
                        "Course selected under " + theme,
                        () -> mainWindow.getCourseTabView() != null
                                && courseA.equals(mainWindow.getCourseTabView().getSelectedCourse())
                                && mainWindow.getScene().lookup("#renderBtn") != null
                                && mainWindow.getCourseTabView().lookupAll(".pdf-pages-list").stream()
                                        .anyMatch(Node::isVisible),
                        4000
                );
                FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
                FxTestSupport.awaitCondition("Render open", () -> mainWindow.isRenderPaneOpen(), 4000);

                FxTestSupport.runOnFx(() -> {
                    ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire();
                    mainWindow.getCalendarTabView().onEventGroupClicked(List.of(ev1, ev2), mainWindow.getCalendarTabView());
                    ContextMenu menu = mainWindow.getCalendarTabView().getClusterContextMenu();
                    assertNotNull(menu);
                    assertTrue(menu.isShowing());
                    assertTrue(menu.getScene().getRoot().getStyleClass().contains(theme.getStyleClass()),
                            "PopupWindow root must receive active theme class " + theme.getStyleClass());
                    ((Button) mainWindow.getScene().lookup("#closeRenderBtn")).fire();
                });
                FxTestSupport.flushFxPulse();
            }

            // Also verify deleting rendered course and switching to Workspace yields 0 CSS warnings.
            FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
            FxTestSupport.awaitCondition(
                    "Courses PDF preview ready before Render",
                    () -> mainWindow.getScene().lookup("#renderBtn") != null,
                    4000
            );
            FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
            FxTestSupport.awaitCondition("Render open before delete", () -> mainWindow.isRenderPaneOpen(), 4000);
            FxTestSupport.runOnFx(() -> mainWindow.getCourseTabView().performDeleteCourse(courseA));
            FxTestSupport.awaitCondition(
                    "Rendered course deleted and Render closed",
                    () -> !Files.exists(courseA.getDirectory()) && !mainWindow.isRenderPaneOpen(),
                    4000
            );
            FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire());
            FxTestSupport.flushFxPulse();

            assertTrue(cssWarnings.isEmpty(), "Expected 0 CssStyleHelper warnings, got: " + cssWarnings);
        } finally {
            cssLogger.removeHandler(captureHandler);
            fxCssLogger.removeHandler(captureHandler);
        }
    }

    @Test
    void viewportFitsAt900x650AndFourWorkspacePanesFitAt1240x780(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 900, 650);
        Course course = env.courseManager.createCourse("CS 201");
        env.courseManager.createItem(course, CourseSection.NOTES, "lec-01", "# Lecture 1\nNotes here.");
        env.courseManager.importExternalFile(
                course,
                CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("slides.pdf"), 2)
        );
        LocalDate today = LocalDate.now();
        LocalDate weekStart = env.calendarService.weekStartOf(today);
        LocalDate tue = weekStart.plusDays(2);
        LocalDate sat = weekStart.plusDays(5);
        env.calendarService.saveManualEvent(new CalendarEvent(
                0, "m3-ov1", "Cluster A",
                LocalDateTime.of(tue, LocalTime.of(9, 0)),
                LocalDateTime.of(tue, LocalTime.of(10, 30)),
                EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0, "m3-ov2", "Cluster B",
                LocalDateTime.of(tue, LocalTime.of(9, 15)),
                LocalDateTime.of(tue, LocalTime.of(10, 45)),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.TEAL
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0, "m3-sat", "Sat Sync",
                LocalDateTime.of(sat, LocalTime.of(11, 0)),
                LocalDateTime.of(sat, LocalTime.of(12, 0)),
                EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.GREEN
        ));
        FxTestSupport.runOnFx(() -> mainWindow.getCalendarTabView().refreshView());
        FxTestSupport.flushFxPulse();

        // 900x650 Calendar + Inspector
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getTop(), "900x650 Calendar topBar");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCalendarTabView(), "900x650 CalendarTabView");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getScene().lookup("#inspectorPane"), "900x650 Inspector");
        });

        // 900x650 Courses + Render (test both Scene=900x650 and Stage=900x650 client width)
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Course selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null
                        && mainWindow.getCourseTabView().lookupAll(".button").stream()
                                .filter(Button.class::isInstance)
                                .map(Button.class::cast)
                                .anyMatch(b -> b.isVisible() && "< Prev".equals(b.getText())),
                4000
        );
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            for (String navText : List.of("< Prev", "Next >")) {
                Button navBtn = mainWindow.getCourseTabView().lookupAll(".button").stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(b -> b.isVisible() && navText.equals(b.getText()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError(navText + " button not found"));
                assertTrue(navBtn.getWidth() >= navBtn.prefWidth(-1) - 0.5,
                        navText + " truncated at 900x650: actual=" + navBtn.getWidth() + ", pref=" + navBtn.prefWidth(-1));
            }
        });
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition("Render opened at 900x650", () -> mainWindow.isRenderPaneOpen(), 4000);
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            stage.setWidth(900);
            stage.setHeight(650);
        });
        FxTestSupport.awaitCondition(
                "Stage resized to 900x650",
                () -> Math.abs(stage.getWidth() - 900.0) <= 5.0 && mainWindow.getScene().getWidth() <= 900.0,
                3000
        );
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getTop(), "900x650 Courses+Render topBar");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "900x650 CourseTabView");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 LectureRenderPane");
            assertCourseTabNoOverflowOrTruncation(mainWindow.getCourseTabView());
            boolean visibleNarrowSummary = mainWindow.getLectureRenderPane().lookupAll(".dim-label").stream()
                    .filter(Label.class::isInstance)
                    .map(Label.class::cast)
                    .anyMatch(l -> l.isVisible() && l.isManaged() && l.getText() != null
                            && (l.getText().contains("·") || "0 files".equals(l.getText())));
            assertFalse(visibleNarrowSummary, "900x650 narrow Render toolbar (< 500px) should hide summaryLabel cleanly");

            // Defect 1: At 900x650 (< 960px), Courses+Render must suppress #sidebarToggleBtn and keep coursesRail closed
            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            assertTrue(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"),
                    "900x650 Courses+Render #sidebarToggleBtn should show lc-panel-suppressed");
            assertFalse(sidebarToggle.getStyleClass().contains("lc-segment-active"),
                    "900x650 Courses+Render #sidebarToggleBtn should not show lc-segment-active");
            sidebarToggle.fire();
            mainWindow.applyCss();
            mainWindow.layout();
            assertFalse(mainWindow.getCourseTabView().isRailVisible(),
                    "900x650 Courses+Render #sidebarToggleBtn must keep coursesRail collapsed");
            assertTrue(mainWindow.isRenderPaneOpen(),
                    "900x650 Courses+Render #sidebarToggleBtn must keep Render open");
            assertTrue(mainWindow.getStatusLabel().getText().contains("Close Render"),
                    "900x650 Courses+Render status should explain closing Render");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "900x650 Courses+Render CourseTabView post-toggle");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 Courses+Render RenderPane post-toggle");
            Node renderCloseBtn = mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn");
            assertFitsInsideScene(mainWindow.getScene(), renderCloseBtn, "900x650 Courses+Render #renderPaneCloseBtn");
        });

        // 900x650 Calendar + Render coexistence & Panel suppressed cue (divider 0.50 and 0.40)
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire());
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getTop(), "900x650 Calendar+Render topBar");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCalendarTabView(), "900x650 Calendar+Render Calendar");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 Calendar+Render RenderPane");
            assertWeekGridContainedAndUnclipped(mainWindow.getCalendarTabView(), true);

            SplitPane wsSplit = (SplitPane) mainWindow.lookup(".split-pane");
            wsSplit.setDividerPosition(0, 0.40);
            mainWindow.applyCss();
            mainWindow.layout();
            assertWeekGridContainedAndUnclipped(mainWindow.getCalendarTabView(), true);
            wsSplit.setDividerPosition(0, 0.50);

            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            assertTrue(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"));
            sidebarToggle.fire();
            assertTrue(mainWindow.getStatusLabel().getText().contains("Close Render"));
            ((Button) mainWindow.getScene().lookup("#closeRenderBtn")).fire();
        });
        FxTestSupport.flushFxPulse();
    }

    @Test
    void weekGridResizeReusesCardsAndDisplaysTodayBadgeAndNowDot() throws Exception {
        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.minusDays(today.getDayOfWeek().getValue() % 7);
        List<CalendarEvent> events = List.of(
                new CalendarEvent(1L, "ev-1", "Algorithms",
                        LocalDateTime.of(today, LocalTime.of(9, 0)),
                        LocalDateTime.of(today, LocalTime.of(10, 30)),
                        EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE),
                new CalendarEvent(2L, "ev-2", "Seminar",
                        LocalDateTime.of(today, LocalTime.of(13, 0)),
                        LocalDateTime.of(today, LocalTime.of(14, 0)),
                        EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.GREEN)
        );

        AtomicReference<WeekGridView> gridRef = new AtomicReference<>();
        List<Integer> initialCardIds = new ArrayList<>();
        List<Double> initialCardWidths = new ArrayList<>();

        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = new WeekGridView();
            gridRef.set(grid);
            Scene scene = new Scene(grid, 1100, 700);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            grid.setWeekData(weekStart, events, null, Map.of(1L, EventColor.BLUE));
        });
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = gridRef.get();
            assertFalse(grid.lookupAll(".today-badge").isEmpty(), "Today header should show .today-badge");
            assertFalse(grid.lookupAll(".now-dot").isEmpty(), "Current day should show .now-dot");
            for (Node card : grid.lookupAll(".event-block")) {
                initialCardIds.add(System.identityHashCode(card));
                initialCardWidths.add(((VBox) card).getPrefWidth());
            }
            assertEquals(2, initialCardIds.size());
            stage.setWidth(820);
        });
        FxTestSupport.awaitCondition(
                "Cards shrink in place after resize",
                () -> {
                    List<Node> cards = new ArrayList<>(gridRef.get().lookupAll(".event-block"));
                    return cards.size() == 2 && ((VBox) cards.get(0)).getPrefWidth() < initialCardWidths.get(0);
                },
                3000
        );

        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = gridRef.get();
            List<Node> resizedCards = new ArrayList<>(grid.lookupAll(".event-block"));
            assertEquals(2, resizedCards.size());
            for (int i = 0; i < resizedCards.size(); i++) {
                assertEquals(initialCardIds.get(i), System.identityHashCode(resizedCards.get(i)),
                        "Width resize without collapse change must reuse existing card nodes");
                assertTrue(((VBox) resizedCards.get(i)).getPrefWidth() < initialCardWidths.get(i),
                        "Card width should shrink cleanly in place");
            }
            grid.shutdown();
        });
    }

    @Test
    void coursesNeverFlashesLoadingAndSyncsBidirectionallyWithWorkspaceNotes(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CS 301");
        CourseItem noteItem = env.courseManager.createItem(course, CourseSection.NOTES, "lecture-notes", "# Initial");
        Path pptx = createSamplePptx(tempDir.resolve("deck.pptx"), 2);
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, pptx);

        AtomicBoolean sawLoadingInEditor = new AtomicBoolean(false);
        AtomicBoolean sawLoadingInPreview = new AtomicBoolean(false);

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "CourseTabView loaded",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getCourseTabView().lookupAll(".list-view").size() >= 2,
                4000
        );

        FxTestSupport.runOnFx(() -> {
            CourseTabView ctv = mainWindow.getCourseTabView();
            for (Node n : ctv.lookupAll(".markdown-editor")) {
                if (n instanceof TextArea ta) {
                    ta.textProperty().addListener((obs, oldVal, newVal) -> {
                        if (newVal != null && newVal.toLowerCase(Locale.ROOT).contains("loading")) {
                            if (ta.isEditable()) {
                                sawLoadingInEditor.set(true);
                            } else {
                                sawLoadingInPreview.set(true);
                            }
                        }
                    });
                }
            }
            // Preview PPTX in Lectures section
            ListView<?> itemsList = ctv.lookupAll(".list-view").stream()
                    .filter(ListView.class::isInstance)
                    .map(ListView.class::cast)
                    .skip(1)
                    .findFirst()
                    .orElseThrow();
            itemsList.getSelectionModel().select(0);
        });
        FxTestSupport.awaitCondition(
                "PPTX lazy slide 1 loads cleanly",
                () -> mainWindow.getCourseTabView().lookupAll(".markdown-editor").stream()
                        .filter(n -> n instanceof TextArea ta && !ta.isEditable())
                        .map(TextArea.class::cast)
                        .anyMatch(ta -> ta.getText().contains("Slide 1 of 2")),
                4000
        );
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            for (String navText : List.of("< Prev", "Next >")) {
                Button navBtn = mainWindow.getCourseTabView().lookupAll(".button").stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(b -> b.isVisible() && navText.equals(b.getText()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError(navText + " button not found at 1240x780"));
                assertTrue(navBtn.getWidth() >= navBtn.prefWidth(-1) - 0.5,
                        navText + " truncated at 1240x780: actual=" + navBtn.getWidth() + ", pref=" + navBtn.prefWidth(-1));
            }
        });

        // Switch to Notes section and edit/save note
        FxTestSupport.runOnFx(() -> {
            mainWindow.getCourseTabView().lookupAll(".lc-segment").stream()
                    .filter(n -> n instanceof Button b && "Notes".equals(b.getText()))
                    .map(Button.class::cast)
                    .findFirst()
                    .orElseThrow()
                    .fire();
        });
        FxTestSupport.awaitCondition(
                "Markdown note loaded without Loading flash",
                () -> mainWindow.getCourseTabView().lookupAll(".markdown-editor").stream()
                        .filter(n -> n instanceof TextArea ta && ta.isEditable() && !ta.isDisabled())
                        .map(TextArea.class::cast)
                        .anyMatch(ta -> ta.getText().contains("# Initial")),
                4000
        );

        FxTestSupport.runOnFx(() -> {
            TextArea editor = mainWindow.getCourseTabView().lookupAll(".markdown-editor").stream()
                    .filter(n -> n instanceof TextArea ta && ta.isEditable())
                    .map(TextArea.class::cast)
                    .findFirst()
                    .orElseThrow();
            editor.setText("# Courses Marker");
            mainWindow.getCourseTabView().lookupAll(".button").stream()
                    .filter(n -> n instanceof Button b && "Save".equals(b.getText()))
                    .map(Button.class::cast)
                    .findFirst()
                    .orElseThrow()
                    .fire();
        });
        FxTestSupport.awaitCondition(
                "Course note saved to disk",
                () -> {
                    try {
                        return Files.readString(noteItem.getFilePath()).contains("Courses Marker");
                    } catch (IOException ex) {
                        return false;
                    }
                },
                4000
        );

        // Switch to Calendar and back to Courses -> CourseTabView must preserve/reload saved edit without flashing Loading
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire());
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "CourseTabView retains Courses edit on tab return",
                () -> mainWindow.getCourseTabView().lookupAll(".markdown-editor").stream()
                        .filter(n -> n instanceof TextArea ta && ta.isEditable())
                        .map(TextArea.class::cast)
                        .anyMatch(ta -> ta.getText().contains("Courses Marker")),
                4000
        );

        assertFalse(sawLoadingInEditor.get(), "Markdown editor must never flash 'Loading'");
        assertFalse(sawLoadingInPreview.get(), "Non-markdown preview must never flash 'Loading'");
    }

    @Test
    void eventDialogChipsAndSettingsDialogAsyncOpenAndCloseCleanly(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);

        // Test EventDialog day chips accessibleText + .lc-btn-primary Save + focus restore
        AtomicBoolean eventDialogDone = new AtomicBoolean(false);
        Platform.runLater(() -> {
            try {
                EventDialog.showUnifiedEventDialog(
                        stage,
                        UiTheme.PAPER,
                        null,
                        LocalDate.now(),
                        LocalTime.of(9, 0),
                        LocalTime.of(10, 0),
                        List.of(),
                        1L
                );
            } finally {
                eventDialogDone.set(true);
            }
        });

        FxTestSupport.awaitCondition(
                "EventDialog shown",
                () -> Window.getWindows().stream().anyMatch(w ->
                        w instanceof Stage dlgStage && dlgStage != stage && dlgStage.isShowing()
                                && dlgStage.getScene() != null
                                && dlgStage.getScene().getRoot() instanceof DialogPane),
                4000
        );

        FxTestSupport.runOnFx(() -> {
            Stage foundStage = null;
            DialogPane foundPane = null;
            for (Window w : List.copyOf(Window.getWindows())) {
                if (w instanceof Stage dlgStage && dlgStage != stage && dlgStage.isShowing()
                        && dlgStage.getScene() != null && dlgStage.getScene().getRoot() instanceof DialogPane dp) {
                    foundStage = dlgStage;
                    foundPane = dp;
                    break;
                }
            }
            assertNotNull(foundPane, "EventDialog DialogPane must be visible");
            try {
                CheckBox repeat = (CheckBox) foundPane.lookupAll(".check-box").stream().findFirst().orElse(null);
                assertNotNull(repeat);
                repeat.setSelected(true);
                List<ToggleButton> chips = foundPane.lookupAll(".lc-day-chip").stream()
                        .filter(ToggleButton.class::isInstance)
                        .map(ToggleButton.class::cast)
                        .toList();
                assertEquals(7, chips.size(), "Expected 7 pill day chips");
                Set<String> acc = chips.stream().map(Node::getAccessibleText).collect(java.util.stream.Collectors.toSet());
                assertTrue(acc.containsAll(List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")));
                assertTrue(foundPane.lookupAll(".lc-dialog-card").size() >= 3);
            } finally {
                final Stage stageToClose = foundStage;
                foundPane.lookupAll(".button").stream()
                        .filter(n -> n instanceof Button b && "Cancel".equals(b.getText()))
                        .map(Button.class::cast)
                        .findFirst()
                        .ifPresentOrElse(Button::fire, stageToClose::close);
            }
        });
        FxTestSupport.awaitCondition("EventDialog closed cleanly", eventDialogDone::get, 4000);

        // Test SettingsDialog async open + .lc-dialog-card + async stats load
        AtomicBoolean settingsDone = new AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicReference<SettingsDialog> settingsRef = new java.util.concurrent.atomic.AtomicReference<>();
        Platform.runLater(() -> {
            try {
                SettingsDialog settings = new SettingsDialog(
                        stage,
                        env.calendarService,
                        UiTheme.CHARCOAL,
                        () -> true,
                        t -> mainWindow.applyTheme(t),
                        () -> {},
                        s -> {}
                );
                settingsRef.set(settings);
                settings.showAndWait();
            } finally {
                settingsDone.set(true);
            }
        });

        FxTestSupport.awaitCondition(
                "SettingsDialog populated stats asynchronously",
                () -> {
                    SettingsDialog settings = settingsRef.get();
                    if (settings == null || !settings.isShowing()) {
                        return false;
                    }
                    DialogPane dp = settings.getDialogPane();
                    return dp.lookupAll(".label").stream()
                            .filter(Label.class::isInstance)
                            .map(Label.class::cast)
                            .anyMatch(l -> l.getText() != null && l.getText().contains("Events:"));
                },
                5000
        );

        try {
            FxTestSupport.runOnFx(() -> {
                SettingsDialog settings = settingsRef.get();
                assertNotNull(settings);
                DialogPane dp = settings.getDialogPane();
                dp.applyCss();
                dp.layout();
                assertTrue(dp.lookupAll(".lc-dialog-card").size() >= 3, "SettingsDialog should use .lc-dialog-card sections");
                assertSettingsControlsUnclipped(dp);

                // Shrink to the 580.0 minimum height floor and trigger Window resize
                Window dlgWindow = dp.getScene().getWindow();
                double chromeH = dlgWindow.getHeight() - dp.getScene().getHeight();
                dp.setMinHeight(Region.USE_PREF_SIZE);
                dp.setPrefHeight(580.0);
                dp.setMaxHeight(580.0);
                dlgWindow.setHeight(580.0 + Math.max(0.0, chromeH));
                dlgWindow.sizeToScene();
            });

            FxTestSupport.awaitCondition(
                    "SettingsDialog 580 floor resize",
                    () -> {
                        SettingsDialog settings = settingsRef.get();
                        return settings != null
                                && settings.isShowing()
                                && Math.abs(settings.getDialogPane().getHeight() - 580.0) < 1.5;
                    },
                    2000
            );
            FxTestSupport.flushFxPulse();

            FxTestSupport.runOnFx(() -> {
                SettingsDialog settings = settingsRef.get();
                assertNotNull(settings);
                DialogPane dp = settings.getDialogPane();
                ScrollPane scroll = (ScrollPane) dp.lookup(".scroll-pane");
                assertNotNull(scroll, "SettingsDialog ScrollPane must exist");
                Region content = (Region) scroll.getContent();
                assertNotNull(content, "SettingsDialog ScrollPane content must exist");

                for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.CHARCOAL, UiTheme.MIDNIGHT)) {
                    theme.applyToDialog(dp, true);
                    dp.applyCss();
                    dp.layout();
                    assertTrue(Math.abs(dp.getHeight() - 580.0) < 1.5,
                            theme + " DialogPane height should be ~580.0 but was " + dp.getHeight());
                    double vpH = scroll.getViewportBounds().getHeight();
                    double contentH = content.getHeight();
                    assertTrue(vpH >= contentH - 0.5,
                            theme + " at 580.0 floor should not overflow viewport: vpH=" + vpH + ", contentH=" + contentH);
                    assertSettingsControlsUnclipped(dp);
                }
                UiTheme.CHARCOAL.applyToDialog(dp, true);
            });
        } finally {
            FxTestSupport.runOnFx(() -> {
                SettingsDialog settings = settingsRef.get();
                if (settings != null && settings.isShowing()) {
                    DialogPane dp = settings.getDialogPane();
                    dp.lookupAll(".button").stream()
                            .filter(n -> n instanceof Button b && "Close".equals(b.getText()))
                            .map(Button.class::cast)
                            .findFirst()
                            .ifPresentOrElse(Button::fire, settings::close);
                }
            });
        }
        FxTestSupport.awaitCondition("SettingsDialog closed cleanly", settingsDone::get, 4000);
    }

    @Test
    void coursesAndRenderDynamicResizeSuppressionAndRestoreAt960Threshold(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CS 240");
        env.courseManager.createItem(course, CourseSection.NOTES, "lec-01", "# Dynamic Resize Test");

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Courses view ready for dynamic resize test",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition("Render opened at 1240x780", () -> mainWindow.isRenderPaneOpen(), 4000);
        FxTestSupport.flushFxPulse();

        // At 1240x780 (>= 960px), #sidebarToggleBtn opens coursesRail alongside Render
        FxTestSupport.runOnFx(() -> {
            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            assertFalse(mainWindow.getCourseTabView().isRailVisible(), "Render open auto-collapses rail initially");
            assertFalse(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"));
            sidebarToggle.fire();
            mainWindow.applyCss();
            mainWindow.layout();
            assertTrue(mainWindow.getCourseTabView().isRailVisible(), "1240x780 must allow Courses rail + Render");
            assertTrue(mainWindow.isRenderPaneOpen());
            assertFalse(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"));
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "1240x780 Courses(RailON)+Render");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 Render with RailON");
        });

        // Shrink Stage to 900x650 (< 960px) -> auto-collapses rail and preserves restore state
        FxTestSupport.runOnFx(() -> {
            stage.setWidth(900);
            stage.setHeight(650);
        });
        FxTestSupport.awaitCondition(
                "Stage narrowed to 900x650 and coursesRail auto-collapsed",
                () -> mainWindow.getScene().getWidth() <= 900.0 && !mainWindow.getCourseTabView().isRailVisible(),
                4000
        );
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            assertTrue(mainWindow.isRenderPaneOpen());
            assertFalse(mainWindow.getCourseTabView().isRailVisible());
            assertTrue(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"),
                    "Resizing < 960px with Render open must mark #sidebarToggleBtn suppressed");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 Render post-shrink");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn"),
                    "900x650 #renderPaneCloseBtn post-shrink");

            // Close Render -> auto-collapsed coursesRail is restored cleanly
            ((Button) mainWindow.getScene().lookup("#closeRenderBtn")).fire();
            mainWindow.applyCss();
            mainWindow.layout();
            assertFalse(mainWindow.isRenderPaneOpen());
            assertTrue(mainWindow.getCourseTabView().isRailVisible(),
                    "Closing Render must restore auto-collapsed coursesRail");
            assertFalse(sidebarToggle.getStyleClass().contains("lc-panel-suppressed"));
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "900x650 CourseTabView after Close Render");
        });
    }

    @Test
    void coursesAndRenderSequentialResize1240To960To900AndDivider75NeverOverflows(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CS 340");
        env.courseManager.createItem(course, CourseSection.NOTES, "lec-01", "# Sequential Resize Test");

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Courses view ready for sequential resize test",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition("Render opened at 1240x780", () -> mainWindow.isRenderPaneOpen(), 4000);
        FxTestSupport.flushFxPulse();

        // Open coursesRail alongside Render at 1240x780, then verify divider=0.75 does not clip #renderPaneCloseBtn
        FxTestSupport.runOnFx(() -> {
            Button sidebarToggle = (Button) mainWindow.getScene().lookup("#sidebarToggleBtn");
            sidebarToggle.fire();
            mainWindow.applyCss();
            mainWindow.layout();
            assertTrue(mainWindow.getCourseTabView().isRailVisible(), "coursesRail should be open at 1240x780");

            SplitPane wsSplit = mainWindow.getWorkspaceSplit();
            wsSplit.setDividerPosition(0, 0.75);
            mainWindow.applyCss();
            mainWindow.layout();

            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "1240x780 div=0.75 CourseTabView");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 div=0.75 LectureRenderPane");
            Button renderClose = (Button) mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn");
            assertFitsInsideScene(mainWindow.getScene(), renderClose, "1240x780 div=0.75 #renderPaneCloseBtn");
            assertTrue(renderClose.getWidth() >= renderClose.prefWidth(-1) - 1.0,
                    "1240x780 div=0.75 #renderPaneCloseBtn truncated: actual=" + renderClose.getWidth()
                            + ", pref=" + renderClose.prefWidth(-1));

            // Reset divider to 0.50 before sequential 1240 -> 960 -> 900 resize with coursesRail open
            wsSplit.setDividerPosition(0, 0.50);
            mainWindow.applyCss();
            mainWindow.layout();
        });
        FxTestSupport.flushFxPulse();

        // Step 1: 1240 -> 960 (scene width = 960.0 >= 960 threshold, so coursesRail stays open)
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(960.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 960x650",
                () -> Math.abs(mainWindow.getScene().getWidth() - 960.0) <= 2.0,
                4000
        );
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertTrue(mainWindow.getCourseTabView().isRailVisible(),
                    "At sceneW=960.0 (>= 960), coursesRail must remain open");
            assertFalse(mainWindow.getScene().lookup("#sidebarToggleBtn").getStyleClass().contains("lc-panel-suppressed"));
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "960x650 CourseTabView (rail open)");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "960x650 LectureRenderPane (rail open)");
            Button renderClose = (Button) mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn");
            assertFitsInsideScene(mainWindow.getScene(), renderClose, "960x650 #renderPaneCloseBtn (rail open)");
            assertTrue(renderClose.getWidth() >= renderClose.prefWidth(-1) - 1.0,
                    "960x650 #renderPaneCloseBtn truncated: actual=" + renderClose.getWidth()
                            + ", pref=" + renderClose.prefWidth(-1));
        });

        // Step 2: 960 -> 900 (scene width = 900.0 < 960 threshold, so coursesRail collapses cleanly)
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(900.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 900x650 and coursesRail collapsed",
                () -> Math.abs(mainWindow.getScene().getWidth() - 900.0) <= 2.0
                        && !mainWindow.getCourseTabView().isRailVisible(),
                4000
        );
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertFalse(mainWindow.getCourseTabView().isRailVisible(), "At sceneW=900.0 (< 960), coursesRail must collapse");
            assertTrue(mainWindow.getScene().lookup("#sidebarToggleBtn").getStyleClass().contains("lc-panel-suppressed"));
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "900x650 CourseTabView (post 960->900)");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 LectureRenderPane (post 960->900)");
            Button renderClose = (Button) mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn");
            assertFitsInsideScene(mainWindow.getScene(), renderClose, "900x650 #renderPaneCloseBtn (post 960->900)");
            assertTrue(renderClose.getWidth() >= renderClose.prefWidth(-1) - 1.0,
                    "900x650 #renderPaneCloseBtn truncated: actual=" + renderClose.getWidth()
                            + ", pref=" + renderClose.prefWidth(-1));
        });

        // Step 3: Restore >= 1240, re-open coursesRail via Close+Reopen or toggle, and verify 1240 -> 959
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(1240.0 + Math.max(0.0, chromeW));
            stage.setHeight(780.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene restored to 1240x780",
                () -> Math.abs(mainWindow.getScene().getWidth() - 1240.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> {
            if (!mainWindow.getCourseTabView().isRailVisible()) {
                ((Button) mainWindow.getScene().lookup("#sidebarToggleBtn")).fire();
            }
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            stage.setWidth(959.0 + Math.max(0.0, chromeW));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 959 and coursesRail collapsed",
                () -> Math.abs(mainWindow.getScene().getWidth() - 959.0) <= 2.0
                        && !mainWindow.getCourseTabView().isRailVisible(),
                4000
        );
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getCourseTabView(), "959x780 CourseTabView");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "959x780 LectureRenderPane");
            assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane().lookup("#renderPaneCloseBtn"),
                    "959x780 #renderPaneCloseBtn");
        });
    }

    @Test
    void renderCellLongFilenameKeepsOpenExternallyAndSectionPillUnclipped(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CMPT 401");
        Path longPdf = FxTestSupport.createSamplePdf(
                tempDir.resolve("Lecture_05_Virtual_Memory_Paging_And_TLBs_Extended_Long_Name.pdf"),
                1
        );
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, longPdf);

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "CMPT 401 selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Long-filename PDF header settled in Render",
                () -> mainWindow.isRenderPaneOpen()
                        && !mainWindow.getLectureRenderPane().getEntriesListView().getItems().isEmpty()
                        && !mainWindow.getLectureRenderPane().lookupAll(".render-file-banner").isEmpty(),
                5000
        );
        FxTestSupport.flushFxPulse();

        // 1240x780 div=0.50 (normal width -> "Open Externally" intact)
        FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 div=0.50", true));

        // Immediate check (ZERO Thread.sleep) at 1240x780 div=0.75 rail=true and rail=false
        FxTestSupport.runOnFx(() -> {
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.75);
            assertRenderHeaderButtonsUnclipped(
                    mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 div=0.75 rail=true immediate", true);
            mainWindow.getCourseTabView().setRailVisible(false);
            assertRenderHeaderButtonsUnclipped(
                    mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 div=0.75 rail=false immediate", true);
            mainWindow.getCourseTabView().setRailVisible(true);
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
        });
        FxTestSupport.flushFxPulse();

        // Immediate check 1240 -> 960
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(960.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 960x650",
                () -> Math.abs(mainWindow.getScene().getWidth() - 960.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "960x650 immediate", true));

        // Ultra-narrow 960x650 rail=true div=0.75 (rp=239px -> compact banner fits without overflow)
        FxTestSupport.runOnFx(() -> {
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.75);
            assertRenderHeaderButtonsUnclipped(
                    mainWindow.getScene(), mainWindow.getLectureRenderPane(), "960x650 rail=true div=0.75 immediate", false);
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
        });

        // Immediate check 960 -> 900 (no Thread.sleep!)
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(900.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 900x650",
                () -> Math.abs(mainWindow.getScene().getWidth() - 900.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "900x650 immediate", true));

        // Restore 1240x780, test 1240 -> 959 immediate, then test !zoomFit (zoomed in >100%) across div=0.75 & 960x650
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(1240.0 + Math.max(0.0, chromeW));
            stage.setHeight(780.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Scene restored to 1240x780",
                () -> Math.abs(mainWindow.getScene().getWidth() - 1240.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> {
            if (!mainWindow.getCourseTabView().isRailVisible()) {
                ((Button) mainWindow.getScene().lookup("#sidebarToggleBtn")).fire();
            }
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            stage.setWidth(959.0 + Math.max(0.0, chromeW));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 959x780",
                () -> Math.abs(mainWindow.getScene().getWidth() - 959.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "959x780 immediate", true));

        // Verify !zoomFit mode keeps headerBanner clamped immediately on divider and window shrink
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            stage.setWidth(1240.0 + Math.max(0.0, chromeW));
        });
        FxTestSupport.awaitCondition(
                "Scene restored to 1240x780 for !zoomFit check",
                () -> Math.abs(mainWindow.getScene().getWidth() - 1240.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> {
            Button zoomIn = mainWindow.getLectureRenderPane().lookupAll(".button").stream()
                    .filter(Button.class::isInstance)
                    .map(Button.class::cast)
                    .filter(b -> "+".equals(b.getText()))
                    .findFirst()
                    .orElseThrow();
            zoomIn.fire();
            zoomIn.fire();
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.75);
            assertRenderHeaderButtonsUnclipped(
                    mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 !zoomFit div=0.75 immediate", true);
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            stage.setWidth(960.0 + Math.max(0.0, chromeW));
        });
        FxTestSupport.awaitCondition(
                "Scene resized to 960x780 in !zoomFit",
                () -> Math.abs(mainWindow.getScene().getWidth() - 960.0) <= 2.0,
                4000
        );
        FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "960x780 !zoomFit immediate", true));
    }

    @Test
    void renderCellMultiFileScrollAndNarrowResizeClearsPiledWidths(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CMPT 401");
        Path pdf1 = FxTestSupport.createSamplePdf(
                tempDir.resolve("Lecture_05_Virtual_Memory_Paging_And_TLBs.pdf"),
                2
        );
        Path pdf2 = FxTestSupport.createSamplePdf(
                tempDir.resolve("very_long_lecture_filename_that_stresses_open_externally_button_width_in_narrow_pane.pdf"),
                2
        );
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, pdf1);
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, pdf2);
        env.courseManager.createItem(course, CourseSection.NOTES, "01_study_notes",
                "# Study Notes\nPage tables, TLBs, and working sets.");

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Multi-file CMPT 401 selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Multi-file course loaded in Render",
                () -> mainWindow.isRenderPaneOpen()
                        && mainWindow.getLectureRenderPane().getEntriesListView().getItems().size() >= 7
                        && !mainWindow.getLectureRenderPane().lookupAll(".render-file-banner").isEmpty(),
                5000
        );
        FxTestSupport.flushFxPulse();

        // Scroll 0..end at 1240x780 div=0.50 so VirtualFlow builds, expands all DEFERRED_FILE items, and piles cells
        for (int i = 0; ; i++) {
            final int idx = i;
            AtomicBoolean hasMore = new AtomicBoolean(false);
            FxTestSupport.runOnFx(() -> {
                ListView<LectureRenderModel.RenderEntry> lv = mainWindow.getLectureRenderPane().getEntriesListView();
                if (idx >= lv.getItems().size()) {
                    return;
                }
                hasMore.set(true);
                lv.scrollTo(idx);
                mainWindow.getLectureRenderPane().applyCss();
                mainWindow.getLectureRenderPane().layout();
                if (!visibleBanners(mainWindow.getLectureRenderPane()).isEmpty()) {
                    assertRenderHeaderButtonsUnclipped(
                            mainWindow.getScene(), mainWindow.getLectureRenderPane(),
                            "1240x780 div=0.50 scroll@" + idx, true);
                }
            });
            if (!hasMore.get()) {
                break;
            }
            FxTestSupport.flushFxPulse();
        }

        // Wait deterministically for all DEFERRED_FILE entries (pdf2 + 01_study_notes) to finish expanding to 8 entries
        FxTestSupport.awaitCondition(
                "All DEFERRED_FILE entries expanded cleanly",
                () -> {
                    List<LectureRenderModel.RenderEntry> entries =
                            mainWindow.getLectureRenderPane().getEntriesListView().getItems();
                    for (int i = 0; i < entries.size(); i++) {
                        if (entries.get(i).getEntryKind() == LectureRenderModel.EntryKind.DEFERRED_FILE) {
                            mainWindow.getLectureRenderPane().getEntriesListView().scrollTo(i);
                            return false;
                        }
                    }
                    return entries.size() == 8;
                },
                5000
        );
        FxTestSupport.flushFxPulse();

        int itemCount = FxTestSupport.callOnFx(() ->
                mainWindow.getLectureRenderPane().getEntriesListView().getItems().size());
        assertEquals(8, itemCount, "Expected deterministic 8 expanded entries (3 + 3 + 2)");

        // Narrow to 1240x780 div=0.75 (~309px) and immediately scroll back across ALL entries
        FxTestSupport.runOnFx(() -> {
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.75);
            mainWindow.applyCss();
            mainWindow.layout();
        });
        for (int i = itemCount - 1; i >= 0; i--) {
            final int idx = i;
            FxTestSupport.runOnFx(() -> {
                mainWindow.getLectureRenderPane().getEntriesListView().scrollTo(idx);
                mainWindow.getLectureRenderPane().applyCss();
                mainWindow.getLectureRenderPane().layout();
                assertVisibleRenderCardsContained(
                        mainWindow.getScene(), mainWindow.getLectureRenderPane(),
                        "1240x780 div=0.75 immediate scroll@" + idx, true);
            });
            FxTestSupport.flushFxPulse();
        }
        // Also verify after resizeDebounce (180ms) triggers entriesListView.refresh() on piled cells
        Thread.sleep(250L);
        FxTestSupport.flushFxPulse();
        for (int i = 0; i < itemCount; i++) {
            final int idx = i;
            FxTestSupport.runOnFx(() -> {
                mainWindow.getLectureRenderPane().getEntriesListView().scrollTo(idx);
                mainWindow.getLectureRenderPane().applyCss();
                mainWindow.getLectureRenderPane().layout();
                assertVisibleRenderCardsContained(
                        mainWindow.getScene(), mainWindow.getLectureRenderPane(),
                        "1240x780 div=0.75 post-debounce scroll@" + idx, true);
            });
            FxTestSupport.flushFxPulse();
        }

        // Narrow stage to 900x650 (reset divider to 0.50 -> ~449px) and scroll across ALL entries
        FxTestSupport.runOnFx(() -> {
            mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.50);
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(900.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "Multi-file scene resized to 900x650",
                () -> Math.abs(mainWindow.getScene().getWidth() - 900.0) <= 2.0,
                4000
        );
        Thread.sleep(250L);
        FxTestSupport.flushFxPulse();
        for (int i = itemCount - 1; i >= 0; i--) {
            final int idx = i;
            FxTestSupport.runOnFx(() -> {
                mainWindow.getLectureRenderPane().getEntriesListView().scrollTo(idx);
                mainWindow.getLectureRenderPane().applyCss();
                mainWindow.getLectureRenderPane().layout();
                assertVisibleRenderCardsContained(
                        mainWindow.getScene(), mainWindow.getLectureRenderPane(),
                        "900x650 post-debounce scroll@" + idx, true);
            });
            FxTestSupport.flushFxPulse();
        }
    }

    @Test
    void renderProgressBarStaysContainedWhenScrollingUncachedAfterNarrowResize(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CMPT 405");
        Path pdf1 = FxTestSupport.createSamplePdf(tempDir.resolve("lec1_intro.pdf"), 4);
        Path pdf2 = FxTestSupport.createSamplePdf(tempDir.resolve("lec2_uncached_below_fold.pdf"), 3);
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, pdf1);
        env.courseManager.importExternalFile(course, CourseSection.LECTURES, pdf2);
        env.courseManager.createItem(course, CourseSection.NOTES, "summary",
                "# Summary\nUncached below-fold markdown note.");

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "CMPT 405 selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Render opened at 1240x780 div=0.75 and settled",
                () -> mainWindow.isRenderPaneOpen()
                        && !mainWindow.getLectureRenderPane().getEntriesListView().getItems().isEmpty(),
                5000
        );
        FxTestSupport.runOnFx(() -> mainWindow.getWorkspaceSplit().setDividerPosition(0, 0.75));
        FxTestSupport.awaitCondition(
                "Initial renderProgressBar settled at 1240x780 div=0.75",
                () -> !mainWindow.getLectureRenderPane().getRenderProgressBar().isVisible(),
                5000
        );

        // Resize MainWindow to 960x650 keeping div=0.75
        FxTestSupport.runOnFx(() -> {
            double chromeW = stage.getWidth() - stage.getScene().getWidth();
            double chromeH = stage.getHeight() - stage.getScene().getHeight();
            stage.setWidth(960.0 + Math.max(0.0, chromeW));
            stage.setHeight(650.0 + Math.max(0.0, chromeH));
        });
        FxTestSupport.awaitCondition(
                "MainWindow shrunk to 960x650",
                () -> Math.abs(mainWindow.getScene().getWidth() - 960.0) <= 2.0,
                4000
        );

        // Scroll directly to an uncached below-fold entry (0ms debounce wait) to trigger renderProgressBar
        AtomicBoolean sawProgressVisible = new AtomicBoolean(false);
        FxTestSupport.runOnFx(() -> {
            LectureRenderPane rp = mainWindow.getLectureRenderPane();
            int targetIdx = Math.max(0, rp.getEntriesListView().getItems().size() - 1);
            rp.getEntriesListView().scrollTo(targetIdx);
            rp.applyCss();
            rp.layout();
            ProgressBar pb = rp.getRenderProgressBar();
            if (pb.isVisible()) {
                sawProgressVisible.set(true);
            }
            assertProgressBarAndPaneContained(mainWindow.getScene(), rp, "MainWindow 960x650 div=0.75 immediate scroll");
        });
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> assertProgressBarAndPaneContained(
                mainWindow.getScene(), mainWindow.getLectureRenderPane(), "MainWindow 960x650 div=0.75 post-pulse"));
        assertTrue(sawProgressVisible.get(), "Scrolling to uncached below-fold entry must show renderProgressBar");

        // Standalone LectureRenderPane: 600 -> 250 (embeddedMode=false) and 500 -> 230 (embeddedMode=true)
        for (boolean embedded : new boolean[]{false, true}) {
            double initialW = embedded ? 500.0 : 600.0;
            double shrunkW = embedded ? 230.0 : 250.0;
            CourseManager manager = new CourseManager(tempDir.resolve("standalone-" + embedded));
            Course c = manager.createCourse("CS 410");
            Path slowPdf = FxTestSupport.createSamplePdf(
                    tempDir.resolve("standalone-" + embedded + "-multi.pdf"), 6);
            manager.importExternalFile(c, CourseSection.LECTURES, slowPdf);

            CountDownLatch gatePageEntered = new CountDownLatch(1);
            CountDownLatch gatePageRelease = new CountDownLatch(1);
            CourseFilePreviewer previewer = new CourseFilePreviewer() {
                @Override
                public WritableImage renderPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
                    if (pageIndex >= 4) {
                        gatePageEntered.countDown();
                        try {
                            gatePageRelease.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted", ex);
                        }
                    }
                    return super.renderPdfPageFxImage(pdfPath, pageIndex, targetWidthPx);
                }
            };

            AtomicReference<LectureRenderPane> standaloneRef = new AtomicReference<>();
            AtomicReference<Stage> standaloneStageRef = new AtomicReference<>();
            try {
                FxTestSupport.runOnFx(() -> {
                    LectureRenderPane rp = new LectureRenderPane(manager, previewer);
                    rp.setEmbeddedMode(embedded);
                    standaloneRef.set(rp);
                    Scene sc = new Scene(rp, initialW, 560.0);
                    FxTestSupport.attachStylesheet(sc);
                    Stage st = new Stage();
                    standaloneStageRef.set(st);
                    st.setScene(sc);
                    st.show();
                    rp.loadCourseContext(c, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
                });
                FxTestSupport.awaitCondition(
                        "Standalone initial load settled (embedded=" + embedded + ")",
                        () -> !standaloneRef.get().getEntriesListView().getItems().isEmpty()
                                && !standaloneRef.get().getRenderProgressBar().isVisible(),
                        5000
                );

                // Shrink standalone Stage width while renderProgressBar is hidden (managed=false)
                FxTestSupport.runOnFx(() -> {
                    Stage st = standaloneStageRef.get();
                    double chromeW = st.getWidth() - st.getScene().getWidth();
                    st.setWidth(shrunkW + Math.max(0.0, chromeW));
                });
                FxTestSupport.awaitCondition(
                        "Standalone shrunk to " + shrunkW,
                        () -> Math.abs(standaloneStageRef.get().getScene().getWidth() - shrunkW) <= 2.0,
                        4000
                );

                // Scroll to uncached page (>= 4) which holds renderProgressBar visible across pulse
                FxTestSupport.runOnFx(() -> {
                    LectureRenderPane rp = standaloneRef.get();
                    int idx = rp.getEntriesListView().getItems().size() - 1;
                    rp.getEntriesListView().scrollTo(idx);
                    rp.applyCss();
                    rp.layout();
                });
                assertTrue(gatePageEntered.await(5, TimeUnit.SECONDS),
                        "Uncached page render must start for embedded=" + embedded);
                FxTestSupport.flushFxPulse();

                FxTestSupport.runOnFx(() -> {
                    LectureRenderPane rp = standaloneRef.get();
                    ProgressBar pb = rp.getRenderProgressBar();
                    assertTrue(pb.isVisible() && pb.isManaged(),
                            "renderProgressBar must be visible while gated render is active (embedded=" + embedded + ")");
                    assertProgressBarAndPaneContained(
                            standaloneStageRef.get().getScene(), rp,
                            "Standalone embedded=" + embedded + " w=" + shrunkW + " uncached scroll");
                });
            } finally {
                gatePageRelease.countDown();
                if (standaloneRef.get() != null) {
                    FxTestSupport.runOnFx(() -> standaloneRef.get().releaseResources());
                }
                FxTestSupport.closeStageSafely(standaloneStageRef.get());
                previewer.cleanupAllPdfCaches();
            }
        }
    }

    private static void assertProgressBarAndPaneContained(Scene scene,
                                                          LectureRenderPane renderPane,
                                                          String contextLabel) {
        Bounds rpBounds = renderPane.localToScene(renderPane.getBoundsInLocal());
        assertTrue(rpBounds.getMaxX() <= scene.getWidth() + 1.5,
                contextLabel + ": LectureRenderPane overflows scene: rp=" + rpBounds + ", sceneW=" + scene.getWidth());
        ProgressBar pb = renderPane.getRenderProgressBar();
        if (pb.isVisible() || pb.isManaged()) {
            Bounds pbBounds = pb.localToScene(pb.getBoundsInLocal());
            assertTrue(pbBounds.getMaxX() <= rpBounds.getMaxX() + 1.5,
                    contextLabel + ": renderProgressBar overflows renderPane: pb=" + pbBounds + ", rp=" + rpBounds);
            assertTrue(pbBounds.getMaxX() <= scene.getWidth() + 1.5,
                    contextLabel + ": renderProgressBar overflows scene: pb=" + pbBounds + ", sceneW=" + scene.getWidth());
        }
    }

    private static boolean isEffectivelyVisibleWithin(Node node, Parent ancestorBoundary) {
        Node cur = node;
        while (cur != null) {
            if (!cur.isVisible() || !cur.isManaged()) {
                return false;
            }
            if (cur == ancestorBoundary) {
                return true;
            }
            cur = cur.getParent();
        }
        return false;
    }

    private static void assertVisibleRenderCardsContained(Scene scene,
                                                          LectureRenderPane renderPane,
                                                          String contextLabel,
                                                          boolean requireFullOpenExternallyText) {
        if (!visibleBanners(renderPane).isEmpty()) {
            assertRenderHeaderButtonsUnclipped(scene, renderPane, contextLabel, requireFullOpenExternallyText);
        }
        Bounds rpBounds = renderPane.localToScene(renderPane.getBoundsInLocal());
        int visibleCardCount = 0;
        for (String selector : List.of(".render-text-card", ".pdf-page-frame")) {
            for (Node card : renderPane.lookupAll(selector)) {
                if (isEffectivelyVisibleWithin(card, renderPane)) {
                    visibleCardCount++;
                    Bounds cb = card.localToScene(card.getBoundsInLocal());
                    assertTrue(cb.getMaxX() <= rpBounds.getMaxX() + 1.5,
                            contextLabel + " " + selector + " overflows renderPane: card=" + cb + ", rp=" + rpBounds);
                    assertFitsInsideScene(scene, card, contextLabel + " " + selector);
                } else {
                    // Verify inactive card children inside non-matching cells were cleanly hidden/reset
                    Node parent = card.getParent();
                    if (parent != null && !parent.isVisible()) {
                        assertFalse(card.isVisible() || card.isManaged(),
                                contextLabel + " inactive " + selector + " remained visible/managed under hidden card");
                    }
                }
            }
        }
        for (Node body : renderPane.lookupAll(".render-text-body")) {
            Node parent = body.getParent();
            if (parent != null && !parent.isVisible()) {
                assertFalse(body.isVisible() || body.isManaged(),
                        contextLabel + " inactive .render-text-body remained visible/managed under hidden textCard");
            }
        }
        assertTrue(visibleCardCount > 0, contextLabel + ": expected at least one effectively visible render card");
    }

    @Test
    void standaloneEmbeddedRenderPaneUltraNarrowBannerFitsAt230px(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 401");
        Path pdf = FxTestSupport.createSamplePdf(
                tempDir.resolve("very_long_lecture_filename_that_stresses_open_externally_button_width_in_narrow_pane.pdf"),
                1
        );
        manager.importExternalFile(course, CourseSection.COURSEWORK, pdf);
        CourseFilePreviewer previewer = new CourseFilePreviewer();
        AtomicReference<LectureRenderPane> paneRef = new AtomicReference<>();

        try {
            FxTestSupport.runOnFx(() -> {
                LectureRenderPane rp = new LectureRenderPane(manager, previewer);
                rp.setEmbeddedMode(true);
                paneRef.set(rp);
                Scene scene = new Scene(rp, 230.0, 560.0);
                FxTestSupport.attachStylesheet(scene);
                stage = new Stage();
                stage.setScene(scene);
                stage.show();
                rp.loadCourseContext(course, CourseSection.COURSEWORK, null, CourseSortOrder.NAME_ASC);
            });
            FxTestSupport.awaitCondition(
                    "Embedded ultra-narrow Render banner loaded",
                    () -> !paneRef.get().getEntriesListView().getItems().isEmpty()
                            && !visibleBanners(paneRef.get()).isEmpty(),
                    5000
            );
            FxTestSupport.flushFxPulse();

            FxTestSupport.runOnFx(() -> assertRenderHeaderButtonsUnclipped(
                    stage.getScene(), paneRef.get(), "Standalone embedded w=230.0", false));
        } finally {
            if (paneRef.get() != null) {
                FxTestSupport.runOnFx(() -> paneRef.get().releaseResources());
            }
            previewer.cleanupAllPdfCaches();
        }
    }

    private static List<Node> visibleBanners(LectureRenderPane renderPane) {
        return renderPane.lookupAll(".render-file-banner").stream()
                .filter(n -> isEffectivelyVisibleWithin(n, renderPane))
                .toList();
    }

    private static void assertRenderHeaderButtonsUnclipped(Scene scene,
                                                           LectureRenderPane renderPane,
                                                           String contextLabel,
                                                           boolean requireFullOpenExternallyText) {
        renderPane.applyCss();
        renderPane.layout();
        Bounds rpBounds = renderPane.localToScene(renderPane.getBoundsInLocal());
        List<Node> banners = visibleBanners(renderPane);
        assertFalse(banners.isEmpty(), contextLabel + ": expected at least one visible .render-file-banner");
        for (Node bannerNode : banners) {
            Bounds bannerBounds = bannerNode.localToScene(bannerNode.getBoundsInLocal());
            assertTrue(bannerBounds.getMinX() >= rpBounds.getMinX() - 1.0,
                    contextLabel + ": banner minX < renderPane minX: banner=" + bannerBounds + ", rp=" + rpBounds);
            assertTrue(bannerBounds.getMaxX() <= rpBounds.getMaxX() + 1.5,
                    contextLabel + ": banner overflows renderPane: banner=" + bannerBounds + ", rp=" + rpBounds);
            assertFitsInsideScene(scene, bannerNode, contextLabel + " .render-file-banner");

            Label sectionPill = (Label) bannerNode.lookup(".render-section-pill");
            assertNotNull(sectionPill, contextLabel + ": sectionPill missing");
            assertTrue(sectionPill.isVisible() && sectionPill.isManaged());
            assertTrue(sectionPill.getWidth() >= sectionPill.prefWidth(-1) - 1.0,
                    contextLabel + ": sectionPill clipped: actual=" + sectionPill.getWidth()
                            + ", pref=" + sectionPill.prefWidth(-1));

            Button openExtBtn = bannerNode.lookupAll(".button").stream()
                    .filter(Button.class::isInstance)
                    .map(Button.class::cast)
                    .filter(b -> "Open Externally".equals(b.getText()) || "Open".equals(b.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(contextLabel + ": Open button missing"));
            if (requireFullOpenExternallyText) {
                assertEquals("Open Externally", openExtBtn.getText(),
                        contextLabel + ": expected full 'Open Externally' label at supported width");
            }
            assertTrue(openExtBtn.isVisible() && openExtBtn.isManaged());
            assertTrue(openExtBtn.getWidth() >= openExtBtn.prefWidth(-1) - 1.0,
                    contextLabel + ": openExtBtn clipped: actual=" + openExtBtn.getWidth()
                            + ", pref=" + openExtBtn.prefWidth(-1));
            Bounds btnBounds = openExtBtn.localToScene(openExtBtn.getBoundsInLocal());
            assertTrue(btnBounds.getMaxX() <= bannerBounds.getMaxX() + 1.0,
                    contextLabel + ": openExtBtn overflows banner: btn=" + btnBounds + ", banner=" + bannerBounds);
            assertFitsInsideScene(scene, openExtBtn, contextLabel + " openExtBtn");
        }
    }

    @Test
    void weekGridHeadersNeverTruncateAcrossAllWeekdaysAtNarrowAndStackedWidths() throws Exception {
        AtomicReference<WeekGridView> gridRef = new AtomicReference<>();
        FxTestSupport.runOnFx(() -> {
            WeekGridView grid = new WeekGridView();
            gridRef.set(grid);
            Scene scene = new Scene(grid, 700.0, 600.0);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
        });
        FxTestSupport.flushFxPulse();

        record WidthProfile(String label, double sceneWidth, double sceneHeight, boolean compact, boolean expectStacked, boolean expectNarrow) {}
        List<WidthProfile> profiles = List.of(
                new WidthProfile("4-pane stacked (~35.5px)", 297.0, 620.0, true, true, false),
                new WidthProfile("900x650 div=0.40 stacked (~42.0px)", 343.0, 600.0, false, true, false),
                new WidthProfile("900x650 div=0.50 narrow (~54.5px)", 430.0, 600.0, false, false, true),
                new WidthProfile("Normal horizontal (~91.0px)", 700.0, 600.0, false, false, false)
        );

        // Week starting Sunday 2026-11-22..Saturday 2026-11-28 (includes "28" across all 7 weekdays)
        // Plus exact dates whose dayOfMonth == 30 on each weekday Sun..Sat
        List<LocalDate> thirtyDates = List.of(
                LocalDate.of(2026, 8, 30),  // Sunday
                LocalDate.of(2026, 11, 30), // Monday
                LocalDate.of(2026, 6, 30),  // Tuesday
                LocalDate.of(2026, 12, 30), // Wednesday
                LocalDate.of(2026, 4, 30),  // Thursday
                LocalDate.of(2026, 10, 30), // Friday
                LocalDate.of(2026, 5, 30)   // Saturday
        );

        for (WidthProfile profile : profiles) {
            FxTestSupport.runOnFx(() -> {
                WeekGridView grid = gridRef.get();
                grid.setCompactWorkspaceMode(profile.compact());
                double chromeW = stage.getWidth() - stage.getScene().getWidth();
                double chromeH = stage.getHeight() - stage.getScene().getHeight();
                stage.setWidth(profile.sceneWidth() + Math.max(0.0, chromeW));
                stage.setHeight(profile.sceneHeight() + Math.max(0.0, chromeH));
            });
            FxTestSupport.awaitCondition(
                    "WeekGridView resized to " + profile.label(),
                    () -> Math.abs(stage.getScene().getWidth() - profile.sceneWidth()) <= 3.0,
                    3000
            );
            FxTestSupport.flushFxPulse();

            List<LocalDate[]> cases = new ArrayList<>();
            LocalDate nov22 = LocalDate.of(2026, 11, 22);
            for (int d = 0; d < 7; d++) {
                cases.add(new LocalDate[]{nov22, nov22.plusDays(d)});
            }
            for (LocalDate d30 : thirtyDates) {
                LocalDate ws = d30.minusDays(d30.getDayOfWeek().getValue() % 7);
                cases.add(new LocalDate[]{ws, d30});
            }

            for (LocalDate[] pair : cases) {
                LocalDate ws = pair[0];
                LocalDate todayOverride = pair[1];
                FxTestSupport.runOnFx(() -> {
                    WeekGridView grid = gridRef.get();
                    grid.setWeekDataForTest(ws, todayOverride, List.of());
                    grid.applyCss();
                    grid.layout();

                    Node headerRow = grid.lookup(".week-header");
                    ScrollPane scroll = (ScrollPane) grid.lookup(".scroll-pane");
                    assertNotNull(headerRow);
                    assertNotNull(scroll);
                    Bounds headerBounds = headerRow.localToScene(headerRow.getBoundsInLocal());
                    Bounds scrollBounds = scroll.localToScene(scroll.getBoundsInLocal());
                    assertTrue(headerBounds.getMaxY() <= scrollBounds.getMinY() + 0.5,
                            profile.label() + " headerRow overlaps scrollPane for " + todayOverride
                                    + ": header=" + headerBounds + ", scroll=" + scrollBounds);

                    List<Node> headers = new ArrayList<>(grid.lookupAll(".day-header-cell"));
                    List<Node> columns = new ArrayList<>(grid.lookupAll(".day-column"));
                    assertEquals(7, headers.size());
                    assertEquals(7, columns.size());

                    Set<Node> badges = grid.lookupAll(".today-badge");
                    assertEquals(1, badges.size(), "Expected 1 .today-badge for " + todayOverride);
                    Bounds badgeBounds = badges.iterator().next().localToScene(badges.iterator().next().getBoundsInLocal());
                    assertTrue(Math.abs(badgeBounds.getWidth() - badgeBounds.getHeight()) <= 0.5,
                            profile.label() + " .today-badge should be circular for " + todayOverride + ": " + badgeBounds);
                    assertTrue(badgeBounds.getWidth() >= 17.0 - 0.5,
                            profile.label() + " .today-badge too small for " + todayOverride + ": " + badgeBounds);

                    for (int i = 0; i < 7; i++) {
                        Node hdr = headers.get(i);
                        Bounds hb = hdr.localToScene(hdr.getLayoutBounds());
                        Bounds cb = columns.get(i).localToScene(columns.get(i).getLayoutBounds());
                        assertTrue(Math.abs(hb.getMinX() - cb.getMinX()) <= 1.0
                                        && Math.abs(hb.getWidth() - cb.getWidth()) <= 1.0,
                                profile.label() + " header[" + i + "] misaligned with column[" + i + "]: hdr=" + hb + ", col=" + cb);

                        assertEquals(profile.expectStacked(), hdr.getStyleClass().contains("day-header-stacked"),
                                profile.label() + " header[" + i + "] stacked class mismatch for " + todayOverride);
                        assertEquals(profile.expectNarrow(), hdr.getStyleClass().contains("day-header-narrow"),
                                profile.label() + " header[" + i + "] narrow class mismatch for " + todayOverride);

                        Label nameLbl = (Label) hdr.lookup(".day-header-name");
                        Label numLbl = (Label) hdr.lookup(".day-header-num");
                        assertNotNull(nameLbl);
                        assertNotNull(numLbl);
                        assertTrue(nameLbl.getWidth() >= nameLbl.prefWidth(-1) - 0.5,
                                profile.label() + " day name '" + nameLbl.getText() + "' truncated for " + todayOverride
                                        + ": actual=" + nameLbl.getWidth() + ", pref=" + nameLbl.prefWidth(-1));
                        assertTrue(numLbl.getWidth() >= numLbl.prefWidth(-1) - 0.5,
                                profile.label() + " day num '" + numLbl.getText() + "' truncated for " + todayOverride
                                        + ": actual=" + numLbl.getWidth() + ", pref=" + numLbl.prefWidth(-1));

                        Bounds nb = nameLbl.localToScene(nameLbl.getBoundsInLocal());
                        Bounds numb = numLbl.localToScene(numLbl.getBoundsInLocal());
                        if (profile.expectStacked()) {
                            assertTrue(nb.getMaxY() <= numb.getMinY() + 0.5,
                                    profile.label() + " stacked labels overlap vertically: name=" + nb + ", num=" + numb);
                            assertTrue(hb.getMinY() <= nb.getMinY() + 0.5 && numb.getMaxY() <= hb.getMaxY() + 0.5,
                                    profile.label() + " stacked labels clipped vertically inside cell: cell=" + hb
                                            + ", name=" + nb + ", num=" + numb);
                        }
                    }
                });
            }
        }
        FxTestSupport.runOnFx(() -> gridRef.get().shutdown());
    }

    @Test
    void captureThemeSnapshotsToTempDirectoryAndVerifyContrast(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CMPT 201");
        env.courseManager.createItem(course, CourseSection.NOTES, "lec1", "# Lecture 1\nBinary trees and traversal.");
        env.courseManager.importExternalFile(
                course,
                CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("trees.pdf"), 1)
        );
        LocalDate today = LocalDate.now();
        env.calendarService.saveManualEvent(new CalendarEvent(
                0, "snap-1", "CMPT 201 Lecture",
                LocalDateTime.of(today, LocalTime.of(9, 30)),
                LocalDateTime.of(today, LocalTime.of(10, 45)),
                EventCategory.STUDY, EventSource.MANUAL, "Room 201", 1L, EventColor.BLUE
        ));
        env.calendarService.saveManualEvent(new CalendarEvent(
                0, "snap-2", "Team Sync",
                LocalDateTime.of(today.plusDays(1), LocalTime.of(13, 0)),
                LocalDateTime.of(today.plusDays(1), LocalTime.of(14, 0)),
                EventCategory.WORK, EventSource.MANUAL, "Zoom", 1L, EventColor.GREEN
        ));

        Path shotDir = Path.of(System.getProperty("java.io.tmpdir"), "calendar-organizer-m3-shots");
        Files.createDirectories(shotDir);

        Map<String, Double> luminances = new LinkedHashMap<>();
        FxTestSupport.runOnFx(() -> mainWindow.getCalendarTabView().refreshView());
        FxTestSupport.flushFxPulse();

        for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.CHARCOAL, UiTheme.MIDNIGHT)) {
            FxTestSupport.runOnFx(() -> {
                mainWindow.applyTheme(theme);
                ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire();
            });
            FxTestSupport.flushFxPulse();
            luminances.put("calendar-" + theme.getId(), captureAndMeasure(shotDir.resolve("calendar-" + theme.getId() + ".png")));
        }

        // Capture Courses + Render in Paper & Charcoal
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Courses selected for snapshot",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );
        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Render page 1 settled for snapshot",
                () -> mainWindow.isRenderPaneOpen()
                        && !mainWindow.getLectureRenderPane().getEntriesListView().getItems().isEmpty()
                        && mainWindow.getLectureRenderPane().lookupAll(".pdf-page-frame").stream()
                                .flatMap(frame -> frame.lookupAll(".image-view").stream())
                                .filter(ImageView.class::isInstance)
                                .map(ImageView.class::cast)
                                .anyMatch(iv -> iv.getImage() != null && iv.getOpacity() >= 0.99),
                5000
        );
        FxTestSupport.flushFxPulse();

        for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.CHARCOAL)) {
            FxTestSupport.runOnFx(() -> {
                mainWindow.applyTheme(theme);
                mainWindow.applyCss();
                mainWindow.layout();
                assertCourseTabNoOverflowOrTruncation(mainWindow.getCourseTabView());
                assertFitsInsideScene(mainWindow.getScene(), mainWindow.getLectureRenderPane(), "1240x780 LectureRenderPane");
                Label summaryLabel = mainWindow.getLectureRenderPane().lookupAll(".dim-label").stream()
                        .filter(Label.class::isInstance)
                        .map(Label.class::cast)
                        .filter(l -> l.getText() != null && (l.getText().contains("·") || "0 files".equals(l.getText())))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Render summaryLabel not found at 1240x780"));
                assertTrue(summaryLabel.isVisible() && summaryLabel.isManaged(),
                        "1240x780 Render toolbar should show summaryLabel");
                assertTrue(summaryLabel.getWidth() >= summaryLabel.prefWidth(-1) - 0.5,
                        "1240x780 Render summaryLabel truncated: actual=" + summaryLabel.getWidth()
                                + ", pref=" + summaryLabel.prefWidth(-1));
                // Verify RenderCell Open Externally button is only visible/managed on headerBanner cards
                for (Node btnNode : mainWindow.getLectureRenderPane().lookupAll(".button")) {
                    if (btnNode instanceof Button btn && "Open Externally".equals(btn.getText())) {
                        Node parent = btn.getParent();
                        boolean parentVisible = parent != null && parent.isVisible() && parent.isManaged();
                        assertEquals(parentVisible, btn.isVisible(),
                                "openExtBtn visibility must match headerBanner visibility");
                        assertEquals(parentVisible, btn.isManaged(),
                                "openExtBtn managed state must match headerBanner managed state");
                    }
                }
            });
            FxTestSupport.flushFxPulse();
            luminances.put("courses-render-" + theme.getId(),
                    captureAndMeasure(shotDir.resolve("courses-render-" + theme.getId() + ".png")));
        }

        // Capture Calendar + Render coexistence in Paper
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyTheme(UiTheme.PAPER);
            ((Button) mainWindow.getScene().lookup("#navCalendarBtn")).fire();
            mainWindow.applyCss();
            mainWindow.layout();
        });
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> assertWeekGridContainedAndUnclipped(mainWindow.getCalendarTabView(), false));
        luminances.put("calendar-render-paper",
                captureAndMeasure(shotDir.resolve("calendar-render-paper.png")));

        // Capture EventDialog in Paper and SettingsDialog in Charcoal
        AtomicBoolean eventShotDone = new AtomicBoolean(false);
        Platform.runLater(() -> {
            try {
                EventDialog.showUnifiedEventDialog(
                        stage, UiTheme.PAPER, null, LocalDate.now(),
                        LocalTime.of(9, 0), LocalTime.of(10, 0), List.of(), 1L
                );
            } finally {
                eventShotDone.set(true);
            }
        });
        FxTestSupport.awaitCondition(
                "EventDialog snapshot window showing",
                () -> Window.getWindows().stream().anyMatch(w ->
                        w instanceof Stage dlgStage && dlgStage != stage && dlgStage.isShowing()
                                && dlgStage.getScene() != null
                                && dlgStage.getScene().getRoot() instanceof DialogPane),
                4000
        );
        FxTestSupport.runOnFx(() -> {
            Stage foundStage = null;
            DialogPane foundPane = null;
            for (Window w : List.copyOf(Window.getWindows())) {
                if (w instanceof Stage dlgStage && dlgStage != stage && dlgStage.isShowing()
                        && dlgStage.getScene() != null && dlgStage.getScene().getRoot() instanceof DialogPane dp) {
                    foundStage = dlgStage;
                    foundPane = dp;
                    break;
                }
            }
            assertNotNull(foundPane);
            try {
                foundPane.lookupAll(".check-box").stream().findFirst()
                        .ifPresent(cb -> ((CheckBox) cb).setSelected(true));
                foundPane.applyCss();
                foundPane.layout();
                captureSceneToPng(foundStage.getScene(), shotDir.resolve("event-dialog-paper.png"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            } finally {
                final Stage stageToClose = foundStage;
                foundPane.lookupAll(".button").stream()
                        .filter(n -> n instanceof Button b && "Cancel".equals(b.getText()))
                        .map(Button.class::cast)
                        .findFirst()
                        .ifPresentOrElse(Button::fire, stageToClose::close);
            }
        });
        FxTestSupport.awaitCondition("EventDialog snapshot closed", eventShotDone::get, 4000);

        AtomicBoolean settingsShotDone = new AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicReference<SettingsDialog> settingsShotRef = new java.util.concurrent.atomic.AtomicReference<>();
        Platform.runLater(() -> {
            try {
                SettingsDialog settings = new SettingsDialog(
                        stage, env.calendarService, UiTheme.CHARCOAL, () -> true,
                        t -> mainWindow.applyTheme(t), () -> {}, s -> {}
                );
                settingsShotRef.set(settings);
                settings.showAndWait();
            } finally {
                settingsShotDone.set(true);
            }
        });
        FxTestSupport.awaitCondition(
                "SettingsDialog snapshot populated stats",
                () -> {
                    SettingsDialog settings = settingsShotRef.get();
                    if (settings == null || !settings.isShowing()) {
                        return false;
                    }
                    DialogPane dp = settings.getDialogPane();
                    return dp.lookupAll(".label").stream()
                            .filter(Label.class::isInstance)
                            .map(Label.class::cast)
                            .anyMatch(l -> l.getText() != null && l.getText().contains("Events:"));
                },
                5000
        );
        FxTestSupport.runOnFx(() -> {
            SettingsDialog settings = settingsShotRef.get();
            assertNotNull(settings);
            DialogPane dp = settings.getDialogPane();
            try {
                dp.applyCss();
                dp.layout();
                captureSceneToPng(dp.getScene(), shotDir.resolve("settings-dialog-charcoal.png"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            } finally {
                dp.lookupAll(".button").stream()
                        .filter(n -> n instanceof Button b && "Close".equals(b.getText()))
                        .map(Button.class::cast)
                        .findFirst()
                        .ifPresentOrElse(Button::fire, settings::close);
            }
        });
        FxTestSupport.awaitCondition("SettingsDialog snapshot closed", settingsShotDone::get, 4000);

        assertTrue(Files.exists(shotDir.resolve("event-dialog-paper.png")));
        assertTrue(Files.exists(shotDir.resolve("settings-dialog-charcoal.png")));

        double paperLum = luminances.get("calendar-paper");
        double charcoalLum = luminances.get("calendar-charcoal");
        double midnightLum = luminances.get("calendar-midnight");
        assertTrue(paperLum - charcoalLum >= 60.0,
                "Paper vs Charcoal luminance delta too small: paper=" + paperLum + ", charcoal=" + charcoalLum);
        assertTrue(charcoalLum < 110.0, "Charcoal luminance too bright: " + charcoalLum);
        assertTrue(midnightLum < charcoalLum, "Midnight should be darker than Charcoal: midnight=" + midnightLum + ", charcoal=" + charcoalLum);
    }

    private double captureAndMeasure(Path outPng) throws Exception {
        WritableImage snap = FxTestSupport.callOnFx(() -> mainWindow.getScene().snapshot(null));
        return writeAndMeasureSnapshot(snap, outPng);
    }

    private static double captureSceneToPng(Scene scene, Path outPng) throws Exception {
        WritableImage snap = scene.snapshot(null);
        return writeAndMeasureSnapshot(snap, outPng);
    }

    private static double writeAndMeasureSnapshot(WritableImage snap, Path outPng) throws Exception {
        int w = (int) snap.getWidth();
        int h = (int) snap.getHeight();
        assertTrue(w > 100 && h > 100);
        BufferedImage buf = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader pr = snap.getPixelReader();
        double totalLum = 0.0;
        int minLum = 255;
        int maxLum = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = pr.getArgb(x, y);
                buf.setRGB(x, y, argb);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int lum = (int) Math.round(0.2126 * r + 0.7152 * g + 0.0722 * b);
                totalLum += lum;
                if (lum < minLum) minLum = lum;
                if (lum > maxLum) maxLum = lum;
            }
        }
        assertTrue(maxLum - minLum >= 25, "Snapshot looks blank/uniform: minLum=" + minLum + ", maxLum=" + maxLum);
        ImageIO.write(buf, "png", outPng.toFile());
        assertTrue(Files.size(outPng) > 1024);
        return totalLum / (w * (double) h);
    }

    private static void assertFitsInsideScene(Scene scene, Node node, String label) {
        assertNotNull(node, label + " should exist");
        assertTrue(node.isVisible() && node.isManaged(), label + " should be visible and managed");
        Bounds b = node.localToScene(node.getBoundsInLocal());
        // Check where the node comes to rest, not where a reveal animation is currently drawing it.
        double slide = 0.0;
        for (Node n = node; n != null; n = n.getParent()) {
            slide += n.getTranslateX();
        }
        double minX = b.getMinX() - slide;
        double maxX = b.getMaxX() - slide;
        assertTrue(minX >= -1.0, label + " minX < 0: " + minX + " bounds=" + b);
        assertTrue(maxX <= scene.getWidth() + 1.5,
                label + " overflows scene width " + scene.getWidth() + ": maxX=" + maxX + " bounds=" + b);
    }

    private static void assertSettingsControlsUnclipped(DialogPane dp) {
        ScrollPane scroll = (ScrollPane) dp.lookup(".scroll-pane");
        assertNotNull(scroll, "SettingsDialog ScrollPane must exist");
        Bounds vpLocal = scroll.getViewportBounds();
        Bounds vpScene = scroll.localToScene(vpLocal);
        Button resetBtn = dp.lookupAll(".button").stream()
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(b -> b.getText() != null && b.getText().contains("Reset All Calendar History"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Reset button not found"));
        Label noteLabel = dp.lookupAll(".label").stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .filter(l -> l.getText() != null && l.getText().contains("never deleted by calendar cleanup"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Storage disclaimer label not found"));
        Bounds resetBounds = resetBtn.localToScene(resetBtn.getBoundsInLocal());
        Bounds noteBounds = noteLabel.localToScene(noteLabel.getBoundsInLocal());
        assertTrue(resetBounds.getMinY() >= vpScene.getMinY() - 1.0 && resetBounds.getMaxY() <= vpScene.getMaxY() + 1.0,
                "Reset button clipped in ScrollPane viewport: reset=" + resetBounds + ", viewport=" + vpScene);
        assertTrue(noteBounds.getMinY() >= vpScene.getMinY() - 1.0 && noteBounds.getMaxY() <= vpScene.getMaxY() + 1.0,
                "Disclaimer label clipped in ScrollPane viewport: note=" + noteBounds + ", viewport=" + vpScene);
    }

    private static void assertCourseTabNoOverflowOrTruncation(CourseTabView ctv) {
        Bounds ctvBounds = ctv.localToScene(ctv.getBoundsInLocal());
        SplitPane split = (SplitPane) ctv.lookup(".split-pane");
        assertNotNull(split);
        for (Node item : split.getItems()) {
            Bounds ib = item.localToScene(item.getBoundsInLocal());
            assertTrue(ib.getMaxX() <= ctvBounds.getMaxX() + 1.0,
                    "CourseTabView split child overflows CourseTabView: child=" + ib + ", ctv=" + ctvBounds);
        }
        Label sortLabel = ctv.lookupAll(".label").stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .filter(l -> "Sort".equals(l.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Sort label not found"));
        assertTrue(sortLabel.getWidth() >= sortLabel.prefWidth(-1) - 0.5,
                "Sort label truncated: actual=" + sortLabel.getWidth() + ", pref=" + sortLabel.prefWidth(-1));

        for (String btnText : List.of("+ New Note", "Import File", "Delete")) {
            Button btn = ctv.lookupAll(".button").stream()
                    .filter(Button.class::isInstance)
                    .map(Button.class::cast)
                    .filter(b -> btnText.equals(b.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(btnText + " button not found"));
            assertTrue(btn.getWidth() >= btn.prefWidth(-1) - 0.5,
                    btnText + " truncated: actual=" + btn.getWidth() + ", pref=" + btn.prefWidth(-1));
        }
        if (!split.getItems().isEmpty()) {
            Node editorPane = split.getItems().get(split.getItems().size() - 1);
            Label pathHeader = editorPane.lookupAll(".dim-label").stream()
                    .filter(Label.class::isInstance)
                    .map(Label.class::cast)
                    .filter(l -> l.getText() != null && (l.getText().contains("/") || "No file selected".equals(l.getText())))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("editorPane pathHeader not found"));
            assertTrue(pathHeader.getWidth() > 0.0, "editorPane pathHeader crushed to 0px");
        }
    }

    private static void assertWeekGridContainedAndUnclipped(CalendarTabView calendarTabView, boolean requireStackBlock) {
        WeekGridView grid = (WeekGridView) calendarTabView.lookupAll("*").stream()
                .filter(WeekGridView.class::isInstance)
                .findFirst()
                .orElseThrow();
        ScrollPane scroll = (ScrollPane) grid.lookup(".scroll-pane");
        assertNotNull(scroll);
        Bounds vpScene = scroll.localToScene(scroll.getViewportBounds());

        List<Node> headers = new ArrayList<>(grid.lookupAll(".day-header-cell"));
        assertEquals(7, headers.size(), "Expected 7 day headers");
        assertFalse(grid.lookupAll(".today-badge").isEmpty(), "Expected .today-badge in displayed current week");
        List<Node> columns = new ArrayList<>(grid.lookupAll(".day-column"));
        assertEquals(7, columns.size(), "Expected 7 day columns");
        for (int i = 0; i < headers.size(); i++) {
            Node hdr = headers.get(i);
            Bounds hb = hdr.localToScene(hdr.getBoundsInLocal());
            Bounds cb = columns.get(i).localToScene(columns.get(i).getBoundsInLocal());
            assertTrue(hb.getMaxX() <= vpScene.getMaxX() + 1.5,
                    "Day header[" + i + "] clipped horizontally: hdr=" + hb + ", col=" + cb
                            + ", gridW=" + grid.getWidth() + ", viewport=" + vpScene);
            for (Node n : hdr.lookupAll(".day-header-name")) {
                if (n instanceof Label lbl) {
                    assertTrue(lbl.getWidth() >= lbl.prefWidth(-1) - 0.5,
                            "Day header[" + i + "] name '" + lbl.getText() + "' truncated: actual="
                                    + lbl.getWidth() + ", pref=" + lbl.prefWidth(-1));
                }
            }
            for (Node n : hdr.lookupAll(".day-header-num")) {
                if (n instanceof Label lbl) {
                    assertTrue(lbl.getWidth() >= lbl.prefWidth(-1) - 0.5,
                            "Day header[" + i + "] num '" + lbl.getText() + "' truncated: actual="
                                    + lbl.getWidth() + ", pref=" + lbl.prefWidth(-1));
                }
            }
        }

        int stackCount = 0;
        for (Node col : columns) {
            Bounds colBounds = col.localToScene(col.getBoundsInLocal());
            for (Node card : col.lookupAll(".event-block")) {
                if (card.getStyleClass().contains("event-stack-block")) {
                    stackCount++;
                }
                Bounds cb = card.localToScene(card.getBoundsInLocal());
                assertTrue(cb.getMinX() >= colBounds.getMinX() - 1.5 && cb.getMaxX() <= colBounds.getMaxX() + 1.5,
                        "Event card overflows day column: card=" + cb + ", col=" + colBounds);
            }
            for (Node lineNode : col.lookupAll(".now-line")) {
                if (lineNode instanceof Line line) {
                    Bounds lb = line.localToScene(line.getBoundsInLocal());
                    assertTrue(lb.getMaxX() <= colBounds.getMaxX() + 1.5,
                            "nowLine overflows day column: line=" + lb + ", col=" + colBounds);
                }
            }
        }
        if (requireStackBlock) {
            assertTrue(stackCount >= 1, "Expected at least 1 collapsed .event-stack-block at narrow width");
        }
    }

    private static Path createSamplePptx(Path target, int slideCount) throws IOException {
        Files.createDirectories(target.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"></Types>"
                    .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            for (int i = 1; i <= slideCount; i++) {
                zos.putNextEntry(new ZipEntry("ppt/slides/slide" + i + ".xml"));
                String xml = "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
                        + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                        + "<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Slide Content " + i
                        + "</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>";
                zos.write(xml.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return target;
    }
}
