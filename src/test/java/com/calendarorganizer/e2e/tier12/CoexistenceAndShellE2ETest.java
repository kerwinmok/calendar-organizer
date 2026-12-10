package com.calendarorganizer.e2e.tier12;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.PdfPageCache;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.ui.CourseTabView;
import com.calendarorganizer.workspace.WorkspaceLayoutConfig;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 (Category-Partition) and Tier 2 (Boundary & Corner Case) E2E tests for:
 * <ul>
 *     <li>EF7: Render / Calendar / Side-Panel Coexistence &amp; Conflict Resolution</li>
 *     <li>EF8: Study Workspace Multi-Pane Layout, Divider Stability &amp; Render Coordination</li>
 *     <li>EF9: Windows Fullscreen Entry/Exit &amp; Dialog Focus/Titlebar Preservation</li>
 * </ul>
 */
@Tag("e2e")
@Tag("tier12")
class CoexistenceAndShellE2ETest {

    private static final long ACTION_TIMEOUT_MS = 10_000L;

    // =========================================================================
    // EF7: Render / Calendar / Side-Panel Coexistence (10 tests: 5 Tier 1 + 5 Tier 2)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef7")
    void ef7_t1_renderRemainsOpenWhenSwitchingFromCoursesToCalendar(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Render pane should stay visible after switching to Calendar");

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(renderPane);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef7")
    void ef7_t1_topBarCloseRenderPillRemainsAccessibleAcrossCoursesAndCalendar(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            FxTestHarness.waitUntilOnFx(() -> findTopBarCloseRenderButton(root) != null
                            && FxSceneLookup.isEffectivelyVisible(findTopBarCloseRenderButton(root)),
                    ACTION_TIMEOUT_MS, "Top-bar Close Render pill visible in Courses");

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> findTopBarCloseRenderButton(root) != null
                            && FxSceneLookup.isEffectivelyVisible(findTopBarCloseRenderButton(root)),
                    ACTION_TIMEOUT_MS, "Top-bar Close Render pill visible in Calendar");

            ButtonBase closePill = FxTestHarness.callOnFxAndWait(() -> findTopBarCloseRenderButton(root));
            FxSceneLookup.clickButton(closePill);
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> !isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Clicking top-bar Close Render pill should close Render pane");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef7")
    void ef7_t1_switchingToCalendarWithRenderOpenCollapsesConflictingInspector(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            assertTrue(FxTestHarness.callOnFxAndWait(() -> isInspectorEffectivelyVisible(root)),
                    "Calendar inspector should initially be visible");

            openCoursesAndClickRender(root, "CMPT 201");

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> isRenderPaneEffectivelyVisible(root)
                            && !isInspectorEffectivelyVisible(root),
                    ACTION_TIMEOUT_MS,
                    "Conflicting Calendar inspector should collapse when switching to Calendar with Render open");

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef7")
    void ef7_t1_panelToggleWithRenderOpenCoordinatesCleanlyWithoutOverlapOrStuckControls(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");
            PdfPageCache cache = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findAll(root, CourseTabView.class::isInstance)
                    .stream()
                    .map(CourseTabView.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("CourseTabView not found in scene"))
                    .getPreviewer()
                    .getPdfRenderService()
                    .getPageCache());

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            assertTrue(FxTestHarness.callOnFxAndWait(() -> isRenderPaneEffectivelyVisible(root)),
                    "Render pane must be open on Calendar before toggling Panel");
            assertFalse(FxTestHarness.callOnFxAndWait(() -> isInspectorEffectivelyVisible(root)),
                    "Calendar inspector must be collapsed while Render is open");

            // 1. Clicking Panel while Render is open on Calendar keeps Render open, keeps inspector closed,
            //    keeps top-bar Close Render pill visible, and shows R4 status guidance without overlap.
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);

                assertTrue(isRenderPaneEffectivelyVisible(root),
                        "LectureRenderPane must remain open when Panel is clicked in Calendar+Render mode (R4)");
                assertFalse(isInspectorEffectivelyVisible(root),
                        "Calendar inspector must remain closed while Render is open (R4)");

                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);

                ButtonBase closePill = findTopBarCloseRenderButton(root);
                assertNotNull(closePill,
                        "Top-bar Close Render pill must remain accessible in .lc-topbar while Render is open");
                assertTrue(FxSceneLookup.isEffectivelyVisible(closePill),
                        "Top-bar Close Render pill must remain visible while Render is open");

                Parent bottomBar = (Parent) FxSceneLookup.findByIdOrFallback(root, null,
                                n -> n.getStyleClass().contains("lc-bottombar"))
                        .orElseThrow(() -> new AssertionError("Bottom status bar (.lc-bottombar) not found"));
                assertTrue(FxSceneLookup.tryFindLabelWithText(bottomBar, "Close Render to open the Calendar panel.")
                                .filter(FxSceneLookup::isEffectivelyVisible)
                                .isPresent(),
                        "Bottom bar must display R4 status guidance: 'Close Render to open the Calendar panel.'");
            });

            // 2. Explicitly close Render via top-bar Close Render pill (still in Calendar mode),
            //    verify PdfPageCache is cleared, then verify Panel toggle opens & closes inspector cleanly.
            ButtonBase closePill = FxTestHarness.callOnFxAndWait(() -> findTopBarCloseRenderButton(root));
            assertNotNull(closePill, "Top-bar Close Render pill must be present before closing Render");
            FxSceneLookup.clickButton(closePill);
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> !isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Explicitly closing Render from top bar must close Render pane");
            FxTestHarness.waitUntil(() -> cache.size() == 0 && cache.currentBytes() == 0L, ACTION_TIMEOUT_MS,
                    "PdfPageCache must be cleared after explicit Close Render");

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                ButtonBase panelBtn = FxSceneLookup.findButton(root, "sidebarToggleBtn", "Panel");
                assertFalse(panelBtn.isDisabled(), "Panel toggle button must stay enabled and responsive");
                assertTrue(isInspectorEffectivelyVisible(root),
                        "Panel toggle must open Calendar inspector immediately after Render is closed");
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node inspector = FxSceneLookup.findInspectorPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(inspector);
                FxSceneLookup.assertNoOverlap(weekGrid, inspector);
            });

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertFalse(isInspectorEffectivelyVisible(root),
                        "Second Panel click must close Calendar inspector cleanly");
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef7")
    void ef7_t1_closingRenderRestoresNormalCalendarAndCoursesLayout(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            double gridWidthWithRender = FxTestHarness.callOnFxAndWait(() ->
                    FxSceneLookup.findWeekGrid(root).getBoundsInParent().getWidth());

            ButtonBase closePill = FxTestHarness.callOnFxAndWait(() -> findTopBarCloseRenderButton(root));
            assertNotNull(closePill, "Close Render pill should be present in Calendar when Render is open");
            assertTrue(FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.isEffectivelyVisible(closePill)),
                    "Close Render pill should be visible in Calendar when Render is open");
            FxSceneLookup.clickButton(closePill);
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> !isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Render pane should close cleanly");

            if (!FxTestHarness.callOnFxAndWait(() -> isInspectorEffectivelyVisible(root))) {
                FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
                FxTestHarness.pumpFxEvents(3);
            }

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node inspector = FxSceneLookup.findInspectorPane(root);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(inspector);
                FxSceneLookup.assertNoOverlap(weekGrid, inspector);
            });

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);
            double expandedGridWidth = FxTestHarness.callOnFxAndWait(() ->
                    FxSceneLookup.findWeekGrid(root).getBoundsInParent().getWidth());
            assertTrue(expandedGridWidth > gridWidthWithRender,
                    "Closing Render and inspector should restore wider Calendar grid ("
                            + expandedGridWidth + " > " + gridWidthWithRender + ")");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef7")
    void ef7_t2_deletingActiveRenderedCourseClosesRenderWithoutCrashOrStaleState(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            FxTestHarness.waitUntilOnFx(() -> isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Render pane visible before course deletion");

            if (!FxTestHarness.callOnFxAndWait(() -> isCoursesRailEffectivelyVisible(root))) {
                FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
                FxTestHarness.waitUntilOnFx(() -> isCoursesRailEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                        "Courses rail re-opened via Panel toggle before Delete Course");
                FxTestHarness.pumpFxEvents(3);
                FxTestHarness.runOnFxAndWait(() -> FxSceneLookup.assertNoOverlap(
                        FxSceneLookup.findCoursesRail(root), FxSceneLookup.findRenderPane(root)));
            }

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "Delete Course"),
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        FxSceneLookup.clickButton(dialogRoot, null, "OK", "Delete", "Yes");
                    },
                    ACTION_TIMEOUT_MS
            );
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.waitUntil(() -> {
                try {
                    return session.getCourseManager().listCourses().isEmpty();
                } catch (Exception ex) {
                    return false;
                }
            }, ACTION_TIMEOUT_MS, "Deleted course removed from storage");

            FxTestHarness.waitUntilOnFx(() -> !isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                    "Deleting the active rendered course should close Render pane cleanly");

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);
            FxTestHarness.runOnFxAndWait(() -> {
                assertFalse(isRenderPaneEffectivelyVisible(root), "No stale Render pane on Calendar");
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef7")
    void ef7_t2_narrowStageWidthCoexistenceWithRenderAndCalendar(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> {
                session.getStage().setWidth(900);
                session.getStage().setHeight(660);
            });
            FxTestHarness.pumpFxEvents(3);

            openCoursesAndClickRender(root, "CMPT 201");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
                FxSceneLookup.assertVisibleInScene(topBar);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertVisibleInScene(renderPane);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
                FxSceneLookup.assertNoOverlap(topBar, renderPane);
                assertTrue(weekGrid.localToScene(weekGrid.getBoundsInLocal()).getWidth() >= 150.0);
                assertTrue(renderPane.localToScene(renderPane.getBoundsInLocal()).getWidth() >= 150.0);
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef7")
    void ef7_t2_rapidCalendarCoursesSwitchingWhileRenderOpenPreservesConsistency(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            for (int i = 0; i < 6; i++) {
                FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
                FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            }
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(isRenderPaneEffectivelyVisible(root), "Render pane should survive rapid tab switching");
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertNoOverlap(weekGrid, renderPane);
                ButtonBase closePill = findTopBarCloseRenderButton(root);
                assertNotNull(closePill);
                FxSceneLookup.assertVisibleInScene(closePill);
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef7")
    void ef7_t2_doubleClickCalendarEventWhileRenderOpenOpensAndClosesDialogSafely(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(4);

            Node eventCard = waitForEventCard(root, "CMPT 201 Lecture");
            triggerDoubleClickAndActOnModal(
                    eventCard,
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        FxSceneLookup.clickButton(dialogRoot, null, "Cancel", "Close");
                    }
            );
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(session.getStage().isShowing(), "Main stage must remain showing after modal close");
                assertTrue(isRenderPaneEffectivelyVisible(root), "Render pane must remain open after event dialog");
                FxSceneLookup.assertNoOverlap(
                        FxSceneLookup.findWeekGrid(root),
                        FxSceneLookup.findRenderPane(root)
                );
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef7")
    void ef7_t2_courseRailAndRenderCoordinationInCoursesMode(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            boolean initialRail = FxTestHarness.callOnFxAndWait(() -> isCoursesRailEffectivelyVisible(root));
            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);

            boolean afterFirstToggle = FxTestHarness.callOnFxAndWait(() -> isCoursesRailEffectivelyVisible(root));
            assertEquals(!initialRail, afterFirstToggle,
                    "Panel button in Courses mode should toggle the courses rail");

            FxTestHarness.runOnFxAndWait(() -> {
                Node renderPane = FxSceneLookup.findRenderPane(root);
                FxSceneLookup.assertVisibleInScene(renderPane);
                if (afterFirstToggle) {
                    FxSceneLookup.assertNoOverlap(FxSceneLookup.findCoursesRail(root), renderPane);
                }
            });

            FxSceneLookup.clickButton(root, "sidebarToggleBtn", "Panel");
            FxTestHarness.pumpFxEvents(3);
            assertEquals(initialRail, FxTestHarness.callOnFxAndWait(() -> isCoursesRailEffectivelyVisible(root)));
        }
    }

    // =========================================================================
    // EF9: Windows Fullscreen Entry/Exit & Dialog Focus/Titlebar (9 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef9")
    void ef9_t1_f11EntersAppFullScreenAndEscExits(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            fireKey(root, KeyCode.F11);
            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS, "F11 should enter fullscreen");

            fireKey(root, KeyCode.ESCAPE);
            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS, "Esc should exit fullscreen");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
                Node bottomBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-bottombar")).orElseThrow();
                FxSceneLookup.assertVisibleInScene(topBar);
                FxSceneLookup.assertVisibleInScene(bottomBar);
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef9")
    void ef9_t1_renderPaneFullAndExitButtonsToggleFullScreen(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent renderPane = (Parent) FxSceneLookup.findRenderPane(root);
                FxSceneLookup.findButton(renderPane, null, "Full").fire();
            });

            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS,
                    "Render Full button should enter fullscreen");
            FxTestHarness.waitUntilOnFx(() -> {
                Parent renderPane = (Parent) FxSceneLookup.findRenderPane(root);
                return FxSceneLookup.tryFindButton(renderPane, null, "Exit").isPresent();
            }, ACTION_TIMEOUT_MS, "Render button text should update to Exit");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent renderPane = (Parent) FxSceneLookup.findRenderPane(root);
                FxSceneLookup.findButton(renderPane, null, "Exit").fire();
            });

            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS,
                    "Render Exit button should exit fullscreen");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Parent renderPane = (Parent) FxSceneLookup.findRenderPane(root);
                assertTrue(FxSceneLookup.tryFindButton(renderPane, null, "Full").isPresent());
                FxSceneLookup.assertVisibleInScene(renderPane);
                Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
                FxSceneLookup.assertVisibleInScene(topBar);
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef9")
    void ef9_t1_preFullScreenMaximizedStatePreservedAcrossEnterExit(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            FxTestHarness.runOnFxAndWait(() -> stage.setMaximized(true));
            FxTestHarness.waitUntilOnFx(stage::isMaximized, ACTION_TIMEOUT_MS, "Stage maximized before fullscreen");
            FxTestHarness.pumpFxEvents(2);

            fireKey(root, KeyCode.F11);
            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS, "Enter fullscreen from maximized");

            fireKey(root, KeyCode.ESCAPE);
            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS, "Exit fullscreen via Esc");
            FxTestHarness.waitUntilOnFx(stage::isMaximized, ACTION_TIMEOUT_MS,
                    "Pre-fullscreen maximized state should be restored on exit");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef9")
    void ef9_t1_eventDialogAndSettingsDialogCloseRestoresOwnerWithoutFreeze(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Parent root = session.getMainWindow();
            Stage stage = session.getStage();

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                    modal -> FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "Cancel", "Close"),
                    ACTION_TIMEOUT_MS
            );
            FxTestHarness.pumpFxEvents(2);
            assertTrue(FxTestHarness.callOnFxAndWait(stage::isShowing));

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "Settings"),
                    modal -> FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "Close", "Done", "OK"),
                    ACTION_TIMEOUT_MS
            );
            FxTestHarness.pumpFxEvents(2);

            // Verify shell remains responsive and interactive after both modal closes
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.pumpFxEvents(2);
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(stage.isShowing());
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef9")
    void ef9_t2_rapidF11AndEscCyclesLeaveCleanNonFullScreenState(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            for (int i = 0; i < 4; i++) {
                fireKey(root, KeyCode.F11);
                fireKey(root, KeyCode.ESCAPE);
            }
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS,
                    "Rapid F11/Esc cycles should end out of fullscreen");
            FxTestHarness.runOnFxAndWait(() -> {
                Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                FxSceneLookup.assertVisibleInScene(topBar);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertNoOverlap(topBar, weekGrid);
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef9")
    void ef9_t2_fullScreenExitFollowedByModalEventDialogOpenAndClose(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            fireKey(root, KeyCode.F11);
            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS, "Enter fullscreen");
            fireKey(root, KeyCode.ESCAPE);
            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS, "Exit fullscreen");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(dialogRoot, null, "title", "Event");
                        titleField.setText("Post-Fullscreen Study Session");
                        FxSceneLookup.clickButton(dialogRoot, null, "Save", "OK");
                    },
                    ACTION_TIMEOUT_MS
            );

            FxTestHarness.waitUntil(() -> session.getRepository()
                    .findAllEvents()
                    .stream()
                    .anyMatch(e -> "Post-Fullscreen Study Session".equals(e.getTitle())),
                    ACTION_TIMEOUT_MS, "Event created after fullscreen exit should persist");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef9")
    void ef9_t2_tabSwitchingWhileFullScreenExitsFullScreenAndSwitchesCleanly(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            fireKey(root, KeyCode.F11);
            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS, "Enter app fullscreen in Calendar");

            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS,
                    "Switching tabs while in fullscreen should cleanly exit fullscreen");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node coursesRail = FxSceneLookup.findCoursesRail(root);
                FxSceneLookup.assertVisibleInScene(coursesRail);
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef9")
    void ef9_t2_escapeWhenNotFullScreenIsSafeNoOp(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();
            assertFalse(FxTestHarness.callOnFxAndWait(stage::isFullScreen));

            for (int i = 0; i < 3; i++) {
                fireKey(root, KeyCode.ESCAPE);
            }
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertFalse(stage.isFullScreen());
                assertTrue(stage.isShowing());
                FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root));
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef9")
    void ef9_t2_postFullScreenStageResizeAndLayoutRemainConsistent(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedCourseAndEvents(tempDir, "CMPT 201")) {
            Stage stage = session.getStage();
            Parent root = session.getMainWindow();

            fireKey(root, KeyCode.F11);
            FxTestHarness.waitUntilOnFx(stage::isFullScreen, ACTION_TIMEOUT_MS, "Enter fullscreen");
            fireKey(root, KeyCode.ESCAPE);
            FxTestHarness.waitUntilOnFx(() -> !stage.isFullScreen(), ACTION_TIMEOUT_MS, "Exit fullscreen");

            FxTestHarness.runOnFxAndWait(() -> {
                stage.setWidth(1080);
                stage.setHeight(720);
            });
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.runOnFxAndWait(() -> {
                Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
                Node bottomBar = FxSceneLookup.findByIdOrFallback(root, null,
                        n -> n.getStyleClass().contains("lc-bottombar")).orElseThrow();
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                FxSceneLookup.assertVisibleInScene(topBar);
                FxSceneLookup.assertVisibleInScene(bottomBar);
                FxSceneLookup.assertVisibleInScene(weekGrid);
                FxSceneLookup.assertNoOverlap(topBar, weekGrid);
                FxSceneLookup.assertNoOverlap(weekGrid, bottomBar);
            });
        }
    }

    // =========================================================================
    // Helper Methods (Zero private-field reflection)
    // =========================================================================

    private static FxTestHarness.AppSession seedCourseAndEvents(Path tempDir, String courseName) {
        return FxTestHarness.launchIsolatedSeeded(tempDir, session -> {
            try {
                E2eFixtureFactory.seedCurrentWeekEvents(session.getCalendarService(), LocalDate.now());
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        session.getCourseManager(),
                        tempDir.resolve("fixture-staging"),
                        courseName
                );
            } catch (Exception ex) {
                throw new RuntimeException("Failed seeding test fixtures", ex);
            }
        });
    }

    private static void openCoursesAndClickRender(Parent root, String courseName) {
        FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
        FxTestHarness.pumpFxEvents(3);

        FxTestHarness.waitUntilOnFx(() -> {
            Node rail = FxSceneLookup.tryFindCoursesRail(root).orElse(null);
            if (!(rail instanceof Parent railParent)) {
                return false;
            }
            List<Node> lists = FxSceneLookup.findAll(railParent, ListView.class::isInstance);
            if (lists.isEmpty()) {
                return false;
            }
            @SuppressWarnings("unchecked")
            ListView<Course> courseList = (ListView<Course>) lists.get(0);
            for (Course c : courseList.getItems()) {
                if (courseName.equalsIgnoreCase(c.getDisplayName())
                        || courseName.equalsIgnoreCase(c.getFolderName())) {
                    if (!c.equals(courseList.getSelectionModel().getSelectedItem())) {
                        courseList.getSelectionModel().select(c);
                    }
                    return true;
                }
            }
            return false;
        }, ACTION_TIMEOUT_MS, "Course list to populate and select " + courseName);

        FxTestHarness.pumpFxEvents(2);
        FxTestHarness.waitUntilOnFx(() -> {
            ButtonBase renderBtn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render").orElse(null);
            return renderBtn != null && !renderBtn.isDisabled();
        }, ACTION_TIMEOUT_MS, "Render button enabled");

        FxSceneLookup.clickButton(root, "renderBtn", "Render");
        FxTestHarness.pumpFxEvents(3);
        FxTestHarness.waitUntilOnFx(() -> isRenderPaneEffectivelyVisible(root), ACTION_TIMEOUT_MS,
                "Render pane to open");
    }

    private static boolean isRenderPaneEffectivelyVisible(Parent root) {
        return FxSceneLookup.tryFindRenderPane(root)
                .map(FxSceneLookup::isEffectivelyVisible)
                .orElse(false);
    }

    private static boolean isInspectorEffectivelyVisible(Parent root) {
        return FxSceneLookup.tryFindInspectorPane(root)
                .map(FxSceneLookup::isEffectivelyVisible)
                .orElse(false);
    }

    private static boolean isCoursesRailEffectivelyVisible(Parent root) {
        return FxSceneLookup.tryFindCoursesRail(root)
                .map(FxSceneLookup::isEffectivelyVisible)
                .orElse(false);
    }

    private static ButtonBase findTopBarCloseRenderButton(Parent root) {
        Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                n -> n.getStyleClass().contains("lc-topbar")).orElse(null);
        if (topBar instanceof Parent topBarParent) {
            return FxSceneLookup.tryFindButton(topBarParent, "closeRenderBtn", "Close Render").orElse(null);
        }
        return null;
    }

    private static void assertNoPairwiseOverlap(List<Node> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            for (int j = i + 1; j < nodes.size(); j++) {
                FxSceneLookup.assertNoOverlap(nodes.get(i), nodes.get(j));
            }
        }
    }

    private static MenuButton findAddPaneMenuButton(Parent root) {
        return FxSceneLookup.findAll(root, n -> n instanceof MenuButton mb
                        && mb.getText() != null
                        && mb.getText().contains("Add Pane"))
                .stream()
                .map(MenuButton.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Could not find '+ Add Pane' MenuButton"));
    }

    private static void fireAddWorkspacePaneMenuItem(Parent root, String displayName) {
        FxTestHarness.runOnFxAndWait(() -> {
            MenuButton addBtn = findAddPaneMenuButton(root);
            assertFalse(addBtn.isDisabled(), "Add Pane menu button must not be disabled");
            for (MenuItem item : addBtn.getItems()) {
                if (displayName.equalsIgnoreCase(item.getText())) {
                    item.fire();
                    return;
                }
            }
            throw new AssertionError("Could not find menu item '" + displayName + "' in + Add Pane");
        });
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<WorkspaceLayoutConfig.LayoutMode> findLayoutModeComboBox(Parent root) {
        return FxSceneLookup.findAll(root, n -> n instanceof ComboBox<?> cb
                        && !cb.getItems().isEmpty()
                        && cb.getItems().get(0) instanceof WorkspaceLayoutConfig.LayoutMode)
                .stream()
                .map(n -> (ComboBox<WorkspaceLayoutConfig.LayoutMode>) n)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Could not find LayoutMode ComboBox"));
    }

    private static Node waitForEventCard(Parent root, String titleSubstring) {
        AtomicReference<Node> found = new AtomicReference<>();
        FxTestHarness.waitUntilOnFx(() -> {
            Node weekGrid = FxSceneLookup.findWeekGrid(root);
            if (!(weekGrid instanceof Parent wgParent)) {
                return false;
            }
            List<Node> cards = FxSceneLookup.findAll(wgParent,
                    n -> n.getStyleClass().contains("event-block") && FxSceneLookup.isEffectivelyVisible(n));
            for (Node card : cards) {
                if (card instanceof Parent cp && FxSceneLookup.tryFindLabelWithText(cp, titleSubstring).isPresent()) {
                    found.set(card);
                    return true;
                }
            }
            return false;
        }, ACTION_TIMEOUT_MS, "Event card '" + titleSubstring + "' to appear in WeekGrid");
        return found.get();
    }

    private static void triggerDoubleClickAndActOnModal(Node target,
                                                        java.util.function.Consumer<Window> modalHandler) {
        Set<Window> existingWindows = FxTestHarness.callOnFxAndWait(() -> new HashSet<>(Window.getWindows()));

        FxTestHarness.runOnFxAndWait(() -> {
            Bounds local = target.getBoundsInLocal();
            double lx = local.getWidth() * 0.5;
            double ly = local.getHeight() * 0.5;
            javafx.geometry.Point2D screenPt = target.localToScreen(lx, ly);
            double scrX = screenPt != null ? screenPt.getX() : 0.0;
            double scrY = screenPt != null ? screenPt.getY() : 0.0;

            MouseEvent press = new MouseEvent(MouseEvent.MOUSE_PRESSED, lx, ly, scrX, scrY,
                    MouseButton.PRIMARY, 2, false, false, false, false,
                    true, false, false, false, false, true, null);
            MouseEvent release = new MouseEvent(MouseEvent.MOUSE_RELEASED, lx, ly, scrX, scrY,
                    MouseButton.PRIMARY, 2, false, false, false, false,
                    false, false, false, false, false, true, null);
            MouseEvent click = new MouseEvent(MouseEvent.MOUSE_CLICKED, lx, ly, scrX, scrY,
                    MouseButton.PRIMARY, 2, false, false, false, false,
                    false, false, false, false, false, true, null);
            javafx.event.Event.fireEvent(target, press);
            javafx.event.Event.fireEvent(target, release);
            javafx.event.Event.fireEvent(target, click);
        });

        AtomicReference<Window> detected = new AtomicReference<>();
        FxTestHarness.waitUntil(() -> {
            Window w = FxTestHarness.callOnFxAndWait(() -> {
                for (Window candidate : Window.getWindows()) {
                    if (candidate.isShowing() && !existingWindows.contains(candidate)) {
                        return candidate;
                    }
                }
                return null;
            });
            if (w != null) {
                detected.set(w);
                return true;
            }
            return false;
        }, ACTION_TIMEOUT_MS, "Modal window to appear after double-click");

        Window modal = detected.get();
        try {
            FxTestHarness.runOnFxAndWait(() -> modalHandler.accept(modal), ACTION_TIMEOUT_MS);
            FxTestHarness.waitUntilOnFx(() -> !modal.isShowing(), ACTION_TIMEOUT_MS, "Modal window to close");
            FxTestHarness.pumpFxEvents(2);
        } finally {
            if (FxTestHarness.callOnFxAndWait(modal::isShowing)) {
                FxTestHarness.runOnFxAndWait(() -> {
                    if (modal instanceof Stage s) {
                        s.close();
                    } else {
                        modal.hide();
                    }
                });
            }
        }
    }

    private static void fireKey(Node target, KeyCode code) {
        FxTestHarness.runOnFxAndWait(() -> {
            KeyEvent event = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
            javafx.event.Event.fireEvent(target, event);
        });
    }
}
