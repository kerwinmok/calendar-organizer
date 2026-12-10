package com.calendarorganizer.e2e.tier12;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.e2e.support.ProbeHelpers;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.ui.UiTheme;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 (Category-Partition) and Tier 2 (Boundary & Corner Case) E2E tests for:
 * <ul>
 *     <li>EF10: Apple-Grade Visual Polish, Light/Dark Theming &amp; Screenshot Verification</li>
 *     <li>EF11: Click Responsiveness &amp; Measured Latency</li>
 * </ul>
 */
@Tag("e2e")
@Tag("tier12")
class ThemeAndLatencyE2ETest {

    private static final long ACTION_TIMEOUT_MS = 10_000L;
    private static final long TAB_LATENCY_BUDGET_MS = 1_500L;
    private static final long DIALOG_LATENCY_BUDGET_MS = 1_500L;
    private static final long PANEL_LATENCY_BUDGET_MS = 1_000L;
    private static final long RENDER_LATENCY_BUDGET_MS = 2_000L;

    // =========================================================================
    // EF10: Apple-Grade Visual Polish, Theming & Screenshots (10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef10")
    void ef10_t1_switchingThemesViaSettingsDialogUpdatesRootCssClass(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            selectThemeInSettingsDialog(root, UiTheme.PAPER);
            FxTestHarness.runOnFxAndWait(() -> assertSingleThemeClass(root, "theme-paper"));

            selectThemeInSettingsDialog(root, UiTheme.CHARCOAL);
            FxTestHarness.runOnFxAndWait(() -> assertSingleThemeClass(root, "theme-charcoal"));

            selectThemeInSettingsDialog(root, UiTheme.MIDNIGHT);
            FxTestHarness.runOnFxAndWait(() -> assertSingleThemeClass(root, "theme-midnight"));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef10")
    void ef10_t1_themeSelectionPersistsAcrossAppSessionRestart(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session1 = seedStandardApp(tempDir)) {
            selectThemeInSettingsDialog(session1.getMainWindow(), UiTheme.PAPER);
        }

        try (FxTestHarness.AppSession session2 = FxTestHarness.launchIsolated(tempDir)) {
            Parent root2 = session2.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> assertSingleThemeClass(root2, "theme-paper"));

            selectThemeInSettingsDialog(root2, UiTheme.MIDNIGHT);
        }

        try (FxTestHarness.AppSession session3 = FxTestHarness.launchIsolated(tempDir)) {
            Parent root3 = session3.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> assertSingleThemeClass(root3, "theme-midnight"));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef10")
    void ef10_t1_activeThemePropagatesToDialogsWithStylesheet(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.PAPER));
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "Settings"),
                    modal -> {
                        DialogPane pane = findDialogPane(modal.getScene().getRoot());
                        assertTrue(pane.getStyleClass().contains("theme-paper"),
                                "SettingsDialog should have theme-paper style class");
                        assertStylesheetAttached(modal.getScene());
                        FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "Close", "Done", "OK");
                    },
                    ACTION_TIMEOUT_MS
            );

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                    modal -> {
                        DialogPane pane = findDialogPane(modal.getScene().getRoot());
                        assertTrue(pane.getStyleClass().contains("theme-paper"),
                                "EventDialog should inherit theme-paper style class");
                        assertStylesheetAttached(modal.getScene());
                        FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "Cancel", "Close");
                    },
                    ACTION_TIMEOUT_MS
            );

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.MIDNIGHT));
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                    modal -> {
                        DialogPane pane = findDialogPane(modal.getScene().getRoot());
                        assertTrue(pane.getStyleClass().contains("theme-midnight"),
                                "EventDialog should inherit theme-midnight style class");
                        FxSceneLookup.clickButton(modal.getScene().getRoot(), null, "Cancel", "Close");
                    },
                    ACTION_TIMEOUT_MS
            );
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef10")
    void ef10_t1_captureScenePngProducesNonBlankVisuallyDistinctLightAndDarkRenders(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Scene scene = session.getScene();
            Path shotDir = tempDir.resolve("shots");

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.PAPER));
            FxTestHarness.pumpFxEvents(4);
            BufferedImage paperImg = ProbeHelpers.captureScenePng(scene, shotDir.resolve("calendar-paper.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(paperImg);

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.CHARCOAL));
            FxTestHarness.pumpFxEvents(4);
            BufferedImage charcoalImg = ProbeHelpers.captureScenePng(scene, shotDir.resolve("calendar-charcoal.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(charcoalImg);

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.MIDNIGHT));
            FxTestHarness.pumpFxEvents(4);
            BufferedImage midnightImg = ProbeHelpers.captureScenePng(scene, shotDir.resolve("calendar-midnight.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(midnightImg);

            assertTrue(ProbeHelpers.imagesDiffer(paperImg, charcoalImg),
                    "Paper light theme and Charcoal dark theme must render visually distinct pixels");
            assertTrue(ProbeHelpers.imagesDiffer(paperImg, midnightImg),
                    "Paper light theme and Midnight OLED theme must render visually distinct pixels");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef10")
    void ef10_t1_allMainViewsMaintainPositiveBoundsAndZeroOverlapAcrossThemes(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            Scene scene = session.getScene();

            for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.MIDNIGHT)) {
                FxTestHarness.runOnFxAndWait(() -> {
                    session.getMainWindow().applyTheme(theme);
                    assertStylesheetAttached(scene);
                });
                FxTestHarness.pumpFxEvents(2);

                // Calendar view layout check
                FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
                FxTestHarness.pumpFxEvents(3);
                FxTestHarness.runOnFxAndWait(() -> assertShellChromeAndCenterNoOverlap(root, FxSceneLookup.findWeekGrid(root)));

                // Courses view layout check
                FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
                FxTestHarness.pumpFxEvents(3);
                FxTestHarness.runOnFxAndWait(() -> assertShellChromeAndCenterNoOverlap(root, FxSceneLookup.findCoursesRail(root)));
            }
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef10")
    void ef10_t2_rapidCyclingAcrossAllFourThemesLeavesSingleValidThemeClass(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            for (int i = 0; i < 3; i++) {
                for (UiTheme theme : List.of(UiTheme.PAPER, UiTheme.CHARCOAL, UiTheme.MIDNIGHT, UiTheme.SYSTEM)) {
                    FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(theme));
                }
            }
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                List<String> present = countPresentThemeClasses(root);
                assertEquals(1, present.size(),
                        "Root must contain exactly 1 resolved theme class after rapid cycling, found: " + present);
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef10")
    void ef10_t2_uiThemeFromIdHandlesNullBlankWhitespaceCaseAndUnknownFallback(@TempDir Path tempDir) throws Exception {
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId(null));
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId(""));
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId("   "));
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId("unknown-apple-theme"));
        assertEquals(UiTheme.PAPER, UiTheme.fromId("  PAPER  "));
        assertEquals(UiTheme.MIDNIGHT, UiTheme.fromId("MiDnIgHt"));
        assertEquals(UiTheme.CHARCOAL, UiTheme.fromId("charcoal"));

        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(null));
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                List<String> present = countPresentThemeClasses(root);
                assertEquals(1, present.size(), "applyTheme(null) should safely fall back to SYSTEM");
                assertTrue(present.contains("theme-charcoal") || present.contains("theme-paper"));
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef10")
    void ef10_t2_systemThemeResolvesCleanlyAcrossCalendarCoursesWorkspaceAndRender(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.SYSTEM));
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                List<String> present = countPresentThemeClasses(root);
                assertEquals(1, present.size());
                assertTrue(present.contains("theme-paper") || present.contains("theme-charcoal"),
                        "SYSTEM theme must resolve to theme-paper or theme-charcoal, got: " + present);
            });

            openCoursesAndClickRender(root, "CMPT 201");
            BufferedImage coursesRenderShot = ProbeHelpers.captureScenePng(
                    session.getScene(), tempDir.resolve("system-courses-render.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(coursesRenderShot);
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef10")
    void ef10_t2_renderPaneAndWorkspaceSnapshotsDifferUnderPaperVsMidnight(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            Scene scene = session.getScene();
            openCoursesAndClickRender(root, "CMPT 201");

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.PAPER));
            FxTestHarness.pumpFxEvents(4);
            BufferedImage renderPaper = ProbeHelpers.captureScenePng(scene, tempDir.resolve("render-paper.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(renderPaper);

            FxTestHarness.runOnFxAndWait(() -> session.getMainWindow().applyTheme(UiTheme.MIDNIGHT));
            FxTestHarness.pumpFxEvents(4);
            BufferedImage renderMidnight = ProbeHelpers.captureScenePng(scene, tempDir.resolve("render-midnight.png"));
            ProbeHelpers.assertImageNonBlankAndVaried(renderMidnight);

            assertTrue(ProbeHelpers.imagesDiffer(renderPaper, renderMidnight),
                    "Courses + Render pane under Paper vs Midnight must produce distinct screenshots");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef10")
    void ef10_t2_corruptedPersistedThemePreferenceFallsBackSafelyOnLaunch(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s ->
                s.getCalendarService().saveTheme("invalid_corrupt_theme_value"))) {
            Parent root = session.getMainWindow();
            FxTestHarness.runOnFxAndWait(() -> {
                List<String> present = countPresentThemeClasses(root);
                assertEquals(1, present.size(),
                        "Corrupted persisted theme should fall back to valid resolved SYSTEM theme");
                assertTrue(present.contains("theme-paper") || present.contains("theme-charcoal"));
            });
        }
    }

    // =========================================================================
    // EF11: Click Responsiveness & Measured Latency (10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef11")
    void ef11_t1_tabTransitionsCalendarCoursesWorkspaceCalendarCompleteWithinBudget(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            long toCoursesMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "navCoursesBtn", "Courses").fire(),
                    () -> FxSceneLookup.tryFindCoursesRail(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(toCoursesMs < TAB_LATENCY_BUDGET_MS,
                    "Calendar -> Courses transition took " + toCoursesMs + " ms (budget < " + TAB_LATENCY_BUDGET_MS + " ms)");

            long toCalendarMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "navCalendarBtn", "Calendar").fire(),
                    () -> FxSceneLookup.tryFindWeekGrid(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(toCalendarMs < TAB_LATENCY_BUDGET_MS,
                    "Courses -> Calendar transition took " + toCalendarMs + " ms (budget < " + TAB_LATENCY_BUDGET_MS + " ms)");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef11")
    void ef11_t1_eventDialogAndSettingsDialogOpenPromptlyAndStayResponsive(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            long eventOpenMs = measureModalOpenAndCloseMs(root, null, "+ Event", "Cancel", "Close");
            assertTrue(eventOpenMs < DIALOG_LATENCY_BUDGET_MS,
                    "EventDialog open latency " + eventOpenMs + " ms exceeded budget " + DIALOG_LATENCY_BUDGET_MS + " ms");

            long settingsOpenMs = measureModalOpenAndCloseMs(root, null, "Settings", "Close", "Done", "OK");
            assertTrue(settingsOpenMs < DIALOG_LATENCY_BUDGET_MS,
                    "SettingsDialog open latency " + settingsOpenMs + " ms exceeded budget " + DIALOG_LATENCY_BUDGET_MS + " ms");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef11")
    void ef11_t1_panelToggleInCalendarAndCoursesCompletesWithinBudget(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            long hideInspectorMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "sidebarToggleBtn", "Panel").fire(),
                    () -> !FxSceneLookup.tryFindInspectorPane(root)
                            .map(FxSceneLookup::isEffectivelyVisible)
                            .orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(hideInspectorMs < PANEL_LATENCY_BUDGET_MS,
                    "Calendar Panel hide took " + hideInspectorMs + " ms");

            long showInspectorMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "sidebarToggleBtn", "Panel").fire(),
                    () -> FxSceneLookup.tryFindInspectorPane(root)
                            .map(FxSceneLookup::isEffectivelyVisible)
                            .orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(showInspectorMs < PANEL_LATENCY_BUDGET_MS,
                    "Calendar Panel show took " + showInspectorMs + " ms");

            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.pumpFxEvents(3);

            long hideRailMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "sidebarToggleBtn", "Panel").fire(),
                    () -> !FxSceneLookup.tryFindCoursesRail(root)
                            .map(FxSceneLookup::isEffectivelyVisible)
                            .orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(hideRailMs < PANEL_LATENCY_BUDGET_MS,
                    "Courses Panel hide took " + hideRailMs + " ms");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef11")
    void ef11_t1_clickingCourseNoteDoesNotFlashLoadingOrStallFxThread(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course course = s.getCourseManager().createCourse("CMPT 201");
                s.getCourseManager().createItem(course, CourseSection.NOTES, "alpha-note", "# Alpha\nFirst note body.");
                s.getCourseManager().createItem(course, CourseSection.NOTES, "beta-note", "# Beta\nSecond note body.");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            Parent root = session.getMainWindow();
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.pumpFxEvents(3);
            selectCourseInRail(root, "CMPT 201");
            FxSceneLookup.clickButton(root, null, "Notes");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.waitUntilOnFx(() -> findCourseItemList(root).getItems().size() >= 2,
                    ACTION_TIMEOUT_MS, "Notes item list to populate");

            List<String> observedEditorTexts = Collections.synchronizedList(new ArrayList<>());
            TextArea editor = FxTestHarness.callOnFxAndWait(() ->
                    FxSceneLookup.tryFindTextArea(root, null, "markdown-editor").orElseThrow());
            ChangeListener<String> listener = (obs, oldVal, newVal) -> {
                if (newVal != null) {
                    observedEditorTexts.add(newVal);
                }
            };
            FxTestHarness.runOnFxAndWait(() -> editor.textProperty().addListener(listener));

            try {
                long switchNoteMs = ProbeHelpers.measureFxActionMs(
                        () -> {
                            ListView<CourseItem> items = findCourseItemList(root);
                            for (CourseItem item : items.getItems()) {
                                if (item.getFileName().contains("beta-note")) {
                                    items.getSelectionModel().select(item);
                                    break;
                                }
                            }
                        },
                        () -> editor.getText() != null && editor.getText().contains("Second note body."),
                        ACTION_TIMEOUT_MS
                );

                assertTrue(switchNoteMs < TAB_LATENCY_BUDGET_MS,
                        "Switching course note took " + switchNoteMs + " ms");

                long fxHeartbeatMs = ProbeHelpers.measureFxActionMs(() -> {}, null, ACTION_TIMEOUT_MS);
                assertTrue(fxHeartbeatMs < 300L, "FX thread heartbeat stalled: " + fxHeartbeatMs + " ms");

                for (String seen : observedEditorTexts) {
                    assertFalse(seen.toLowerCase(Locale.ROOT).contains("loading..."),
                            "Quick course note click must not flash 'Loading...', observed: " + seen);
                }
            } finally {
                FxTestHarness.runOnFxAndWait(() -> editor.textProperty().removeListener(listener));
            }
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef11")
    void ef11_t1_clickingRenderDisplaysRenderPaneAndProgressPromptlyWithoutBlockingFx(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.pumpFxEvents(3);
            selectCourseInRail(root, "CMPT 201");

            FxTestHarness.waitUntilOnFx(() -> {
                ButtonBase btn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render").orElse(null);
                return btn != null && !btn.isDisabled();
            }, ACTION_TIMEOUT_MS, "Render button enabled");

            AtomicBoolean barVisibleOnClick = new AtomicBoolean(false);
            AtomicReference<Double> barProgressOnClick = new AtomicReference<>(-1.0);
            long renderOpenMs = ProbeHelpers.measureFxActionMs(
                    () -> {
                        FxSceneLookup.findButton(root, "renderBtn", "Render").fire();
                        ProgressBar bar = FxSceneLookup.findRenderProgressBar(root);
                        barVisibleOnClick.set(FxSceneLookup.isEffectivelyVisible(bar));
                        barProgressOnClick.set(bar.getProgress());
                    },
                    () -> FxSceneLookup.tryFindRenderPane(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(renderOpenMs < RENDER_LATENCY_BUDGET_MS,
                    "Clicking Render took " + renderOpenMs + " ms to display render pane (budget < "
                            + RENDER_LATENCY_BUDGET_MS + " ms)");
            assertTrue(barVisibleOnClick.get(),
                    "Clicking Render must immediately show loading ProgressBar (#renderProgressBar)");
            assertTrue(barProgressOnClick.get() >= 0.0 && barProgressOnClick.get() <= 1.0,
                    "Render ProgressBar must start determinate in [0.0, 1.0], got: " + barProgressOnClick.get());

            ProgressBar bar = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderProgressBar(root));
            assertNotNull(bar, "Render pane must expose loading ProgressBar (#renderProgressBar)");

            // Confirm FX thread remains immediately responsive while Render loads in background
            long fxHeartbeatMs = ProbeHelpers.measureFxActionMs(() -> {}, null, ACTION_TIMEOUT_MS);
            assertTrue(fxHeartbeatMs < 400L,
                    "FX thread blocked during Render load (heartbeat " + fxHeartbeatMs + " ms)");

            FxTestHarness.waitUntilOnFx(() -> {
                ProgressBar currentBar = FxSceneLookup.findRenderProgressBar(root);
                return FxSceneLookup.tryFindRenderPane(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false)
                        && (!FxSceneLookup.isEffectivelyVisible(currentBar) || currentBar.getProgress() >= 0.99);
            }, ACTION_TIMEOUT_MS, "Render loading ProgressBar should complete and settle cleanly");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef11")
    void ef11_t2_tenRapidViewSwitchesStayResponsiveWithZeroStall(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            long startNs = System.nanoTime();
            for (int i = 0; i < 10; i++) {
                FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
                FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            }
            long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            FxTestHarness.pumpFxEvents(3);

            long postHeartbeatMs = ProbeHelpers.measureFxActionMs(() -> {}, null, ACTION_TIMEOUT_MS);
            assertTrue(postHeartbeatMs < 500L,
                    "FX thread stalled after 10x rapid view switching: " + postHeartbeatMs + " ms");
            assertTrue(totalMs < 10_000L, "30 tab switches took excessively long: " + totalMs + " ms");

            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.assertVisibleInScene(FxSceneLookup.findWeekGrid(root)));
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef11")
    void ef11_t2_heavySeededWorkspace50EventsAnd20PagePdfRemainsResponsive(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                LocalDate weekStart = s.getCalendarService().weekStartOf(LocalDate.now());
                List<CalendarLayer> layers = s.getCalendarService().findAllCalendars();
                long calId = layers.isEmpty() ? 1L : layers.get(0).getId();

                for (int i = 0; i < 50; i++) {
                    LocalDate day = weekStart.plusDays(i % 7);
                    int hour = 7 + ((i / 7) * 2) % 14;
                    s.getCalendarService().saveManualEvent(new CalendarEvent(
                            0L, null,
                            "Heavy Event #" + (i + 1),
                            LocalDateTime.of(day, LocalTime.of(hour, 0)),
                            LocalDateTime.of(day, LocalTime.of(hour, 45)),
                            EventCategory.STUDY,
                            EventSource.MANUAL,
                            "Stress test event " + i,
                            calId,
                            EventColor.BLUE
                    ));
                }

                Course heavyCourse = s.getCourseManager().createCourse("PHYS 301");
                Path bigPdf = E2eFixtureFactory.createTwentyPagePdf(
                        tempDir.resolve("staging").resolve("heavy-20-pages.pdf"),
                        "PHYS 301 Quantum"
                );
                s.getCourseManager().importExternalFile(heavyCourse, CourseSection.LECTURES, bigPdf);
            } catch (Exception ex) {
                throw new RuntimeException("Failed seeding heavy workspace", ex);
            }
        })) {
            Parent root = session.getMainWindow();

            long shiftMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "nextWeekBtn", ">").fire(),
                    () -> FxSceneLookup.tryFindWeekGrid(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(shiftMs < TAB_LATENCY_BUDGET_MS, "Heavy week shift took " + shiftMs + " ms");

            long toCoursesMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "navCoursesBtn", "Courses").fire(),
                    () -> FxSceneLookup.tryFindCoursesRail(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(toCoursesMs < TAB_LATENCY_BUDGET_MS, "Heavy switch to Courses took " + toCoursesMs + " ms");

            selectCourseInRail(root, "PHYS 301");

            long renderMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, "renderBtn", "Render").fire(),
                    () -> FxSceneLookup.tryFindRenderPane(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    ACTION_TIMEOUT_MS
            );
            assertTrue(renderMs < RENDER_LATENCY_BUDGET_MS,
                    "Heavy 20-page PDF Render open took " + renderMs + " ms");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef11")
    void ef11_t2_savingNewEventViaDialogUpdatesGridPromptly(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            AtomicLong saveStartNs = new AtomicLong(0L);

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.clickButton(root, null, "+ Event"),
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(dialogRoot, null, "title", "Event");
                        titleField.setText("Prompt Async Event");
                        saveStartNs.set(System.nanoTime());
                        FxSceneLookup.clickButton(dialogRoot, null, "Save", "OK");
                    },
                    ACTION_TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> {
                Node weekGrid = FxSceneLookup.findWeekGrid(root);
                return weekGrid instanceof Parent wp
                        && FxSceneLookup.tryFindLabelWithText(wp, "Prompt Async Event").isPresent();
            }, ACTION_TIMEOUT_MS, "Saved event card to appear in WeekGrid");

            long saveToGridMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - saveStartNs.get());
            assertTrue(saveToGridMs < TAB_LATENCY_BUDGET_MS,
                    "Saving new event and updating WeekGrid took " + saveToGridMs + " ms");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef11")
    void ef11_t2_nlpQuickAddSentenceExecutesOffFxThreadAndUpdatesViewPromptly(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();

            FxTestHarness.runOnFxAndWait(() -> {
                TextField cmdField = FxSceneLookup.findTextField(root, null, "Ask", "schedule", "Gemini");
                cmdField.setText("study tomorrow 10am to 11am");
            });

            long clickToFxReturnMs = ProbeHelpers.measureFxActionMs(
                    () -> FxSceneLookup.findButton(root, null, "Add").fire(),
                    null,
                    ACTION_TIMEOUT_MS
            );
            assertTrue(clickToFxReturnMs < 500L,
                    "NLP Add click must not block FX thread (took " + clickToFxReturnMs + " ms)");

            FxTestHarness.waitUntil(() -> session.getRepository()
                    .findAllEvents()
                    .stream()
                    .anyMatch(e -> e.getTitle() != null && e.getTitle().toLowerCase(Locale.ROOT).contains("study")),
                    ACTION_TIMEOUT_MS, "NLP quick-add event persisted asynchronously");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef11")
    void ef11_t2_shutdownCompletesPromptlyAndReleasesSessionCleanly(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = seedStandardApp(tempDir)) {
            Parent root = session.getMainWindow();
            openCoursesAndClickRender(root, "CMPT 201");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            long startNs = System.nanoTime();
            session.close();
            long shutdownMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

            assertTrue(shutdownMs < 3_000L,
                    "Clean session shutdown took " + shutdownMs + " ms (budget < 3000 ms)");
            assertFalse(FxTestHarness.callOnFxAndWait(() -> session.getStage().isShowing()),
                    "Stage must be closed after shutdown");
        }
    }

    // =========================================================================
    // Helpers (Zero private-field reflection)
    // =========================================================================

    private static FxTestHarness.AppSession seedStandardApp(Path tempDir) {
        return FxTestHarness.launchIsolatedSeeded(tempDir, session -> {
            try {
                E2eFixtureFactory.seedCurrentWeekEvents(session.getCalendarService(), LocalDate.now());
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        session.getCourseManager(),
                        tempDir.resolve("fixture-staging"),
                        "CMPT 201"
                );
            } catch (Exception ex) {
                throw new RuntimeException("Failed seeding test fixtures", ex);
            }
        });
    }

    private static void selectThemeInSettingsDialog(Parent root, UiTheme targetTheme) {
        FxTestHarness.openModalAndAct(
                () -> FxSceneLookup.clickButton(root, null, "Settings"),
                modal -> {
                    Parent dialogRoot = modal.getScene().getRoot();
                    @SuppressWarnings("unchecked")
                    ComboBox<UiTheme> themeBox = FxSceneLookup.findAll(dialogRoot,
                                    n -> n instanceof ComboBox<?> cb
                                            && !cb.getItems().isEmpty()
                                            && cb.getItems().get(0) instanceof UiTheme)
                            .stream()
                            .map(n -> (ComboBox<UiTheme>) n)
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("Theme ComboBox not found in SettingsDialog"));
                    themeBox.setValue(targetTheme);
                    FxSceneLookup.clickButton(dialogRoot, null, "Close", "Done", "OK");
                },
                ACTION_TIMEOUT_MS
        );
        FxTestHarness.pumpFxEvents(3);
    }

    private static void assertSingleThemeClass(Parent root, String expectedClass) {
        List<String> present = countPresentThemeClasses(root);
        assertEquals(List.of(expectedClass), present,
                "Expected root to have only theme class '" + expectedClass + "', got: " + present);
    }

    private static List<String> countPresentThemeClasses(Parent root) {
        List<String> themeClasses = new ArrayList<>();
        for (String candidate : List.of("theme-paper", "theme-charcoal", "theme-midnight")) {
            if (root.getStyleClass().contains(candidate)) {
                themeClasses.add(candidate);
            }
        }
        return themeClasses;
    }

    private static DialogPane findDialogPane(Parent root) {
        if (root instanceof DialogPane dp) {
            return dp;
        }
        return FxSceneLookup.findAll(root, DialogPane.class::isInstance)
                .stream()
                .map(DialogPane.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("DialogPane not found in modal root"));
    }

    private static void assertStylesheetAttached(Scene scene) {
        assertNotNull(scene);
        boolean hasStylesCss = scene.getStylesheets().stream()
                .anyMatch(url -> url.contains("styles.css"));
        if (!hasStylesCss && scene.getRoot() instanceof Parent p) {
            hasStylesCss = p.getStylesheets().stream().anyMatch(url -> url.contains("styles.css"))
                    || (p instanceof DialogPane dp
                    && dp.getStylesheets().stream().anyMatch(url -> url.contains("styles.css")));
        }
        assertTrue(hasStylesCss, "Expected /styles.css stylesheet to be attached");
    }

    private static void assertShellChromeAndCenterNoOverlap(Parent root, Node centerNode) {
        Node topBar = FxSceneLookup.findByIdOrFallback(root, null,
                n -> n.getStyleClass().contains("lc-topbar")).orElseThrow();
        Node bottomBar = FxSceneLookup.findByIdOrFallback(root, null,
                n -> n.getStyleClass().contains("lc-bottombar")).orElseThrow();
        FxSceneLookup.assertVisibleInScene(topBar);
        FxSceneLookup.assertVisibleInScene(bottomBar);
        FxSceneLookup.assertVisibleInScene(centerNode);
        FxSceneLookup.assertNoOverlap(topBar, centerNode);
        FxSceneLookup.assertNoOverlap(centerNode, bottomBar);
        FxSceneLookup.assertNoOverlap(topBar, bottomBar);
    }

    private static void selectCourseInRail(Parent root, String courseName) {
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
        }, ACTION_TIMEOUT_MS, "Course '" + courseName + "' to appear in rail");
        FxTestHarness.pumpFxEvents(2);
    }

    @SuppressWarnings("unchecked")
    private static ListView<CourseItem> findCourseItemList(Parent root) {
        Parent courseTab = FxSceneLookup.findAll(root,
                        n -> "CourseTabView".equals(n.getClass().getSimpleName()))
                .stream()
                .filter(Parent.class::isInstance)
                .map(Parent.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("CourseTabView not found in scene"));
        Node filesPane = FxSceneLookup.findByIdOrFallback(courseTab, null,
                        n -> n.getStyleClass().contains("lc-inset-pane"))
                .orElseThrow(() -> new AssertionError("Course files pane (.lc-inset-pane) not found"));
        if (!(filesPane instanceof Parent scope)) {
            throw new AssertionError("Course files pane (.lc-inset-pane) is not a Parent");
        }
        return FxSceneLookup.findAll(scope, ListView.class::isInstance)
                .stream()
                .map(n -> (ListView<CourseItem>) n)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Course items ListView not found"));
    }

    private static void openCoursesAndClickRender(Parent root, String courseName) {
        FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
        FxTestHarness.pumpFxEvents(3);
        selectCourseInRail(root, courseName);

        FxTestHarness.waitUntilOnFx(() -> {
            ButtonBase renderBtn = FxSceneLookup.tryFindButton(root, "renderBtn", "Render").orElse(null);
            return renderBtn != null && !renderBtn.isDisabled();
        }, ACTION_TIMEOUT_MS, "Render button enabled");

        FxSceneLookup.clickButton(root, "renderBtn", "Render");
        FxTestHarness.pumpFxEvents(3);
        FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(root)
                        .map(FxSceneLookup::isEffectivelyVisible)
                        .orElse(false),
                ACTION_TIMEOUT_MS, "Render pane to open");
    }

    private static long measureModalOpenAndCloseMs(Parent root,
                                                   String triggerFxId,
                                                   String triggerText,
                                                   String... closeButtonTexts) {
        Set<Window> existingWindows = FxTestHarness.callOnFxAndWait(() -> new HashSet<>(Window.getWindows()));
        long startNs = System.nanoTime();
        Platform.runLater(() -> FxSceneLookup.findButton(root, triggerFxId, triggerText).fire());

        AtomicReference<Window> detected = new AtomicReference<>();
        FxTestHarness.waitUntil(() -> {
            Window w = FxTestHarness.callOnFxAndWait(() -> {
                for (Window candidate : Window.getWindows()) {
                    if (candidate.isShowing()
                            && candidate.getScene() != null
                            && !existingWindows.contains(candidate)) {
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
        }, ACTION_TIMEOUT_MS, "Modal window '" + triggerText + "' to open");

        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
        Window modal = detected.get();
        try {
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.clickButton(modal.getScene().getRoot(), null, closeButtonTexts));
            FxTestHarness.waitUntilOnFx(() -> !modal.isShowing(), ACTION_TIMEOUT_MS,
                    "Modal window '" + triggerText + "' to close");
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
        return elapsedMs;
    }
}
