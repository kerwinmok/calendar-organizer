package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.timer.FocusTimerEngine;
import com.calendarorganizer.timer.TimerSoundCue;
import com.calendarorganizer.timer.TimerState;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Consumer;

public class FocusTimerPanel extends VBox {

    private static final int[] PRESET_MINUTES = {5, 15, 25, 45, 60};
    private static final Duration TICK_INTERVAL = Duration.millis(100);
    private static final String COMPLETED_STYLE_CLASS = "focus-timer-completed";

    private final FocusTimerEngine engine;
    private final TimerSoundCue soundCue;

    private final Button muteBtn = new Button("Sound: On");
    private final HBox eventRow = new HBox(4);
    private final Label eventLabel = new Label();
    private final Button detachBtn = new Button("x");
    private final Label displayLabel = new Label("25:00");
    private final Label stateLabel = new Label("Ready");
    private final ProgressBar progressBar = new ProgressBar(0.0);
    private final Button startPauseBtn = new Button("Start");
    private final Button resetBtn = new Button("Reset");
    private final Map<Integer, Button> presetButtons = new LinkedHashMap<>();
    private final TextField customField = new TextField();
    private final Button setCustomBtn = new Button("Set");
    private final Label feedbackLabel = new Label();

    private final Timeline tickTimeline;
    private final FadeTransition completionPulse = new FadeTransition(Duration.millis(520), displayLabel);

    private long lastRenderedSecond = -1L;
    private TimerState lastRenderedState;
    private Consumer<String> onStatusChanged;
    private Runnable onStateChanged;
    private boolean disposed;

    public FocusTimerPanel() {
        this(new FocusTimerEngine(), new TimerSoundCue());
    }

    FocusTimerPanel(FocusTimerEngine engine, TimerSoundCue soundCue) {
        this.engine = engine;
        this.soundCue = soundCue;

        setId("focusTimerPanel");
        getStyleClass().add("focus-timer-section");
        setSpacing(7);
        setPadding(new Insets(10, 12, 10, 12));

        this.tickTimeline = new Timeline(new KeyFrame(TICK_INTERVAL, e -> onTick()));
        this.tickTimeline.setCycleCount(Animation.INDEFINITE);

        this.completionPulse.setFromValue(1.0);
        this.completionPulse.setToValue(0.42);
        this.completionPulse.setAutoReverse(true);
        this.completionPulse.setCycleCount(Animation.INDEFINITE);
        this.completionPulse.setInterpolator(Interpolator.EASE_BOTH);

        buildLayout();
        syncUi(true);
    }

    private void buildLayout() {
        Label sectionHeader = new Label("FOCUS TIMER");
        sectionHeader.getStyleClass().add("inspector-section-title");
        sectionHeader.setMinWidth(Region.USE_PREF_SIZE);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        muteBtn.setId("timerMuteBtn");
        muteBtn.getStyleClass().add("timer-mute-btn");
        muteBtn.setMinWidth(Region.USE_PREF_SIZE);
        muteBtn.setTooltip(new Tooltip("Toggle completion chime"));
        muteBtn.setOnAction(e -> setMuted(!isMuted()));

        HBox headerRow = new HBox(6, sectionHeader, headerSpacer, muteBtn);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        eventRow.setId("timerEventRow");
        eventRow.getStyleClass().add("timer-event-chip");
        eventRow.setAlignment(Pos.CENTER_LEFT);
        eventRow.setVisible(false);
        eventRow.setManaged(false);

        eventLabel.setId("timerEventLabel");
        eventLabel.getStyleClass().add("timer-event-label");
        eventLabel.setMinWidth(0);
        eventLabel.setMaxWidth(Double.MAX_VALUE);
        eventLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(eventLabel, Priority.ALWAYS);

        detachBtn.setId("timerDetachBtn");
        detachBtn.getStyleClass().add("timer-detach-btn");
        detachBtn.setMinWidth(Region.USE_PREF_SIZE);
        detachBtn.setTooltip(new Tooltip("Detach event"));
        detachBtn.setOnAction(e -> detachEvent());

        eventRow.getChildren().setAll(eventLabel, detachBtn);

        displayLabel.setId("timerDisplayLabel");
        displayLabel.getStyleClass().add("focus-timer-display");
        displayLabel.setMinWidth(Region.USE_PREF_SIZE);

        stateLabel.setId("timerStateLabel");
        stateLabel.getStyleClass().add("dim-label");
        stateLabel.setMinWidth(0);
        stateLabel.setTextOverrun(OverrunStyle.ELLIPSIS);

        Region readoutSpacer = new Region();
        HBox.setHgrow(readoutSpacer, Priority.ALWAYS);

        HBox readoutRow = new HBox(8, displayLabel, readoutSpacer, stateLabel);
        readoutRow.setAlignment(Pos.BASELINE_LEFT);

        progressBar.setId("timerProgressBar");
        progressBar.getStyleClass().add("timer-progress-bar");
        progressBar.setMaxWidth(Double.MAX_VALUE);

        VBox readoutBox = new VBox(4, readoutRow, progressBar);

        startPauseBtn.setId("timerStartPauseBtn");
        startPauseBtn.setMaxWidth(Double.MAX_VALUE);
        startPauseBtn.setMinWidth(0);
        HBox.setHgrow(startPauseBtn, Priority.ALWAYS);
        startPauseBtn.setOnAction(e -> toggleStartPause());

        resetBtn.setId("timerResetBtn");
        resetBtn.setMaxWidth(Double.MAX_VALUE);
        resetBtn.setMinWidth(0);
        HBox.setHgrow(resetBtn, Priority.ALWAYS);
        resetBtn.setOnAction(e -> resetTimer());

        HBox controlsRow = new HBox(6, startPauseBtn, resetBtn);

        HBox presetGroup = new HBox(2);
        presetGroup.getStyleClass().add("lc-segment-group");
        presetGroup.setAlignment(Pos.CENTER);
        for (int minutes : PRESET_MINUTES) {
            Button btn = new Button(minutes + "m");
            btn.setId("timerPreset" + minutes + "Btn");
            btn.getStyleClass().addAll("lc-segment", "timer-preset-btn");
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.setMinWidth(0);
            HBox.setHgrow(btn, Priority.ALWAYS);
            btn.setOnAction(e -> setPresetMinutes(minutes));
            presetButtons.put(minutes, btn);
            presetGroup.getChildren().add(btn);
        }

        customField.setId("timerCustomField");
        customField.setPromptText("Custom (20m, 1:30)");
        customField.setMinWidth(0);
        HBox.setHgrow(customField, Priority.ALWAYS);
        customField.setOnAction(e -> applyCustomInputField());

        setCustomBtn.setId("timerSetCustomBtn");
        setCustomBtn.setMinWidth(Region.USE_PREF_SIZE);
        setCustomBtn.setOnAction(e -> applyCustomInputField());

        HBox customRow = new HBox(6, customField, setCustomBtn);
        customRow.setAlignment(Pos.CENTER_LEFT);

        feedbackLabel.setId("timerFeedbackLabel");
        feedbackLabel.getStyleClass().add("caution-label");
        feedbackLabel.setWrapText(true);
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);

        getChildren().setAll(headerRow, eventRow, readoutBox, controlsRow, presetGroup, customRow, feedbackLabel);
    }

    public void startForEvent(CalendarEvent event) {
        if (disposed || event == null) {
            return;
        }
        long durationSeconds = FocusTimerEngine.DEFAULT_DURATION_SECONDS;
        if (event.getStartTime() != null && event.getEndTime() != null) {
            long between = java.time.Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (between > 0L) {
                durationSeconds = Math.max(60L, Math.min(between, FocusTimerEngine.MAX_DURATION_SECONDS));
            }
        }
        clearFeedback();
        stopCompletionCue();
        engine.attachToEvent(event.getTitle(), event.getId(), event.getUid(), durationSeconds);
        engine.start();
        startTicker();
        syncUi(true);
        String label = engine.hasAttachedEvent() ? engine.getAttachedEventTitle() : "Event";
        publishStatus("Timer started for " + label + " (" + engine.formatRemaining() + ")");
    }

    public void detachEvent() {
        if (disposed) {
            return;
        }
        engine.clearAttachedEvent();
        syncUi(true);
        publishStatus("Timer detached from event.");
    }

    public void toggleStartPause() {
        if (disposed) {
            return;
        }
        clearFeedback();
        TimerState current = engine.getState();
        if (current == TimerState.RUNNING) {
            engine.pause();
            tickTimeline.stop();
            syncUi(true);
            publishStatus("Focus timer paused at " + engine.formatRemaining() + ".");
        } else {
            stopCompletionCue();
            engine.start();
            startTicker();
            syncUi(true);
            String target = engine.hasAttachedEvent() ? " for " + engine.getAttachedEventTitle() : "";
            publishStatus("Focus timer running" + target + " (" + engine.formatRemaining() + ").");
        }
    }

    public void resetTimer() {
        if (disposed) {
            return;
        }
        clearFeedback();
        tickTimeline.stop();
        stopCompletionCue();
        engine.reset();
        syncUi(true);
        publishStatus("Focus timer reset to " + engine.formatRemaining() + ".");
    }

    public void setPresetMinutes(int minutes) {
        if (disposed || minutes <= 0) {
            return;
        }
        clearFeedback();
        tickTimeline.stop();
        stopCompletionCue();
        engine.setDurationSeconds(minutes * 60L);
        syncUi(true);
        publishStatus("Focus timer set to " + minutes + " min.");
    }

    public boolean applyCustomDuration(String raw) {
        if (disposed) {
            return false;
        }
        OptionalLong parsed = FocusTimerEngine.parseDurationSeconds(raw);
        if (parsed.isEmpty()) {
            showFeedback("Try 25, 15m, 90s, 1h 30m, or 05:30 (max 12h).");
            return false;
        }
        clearFeedback();
        tickTimeline.stop();
        stopCompletionCue();
        engine.setDurationSeconds(parsed.getAsLong());
        customField.clear();
        syncUi(true);
        publishStatus("Focus timer set to " + engine.formatRemaining() + ".");
        return true;
    }

    public void setMuted(boolean muted) {
        soundCue.setMuted(muted);
        muteBtn.setText(muted ? "Muted" : "Sound: On");
    }

    public boolean isMuted() {
        return soundCue.isMuted();
    }

    public FocusTimerEngine getEngine() {
        return engine;
    }

    public String getFormattedTime() {
        return engine.formatRemaining();
    }

    public TimerState getState() {
        return engine.getState();
    }

    public String getCompactSummary() {
        TimerState state = engine.getState();
        String time = engine.formatRemaining();
        String shortTitle = shortenTitle(engine.getAttachedEventTitle(), 14);
        return switch (state) {
            case IDLE -> "";
            case RUNNING -> shortTitle.isEmpty() ? "Timer " + time : time + " · " + shortTitle;
            case PAUSED -> shortTitle.isEmpty() ? "Paused " + time : "Paused " + time;
            case COMPLETED -> shortTitle.isEmpty() ? "Time's up!" : "Done · " + shortTitle;
        };
    }

    public void setOnStatusChanged(Consumer<String> listener) {
        this.onStatusChanged = listener;
    }

    public void setOnStateChanged(Runnable listener) {
        this.onStateChanged = listener;
    }

    public void shutdown() {
        disposed = true;
        tickTimeline.stop();
        stopCompletionCue();
    }

    private void applyCustomInputField() {
        applyCustomDuration(customField.getText());
    }

    private void startTicker() {
        if (!disposed) {
            tickTimeline.playFromStart();
        }
    }

    private void onTick() {
        if (disposed) {
            tickTimeline.stop();
            return;
        }
        boolean completedNow = engine.tick();
        if (completedNow) {
            tickTimeline.stop();
            handleCompleted();
            return;
        }
        long currentSecond = engine.getRemainingWholeSeconds();
        progressBar.setProgress(engine.getProgress());
        if (currentSecond != lastRenderedSecond) {
            lastRenderedSecond = currentSecond;
            displayLabel.setText(engine.formatRemaining());
            notifyStateChanged();
        }
    }

    private void handleCompleted() {
        syncUi(true);
        if (!getStyleClass().contains(COMPLETED_STYLE_CLASS)) {
            getStyleClass().add(COMPLETED_STYLE_CLASS);
        }
        if (!displayLabel.getStyleClass().contains(COMPLETED_STYLE_CLASS)) {
            displayLabel.getStyleClass().add(COMPLETED_STYLE_CLASS);
        }
        completionPulse.playFromStart();
        soundCue.playChime();
        String suffix = engine.hasAttachedEvent() ? ": " + engine.getAttachedEventTitle() : "";
        publishStatus("Focus timer finished" + suffix + "!");
    }

    private void stopCompletionCue() {
        completionPulse.stop();
        displayLabel.setOpacity(1.0);
        getStyleClass().remove(COMPLETED_STYLE_CLASS);
        displayLabel.getStyleClass().remove(COMPLETED_STYLE_CLASS);
    }

    private void syncUi(boolean forceNotify) {
        TimerState state = engine.getState();
        long currentSecond = engine.getRemainingWholeSeconds();
        lastRenderedSecond = currentSecond;

        displayLabel.setText(engine.formatRemaining());
        progressBar.setProgress(engine.getProgress());

        boolean hasEvent = engine.hasAttachedEvent();
        eventRow.setVisible(hasEvent);
        eventRow.setManaged(hasEvent);
        if (hasEvent) {
            String title = engine.getAttachedEventTitle();
            eventLabel.setText(title);
            eventLabel.setTooltip(new Tooltip(title));
        } else {
            eventLabel.setText("");
            eventLabel.setTooltip(null);
        }

        switch (state) {
            case IDLE -> {
                stateLabel.setText("Ready");
                startPauseBtn.setText("Start");
                if (!startPauseBtn.getStyleClass().contains("lc-btn-primary")) {
                    startPauseBtn.getStyleClass().add("lc-btn-primary");
                }
            }
            case RUNNING -> {
                stateLabel.setText("Running");
                startPauseBtn.setText("Pause");
                startPauseBtn.getStyleClass().remove("lc-btn-primary");
            }
            case PAUSED -> {
                stateLabel.setText("Paused");
                startPauseBtn.setText("Resume");
                if (!startPauseBtn.getStyleClass().contains("lc-btn-primary")) {
                    startPauseBtn.getStyleClass().add("lc-btn-primary");
                }
            }
            case COMPLETED -> {
                stateLabel.setText("Time's up!");
                startPauseBtn.setText("Restart");
                if (!startPauseBtn.getStyleClass().contains("lc-btn-primary")) {
                    startPauseBtn.getStyleClass().add("lc-btn-primary");
                }
            }
        }

        long configuredSeconds = engine.getConfiguredDurationSeconds();
        for (Map.Entry<Integer, Button> entry : presetButtons.entrySet()) {
            boolean matches = configuredSeconds == entry.getKey() * 60L;
            Button btn = entry.getValue();
            if (matches) {
                if (!btn.getStyleClass().contains("lc-segment-active")) {
                    btn.getStyleClass().add("lc-segment-active");
                }
            } else {
                btn.getStyleClass().remove("lc-segment-active");
            }
        }

        if (forceNotify || state != lastRenderedState) {
            lastRenderedState = state;
            notifyStateChanged();
        }
    }

    private void showFeedback(String message) {
        feedbackLabel.setText(message);
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private void clearFeedback() {
        feedbackLabel.setText("");
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);
    }

    private void publishStatus(String status) {
        if (onStatusChanged != null) {
            onStatusChanged.accept(status);
        }
    }

    private void notifyStateChanged() {
        if (onStateChanged != null) {
            onStateChanged.run();
        }
    }

    private static String shortenTitle(String title, int maxChars) {
        if (title == null) {
            return "";
        }
        String trimmed = title.trim();
        if (trimmed.length() <= maxChars) {
            return trimmed;
        }
        return trimmed.substring(0, Math.max(1, maxChars - 3)).trim() + "...";
    }
}
