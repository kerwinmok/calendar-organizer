package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.timer.TimerState;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FocusTimerFxTest {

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

    @Test
    void controlsPresetsCustomCompletionAndCrossTabPillWork(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);

        FxTestSupport.runOnFx(() -> {
            FocusTimerPanel panel = mainWindow.getCalendarTabView().getFocusTimerPanel();
            panel.setMuted(true);

            Button pill = (Button) mainWindow.getScene().lookup("#timerStatusPill");
            assertFalse(pill.isVisible());
            assertFalse(pill.isManaged());

            // Presets
            ((Button) mainWindow.getScene().lookup("#timerPreset5Btn")).fire();
            assertEquals("05:00", ((Label) mainWindow.getScene().lookup("#timerDisplayLabel")).getText());
            ((Button) mainWindow.getScene().lookup("#timerPreset45Btn")).fire();
            assertEquals("45:00", ((Label) mainWindow.getScene().lookup("#timerDisplayLabel")).getText());
            ((Button) mainWindow.getScene().lookup("#timerPreset25Btn")).fire();
            assertEquals("25:00", ((Label) mainWindow.getScene().lookup("#timerDisplayLabel")).getText());

            // Invalid custom input shows inline feedback without changing timer
            TextField customField = (TextField) mainWindow.getScene().lookup("#timerCustomField");
            Button setCustomBtn = (Button) mainWindow.getScene().lookup("#timerSetCustomBtn");
            Label feedback = (Label) mainWindow.getScene().lookup("#timerFeedbackLabel");
            customField.setText("abc");
            setCustomBtn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("25:00", panel.getFormattedTime());

            // Valid 1-second custom countdown -> run to completion
            customField.setText("1s");
            setCustomBtn.fire();
            assertFalse(feedback.isVisible());
            assertEquals("00:01", panel.getFormattedTime());

            Button startPause = (Button) mainWindow.getScene().lookup("#timerStartPauseBtn");
            startPause.fire();
            assertEquals(TimerState.RUNNING, panel.getState());
            assertEquals("Pause", startPause.getText());
            assertTrue(pill.isVisible());
            assertTrue(pill.isManaged());

            // Switching to Courses keeps status pill visible; clicking it returns to Calendar
            ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire();
            assertTrue(pill.isVisible());
            pill.fire();
            assertTrue(mainWindow.getCalendarTabView().isInspectorVisible());

            // Pause and resume
            startPause.fire();
            assertEquals(TimerState.PAUSED, panel.getState());
            assertEquals("Resume", startPause.getText());
            startPause.fire();
            assertEquals(TimerState.RUNNING, panel.getState());
        });

        FxTestSupport.awaitCondition(
                "Focus timer reaches COMPLETED state",
                () -> FxTestSupport.callOnFx(() ->
                        mainWindow.getCalendarTabView().getFocusTimerPanel().getState() == TimerState.COMPLETED),
                3500
        );

        FxTestSupport.runOnFx(() -> {
            Label display = (Label) mainWindow.getScene().lookup("#timerDisplayLabel");
            Label stateLabel = (Label) mainWindow.getScene().lookup("#timerStateLabel");
            Button pill = (Button) mainWindow.getScene().lookup("#timerStatusPill");
            assertEquals("00:00", display.getText());
            assertEquals("Time's up!", stateLabel.getText());
            assertTrue(display.getStyleClass().contains("focus-timer-completed"));
            assertTrue(pill.getStyleClass().contains("timer-status-pill-alert"));

            ((Button) mainWindow.getScene().lookup("#timerResetBtn")).fire();
            assertEquals(TimerState.IDLE, mainWindow.getCalendarTabView().getFocusTimerPanel().getState());
            assertEquals("00:01", display.getText());
            assertFalse(display.getStyleClass().contains("focus-timer-completed"));
            assertFalse(pill.isVisible());
        });
    }

    @Test
    void startFromSelectedEventAttachesAndDetachesCleanly(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir, 1240, 780);
        LocalDate today = LocalDate.now();
        long defaultCalId = env.calendarService.findAllCalendars().get(0).getId();
        CalendarEvent event = env.calendarService.saveManualEvent(new CalendarEvent(
                0L,
                "focus-test-1",
                "CMPT 201 Midterm Prep",
                LocalDateTime.of(today, java.time.LocalTime.of(14, 0)),
                LocalDateTime.of(today, java.time.LocalTime.of(14, 45)),
                EventCategory.STUDY,
                EventSource.MANUAL,
                "Review chapters 1-3",
                defaultCalId,
                EventColor.BLUE
        ));

        FxTestSupport.runOnFx(() -> {
            CalendarTabView ctv = mainWindow.getCalendarTabView();
            ctv.getFocusTimerPanel().setMuted(true);
            Button focusBtn = (Button) mainWindow.getScene().lookup("#focusSelectedEventBtn");
            assertTrue(focusBtn.isDisabled());

            ctv.selectEvent(event);
            assertFalse(focusBtn.isDisabled());
            focusBtn.fire();

            FocusTimerPanel panel = ctv.getFocusTimerPanel();
            assertEquals(TimerState.RUNNING, panel.getState());
            assertEquals("45:00", panel.getFormattedTime());
            assertEquals("CMPT 201 Midterm Prep", ((Label) mainWindow.getScene().lookup("#timerEventLabel")).getText());
            assertTrue(mainWindow.getScene().lookup("#timerEventRow").isVisible());

            ((Button) mainWindow.getScene().lookup("#timerDetachBtn")).fire();
            assertFalse(panel.getEngine().hasAttachedEvent());
            assertFalse(mainWindow.getScene().lookup("#timerEventRow").isVisible());
            panel.resetTimer();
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
                    mainWindow.getCalendarTabView().getFocusTimerPanel().setMuted(true);
                    mainWindow.getCalendarTabView().getFocusTimerPanel().setPresetMinutes(15);
                    mainWindow.applyCss();
                    mainWindow.layout();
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
