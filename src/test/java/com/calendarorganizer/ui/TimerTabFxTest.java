package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.timer.PomodoroSettings;
import javafx.event.ActionEvent;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimerTabFxTest {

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

    private <T extends Node> T find(String id, Class<T> type) {
        Node node = mainWindow.getScene().lookup("#" + id);
        assertNotNull(node, "#" + id);
        return type.cast(node);
    }

    private void click(String id) {
        find(id, Button.class).fire();
        // Scroll pane content only joins the scene graph after a CSS and layout pass.
        mainWindow.applyCss();
        mainWindow.layout();
    }

    private void enter(String fieldId, String text) {
        TextField field = find(fieldId, TextField.class);
        field.setText(text);
        field.fireEvent(new ActionEvent());
    }

    private String text(String labelId) {
        return find(labelId, Label.class).getText();
    }

    @Test
    void timerTabReplacesInspectorSectionAndHidesOtherControls(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        FxTestSupport.runOnFx(() -> {
            assertNull(mainWindow.getScene().lookup("#timerDisplayLabel"));
            assertNull(mainWindow.getScene().lookup("#focusSelectedEventBtn"));

            click("navTimerBtn");
            assertEquals("25:00", text("timerDisplayLabel"));
            assertEquals("Round 1 of 4", text("timerRoundLabel"));
            assertTrue(find("navTimerBtn", Button.class).getStyleClass().contains("lc-segment-active"));
            assertFalse(find("navCoursesBtn", Button.class).getStyleClass().contains("lc-segment-active"));
            assertFalse(find("sidebarToggleBtn", Button.class).isVisible());
            assertFalse(find("renderCourseBtn", Button.class).getParent().isVisible());

            click("navCalendarBtn");
            assertTrue(find("sidebarToggleBtn", Button.class).isVisible());
            assertNull(mainWindow.getScene().lookup("#timerDisplayLabel"));
        });
    }

    @Test
    void controlsAndSettingsFieldsWork(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        FxTestSupport.runOnFx(() -> {
            click("navTimerBtn");
            click("timerShortBreakPhaseBtn");
            assertEquals("05:00", text("timerDisplayLabel"));
            click("timerLongBreakPhaseBtn");
            assertEquals("15:00", text("timerDisplayLabel"));
            click("timerFocusPhaseBtn");

            enter("timerFocusLengthField", "abc");
            assertTrue(find("timerFeedbackLabel", Label.class).isVisible());
            assertEquals("25:00", text("timerDisplayLabel"));
            enter("timerFocusLengthField", "50");
            assertFalse(find("timerFeedbackLabel", Label.class).isVisible());
            assertEquals("50:00", text("timerDisplayLabel"));
            assertEquals("50 min", find("timerFocusLengthField", TextField.class).getText());

            Button startPause = find("timerStartPauseBtn", Button.class);
            startPause.fire();
            assertEquals("Pause", startPause.getText());
            startPause.fire();
            assertEquals("Resume", startPause.getText());
            click("timerResetBtn");
            assertEquals("Start", startPause.getText());
            click("timerSkipBtn");
            assertEquals("05:00", text("timerDisplayLabel"));
            assertEquals("0 focus sessions done", text("timerCompletedLabel"));
        });
    }

    @Test
    void phaseEndShowsReadyPillOnOtherTabsAndWaits(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        FxTestSupport.runOnFx(() -> {
            mainWindow.getTimerTabView().setMuted(true);
            assertFalse(find("timerStatusPill", Button.class).isManaged());
            click("navTimerBtn");
            enter("timerFocusLengthField", "1s");
            click("timerStartPauseBtn");
            assertTrue(find("timerStatusPill", Button.class).isVisible());
            click("navCoursesBtn");
        });
        FxTestSupport.awaitCondition("Focus phase ends",
                () -> mainWindow.getTimerTabView().getSession().isNextPhaseReady(), 4000);

        FxTestSupport.runOnFx(() -> {
            Button pill = find("timerStatusPill", Button.class);
            assertEquals("Break ready", pill.getText());
            assertTrue(pill.getStyleClass().contains("timer-status-pill-alert"));
            click("timerStatusPill");
            assertEquals("05:00", text("timerDisplayLabel"));
            assertEquals("1 focus session done", text("timerCompletedLabel"));
            assertEquals("Start", find("timerStartPauseBtn", Button.class).getText());

            click("timerStartPauseBtn");
            assertFalse(pill.getStyleClass().contains("timer-status-pill-alert"));
            assertTrue(pill.getText().startsWith("Short break "));
            click("timerResetBtn");
            assertFalse(pill.isVisible());
        });
    }

    @Test
    void renderPaneStaysOpenBesideTimer(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        Course course = env.courseManager.createCourse("CS 101");
        env.courseManager.importExternalFile(course, CourseSection.LECTURES,
                FxTestSupport.createSamplePdf(tempDir.resolve("slides.pdf"), 1));
        FxTestSupport.runOnFx(() -> click("navCoursesBtn"));
        FxTestSupport.awaitCondition("Course selected",
                () -> course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null, 4000);
        FxTestSupport.runOnFx(() -> {
            click("renderBtn");
            click("navTimerBtn");
        });
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            assertTrue(mainWindow.isRenderPaneOpen());
            assertNotNull(mainWindow.getScene().lookup("#timerDisplayLabel"));
            assertTrue(find("closeRenderBtn", Button.class).isVisible());
            click("closeRenderBtn");
            assertFalse(mainWindow.isRenderPaneOpen());
            assertNotNull(mainWindow.getScene().lookup("#timerDisplayLabel"));
        });
    }

    @Test
    void settingsAreSavedAndLoadedByNextWindow(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        FxTestSupport.runOnFx(() -> {
            click("navTimerBtn");
            enter("timerFocusLengthField", "40");
            find("timerRoundsBox", ComboBox.class).getSelectionModel().select(Integer.valueOf(6));
            click("timerMuteBtn");
            // Typed but not confirmed: closing the window must still keep it.
            find("timerShortBreakLengthField", TextField.class).setText("90s");
        });
        tearDown();

        showMainWindow(tempDir, 1240, 780);
        FxTestSupport.awaitCondition("Saved settings load",
                () -> new PomodoroSettings(2400L, 90L, 900L, 6, false)
                        .equals(mainWindow.getTimerTabView().getSession().getSettings()), 4000);
        FxTestSupport.runOnFx(() -> {
            click("navTimerBtn");
            assertEquals("40:00", text("timerDisplayLabel"));
            assertEquals("Round 1 of 6", text("timerRoundLabel"));
            assertEquals("Muted", find("timerMuteBtn", Button.class).getText());
        });
    }

    @Test
    void timerRendersAcrossThemesAndNarrowWindowWithZeroCssWarnings(@TempDir Path tempDir) throws Exception {
        List<String> cssWarnings = new CopyOnWriteArrayList<>();
        Handler capture = new Handler() {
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
        Logger fxLogger = Logger.getLogger("javafx.scene");
        Logger cssLogger = Logger.getLogger("javafx.css");
        fxLogger.addHandler(capture);
        cssLogger.addHandler(capture);
        try {
            showMainWindow(tempDir, 900, 650);
            for (UiTheme theme : new UiTheme[]{UiTheme.CHARCOAL, UiTheme.MIDNIGHT, UiTheme.PAPER}) {
                FxTestSupport.runOnFx(() -> {
                    mainWindow.applyTheme(theme);
                    click("navTimerBtn");
                    mainWindow.applyCss();
                    mainWindow.layout();
                    Bounds content = find("timerScroll", ScrollPane.class).getContent().getLayoutBounds();
                    assertTrue(content.getWidth() <= mainWindow.getWidth(), "Timer content must fit the window width");
                });
                FxTestSupport.flushFxPulse();
            }
            assertTrue(cssWarnings.isEmpty(), "Unexpected CSS warnings: " + cssWarnings);
        } finally {
            fxLogger.removeHandler(capture);
            cssLogger.removeHandler(capture);
        }
    }
}
