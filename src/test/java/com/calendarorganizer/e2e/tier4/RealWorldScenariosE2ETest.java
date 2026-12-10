package com.calendarorganizer.e2e.tier4;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.e2e.support.ProbeHelpers;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.ui.CourseTabView;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.UiTheme;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier 4 Real-World Application Scenario E2E Tests (S1-S8 from TEST_INFRA.md).
 * Exercises full end-to-end workflows, responsiveness, resource cleanup, coexistence,
 * theme switching, and screenshot capture without private-field reflection.
 */
@Tag("e2e")
@Tag("tier4")
public class RealWorldScenariosE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;
    private static final String SCREENSHOT_DIR_PROP = "e2e.screenshot.dir";

    @Test
    void s1_morningSemesterPrepLaunchReviewDoubleClickEditNlpQuickAddAndPersistence(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s1"), "CMPT 201");
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            waitForEventCard(root, "CMPT 201 Lecture");

            // Week review (< / > / Today)
            String initialWeek = getCalendarWeekHeaderText(root);
            long navNextMs = ProbeHelpers.measureFxActionMs(
                    () -> clickCalendarWeekArrowOnFx(root, ">"),
                    () -> !getCalendarWeekHeaderTextOnFx(root).equals(initialWeek),
                    TIMEOUT_MS
            );
            assertTrue(navNextMs < 5_000L, "Week navigation should be responsive, took " + navNextMs + "ms");

            clickCalendarToday(root);
            FxTestHarness.waitUntilOnFx(() -> getCalendarWeekHeaderTextOnFx(root).equals(initialWeek),
                    TIMEOUT_MS, "Returned to current week");
            waitForEventCard(root, "CMPT 201 Lecture");

            // Double-click edit lecture event
            Node lectureCard = findEventCard(root, "CMPT 201 Lecture");
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(lectureCard),
                    modal -> {
                        Parent modalRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(modalRoot, null, "Event title", "title");
                        titleField.setText("CMPT 201 Lecture - AQ3150");
                        TextArea descArea = FxSceneLookup.tryFindTextArea(modalRoot, null, "Description", "notes")
                                .orElseThrow(() -> new AssertionError("EventDialog description/notes TextArea not found"));
                        descArea.setText("Updated morning prep notes");
                        FxSceneLookup.clickButton(modalRoot, null, "Save", "OK");
                    },
                    TIMEOUT_MS
            );
            waitForEventCard(root, "CMPT 201 Lecture - AQ3150");

            // NLP quick-add (RULES for offline determinism)
            FxTestHarness.runOnFxAndWait(() -> {
                ComboBox<ParserMode> modeBox = findComboBoxWithItem(root, ParserMode.RULES);
                modeBox.setValue(ParserMode.RULES);
                TextField sentenceField = FxSceneLookup.findTextField(root, "sentenceField", "Ask Gemini", "schedule");
                sentenceField.setText("work today 16:00-17:30");
            });
            FxSceneLookup.clickButton(root, "addSentenceBtn", "Add");
            FxTestHarness.waitUntilOnFx(() -> {
                TextField sentenceField = FxSceneLookup.findTextField(root, "sentenceField", "Ask Gemini", "schedule");
                return sentenceField.getText().isEmpty() && tryFindExactEventCard(root, "Work").isPresent();
            }, TIMEOUT_MS, "NLP quick-add cleared sentenceField and rendered exact Work event card");

            // Verify persistence in CalendarService
            LocalDate weekStart = session.getCalendarService().weekStartOf(LocalDate.now());
            List<CalendarEvent> persisted = session.getCalendarService().getEventsForWeek(weekStart);
            assertTrue(persisted.stream().anyMatch(e -> "CMPT 201 Lecture - AQ3150".equals(e.getTitle())
                            && "Updated morning prep notes".equals(e.getNotes())),
                    "Edited lecture event title and notes must persist");
            assertTrue(persisted.stream().anyMatch(e -> "Work".equals(e.getTitle())),
                    "NLP quick-added event must persist");
        }
    }

    @Test
    void s2_deepLectureStudySessionPdfPptxRenderProgressBarNavigationAndUnrenderCleanup(@TempDir Path tempDir) throws Exception {
        AtomicReference<E2eFixtureFactory.SeededCourseAssets> assetsRef = new AtomicReference<>();
        AtomicReference<CourseItem> twentyPagePdfRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s2"), "CMPT 300");
                Path bigPdf = E2eFixtureFactory.createTwentyPagePdf(
                        tempDir.resolve("staging-s2/os-20-pages.pdf"), "CMPT 300 Virtual Memory");
                CourseItem bigItem = s.getCourseManager().importExternalFile(assets.getCourse(), CourseSection.LECTURES, bigPdf);
                assetsRef.set(assets);
                twentyPagePdfRef.set(bigItem);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            switchToCourses(root);
            selectCourseInCoursesTab(root, assetsRef.get().getCourse());

            // Preview PPTX and verify slide 2 speaker notes
            selectItemInCoursesTab(root, assetsRef.get().getPptxItem().getFileName());
            FxTestHarness.waitUntilOnFx(() ->
                            !FxSceneLookup.findAll(root,
                                    n -> n instanceof TextArea ta && ta.getText().contains("Binary Heap Invariants")).isEmpty(),
                    TIMEOUT_MS, "PPTX slide 1 preview");
            FxSceneLookup.clickButton(root, null, "Next >");
            FxTestHarness.waitUntilOnFx(() ->
                            !FxSceneLookup.findAll(root,
                                    n -> n instanceof TextArea ta && ta.getText().contains("Remember bottom-up build complexity proof.")).isEmpty(),
                    TIMEOUT_MS, "PPTX slide 2 speaker notes");

            // Select 20-page PDF and click Render
            selectItemInCoursesTab(root, twentyPagePdfRef.get().getFileName());
            FxTestHarness.waitUntilOnFx(() -> {
                Optional<ButtonBase> btn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render");
                return btn.isPresent() && !btn.get().isDisabled();
            }, TIMEOUT_MS, "Render button enabled");

            FxTestHarness.runOnFxAndWait(() -> {
                FxSceneLookup.findButton(root, "renderBtn", "Render").fire();
                ProgressBar pb = FxSceneLookup.findRenderProgressBar(root);
                assertTrue(FxSceneLookup.isEffectivelyVisible(pb),
                        "Clicking Render must immediately show loading ProgressBar (R3)");
            });

            FxTestHarness.waitUntilOnFx(() -> isRenderVisible(root), TIMEOUT_MS, "Render pane opened");
            int entries = waitForRenderEntryCountAtLeast(root, 20);
            assertTrue(entries >= 20, "Expected >= 20 entries when rendering 20-page PDF + multi-format assets");
            FxTestHarness.waitUntilOnFx(() -> {
                ProgressBar pb = FxSceneLookup.findRenderProgressBar(root);
                return !FxSceneLookup.isEffectivelyVisible(pb) || pb.getProgress() >= 0.99;
            }, TIMEOUT_MS, "Render ProgressBar completes cleanly");

            // Navigate files inside LectureRenderPane (unconditional '>' assertion)
            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(root));
            ButtonBase nextFileBtn = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findButton(renderPane, null, ">"));
            assertFalse(FxTestHarness.callOnFxAndWait(nextFileBtn::isDisabled),
                    "Next-file '>' button must be enabled when course has multiple files");
            CourseItem beforeNav = FxTestHarness.callOnFxAndWait(() -> findRenderFilePicker(renderPane).getValue());
            FxSceneLookup.clickButton(nextFileBtn);
            FxTestHarness.waitUntilOnFx(() -> {
                CourseItem afterNav = findRenderFilePicker(renderPane).getValue();
                return afterNav != null && !afterNav.equals(beforeNav);
            }, TIMEOUT_MS, "Render '>' navigation advances selected file");

            // Verify non-prerendering: 20-page PDF should NOT have all 20 pages cached
            CourseFilePreviewer previewer = getCourseTabPreviewer(root);
            assertTrue(previewer.getPdfRenderService().getPageCache().size() < 20,
                    "Render must not eagerly prerender all 20 PDF pages into cache");

            // Close Render and verify memory/cache/thread release
            closeRenderFromUi(root);
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root), TIMEOUT_MS, "Render pane closed");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0,
                    TIMEOUT_MS, "PdfPageCache cleared after Close Render");
            assertEquals(0L, previewer.getPdfRenderService().getPageCache().currentBytes());

            int idleThreads = ProbeHelpers.countAppThreads();
            assertTrue(idleThreads <= 14,
                    "App background threads must remain minimal after Close Render: " + ProbeHelpers.listAppThreadNames());
        }
    }

    @Test
    void s3_calendarAndRenderSideBySideSchedulingAndConflictResolution(@TempDir Path tempDir) {
        AtomicReference<Course> courseRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s3"), "CMPT 295");
                courseRef.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();

            // Open Render in Courses and capture previewer while CourseTabView is attached
            openCoursesAndStartRender(root, courseRef.get());
            waitForRenderEntryCountAtLeast(root, 1);
            CourseFilePreviewer previewer = getCourseTabPreviewer(root);

            // Switch to Calendar with Render open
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

            // Close Render directly from top bar in Calendar mode, verify cache release,
            // then verify Panel opens and toggles Calendar inspector cleanly without stuck controls.
            closeRenderFromTopBar(root);
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root), TIMEOUT_MS, "Render closed from Calendar top bar");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0,
                    TIMEOUT_MS, "PdfPageCache released on Close Render");

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> isInspectorEffectivelyVisible(root),
                    TIMEOUT_MS, "Calendar inspector opens cleanly after Render closes");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node inspector = FxSceneLookup.findInspectorPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(inspector);
                FxSceneLookup.assertNoOverlap(weekGrid, inspector);
            });

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> !isInspectorEffectivelyVisible(root),
                    TIMEOUT_MS, "Panel toggles Calendar inspector closed cleanly");
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> isInspectorEffectivelyVisible(root),
                    TIMEOUT_MS, "Panel toggles Calendar inspector back open cleanly");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findWeekGrid(root), FxSceneLookup.findInspectorPane(root)));
        }
    }

    @Test
    void s5_fullscreenLectureFocusSafeExitAndDoubleClickEventDialogNoFreeze(@TempDir Path tempDir) {
        AtomicReference<Course> courseRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s5"), "CMPT 371");
                courseRef.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Stage stage = session.getStage();

            openCoursesAndStartRender(root, courseRef.get());
            waitForRenderEntryCountAtLeast(root, 1);

            // Enter fullscreen with F11 and interact inside Render
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.F11));
            FxTestHarness.waitUntilOnFx(
                    () -> stage.isFullScreen() && root.getTop() == null && root.getBottom() == null,
                    TIMEOUT_MS,
                    "Fullscreen entered via F11"
            );

            Node renderPane = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(root));
            FxSceneLookup.clickButton((Parent) renderPane, null, "+");
            FxTestHarness.pumpFxEvents(2);

            // Exit fullscreen safely with Esc
            FxTestHarness.runOnFxAndWait(() -> fireKey(root, KeyCode.ESCAPE));
            FxTestHarness.waitUntilOnFx(
                    () -> !stage.isFullScreen() && root.getTop() != null && root.getBottom() != null,
                    TIMEOUT_MS,
                    "Fullscreen exited via Esc"
            );
            FxTestHarness.pumpFxEvents(3);

            closeRenderFromUi(root);
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            waitForEventCard(root, "CMPT 201 Lecture");

            // Double-click EventDialog open and close without freezing
            Node card = findEventCard(root, "CMPT 201 Lecture");
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(card),
                    modal -> {
                        Parent modalRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(modalRoot, null, "Event title", "title");
                        assertFalse(titleField.getText().isBlank());
                        FxSceneLookup.clickButton(modalRoot, null, "Save", "OK");
                    },
                    TIMEOUT_MS
            );

            // Verify FX thread & window bounds remain responsive after modal close
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                FxSceneLookup.assertVisibleInScene(root.getTop());
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
                FxSceneLookup.assertVisibleInScene(root.getBottom());
            });
        }
    }

    @Test
    void s6_lightAndDarkThemeSwitchWithScreenshotCapture(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> courseRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s6"), "CMPT 201");
                courseRef.set(assets.getCourse());
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            Scene scene = session.getScene();
            Path tempShotDir = tempDir.resolve("screenshots");

            // 1. Switch to Paper (Light)
            switchThemeViaSettings(root, UiTheme.PAPER);
            waitForEventCard(root, "CMPT 201 Lecture");
            BufferedImage paperCalendar = captureViewScreenshot(scene, tempShotDir, "paper-calendar.png");

            // EventDialog in Paper theme
            captureEventDialogScreenshot(root, UiTheme.PAPER, tempShotDir, "paper-event-dialog.png");

            // Courses + Render in Paper theme
            openCoursesAndStartRender(root, courseRef.get());
            waitForRenderEntryCountAtLeast(root, 1);
            waitForCoursesRenderSettled(root);
            BufferedImage paperRender = captureViewScreenshot(scene, tempShotDir, "paper-courses-render.png");
            closeRenderFromUi(root);
            waitForCoursesSettled(root, true);
            BufferedImage paperCourses = captureViewScreenshot(scene, tempShotDir, "paper-courses.png");

            // 2. Switch to Charcoal (Dark)
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            switchThemeViaSettings(root, UiTheme.CHARCOAL);
            waitForEventCard(root, "CMPT 201 Lecture");
            BufferedImage charcoalCalendar = captureViewScreenshot(scene, tempShotDir, "charcoal-calendar.png");
            captureEventDialogScreenshot(root, UiTheme.CHARCOAL, tempShotDir, "charcoal-event-dialog.png");

            openCoursesAndStartRender(root, courseRef.get());
            waitForRenderEntryCountAtLeast(root, 1);
            waitForCoursesRenderSettled(root);
            BufferedImage charcoalRender = captureViewScreenshot(scene, tempShotDir, "charcoal-courses-render.png");
            closeRenderFromUi(root);
            waitForCoursesSettled(root, false);

            // 3. Switch to Midnight (OLED Dark)
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            switchThemeViaSettings(root, UiTheme.MIDNIGHT);
            waitForEventCard(root, "CMPT 201 Lecture");
            BufferedImage midnightCalendar = captureViewScreenshot(scene, tempShotDir, "midnight-calendar.png");

            // Verify visual variance across Light and Dark captures
            assertTrue(ProbeHelpers.imagesDiffer(paperCalendar, charcoalCalendar),
                    "Paper and Charcoal Calendar screenshots must visually differ");
            assertTrue(ProbeHelpers.imagesDiffer(paperCalendar, midnightCalendar),
                    "Paper and Midnight Calendar screenshots must visually differ");
            assertTrue(ProbeHelpers.imagesDiffer(paperRender, charcoalRender),
                    "Paper and Charcoal Render screenshots must visually differ");
            assertNotNull(paperCourses);
        }
    }

    @Test
    void s7_courseCleanupAndDeletedCourseRenderSafety(@TempDir Path tempDir) throws Exception {
        AtomicReference<Course> deleteCourseRef = new AtomicReference<>();
        AtomicReference<Course> keepCourseRef = new AtomicReference<>();
        AtomicReference<E2eFixtureFactory.SeededCourseAssets> toDeleteAssetsRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets toDelete = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s7"), "DeleteTarget Course");
                Course keep = s.getCourseManager().createCourse("Retained Course");
                s.getCourseManager().createItem(keep, CourseSection.NOTES, "retained-note", "# Retained\nSafe content.");
                toDeleteAssetsRef.set(toDelete);
                deleteCourseRef.set(toDelete.getCourse());
                keepCourseRef.set(keep);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            openCoursesAndStartRender(root, deleteCourseRef.get(), toDeleteAssetsRef.get().getPdfItem().getFileName());
            waitForRenderEntryCountAtLeast(root, 1);
            CourseFilePreviewer previewer = getCourseTabPreviewer(root);
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() >= 1,
                    TIMEOUT_MS, "PdfPageCache populated before deleting rendered course");

            // Delete the currently rendered course (re-open coursesRail if auto-collapsed by F6)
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
                            .noneMatch(c -> c.getFolderName().equals(deleteCourseRef.get().getFolderName()));
                } catch (Exception ex) {
                    return false;
                }
            }, TIMEOUT_MS, "Rendered course removed from disk");

            // Immediately verify Render closes and PdfPageCache is released before switching tabs
            FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root),
                    TIMEOUT_MS, "Deleting active rendered course closes Render pane cleanly (R3/F6)");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0
                            && previewer.getPdfRenderService().getPageCache().currentBytes() == 0L,
                    TIMEOUT_MS, "PdfPageCache clean after deleting rendered course");

            // Switch tabs and verify clean UI & resource release
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            switchToCourses(root);

            FxTestHarness.waitUntilOnFx(() -> {
                ListView<Course> courseList = findCoursesListView(root);
                return courseList.getItems().size() == 1
                        && courseList.getItems().get(0).getFolderName().equals(keepCourseRef.get().getFolderName());
            }, TIMEOUT_MS, "Only Retained Course remains in Courses tab");
            assertFalse(FxTestHarness.callOnFxAndWait(() -> isRenderVisible(root)),
                    "Render pane must remain closed after tab switches");
        }
    }

    @Test
    void s8_fullSemesterStressWorkloadBoundedHeapAndMinimalIdleThreads(@TempDir Path tempDir) throws Exception {
        Path icsPath = tempDir.resolve("full-semester.ics");
        LocalDate monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        E2eFixtureFactory.createIcsSingleAndWeekly(icsPath, monday);

        AtomicReference<List<Course>> coursesRef = new AtomicReference<>();
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCalendarService().importIcsFile(icsPath, 1L);
                E2eFixtureFactory.seedCurrentWeekEvents(s.getCalendarService(), LocalDate.now());

                E2eFixtureFactory.SeededCourseAssets c1 = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s8-1"), "CMPT 201");
                Path twentyPage = E2eFixtureFactory.createTwentyPagePdf(
                        tempDir.resolve("staging-s8-1/twenty-pages.pdf"), "CMPT 201 Full Deck");
                s.getCourseManager().importExternalFile(c1.getCourse(), CourseSection.LECTURES, twentyPage);

                E2eFixtureFactory.SeededCourseAssets c2 = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s8-2"), "MATH 232");
                E2eFixtureFactory.SeededCourseAssets c3 = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), tempDir.resolve("staging-s8-3"), "STAT 270");
                coursesRef.set(List.of(c1.getCourse(), c2.getCourse(), c3.getCourse()));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            waitForEventCard(root, "Systems Design Seminar");

            long baselineHeap = ProbeHelpers.usedHeapBytesAfterGc();
            AtomicReference<CourseFilePreviewer> previewerRef = new AtomicReference<>();

            // Rapid view switching + Render open/close cycles across all 3 courses
            for (Course course : coursesRef.get()) {
                long switchToCoursesMs = ProbeHelpers.measureFxActionMs(
                        () -> FxSceneLookup.findButton(root, "navCoursesBtn", "Courses").fire(),
                        () -> FxSceneLookup.tryFindCoursesRail(root).isPresent(),
                        TIMEOUT_MS
                );
                assertTrue(switchToCoursesMs < 5_000L, "Courses switch stalled: " + switchToCoursesMs + "ms");

                selectCourseInCoursesTab(root, course);
                selectItemInCoursesTab(root, "lecture-01-trees.pdf");
                CourseFilePreviewer activePreviewer = getCourseTabPreviewer(root);
                previewerRef.compareAndSet(null, activePreviewer);

                FxTestHarness.waitUntilOnFx(() -> {
                    Optional<ButtonBase> btn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render");
                    return btn.isPresent() && !btn.get().isDisabled();
                }, TIMEOUT_MS, "Render button ready for " + course.getDisplayName());
                FxSceneLookup.clickButton(root, "renderBtn", "Render");
                FxTestHarness.waitUntilOnFx(() -> isRenderVisible(root), TIMEOUT_MS, "Render opened");
                waitForRenderEntryCountAtLeast(root, 5);
                FxTestHarness.waitUntil(() -> activePreviewer.getPdfRenderService().getPageCache().size() >= 1,
                        TIMEOUT_MS, "PdfPageCache populated during Render for " + course.getDisplayName());

                // Switch to Calendar while Render is open, then close Render from top bar
                long switchToCalMs = ProbeHelpers.measureFxActionMs(
                        () -> FxSceneLookup.findButton(root, "navCalendarBtn", "Calendar").fire(),
                        () -> FxSceneLookup.tryFindWeekGrid(root).isPresent(),
                        TIMEOUT_MS
                );
                assertTrue(switchToCalMs < 5_000L, "Calendar switch stalled: " + switchToCalMs + "ms");
                FxTestHarness.pumpFxEvents(3);
                FxTestHarness.runOnFxAndWait(() -> {
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findWeekGrid(root), FxSceneLookup.findRenderPane(root));
                    assertTrue(tryFindTopBarCloseRenderButton(root).isPresent(),
                            "Top-bar Close Render pill must be visible in Calendar mode (R4)");
                });

                closeRenderFromTopBar(root);
                FxTestHarness.waitUntilOnFx(() -> !isRenderVisible(root), TIMEOUT_MS, "Render closed");
            }

            // Return to Calendar
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            CourseFilePreviewer previewer = previewerRef.get();
            assertNotNull(previewer, "CourseFilePreviewer must have been captured while on Courses tab");
            FxTestHarness.waitUntil(() -> previewer.getPdfRenderService().getPageCache().size() == 0,
                    TIMEOUT_MS, "PdfPageCache empty after stress cycles");
            assertEquals(0L, previewer.getPdfRenderService().getPageCache().currentBytes());

            long postStressHeap = ProbeHelpers.usedHeapBytesAfterGc();
            long maxAllowedGrowth = 96L * 1024L * 1024L;
            assertTrue(postStressHeap - baselineHeap < maxAllowedGrowth,
                    "Post-GC heap growth after closing Render exceeded budget: baseline="
                            + (baselineHeap / (1024 * 1024)) + "MB, after=" + (postStressHeap / (1024 * 1024)) + "MB");

            int idleThreads = ProbeHelpers.countAppThreads();
            assertTrue(idleThreads <= 14,
                    "Idle app threads exceeded budget: " + ProbeHelpers.listAppThreadNames());
        }
    }

    // ==================== Shared Opaque-Box Helpers ====================

    private static void switchThemeViaSettings(MainWindow root, UiTheme targetTheme) {
        FxTestHarness.openModalAndAct(
                () -> FxSceneLookup.clickButton(root, "settingsBtn", "Settings"),
                modal -> {
                    Parent modalRoot = modal.getScene().getRoot();
                    ComboBox<UiTheme> themeBox = findComboBoxWithItem(modalRoot, UiTheme.PAPER);
                    if (themeBox.getValue() == targetTheme) {
                        themeBox.setValue(targetTheme == UiTheme.PAPER ? UiTheme.CHARCOAL : UiTheme.PAPER);
                    }
                    themeBox.setValue(targetTheme);
                    FxSceneLookup.clickButton(modalRoot, null, "Close");
                },
                TIMEOUT_MS
        );
        FxTestHarness.waitUntilOnFx(
                () -> root.getStyleClass().contains(targetTheme.getStyleClass()),
                TIMEOUT_MS,
                "Theme CSS applied: " + targetTheme.getStyleClass()
        );
        FxTestHarness.pumpFxEvents(3);
    }

    private static void captureEventDialogScreenshot(MainWindow root,
                                                     UiTheme expectedTheme,
                                                     Path tempShotDir,
                                                     String fileName) {
        FxTestHarness.openModalAndAct(
                () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                modal -> {
                    Parent modalRoot = modal.getScene().getRoot();
                    boolean hasTheme = modalRoot.getStyleClass().contains(expectedTheme.getStyleClass())
                            || !modalRoot.lookupAll("." + expectedTheme.getStyleClass()).isEmpty();
                    assertTrue(hasTheme, "EventDialog must carry theme class " + expectedTheme.getStyleClass());
                    try {
                        captureViewScreenshot(modal.getScene(), tempShotDir, fileName);
                    } catch (IOException ex) {
                        throw new RuntimeException(ex);
                    }
                    FxSceneLookup.clickButton(modalRoot, null, "Cancel");
                },
                TIMEOUT_MS
        );
    }

    private static BufferedImage captureViewScreenshot(Scene scene, Path tempShotDir, String fileName) throws IOException {
        Path primaryOut = tempShotDir.resolve(fileName);
        BufferedImage img = ProbeHelpers.captureScenePng(scene, primaryOut);
        ProbeHelpers.assertImageNonBlankAndVaried(img);
        assertTrue(Files.isRegularFile(primaryOut) && Files.size(primaryOut) > 0,
                "Screenshot file must exist and be non-empty: " + primaryOut);

        String externalDir = System.getProperty(SCREENSHOT_DIR_PROP);
        if (externalDir != null && !externalDir.isBlank()) {
            Path externalOut = Path.of(externalDir.trim()).toAbsolutePath().normalize().resolve(fileName);
            if (externalOut.getParent() != null) {
                Files.createDirectories(externalOut.getParent());
            }
            Files.copy(primaryOut, externalOut, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return img;
    }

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
        Optional<ButtonBase> closeBtn = FxTestHarness.callOnFxAndWait(() -> tryFindTopBarCloseRenderButton(root));
        if (closeBtn.isPresent()) {
            FxSceneLookup.clickButton(closeBtn.get());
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

    @SuppressWarnings("unchecked")
    private static ComboBox<CourseItem> findRenderFilePicker(Parent renderPane) {
        List<Node> boxes = FxSceneLookup.findAll(renderPane,
                n -> n instanceof ComboBox<?> cb && (cb.getItems().isEmpty()
                        || cb.getItems().get(0) instanceof CourseItem));
        if (boxes.isEmpty()) {
            throw new AssertionError("Could not find file picker ComboBox in LectureRenderPane");
        }
        return (ComboBox<CourseItem>) boxes.get(0);
    }

    private static Node findStudyWorkspaceView(Parent root) {
        return FxSceneLookup.findAll(root, n -> "StudyWorkspaceView".equals(n.getClass().getSimpleName()))
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("Could not find StudyWorkspaceView"));
    }

    private static int waitForRenderEntryCountAtLeast(Parent root, int minEntries) {
        FxTestHarness.waitUntilOnFx(() -> {
            Optional<Node> rp = FxSceneLookup.tryFindRenderPane(root);
            if (rp.isEmpty()) {
                return false;
            }
            Optional<ListView<?>> lv = FxSceneLookup.tryFindListViewWithStyle((Parent) rp.get(), "pdf-pages-list");
            return lv.isPresent() && lv.get().getItems().size() >= minEntries;
        }, TIMEOUT_MS, "Render entries >= " + minEntries);

        return FxTestHarness.callOnFxAndWait(() -> {
            Node rp = FxSceneLookup.findRenderPane(root);
            return FxSceneLookup.tryFindListViewWithStyle((Parent) rp, "pdf-pages-list")
                    .map(lv -> lv.getItems().size()).orElse(0);
        });
    }

    private static void waitForCoursesRenderSettled(MainWindow root) {
        waitForRenderPaneSettled(
                () -> FxSceneLookup.tryFindRenderPane(root)
                        .filter(Parent.class::isInstance)
                        .map(Parent.class::cast),
                "Courses Render pane visuals settled"
        );
        FxTestHarness.pumpFxEvents(2);
    }

    private static void waitForCoursesSettled(MainWindow root, boolean requirePreviewImage) {
        FxTestHarness.waitUntilOnFx(() -> {
            if (isRenderVisible(root)) {
                return false;
            }
            Optional<Node> railOpt = FxSceneLookup.tryFindCoursesRail(root);
            if (railOpt.isEmpty() || !FxSceneLookup.isEffectivelyVisible(railOpt.get())
                    || railOpt.get().getOpacity() < 0.99) {
                return false;
            }
            if (!requirePreviewImage) {
                return true;
            }
            Optional<Node> courseTabOpt = FxSceneLookup.findAll(root,
                            n -> "CourseTabView".equals(n.getClass().getSimpleName()))
                    .stream().findFirst();
            if (courseTabOpt.isEmpty() || !(courseTabOpt.get() instanceof Parent courseTab)
                    || !FxSceneLookup.isEffectivelyVisible(courseTab)) {
                return false;
            }
            List<ImageView> visibleImages = FxSceneLookup.findAll(courseTab, ImageView.class::isInstance).stream()
                    .map(ImageView.class::cast)
                    .filter(FxSceneLookup::isEffectivelyVisible)
                    .toList();
            return visibleImages.stream().allMatch(iv -> iv.getImage() != null && iv.getOpacity() >= 0.99);
        }, TIMEOUT_MS, "Courses rail and preview settled after closing Render");
        FxTestHarness.pumpFxEvents(2);
    }

    private static void waitForWorkspaceSettled(MainWindow root) {
        AtomicReference<AssertionError> fatalAbort = new AtomicReference<>();
        Supplier<Optional<Parent>> wsRenderSupplier = () -> {
            List<Node> workspaces = FxSceneLookup.findAll(root,
                    n -> "StudyWorkspaceView".equals(n.getClass().getSimpleName())
                            && FxSceneLookup.isEffectivelyVisible(n));
            if (workspaces.isEmpty() || !(workspaces.get(0) instanceof Parent ws)) {
                return Optional.empty();
            }
            return FxSceneLookup.findAll(ws, n -> ("LectureRenderPane".equals(n.getClass().getSimpleName())
                            || n.getStyleClass().contains("render-pane"))
                            && FxSceneLookup.isEffectivelyVisible(n))
                    .stream()
                    .filter(Parent.class::isInstance)
                    .map(Parent.class::cast)
                    .findFirst();
        };
        waitForRenderPaneSettled(() -> {
            Optional<Parent> rpOpt = wsRenderSupplier.get();
            if (rpOpt.isPresent()) {
                Parent rp = rpOpt.get();
                boolean progressHidden = FxSceneLookup.findAll(rp, ProgressBar.class::isInstance).stream()
                        .map(ProgressBar.class::cast)
                        .noneMatch(pb -> pb.isVisible() || FxSceneLookup.isEffectivelyVisible(pb));
                Optional<ListView<?>> lvOpt = FxSceneLookup.tryFindListViewWithStyle(rp, "pdf-pages-list");
                boolean listEmpty = lvOpt.isPresent() && lvOpt.get().getItems().isEmpty();
                boolean stuckPreparing = FxSceneLookup.findAll(rp, Label.class::isInstance).stream()
                        .map(Label.class::cast)
                        .map(Label::getText)
                        .filter(t -> t != null)
                        .anyMatch(t -> t.startsWith("Loading") || t.startsWith("Preparing lecture files"));
                if (rp.getScene() != null && progressHidden && listEmpty && stuckPreparing) {
                    fatalAbort.compareAndSet(null,
                            new AssertionError("LectureRenderPane stuck in pre-scene abort state without recovery"));
                }
            }
            return rpOpt;
        }, fatalAbort, "Study Workspace Lecture Viewer settled");
        if (fatalAbort.get() != null) {
            throw fatalAbort.get();
        }
        FxTestHarness.pumpFxEvents(2);
    }

    private static void waitForRenderPaneSettled(Supplier<Optional<Parent>> renderPaneSupplier, String description) {
        waitForRenderPaneSettled(renderPaneSupplier, null, description);
    }

    private static void waitForRenderPaneSettled(Supplier<Optional<Parent>> renderPaneSupplier,
                                                 AtomicReference<AssertionError> fatalAbort,
                                                 String description) {
        AtomicReference<String> lastPendingReason = new AtomicReference<>("uninitialized");
        try {
            FxTestHarness.waitUntilOnFx(() -> {
                Optional<Parent> rpOpt = renderPaneSupplier.get();
                if (fatalAbort != null && fatalAbort.get() != null) {
                    return true;
                }
                if (rpOpt.isEmpty() || !FxSceneLookup.isEffectivelyVisible(rpOpt.get())) {
                    lastPendingReason.set("renderPane missing or not effectively visible");
                    return false;
                }
                Parent rp = rpOpt.get();
                boolean progressVisible = FxSceneLookup.findAll(rp, ProgressBar.class::isInstance).stream()
                        .map(ProgressBar.class::cast)
                        .anyMatch(pb -> pb.isVisible() || FxSceneLookup.isEffectivelyVisible(pb));
                if (progressVisible) {
                    lastPendingReason.set("renderProgressBar still visible");
                    return false;
                }
                Optional<ListView<?>> lvOpt = FxSceneLookup.tryFindListViewWithStyle(rp, "pdf-pages-list");
                if (lvOpt.isEmpty() || lvOpt.get().getItems().isEmpty()) {
                    List<String> labels = FxSceneLookup.findAll(rp, Label.class::isInstance).stream()
                            .map(Label.class::cast)
                            .map(l -> l.getText() == null ? "" : l.getText().trim())
                            .filter(s -> !s.isEmpty())
                            .limit(6)
                            .toList();
                    String placeholderText = lvOpt.map(lv -> lv.getPlaceholder() instanceof Label pl ? pl.getText() : String.valueOf(lv.getPlaceholder())).orElse("no-lv");
                    lastPendingReason.set("pdf-pages-list missing or empty (lvPresent=" + lvOpt.isPresent()
                            + ", placeholder=" + placeholderText + ", labels=" + labels + ")");
                    return false;
                }
                ListView<?> lv = lvOpt.get();
                Optional<Label> loadingLbl = FxSceneLookup.findAll(lv, Label.class::isInstance).stream()
                        .map(Label.class::cast)
                        .filter(FxSceneLookup::isEffectivelyVisible)
                        .filter(lbl -> {
                            String text = lbl.getText();
                            return text != null && (text.startsWith("Loading ") || text.startsWith("Rendering page "));
                        })
                        .findFirst();
                if (loadingLbl.isPresent()) {
                    lastPendingReason.set("loading placeholder still visible: '" + loadingLbl.get().getText() + "'");
                    return false;
                }
                List<ImageView> visibleImages = FxSceneLookup.findAll(lv, n -> n.getStyleClass().contains("pdf-page-frame"))
                        .stream()
                        .filter(Parent.class::isInstance)
                        .flatMap(frame -> FxSceneLookup.findAll((Parent) frame, ImageView.class::isInstance).stream())
                        .map(ImageView.class::cast)
                        .filter(FxSceneLookup::isEffectivelyVisible)
                        .toList();
                if (visibleImages.isEmpty()) {
                    lastPendingReason.set("no visible pdf-page-frame ImageView (items=" + lv.getItems().size() + ")");
                    return false;
                }
                for (ImageView iv : visibleImages) {
                    if (iv.getImage() == null) {
                        lastPendingReason.set("visible ImageView has null image");
                        return false;
                    }
                    if (iv.getOpacity() < 0.99) {
                        lastPendingReason.set("visible ImageView opacity=" + iv.getOpacity());
                        return false;
                    }
                }
                lastPendingReason.set("settled");
                return true;
            }, TIMEOUT_MS, description);
        } catch (AssertionError failure) {
            throw new AssertionError(failure.getMessage() + " [lastState=" + lastPendingReason.get() + "]", failure);
        }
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

    private static CourseFilePreviewer getCourseTabPreviewer(MainWindow root) {
        return FxTestHarness.callOnFxAndWait(() -> {
            List<Node> views = FxSceneLookup.findAll(root, n -> n instanceof CourseTabView);
            if (views.isEmpty()) {
                throw new AssertionError("CourseTabView is not attached to MainWindow; capture previewer while on Courses tab");
            }
            return ((CourseTabView) views.get(0)).getPreviewer();
        });
    }

    private static Optional<Node> tryFindExactEventCard(Parent root, String exactTitle) {
        Optional<Node> gridOpt = FxSceneLookup.tryFindWeekGrid(root);
        if (gridOpt.isEmpty() || !(gridOpt.get() instanceof Parent grid)) {
            return Optional.empty();
        }
        String target = exactTitle.trim();
        List<Node> cards = FxSceneLookup.findAll(grid, n -> {
            if (!n.getStyleClass().contains("event-block") || !FxSceneLookup.isEffectivelyVisible(n)) {
                return false;
            }
            if (n.getUserData() instanceof CalendarEvent ev) {
                return ev.getTitle() != null && target.equalsIgnoreCase(ev.getTitle().trim());
            }
            if (n instanceof Parent p) {
                return !FxSceneLookup.findAll(p, child -> child instanceof Label lbl
                        && FxSceneLookup.isEffectivelyVisible(lbl)
                        && lbl.getText() != null
                        && target.equalsIgnoreCase(lbl.getText().trim())).isEmpty();
            }
            return false;
        });
        return cards.isEmpty() ? Optional.empty() : Optional.of(cards.get(0));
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
        return FxTestHarness.callOnFxAndWait(() -> getCalendarWeekHeaderTextOnFx(root));
    }

    private static String getCalendarWeekHeaderTextOnFx(Parent root) {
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
    }

    private static boolean isWeekRangeText(String text) {
        if (text == null) {
            return false;
        }
        return (text.contains("–") || text.contains("-")) && text.matches(".*\\d{4}.*");
    }

    private static void clickCalendarWeekArrowOnFx(Parent root, String arrowText) {
        ButtonBase today = FxSceneLookup.findButton(root, "todayBtn", "Today");
        Parent p1 = today.getParent();
        if (p1 != null && !"LectureRenderPane".equals(p1.getClass().getSimpleName())) {
            Optional<ButtonBase> btn = FxSceneLookup.tryFindButton(p1, null, arrowText);
            if (btn.isPresent()) {
                assertFalse(btn.get().isDisabled(), "Calendar week arrow '" + arrowText + "' is disabled");
                btn.get().fire();
                return;
            }
            Parent p2 = p1.getParent();
            if (p2 != null && p2 != root && !"LectureRenderPane".equals(p2.getClass().getSimpleName())) {
                btn = FxSceneLookup.tryFindButton(p2, null, arrowText);
                if (btn.isPresent()) {
                    assertFalse(btn.get().isDisabled(), "Calendar week arrow '" + arrowText + "' is disabled");
                    btn.get().fire();
                    return;
                }
            }
        }
        throw new AssertionError("Could not find Calendar week arrow button '" + arrowText + "' near Today button");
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
}
