package com.calendarorganizer.e2e.tier3;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.LectureRenderModel;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.e2e.support.ProbeHelpers;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.UiTheme;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier 3 Cross-Feature Pairwise E2E Tests (14 pairwise combinations across EF1-EF11).
 * Uses only public APIs and {@link FxSceneLookup} without private-field reflection.
 */
@Tag("e2e")
@Tag("tier3")
public class CrossFeaturePairwiseE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;

    @Test
    void p1_calendarDoubleClickEditWithRenderPaneOpenAlongsideCalendar(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p1"), "CMPT 201");
                seededCourse.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            waitForEventCard(root, "CMPT 201 Lecture");

            // Open Render in Courses
            openCoursesAndStartRender(root, seededCourse.get());

            // Switch back to Calendar and confirm Render stays open side-by-side
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
            });

            // Double-click event card to open EventDialog while Render is open
            Node eventCard = findEventCard(root, "CMPT 201 Lecture");
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(eventCard),
                    modal -> {
                        Parent modalRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(modalRoot, null, "Event title", "title");
                        titleField.setText("CMPT 201 Lecture - Edited P1");
                        FxSceneLookup.clickButton(modalRoot, null, "Save", "OK");
                    },
                    TIMEOUT_MS
            );

            waitForEventCard(root, "CMPT 201 Lecture - Edited P1");

            // Verify persistence and continued non-overlapping coexistence
            LocalDate weekStart = session.getCalendarService().weekStartOf(LocalDate.now());
            List<CalendarEvent> persisted = session.getCalendarService().getEventsForWeek(weekStart);
            assertTrue(persisted.stream().anyMatch(e -> "CMPT 201 Lecture - Edited P1".equals(e.getTitle())),
                    "Edited title must persist in CalendarService");

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
            });
        }
    }

    @Test
    void p2_calendarInspectorToggleAndRenderPaneConflictResolution(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p2"), "CMPT 307");
                seededCourse.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> isInspectorEffectivelyVisible(root), TIMEOUT_MS,
                    "Calendar inspector initially visible");

            // Open Render in Courses (capture shared previewer while CourseTabView is attached) and switch to Calendar
            openCoursesAndStartRender(root, seededCourse.get());
            waitForRenderEntryCountAtLeast(root, 1);
            var previewer = findCourseTabPreviewer(session, null);
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.waitUntilOnFx(() -> isRenderVisible(root) && !isInspectorEffectivelyVisible(root),
                    TIMEOUT_MS, "Render stays open and conflicting Calendar inspector collapses (R4)");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(renderPane);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
                assertTrue(tryFindTopBarCloseRenderButton(root).isPresent(),
                        "Top-bar Close Render pill must be visible in Calendar mode (R4)");
            });

            // Click Panel while Render is open on Calendar: Render stays open, conflicting inspector stays closed,
            // top-bar Close Render pill stays visible, status bar instructs user, and zero layout overlap occurs (R4).
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> hasVisibleStatusLabel(root, "Close Render to open the Calendar panel."),
                    TIMEOUT_MS, "Status label displays R4 Panel conflict message");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(isRenderVisible(root),
                        "LectureRenderPane must stay open when Panel is clicked in Calendar+Render mode (R4)");
                assertFalse(isInspectorEffectivelyVisible(root),
                        "Conflicting Calendar inspector must stay closed while Render is open (R4)");
                assertTrue(tryFindTopBarCloseRenderButton(root).isPresent(),
                        "Top-bar Close Render pill must stay visible while Render is open (R4)");
                assertTrue(hasVisibleStatusLabel(root, "Close Render to open the Calendar panel."),
                        "Status label must report R4 Panel conflict message (R4)");
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(renderPane);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
            });

            // Close Render via top-bar Close Render pill in Calendar mode, verify cache release,
            // then verify Panel opens and toggles Calendar inspector cleanly without stuck controls.
            closeRenderFromTopBar(root);
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root), TIMEOUT_MS, "Render closed from Calendar top bar");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0,
                    TIMEOUT_MS, "PdfPageCache released on Close Render");

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> isInspectorEffectivelyVisible(root), TIMEOUT_MS,
                    "Inspector opens cleanly after Render closes");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node inspector = FxSceneLookup.findInspectorPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(inspector);
                FxSceneLookup.assertNoOverlap(weekGrid, inspector);
            });

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> !isInspectorEffectivelyVisible(root), TIMEOUT_MS,
                    "Panel toggles Calendar inspector closed cleanly");
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> isInspectorEffectivelyVisible(root), TIMEOUT_MS,
                    "Panel toggles Calendar inspector back open cleanly");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findWeekGrid(root), FxSceneLookup.findInspectorPane(root)));
        }
    }

    @Test
    void p3_coursesRailToggleWithRenderPaneAndScopeChange(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p3"), "MATH 232");
                seededCourse.set(assets.getCourse());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            openCoursesAndStartRender(root, seededCourse.get());

            // F6 auto-collapse: coursesRail collapses when Render opens
            FxTestHarness.waitUntilOnFx(() -> !isCoursesRailVisible(root), TIMEOUT_MS,
                    "Courses rail auto-collapsed when Render opened (F6)");

            // Toggle courses rail open and verify no overlap with Render pane
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> isCoursesRailVisible(root), TIMEOUT_MS, "Courses rail opened");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() -> {
                Node rail = FxSceneLookup.findCoursesRail(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertVisibleInScene(rail);
                FxSceneLookup.assertVisibleInScene(renderPane);
                FxSceneLookup.assertNoOverlap(rail, renderPane);
            });

            // Toggle courses rail closed again
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> !isCoursesRailVisible(root), TIMEOUT_MS, "Courses rail hidden");
            FxTestHarness.runOnFxAndWait(() -> FxSceneLookup.assertVisibleInScene(FxSceneLookup.findRenderPane(root)));

            // Change scope in LectureRenderPane (ALL_IN_COURSE -> CURRENT_SECTION -> SELECTED_FILE -> ALL_IN_COURSE)
            int allFileCount = waitForRenderFileHeaderCountAtLeast(root, 1);
            int allCount = waitForRenderEntryCountAtLeast(root, 1);
            selectRenderScope(root, LectureRenderModel.Scope.CURRENT_SECTION);
            int sectionFileCount = waitForRenderFileHeaderCountAtLeast(root, 1);
            int sectionCount = waitForRenderEntryCountAtLeast(root, 1);
            selectRenderScope(root, LectureRenderModel.Scope.SELECTED_FILE);
            int singleFileHeaderCount = waitForRenderFileHeaderCountAtLeast(root, 1);
            int singleFileCount = waitForRenderEntryCountAtLeast(root, 1);
            assertTrue(allFileCount > sectionFileCount && sectionFileCount > singleFileHeaderCount,
                    "Rendered file count should narrow across ALL_IN_COURSE (" + allFileCount
                            + ") > CURRENT_SECTION (" + sectionFileCount + ") > SELECTED_FILE (" + singleFileHeaderCount + ")");
            assertTrue(allCount >= sectionCount && sectionCount >= singleFileCount,
                    "Render entry count should narrow across ALL_IN_COURSE (" + allCount
                            + ") >= CURRENT_SECTION (" + sectionCount + ") >= SELECTED_FILE (" + singleFileCount + ")");

            selectRenderScope(root, LectureRenderModel.Scope.ALL_IN_COURSE);
            int restoredFileCount = waitForRenderFileHeaderCountAtLeast(root, allFileCount);
            int restoredCount = waitForRenderEntryCountAtLeast(root, allCount);
            assertEquals(allFileCount, restoredFileCount);
            assertTrue(restoredCount >= allCount,
                    "Restored ALL_IN_COURSE entry count (" + restoredCount + ") should be >= initial (" + allCount + ")");
        }
    }

    @Test
    void p5_multiPagePdfRenderCloseCleanupAndReRender(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        AtomicReference<CourseItem> pdfItemRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 454");
                Path pdfPath = E2eFixtureFactory.createFivePagePdf(
                        tempDir.resolve("staging-p5/five-page.pdf"), "CMPT 454 Transactions");
                CourseItem pdf = s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdfPath);
                seededCourse.set(c);
                pdfItemRef.set(pdf);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            openCoursesAndStartRender(root, seededCourse.get());

            int entryCount = waitForRenderEntryCountAtLeast(root, 5);
            assertTrue(entryCount >= 5, "Expected at least 5 entries for 5-page PDF");

            // Wait for active page render to populate PdfPageCache before Close Render
            var previewer = findCourseTabPreviewer(session, pdfItemRef.get());
            assertNotNull(previewer);
            FxTestHarness.waitUntil(() -> {
                var cache = previewer.getPdfRenderService().getPageCache();
                return cache.size() >= 1 && cache.currentBytes() > 0L;
            }, TIMEOUT_MS, "PdfPageCache populated before Close Render");

            // Close Render and verify full cleanup
            closeRenderFromUi(root);
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root), TIMEOUT_MS, "Render pane closed");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0,
                    TIMEOUT_MS, "PdfPageCache cleared on Close Render");
            assertEquals(0L, previewer.getPdfRenderService().getPageCache().currentBytes());

            // Re-Render the same course and confirm clean reload
            FxSceneLookup.clickButton(root, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> isRenderVisible(root), TIMEOUT_MS, "Render reopened");
            int reloadedCount = waitForRenderEntryCountAtLeast(root, 5);
            assertEquals(entryCount, reloadedCount);
        }
    }

    @Test
    void p6_themeSwitchPaperMidnightCharcoalWithEventDialogAndRenderPane(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p6"), "PHIL 120");
                seededCourse.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            openCoursesAndStartRender(root, seededCourse.get());
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);

            for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.MIDNIGHT, UiTheme.CHARCOAL)) {
                // Switch theme inside SettingsDialog
                FxTestHarness.openModalAndAct(
                        () -> FxSceneLookup.clickButton(root, "settingsBtn", "Settings"),
                        modal -> {
                            Parent modalRoot = modal.getScene().getRoot();
                            ComboBox<UiTheme> themeBox = findComboBoxWithItem(modalRoot, UiTheme.PAPER);
                            themeBox.setValue(theme);
                            FxSceneLookup.clickButton(modalRoot, null, "Close");
                        },
                        TIMEOUT_MS
                );

                FxTestHarness.waitUntilOnFx(
                        () -> root.getStyleClass().contains(theme.getStyleClass()),
                        TIMEOUT_MS,
                        "MainWindow applied " + theme.getStyleClass()
                );
                FxTestHarness.runOnFxAndWait(() ->
                        FxSceneLookup.assertVisibleInScene(FxSceneLookup.findRenderPane(root)));

                // Open EventDialog and verify it inherits the active theme CSS class
                FxTestHarness.openModalAndAct(
                        () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                        modal -> {
                            Parent modalRoot = modal.getScene().getRoot();
                            boolean hasThemeClass = modalRoot.getStyleClass().contains(theme.getStyleClass())
                                    || !modalRoot.lookupAll("." + theme.getStyleClass()).isEmpty();
                            assertTrue(hasThemeClass,
                                    "EventDialog should have style class " + theme.getStyleClass());
                            FxSceneLookup.clickButton(modalRoot, null, "Cancel");
                        },
                        TIMEOUT_MS
                );
            }
        }
    }

    @Test
    void p7_fullscreenF11EscWithRenderOpenAndTabSwitching(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p7"), "PHYS 140");
                seededCourse.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Stage stage = session.getStage();
            openCoursesAndStartRender(root, seededCourse.get());

            // Enter Render fullscreen via F11
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.F11));
            FxTestHarness.waitUntilOnFx(
                    () -> stage.isFullScreen() && root.getTop() == null && root.getBottom() == null,
                    TIMEOUT_MS,
                    "Render fullscreen entered on F11"
            );

            // Exit fullscreen via Esc
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.ESCAPE));
            FxTestHarness.waitUntilOnFx(
                    () -> !stage.isFullScreen() && root.getTop() != null && root.getBottom() != null,
                    TIMEOUT_MS,
                    "Render fullscreen exited on Esc"
            );
            FxTestHarness.pumpFxEvents(3);

            // Switch to Calendar with Render still open, then test F11 / Esc again
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findWeekGrid(root), FxSceneLookup.findRenderPane(root)));

            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.F11));
            FxTestHarness.waitUntilOnFx(
                    () -> stage.isFullScreen() && root.getTop() == null && root.getBottom() == null,
                    TIMEOUT_MS,
                    "Render fullscreen entered from Calendar tab"
            );
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.ESCAPE));
            FxTestHarness.waitUntilOnFx(
                    () -> !stage.isFullScreen() && root.getTop() != null,
                    TIMEOUT_MS,
                    "Render fullscreen exited back to Calendar + Render split"
            );
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findWeekGrid(root), FxSceneLookup.findRenderPane(root)));
        }
    }

    @Test
    void p9_nlpQuickAddWithCalendarLayerVisibilityAndWeekNavigation(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow root = session.getMainWindow();
            List<CalendarLayer> layers = session.getCalendarService().findAllCalendars();
            assertTrue(layers.size() >= 2, "Expected at least 2 default calendar layers");

            // Use RULES parser mode for deterministic offline NLP quick-add
            FxTestHarness.runOnFxAndWait(() -> {
                ComboBox<ParserMode> modeBox = findComboBoxWithItem(root, ParserMode.RULES);
                modeBox.setValue(ParserMode.RULES);
                TextField sentenceField = FxSceneLookup.findTextField(root, "sentenceField", "Ask Gemini", "schedule");
                sentenceField.setText("study today 14:00-15:30");
            });
            FxSceneLookup.clickButton(root, "addSentenceBtn", "Add");

            waitForEventCard(root, "Study");

            // Select a different layer and click "Only" to hide the target layer's event
            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CalendarLayer> calList = findCalendarsListView(root);
                assertTrue(calList.getItems().size() >= 2);
                calList.getSelectionModel().select(1);
            });
            FxSceneLookup.clickButton(root, null, "Only");
            FxTestHarness.waitUntilOnFx(() -> tryFindEventCard(root, "Study").isEmpty(),
                    TIMEOUT_MS, "Event hidden when another layer isolated with Only");

            // Click "All" to restore visibility
            FxSceneLookup.clickButton(root, null, "All");
            waitForEventCard(root, "Study");

            // Navigate next week and back to Today
            String initialHeader = getCalendarWeekHeaderText(root);
            clickCalendarWeekArrow(root, ">");
            FxTestHarness.waitUntilOnFx(() -> !getCalendarWeekHeaderText(root).equals(initialHeader),
                    TIMEOUT_MS, "Week header updated on next week");

            clickCalendarToday(root);
            FxTestHarness.waitUntilOnFx(() -> getCalendarWeekHeaderText(root).equals(initialHeader),
                    TIMEOUT_MS, "Week header restored on Today");
            waitForEventCard(root, "Study");
        }
    }

    @Test
    void p10_icsImportWeeklyRecurringDoubleClickEditAndExportRoundtrip(@TempDir Path tempDir) throws Exception {
        Path icsIn = tempDir.resolve("semester.ics");
        LocalDate weekStart = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        E2eFixtureFactory.createIcsSingleAndWeekly(icsIn, weekStart);

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCalendarService().importIcsFile(icsIn, 1L);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            waitForEventCard(root, "Systems Design Seminar");
            waitForEventCard(root, "Weekly Algorithms Lab");

            // Double-click imported single event and edit title
            Node singleCard = findEventCard(root, "Systems Design Seminar");
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(singleCard),
                    modal -> {
                        Parent modalRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(modalRoot, null, "Event title", "title");
                        titleField.setText("Systems Design Seminar - Updated");
                        FxSceneLookup.clickButton(modalRoot, null, "Save", "OK");
                    },
                    TIMEOUT_MS
            );

            waitForEventCard(root, "Systems Design Seminar - Updated");

            // Export ICS and verify roundtrip content
            Path icsOut = tempDir.resolve("exported-roundtrip.ics");
            session.getCalendarService().exportIcsFile(icsOut);
            String exported = Files.readString(icsOut);
            assertTrue(exported.contains("Systems Design Seminar - Updated"),
                    "Exported ICS must contain edited event summary");
            assertTrue(exported.contains("Weekly Algorithms Lab"),
                    "Exported ICS must contain imported recurring rule summary");
            assertTrue(exported.contains("RRULE:FREQ=WEEKLY"),
                    "Exported ICS must preserve weekly RRULE");
        }
    }

    @Test
    void p11_pptxAndPngPreviewNonPrerenderingThreadAuditAndTabSwitch(@TempDir Path tempDir) throws Exception {
        AtomicReference<E2eFixtureFactory.SeededCourseAssets> assetsRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p11"), "CMPT 354");
                Path bigPdf = E2eFixtureFactory.createTwentyPagePdf(
                        tempDir.resolve("staging-p11/big-20p.pdf"), "CMPT 354 Big Lecture");
                s.getCourseManager().importExternalFile(assets.getCourse(), CourseSection.LECTURES, bigPdf);
                assetsRef.set(assets);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            switchToCourses(root);
            selectCourseInCoursesTab(root, assetsRef.get().getCourse());

            // Select PPTX and step through slides
            selectItemInCoursesTab(root, assetsRef.get().getPptxItem().getFileName());
            FxTestHarness.waitUntilOnFx(() -> {
                List<Node> areas = FxSceneLookup.findAll(root,
                        n -> n instanceof TextArea ta && ta.getText().contains("Binary Heap Invariants"));
                return !areas.isEmpty();
            }, TIMEOUT_MS, "PPTX slide 1 preview displayed");

            FxSceneLookup.clickButton(root, null, "Next >");
            FxTestHarness.waitUntilOnFx(() -> {
                List<Node> areas = FxSceneLookup.findAll(root,
                        n -> n instanceof TextArea ta && ta.getText().contains("Remember bottom-up build complexity proof."));
                return !areas.isEmpty();
            }, TIMEOUT_MS, "PPTX slide 2 notes displayed");

            // Select PNG and verify ImageView loaded
            selectItemInCoursesTab(root, assetsRef.get().getPngItem().getFileName());
            FxTestHarness.waitUntilOnFx(() -> {
                List<Node> imgs = FxSceneLookup.findAll(root, n -> n instanceof ImageView iv
                        && FxSceneLookup.isEffectivelyVisible(iv)
                        && iv.getImage() != null && iv.getImage().getWidth() > 0);
                return !imgs.isEmpty();
            }, TIMEOUT_MS, "PNG image preview displayed");

            // Non-prerendering verification: 20-page PDF was never selected, so PdfPageCache must stay empty
            var previewer = findCourseTabPreviewer(session, assetsRef.get().getPdfItem());
            assertEquals(0, previewer.getPdfRenderService().getPageCache().size(),
                    "Unrequested 20-page PDF must NOT be prerendered into PdfPageCache");

            int baselineThreads = ProbeHelpers.countAppThreads();
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            switchToCourses(root);
            FxTestHarness.pumpFxEvents(3);

            int afterSwitchThreads = ProbeHelpers.countAppThreads();
            assertTrue(afterSwitchThreads <= Math.max(baselineThreads + 2, 12),
                    "App background threads should stay minimal across tab switches: "
                            + ProbeHelpers.listAppThreadNames());
        }
    }

    @Test
    void p12_deletedActiveCourseWithRenderOpenAndTabSwitch(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> alphaRef = new AtomicReference<>();
        AtomicReference<CourseItem> alphaPdfRef = new AtomicReference<>();
        AtomicReference<Course> betaRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets alpha = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p12a"), "Course Alpha");
                Course beta = s.getCourseManager().createCourse("Course Beta");
                s.getCourseManager().createItem(beta, CourseSection.NOTES, "beta-note", "# Beta Note\nKeep me.");
                alphaRef.set(alpha.getCourse());
                alphaPdfRef.set(alpha.getPdfItem());
                betaRef.set(beta);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            openCoursesAndStartRender(root, alphaRef.get(), alphaPdfRef.get().getFileName());
            waitForRenderEntryCountAtLeast(root, 1);
            var previewer = findCourseTabPreviewer(session, alphaPdfRef.get());
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() >= 1,
                    TIMEOUT_MS, "PdfPageCache populated before deleting Course Alpha");

            // Delete Course Alpha while Render is actively open on it (re-open coursesRail if auto-collapsed by F6)
            if (!FxTestHarness.callOnFxAndWait(() -> isCoursesRailVisible(root))) {
                FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
                FxTestHarness.waitUntilOnFx(() -> isCoursesRailVisible(root), TIMEOUT_MS,
                        "Courses rail reopened before Delete Course");
                FxTestHarness.pumpFxEvents(3);
                FxTestHarness.runOnFxAndWait(() ->
                        FxSceneLookup.assertNoOverlap(FxSceneLookup.findCoursesRail(root), FxSceneLookup.findRenderPane(root)));
            }
            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "Delete Course"),
                    modal -> FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "OK", "Yes"),
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntil(() -> {
                try {
                    return session.getCourseManager().listCourses().stream()
                            .noneMatch(c -> c.getFolderName().equals(alphaRef.get().getFolderName()));
                } catch (Exception ex) {
                    return false;
                }
            }, TIMEOUT_MS, "Course Alpha deleted from disk");

            // Immediately verify Render closes and PdfPageCache is released before switching tabs
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root),
                    TIMEOUT_MS, "Render pane closes immediately on deleting active course");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0
                            && previewer.getPdfRenderService().getPageCache().currentBytes() == 0L,
                    TIMEOUT_MS, "PdfPageCache released immediately on deleting active course");

            // Switch across Calendar -> Courses without stale crash
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.waitUntilOnFx(() -> {
                ListView<Course> courseList = findCoursesListView(root);
                return courseList.getItems().size() == 1
                        && courseList.getItems().get(0).getFolderName().equals(betaRef.get().getFolderName());
            }, TIMEOUT_MS, "Course Beta remains cleanly selected in Courses tab");
            assertFalse(FxTestHarness.callOnFxAndWait(() -> isRenderVisible(root)),
                    "Render pane must remain closed after tab switches");
        }
    }

    @Test
    void p13_settingsDialogDbStatsOptimizeAndCalendarGridRefresh(@TempDir Path tempDir) throws Exception {
        LocalDate today = LocalDate.now();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            CalendarService cs = s.getCalendarService();
            cs.saveManualEvent(new CalendarEvent(
                    0L, null,
                    "Current Week Review P13",
                    LocalDateTime.of(today, LocalTime.of(20, 0)),
                    LocalDateTime.of(today, LocalTime.of(21, 0)),
                    EventCategory.STUDY,
                    EventSource.MANUAL,
                    "Keep me",
                    1L,
                    EventColor.BLUE
            ));
            // Seed a past event 30 days ago to be cleaned by Clear Past Events
            LocalDate past = today.minusDays(30);
            cs.saveManualEvent(new CalendarEvent(
                    0L, null,
                    "Old Past Event P13",
                    LocalDateTime.of(past, LocalTime.of(10, 0)),
                    LocalDateTime.of(past, LocalTime.of(11, 0)),
                    EventCategory.WORK,
                    EventSource.MANUAL,
                    "Old note",
                    1L,
                    EventColor.SLATE
            ));
        })) {
            MainWindow root = session.getMainWindow();
            waitForEventCard(root, "Current Week Review P13");
            long totalBefore = session.getCalendarService().getStorageStats().getEventCount();
            assertEquals(2L, totalBefore);

            // Drive SettingsDialog async background operations cleanly from test thread
            driveModalAcrossAsyncSteps(
                    () -> FxSceneLookup.clickButton(root, "settingsBtn", "Settings"),
                    modal -> {
                        Parent modalRoot = modal.getScene().getRoot();
                        FxTestHarness.waitUntilOnFx(() -> {
                            Optional<Label> statsLbl = FxSceneLookup.tryFindLabelWithText(modalRoot, "Events:");
                            return statsLbl.isPresent() && statsLbl.get().getText().contains("Rules:");
                        }, TIMEOUT_MS, "SettingsDialog DB stats loaded");

                        FxSceneLookup.clickButton(modalRoot, null, "Clear Past Events");
                        FxTestHarness.waitUntilOnFx(() ->
                                        FxSceneLookup.tryFindLabelWithText(modalRoot, "Removed").isPresent(),
                                TIMEOUT_MS, "Clear Past Events completed");

                        FxSceneLookup.clickButton(modalRoot, null, "Optimize & Compact Database");
                        FxTestHarness.waitUntilOnFx(() ->
                                        FxSceneLookup.tryFindLabelWithText(modalRoot, "Database compacted").isPresent(),
                                TIMEOUT_MS, "Optimize & Compact Database completed");

                        FxSceneLookup.clickButton(modalRoot, null, "Close");
                    }
            );

            // Verify today's event remains on Calendar grid and past event is removed
            waitForEventCard(root, "Current Week Review P13");
            long totalAfter = session.getCalendarService().getStorageStats().getEventCount();
            assertEquals(1L, totalAfter, "Expected past event removed while keeping today's event");
        }
    }

    @Test
    void p14_maximizedStageAndFullscreenEnterExitLayoutBoundsCheck(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> seededCourse = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-p14"), "STAT 270");
                seededCourse.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Stage stage = session.getStage();

            FxTestHarness.runOnFxAndWait(() -> stage.setMaximized(true));
            FxTestHarness.waitUntilOnFx(stage::isMaximized, TIMEOUT_MS, "Stage maximized before entering fullscreen");

            openCoursesAndStartRender(root, seededCourse.get());
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            // Enter fullscreen from maximized state
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.F11));
            FxTestHarness.waitUntilOnFx(
                    () -> stage.isFullScreen() && root.getTop() == null && root.getBottom() == null,
                    TIMEOUT_MS,
                    "Fullscreen entered from maximized stage"
            );

            // Exit fullscreen and verify layout bounds and non-overlap
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.ESCAPE));
            FxTestHarness.waitUntilOnFx(
                    () -> !stage.isFullScreen() && root.getTop() != null && root.getBottom() != null,
                    TIMEOUT_MS,
                    "Fullscreen exited cleanly"
            );
            FxTestHarness.waitUntilOnFx(stage::isMaximized, TIMEOUT_MS, "Pre-fullscreen maximized state restored on Esc");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                FxSceneLookup.assertVisibleInScene(root.getTop());
                FxSceneLookup.assertVisibleInScene(root.getBottom());
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
                FxSceneLookup.assertNoOverlap(root.getTop(), weekGrid);
                FxSceneLookup.assertNoOverlap(weekGrid, root.getBottom());
            });
        }
    }

    // ==================== Shared Opaque-Box Helpers ====================

    private static void switchToCourses(MainWindow root) {
        FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
        FxTestHarness.waitUntilOnFx(() ->
                        FxSceneLookup.tryFindButton(root, null, "Notes")
                                .map(FxSceneLookup::isEffectivelyVisible).orElse(false)
                                && FxSceneLookup.tryFindButton(root, "renderBtn", "Render", "Close Render")
                                .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                TIMEOUT_MS, "Courses tab controls attached and visible in scene");
        FxTestHarness.pumpFxEvents(2);
    }

    private static void openCoursesAndStartRender(MainWindow root, Course targetCourse) {
        openCoursesAndStartRender(root, targetCourse, null);
    }

    private static void openCoursesAndStartRender(MainWindow root, Course targetCourse, String preferredItemFileName) {
        switchToCourses(root);
        selectCourseInCoursesTab(root, targetCourse);
        if (preferredItemFileName != null && !preferredItemFileName.isBlank()) {
            selectItemInCoursesTab(root, preferredItemFileName);
        }
        FxTestHarness.waitUntilOnFx(() -> {
            Optional<ButtonBase> btn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render", "Close Render");
            return btn.isPresent() && FxSceneLookup.isEffectivelyVisible(btn.get()) && !btn.get().isDisabled();
        }, TIMEOUT_MS, "Render button enabled");
        FxSceneLookup.clickButton(root, "renderBtn", "Render");
        FxTestHarness.waitUntilOnFx(() -> isRenderVisible(root), TIMEOUT_MS, "Render pane visible");
    }

    private static Optional<ButtonBase> tryFindTopBarCloseRenderButton(Parent root) {
        Optional<Node> topBar = FxSceneLookup.findByIdOrFallback(root, null,
                n -> n.getStyleClass().contains("lc-topbar"));
        if (topBar.isEmpty() || !(topBar.get() instanceof Parent topBarParent)) {
            return Optional.empty();
        }
        List<Node> matches = FxSceneLookup.findAll(topBarParent, n -> {
            if (!(n instanceof ButtonBase b) || !FxSceneLookup.isEffectivelyVisible(b)) {
                return false;
            }
            if ("closeRenderBtn".equals(b.getId())) {
                return true;
            }
            String text = b.getText() == null ? "" : b.getText().trim();
            String acc = b.getAccessibleText() == null ? "" : b.getAccessibleText().trim();
            return "Close Render".equalsIgnoreCase(text) || "Close Render".equalsIgnoreCase(acc);
        });
        return matches.isEmpty() ? Optional.empty() : Optional.of((ButtonBase) matches.get(0));
    }

    private static void closeRenderFromTopBar(MainWindow root) {
        ButtonBase closeBtn = FxTestHarness.callOnFxAndWait(() -> tryFindTopBarCloseRenderButton(root)
                .orElseThrow(() -> new AssertionError(
                        "Top-bar Close Render pill (#closeRenderBtn / 'Close Render') must be visible in .lc-topbar")));
        FxSceneLookup.clickButton(closeBtn);
    }

    private static void closeRenderFromUi(MainWindow root) {
        Optional<ButtonBase> topClose = FxTestHarness.callOnFxAndWait(() -> tryFindTopBarCloseRenderButton(root));
        if (topClose.isPresent()) {
            FxSceneLookup.clickButton(topClose.get());
        } else {
            Node rp = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(root));
            FxSceneLookup.clickButton((Parent) rp, "closeRenderBtn", "✕ Close", "Close Render");
        }
    }

    private static boolean isRenderVisible(Parent root) {
        Optional<Node> rp = FxSceneLookup.tryFindRenderPane(root);
        return rp.isPresent() && FxSceneLookup.isEffectivelyVisible(rp.get());
    }

    private static boolean isInspectorEffectivelyVisible(Parent root) {
        Optional<Node> insp = FxSceneLookup.tryFindInspectorPane(root);
        return insp.isPresent() && FxSceneLookup.isEffectivelyVisible(insp.get());
    }

    private static boolean isCoursesRailVisible(Parent root) {
        Optional<Node> rail = FxSceneLookup.tryFindCoursesRail(root);
        return rail.isPresent() && FxSceneLookup.isEffectivelyVisible(rail.get());
    }

    private static boolean hasVisibleStatusLabel(Parent root, String expectedText) {
        return !FxSceneLookup.findAll(root, n -> n instanceof Label lbl
                && lbl.getStyleClass().contains("status-label")
                && FxSceneLookup.isEffectivelyVisible(lbl)
                && expectedText.equals(lbl.getText())).isEmpty();
    }

    private static void selectCourseInCoursesTab(Parent root, Course course) {
        FxTestHarness.waitUntilOnFx(() -> {
            ListView<Course> lv = findCoursesListView(root);
            return lv != null && lv.getItems().stream().anyMatch(c -> c.getFolderName().equals(course.getFolderName()));
        }, TIMEOUT_MS, "Courses list populated with " + course.getDisplayName());

        FxTestHarness.runOnFxAndWait(() -> {
            ListView<Course> lv = findCoursesListView(root);
            for (Course c : lv.getItems()) {
                if (c.getFolderName().equals(course.getFolderName())) {
                    lv.getSelectionModel().select(c);
                    break;
                }
            }
        });
    }

    private static void selectItemInCoursesTab(Parent root, String fileName) {
        FxTestHarness.waitUntilOnFx(() -> {
            ListView<CourseItem> lv = findCourseItemsListView(root);
            return lv != null && lv.getItems().stream().anyMatch(i -> i.getFileName().equals(fileName));
        }, TIMEOUT_MS, "Course items populated with " + fileName);

        FxTestHarness.runOnFxAndWait(() -> {
            ListView<CourseItem> lv = findCourseItemsListView(root);
            for (CourseItem item : lv.getItems()) {
                if (item.getFileName().equals(fileName)) {
                    lv.getSelectionModel().select(item);
                    break;
                }
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static ListView<Course> findCoursesListView(Parent root) {
        Node rail = FxSceneLookup.findCoursesRail(root);
        List<Node> lists = FxSceneLookup.findAll((Parent) rail, ListView.class::isInstance);
        return lists.isEmpty() ? null : (ListView<Course>) lists.get(0);
    }

    @SuppressWarnings("unchecked")
    private static ListView<CourseItem> findCourseItemsListView(Parent root) {
        Node courseTab = FxSceneLookup.findAll(root, n -> "CourseTabView".equals(n.getClass().getSimpleName()))
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("CourseTabView not found"));
        Node rail = FxSceneLookup.tryFindCoursesRail(root).orElse(null);
        List<Node> lists = FxSceneLookup.findAll((Parent) courseTab, n -> {
            if (!(n instanceof ListView<?> lv)) {
                return false;
            }
            if (lv.getStyleClass().contains("pdf-pages-list")) {
                return false;
            }
            return rail == null || !isDescendantOf(lv, rail);
        });
        return lists.isEmpty() ? null : (ListView<CourseItem>) lists.get(0);
    }

    @SuppressWarnings("unchecked")
    private static ListView<CalendarLayer> findCalendarsListView(Parent root) {
        Node inspector = FxSceneLookup.findInspectorPane(root);
        List<Node> lists = FxSceneLookup.findAll((Parent) inspector,
                n -> n instanceof ListView<?> lv && !lv.getStyleClass().contains("cluster-events-list"));
        if (lists.isEmpty()) {
            throw new AssertionError("Could not find Calendars ListView in inspector");
        }
        return (ListView<CalendarLayer>) lists.get(0);
    }

    private static TextArea findEditableCoursesMarkdownEditor(Parent root) {
        Node courseTab = FxSceneLookup.findAll(root, n -> "CourseTabView".equals(n.getClass().getSimpleName()))
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("CourseTabView not found"));
        List<Node> areas = FxSceneLookup.findAll((Parent) courseTab,
                n -> n instanceof TextArea ta && ta.isEditable() && ta.getStyleClass().contains("markdown-editor"));
        if (areas.isEmpty()) {
            throw new AssertionError("Could not find editable markdown editor in CourseTabView");
        }
        return (TextArea) areas.get(0);
    }

    private static Node findNotesWorkspacePane(Parent root) {
        return FxSceneLookup.findAll(root, n -> "NotesWorkspacePane".equals(n.getClass().getSimpleName()))
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("Could not find NotesWorkspacePane"));
    }

    private static int waitForRenderEntryCountAtLeast(Parent root, int minEntries) {
        FxTestHarness.waitUntilOnFx(() -> {
            Optional<Node> rp = FxSceneLookup.tryFindRenderPane(root);
            if (rp.isEmpty()) {
                return false;
            }
            Optional<ListView<?>> lv = FxSceneLookup.tryFindListViewWithStyle((Parent) rp.get(), "pdf-pages-list");
            return lv.isPresent() && lv.get().getItems().size() >= minEntries;
        }, TIMEOUT_MS, "Render entries list >= " + minEntries);

        return FxTestHarness.callOnFxAndWait(() -> {
            Node rp = FxSceneLookup.findRenderPane(root);
            return FxSceneLookup.tryFindListViewWithStyle((Parent) rp, "pdf-pages-list")
                    .map(lv -> lv.getItems().size()).orElse(0);
        });
    }

    private static int waitForRenderFileHeaderCountAtLeast(Parent root, int minHeaders) {
        FxTestHarness.waitUntilOnFx(() -> countRenderFileHeaders(root) >= minHeaders,
                TIMEOUT_MS, "Render file header count >= " + minHeaders);
        return FxTestHarness.callOnFxAndWait(() -> countRenderFileHeaders(root));
    }

    private static int countRenderFileHeaders(Parent root) {
        Optional<Node> rp = FxSceneLookup.tryFindRenderPane(root);
        if (rp.isEmpty()) {
            return 0;
        }
        Optional<ListView<?>> lv = FxSceneLookup.tryFindListViewWithStyle((Parent) rp.get(), "pdf-pages-list");
        if (lv.isEmpty()) {
            return 0;
        }
        int headers = 0;
        for (Object item : lv.get().getItems()) {
            if (item instanceof LectureRenderModel.RenderEntry entry
                    && entry.getEntryKind() == LectureRenderModel.EntryKind.FILE_HEADER) {
                headers++;
            }
        }
        return headers;
    }

    @SuppressWarnings("unchecked")
    private static void selectRenderScope(Parent root, LectureRenderModel.Scope scope) {
        FxTestHarness.runOnFxAndWait(() -> {
            Node rp = FxSceneLookup.findRenderPane(root);
            ComboBox<LectureRenderModel.Scope> scopeBox = findComboBoxWithItem((Parent) rp, LectureRenderModel.Scope.ALL_IN_COURSE);
            scopeBox.setValue(scope);
        });
        FxTestHarness.pumpFxEvents(2);
    }

    @SuppressWarnings("unchecked")
    private static <T> ComboBox<T> findComboBoxWithItem(Parent root, T sampleItem) {
        List<Node> combos = FxSceneLookup.findAll(root, n -> {
            if (!(n instanceof ComboBox<?> cb)) {
                return false;
            }
            return cb.getItems().contains(sampleItem);
        });
        if (combos.isEmpty()) {
            throw new AssertionError("Could not find ComboBox containing " + sampleItem);
        }
        return (ComboBox<T>) combos.get(0);
    }

    private static com.calendarorganizer.course.CourseFilePreviewer findCourseTabPreviewer(
            FxTestHarness.AppSession session, CourseItem item) {
        return FxTestHarness.callOnFxAndWait(() -> {
            List<Node> views = FxSceneLookup.findAll(session.getMainWindow(),
                    n -> n instanceof com.calendarorganizer.ui.CourseTabView);
            if (views.isEmpty()) {
                throw new AssertionError("CourseTabView is not attached to MainWindow; capture previewer while on Courses tab");
            }
            return ((com.calendarorganizer.ui.CourseTabView) views.get(0)).getPreviewer();
        });
    }

    private static Optional<Node> tryFindEventCard(Parent root, String titleSubstring) {
        Optional<Node> gridOpt = FxSceneLookup.tryFindWeekGrid(root);
        if (gridOpt.isEmpty() || !(gridOpt.get() instanceof Parent grid)) {
            return Optional.empty();
        }
        String needle = titleSubstring.toLowerCase(Locale.ROOT);
        List<Node> cards = FxSceneLookup.findAll(grid, n -> {
            if (!n.getStyleClass().contains("event-block") || !FxSceneLookup.isEffectivelyVisible(n)) {
                return false;
            }
            if (n.getUserData() instanceof CalendarEvent ev && ev.getTitle() != null
                    && ev.getTitle().toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
            if (n instanceof Parent p) {
                return FxSceneLookup.tryFindLabelWithText(p, titleSubstring).isPresent();
            }
            return false;
        });
        return cards.isEmpty() ? Optional.empty() : Optional.of(cards.get(0));
    }

    private static Node findEventCard(Parent root, String titleSubstring) {
        return FxTestHarness.callOnFxAndWait(() -> tryFindEventCard(root, titleSubstring)
                .orElseThrow(() -> new AssertionError("Could not find event card matching: " + titleSubstring)));
    }

    private static void waitForEventCard(Parent root, String titleSubstring) {
        FxTestHarness.waitUntilOnFx(() -> tryFindEventCard(root, titleSubstring).isPresent(),
                TIMEOUT_MS, "Event card visible: " + titleSubstring);
    }

    private static void fireDoubleClick(Node target) {
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_PRESSED, 1, true));
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_RELEASED, 1, false));
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_CLICKED, 1, false));
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_PRESSED, 2, true));
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_RELEASED, 2, false));
        Event.fireEvent(target, mouseEvent(MouseEvent.MOUSE_CLICKED, 2, false));
    }

    private static MouseEvent mouseEvent(javafx.event.EventType<MouseEvent> type, int clickCount, boolean primaryDown) {
        return new MouseEvent(type, 10, 10, 10, 10, MouseButton.PRIMARY, clickCount,
                false, false, false, false, primaryDown, false, false, true, false, false, null);
    }

    private static void fireKey(Node target, KeyCode code) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static String getCalendarWeekHeaderText(Parent root) {
        return FxTestHarness.callOnFxAndWait(() -> {
            for (String fxId : List.of("weekLabel", "calendarWeekLabel")) {
                Optional<Node> byId = FxSceneLookup.findByIdOrFallback(root, fxId, null);
                if (byId.isPresent() && byId.get() instanceof Label lbl
                        && FxSceneLookup.isEffectivelyVisible(lbl)
                        && lbl.getText() != null && !lbl.getText().isBlank()) {
                    return lbl.getText();
                }
            }

            List<Parent> scopes = new java.util.ArrayList<>();
            FxSceneLookup.findAll(root, n -> "CalendarTabView".equals(n.getClass().getSimpleName()))
                    .stream().filter(Parent.class::isInstance).map(Parent.class::cast).forEach(scopes::add);
            FxSceneLookup.findByIdOrFallback(root, null, n -> n.getStyleClass().contains("lc-bottombar"))
                    .filter(Parent.class::isInstance).map(Parent.class::cast).ifPresent(scopes::add);
            Optional<ButtonBase> todayOpt = FxSceneLookup.tryFindButton(root, "todayBtn", "Today");
            if (todayOpt.isPresent()) {
                Parent p1 = todayOpt.get().getParent();
                if (p1 != null && p1 != root && !"LectureRenderPane".equals(p1.getClass().getSimpleName())) {
                    scopes.add(p1);
                    Parent p2 = p1.getParent();
                    if (p2 != null && p2 != root && !"LectureRenderPane".equals(p2.getClass().getSimpleName())) {
                        scopes.add(p2);
                    }
                }
            }

            Label fallbackMatch = null;
            for (Parent scope : scopes) {
                List<Node> labels = FxSceneLookup.findAll(scope, n -> n instanceof Label lbl
                        && FxSceneLookup.isEffectivelyVisible(lbl)
                        && isWeekRangeText(lbl.getText()));
                for (Node n : labels) {
                    Label lbl = (Label) n;
                    if (lbl.getStyleClass().contains("section-heading")) {
                        return lbl.getText();
                    }
                    if (fallbackMatch == null) {
                        fallbackMatch = lbl;
                    }
                }
            }
            if (fallbackMatch != null) {
                return fallbackMatch.getText();
            }
            throw new AssertionError("Could not find Calendar week range header label");
        });
    }

    private static boolean isWeekRangeText(String text) {
        if (text == null) {
            return false;
        }
        return (text.contains("–") || text.contains("-")) && text.matches(".*\\d{4}.*");
    }

    private static void clickCalendarWeekArrow(Parent root, String arrowText) {
        ButtonBase arrowBtn = FxTestHarness.callOnFxAndWait(() -> {
            ButtonBase today = FxSceneLookup.findButton(root, "todayBtn", "Today");
            Parent p1 = today.getParent();
            if (p1 != null && !"LectureRenderPane".equals(p1.getClass().getSimpleName())) {
                Optional<ButtonBase> btn = FxSceneLookup.tryFindButton(p1, null, arrowText);
                if (btn.isPresent()) {
                    return btn.get();
                }
                Parent p2 = p1.getParent();
                if (p2 != null && p2 != root && !"LectureRenderPane".equals(p2.getClass().getSimpleName())) {
                    btn = FxSceneLookup.tryFindButton(p2, null, arrowText);
                    if (btn.isPresent()) {
                        return btn.get();
                    }
                }
            }
            throw new AssertionError("Could not find Calendar week arrow button '" + arrowText + "' near Today button");
        });
        FxSceneLookup.clickButton(arrowBtn);
    }

    private static void clickCalendarToday(Parent root) {
        FxSceneLookup.clickButton(root, "todayBtn", "Today");
    }

    private static boolean isDescendantOf(Node candidate, Node potentialAncestor) {
        Node cur = candidate;
        while (cur != null) {
            if (cur == potentialAncestor) {
                return true;
            }
            cur = cur.getParent();
        }
        return false;
    }

    private static void driveModalAcrossAsyncSteps(Runnable fxTrigger,
                                                   java.util.function.Consumer<Window> testThreadActor) throws Exception {
        Set<Window> existingWindows = FxTestHarness.callOnFxAndWait(() -> new HashSet<>(Window.getWindows()));
        CompletableFuture<Void> triggerFuture = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                fxTrigger.run();
                triggerFuture.complete(null);
            } catch (Throwable t) {
                triggerFuture.completeExceptionally(t);
            }
        });

        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
        Window modal = null;
        while (System.nanoTime() < deadlineNanos) {
            modal = FxTestHarness.callOnFxAndWait(() -> {
                for (Window w : Window.getWindows()) {
                    if (w.isShowing() && !existingWindows.contains(w)) {
                        return w;
                    }
                    if (w.isShowing() && w instanceof Stage s && s.getModality() != Modality.NONE && !existingWindows.contains(s)) {
                        return w;
                    }
                }
                return null;
            });
            if (modal != null) {
                break;
            }
            if (triggerFuture.isDone()) {
                break;
            }
            Thread.sleep(25L);
        }
        assertNotNull(modal, "Expected modal dialog window to appear");
        final Window detectedModal = modal;
        try {
            testThreadActor.accept(detectedModal);
            triggerFuture.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            FxTestHarness.waitUntilOnFx(() -> !detectedModal.isShowing(), TIMEOUT_MS, "modal closed");
        } finally {
            if (FxTestHarness.callOnFxAndWait(detectedModal::isShowing)) {
                FxTestHarness.runOnFxAndWait(() -> {
                    if (detectedModal instanceof Stage s) {
                        s.close();
                    } else {
                        detectedModal.hide();
                    }
                });
            }
        }
    }
}
