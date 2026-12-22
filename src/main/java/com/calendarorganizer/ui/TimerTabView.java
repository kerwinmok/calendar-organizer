package com.calendarorganizer.ui;

import com.calendarorganizer.timer.FocusTimerEngine;
import com.calendarorganizer.timer.PomodoroPhase;
import com.calendarorganizer.timer.PomodoroSession;
import com.calendarorganizer.timer.PomodoroSettings;
import com.calendarorganizer.timer.TimerSoundCue;
import com.calendarorganizer.timer.TimerState;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Consumer;

public class TimerTabView extends StackPane {

    private static final Duration TICK_INTERVAL = Duration.millis(100);
    private static final String READY_STYLE_CLASS = "timer-phase-ready";
    private static final double CONTENT_WIDTH = 400.0;

    private final PomodoroSession session;
    private final TimerSoundCue soundCue;

    private final Map<PomodoroPhase, Button> phaseButtons = new EnumMap<>(PomodoroPhase.class);
    private final Map<PomodoroPhase, TextField> lengthFields = new EnumMap<>(PomodoroPhase.class);
    private final Label displayLabel = new Label();
    private final Label stateLabel = new Label();
    private final ProgressBar progressBar = new ProgressBar(0.0);
    private final Button startPauseBtn = new Button("Start");
    private final Button resetBtn = new Button("Reset");
    private final Button skipBtn = new Button("Skip");
    private final Label roundLabel = new Label();
    private final Label completedLabel = new Label();
    private final ComboBox<Integer> roundsBox = new ComboBox<>();
    private final Button muteBtn = new Button();
    private final Label feedbackLabel = new Label();

    private final Timeline tickTimeline;
    private final FadeTransition readyPulse = new FadeTransition(Duration.millis(520), displayLabel);

    private long lastRenderedSecond = -1L;
    private String lastStatus = "Timer ready.";
    private Consumer<String> onStatusChanged;
    private Runnable onStateChanged;
    private Consumer<PomodoroSettings> onSettingsChanged;
    private boolean settingsEdited;
    private boolean syncingSettings;
    private boolean disposed;

    public TimerTabView() {
        this(new PomodoroSession(), new TimerSoundCue());
    }

    TimerTabView(PomodoroSession session, TimerSoundCue soundCue) {
        this.session = session;
        this.soundCue = soundCue;

        setId("timerTabView");
        getStyleClass().add("timer-tab");
        setMinWidth(0);

        this.tickTimeline = new Timeline(new KeyFrame(TICK_INTERVAL, e -> onTick()));
        this.tickTimeline.setCycleCount(Animation.INDEFINITE);

        this.readyPulse.setFromValue(1.0);
        this.readyPulse.setToValue(0.42);
        this.readyPulse.setAutoReverse(true);
        this.readyPulse.setCycleCount(Animation.INDEFINITE);
        this.readyPulse.setInterpolator(Interpolator.EASE_BOTH);

        buildLayout();
        syncSettingsUi();
        syncUi();
    }

    private void buildLayout() {
        HBox phaseGroup = new HBox(2);
        phaseGroup.getStyleClass().add("lc-segment-group");
        phaseGroup.setMaxWidth(Region.USE_PREF_SIZE);
        addPhaseButton(phaseGroup, PomodoroPhase.FOCUS, "timerFocusPhaseBtn");
        addPhaseButton(phaseGroup, PomodoroPhase.SHORT_BREAK, "timerShortBreakPhaseBtn");
        addPhaseButton(phaseGroup, PomodoroPhase.LONG_BREAK, "timerLongBreakPhaseBtn");

        displayLabel.setId("timerDisplayLabel");
        displayLabel.getStyleClass().add("timer-display");
        displayLabel.setMinWidth(Region.USE_PREF_SIZE);

        stateLabel.setId("timerStateLabel");
        stateLabel.getStyleClass().add("timer-state-label");

        progressBar.setId("timerProgressBar");
        progressBar.getStyleClass().add("timer-progress-bar");
        progressBar.setMaxWidth(Double.MAX_VALUE);

        startPauseBtn.setId("timerStartPauseBtn");
        startPauseBtn.setOnAction(e -> toggleStartPause());
        resetBtn.setId("timerResetBtn");
        resetBtn.setTooltip(new Tooltip("Restart this phase from the beginning"));
        resetBtn.setOnAction(e -> resetPhase());
        skipBtn.setId("timerSkipBtn");
        skipBtn.setTooltip(new Tooltip("Go to the next phase without counting this one"));
        skipBtn.setOnAction(e -> skipPhase());
        HBox controlsRow = new HBox(8, startPauseBtn, resetBtn, skipBtn);
        controlsRow.getStyleClass().add("timer-controls");
        for (Button btn : new Button[]{startPauseBtn, resetBtn, skipBtn}) {
            btn.setMinWidth(Region.USE_PREF_SIZE);
            btn.setPrefWidth(100);
            btn.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(btn, Priority.ALWAYS);
        }

        roundLabel.setId("timerRoundLabel");
        roundLabel.getStyleClass().add("dim-label");
        completedLabel.setId("timerCompletedLabel");
        completedLabel.getStyleClass().add("dim-label");
        Region roundSpacer = new Region();
        HBox.setHgrow(roundSpacer, Priority.ALWAYS);
        HBox roundRow = new HBox(8, roundLabel, roundSpacer, completedLabel);

        VBox content = new VBox(16,
                phaseGroup, displayLabel, stateLabel, progressBar, controlsRow, roundRow, buildSettingsCard());
        content.getStyleClass().add("timer-content");
        content.setAlignment(Pos.CENTER);
        content.setMaxWidth(CONTENT_WIDTH);

        StackPane centered = new StackPane(content);
        ScrollPane scroll = new ScrollPane(centered);
        scroll.setId("timerScroll");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinWidth(0);
        getChildren().setAll(scroll);
    }

    private void addPhaseButton(HBox group, PomodoroPhase phase, String id) {
        Button btn = new Button(phase.getLabel());
        btn.setId(id);
        btn.getStyleClass().add("lc-segment");
        btn.setMinWidth(Region.USE_PREF_SIZE);
        btn.setOnAction(e -> selectPhase(phase));
        phaseButtons.put(phase, btn);
        group.getChildren().add(btn);
    }

    private VBox buildSettingsCard() {
        Label title = new Label("SETTINGS");
        title.getStyleClass().add("inspector-section-title");
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        muteBtn.setId("timerMuteBtn");
        muteBtn.getStyleClass().add("timer-mute-btn");
        muteBtn.setMinWidth(Region.USE_PREF_SIZE);
        muteBtn.setTooltip(new Tooltip("Toggle the chime at the end of each phase"));
        muteBtn.setOnAction(e -> setMuted(!isMuted()));
        HBox titleRow = new HBox(6, title, titleSpacer, muteBtn);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        roundsBox.setId("timerRoundsBox");
        for (int i = PomodoroSettings.MIN_ROUNDS; i <= PomodoroSettings.MAX_ROUNDS; i++) {
            roundsBox.getItems().add(i);
        }
        roundsBox.setMaxWidth(Double.MAX_VALUE);
        roundsBox.setOnAction(e -> {
            Integer rounds = roundsBox.getValue();
            if (!syncingSettings && rounds != null) {
                updateSettings(session.getSettings().withRounds(rounds));
            }
        });

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHgrow(Priority.ALWAYS);
        ColumnConstraints inputs = new ColumnConstraints(110);
        grid.getColumnConstraints().setAll(labels, inputs);
        addSettingRow(grid, 0, "Focus", createLengthField(PomodoroPhase.FOCUS, "timerFocusLengthField"));
        addSettingRow(grid, 1, "Short break", createLengthField(PomodoroPhase.SHORT_BREAK, "timerShortBreakLengthField"));
        addSettingRow(grid, 2, "Long break", createLengthField(PomodoroPhase.LONG_BREAK, "timerLongBreakLengthField"));
        addSettingRow(grid, 3, "Rounds before long break", roundsBox);

        feedbackLabel.setId("timerFeedbackLabel");
        feedbackLabel.getStyleClass().add("caution-label");
        feedbackLabel.setWrapText(true);
        clearFeedback();

        VBox card = new VBox(10, titleRow, grid, feedbackLabel);
        card.getStyleClass().add("timer-settings-card");
        return card;
    }

    private static void addSettingRow(GridPane grid, int row, String text, Node input) {
        Label label = new Label(text);
        label.getStyleClass().add("status-label");
        label.setLabelFor(input);
        grid.addRow(row, label, input);
    }

    private TextField createLengthField(PomodoroPhase phase, String id) {
        TextField field = new TextField();
        field.setId(id);
        field.setTooltip(new Tooltip("Examples: 25, 90s, 1h 30m, 05:30"));
        field.setOnAction(e -> commitLength(phase));
        field.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused && !disposed) {
                commitLength(phase);
                field.setText(formatLength(session.getSettings().secondsFor(phase)));
            }
        });
        lengthFields.put(phase, field);
        return field;
    }

    private void commitLength(PomodoroPhase phase) {
        String raw = lengthFields.get(phase).getText();
        long current = session.getSettings().secondsFor(phase);
        if (formatLength(current).equals(raw)) {
            clearFeedback();
            return;
        }
        OptionalLong parsed = FocusTimerEngine.parseDurationSeconds(raw);
        if (parsed.isEmpty()) {
            feedbackLabel.setText(phase.getLabel() + " not changed. Try 25, 90s, 1h 30m, or 05:30 (max 12h).");
            feedbackLabel.setVisible(true);
            feedbackLabel.setManaged(true);
            return;
        }
        clearFeedback();
        if (parsed.getAsLong() == current) {
            syncSettingsUi();
            return;
        }
        updateSettings(session.getSettings().withSeconds(phase, parsed.getAsLong()));
        publishStatus(phase.getLabel() + " set to " + formatLength(parsed.getAsLong()) + ".");
    }

    private void updateSettings(PomodoroSettings settings) {
        if (disposed || settings.equals(session.getSettings())) {
            return;
        }
        settingsEdited = true;
        session.applySettings(settings);
        syncSettingsUi();
        syncUi();
        if (onSettingsChanged != null) {
            onSettingsChanged.accept(settings);
        }
    }

    /**
     * Applies settings read from storage, unless the user has already changed them in this window.
     */
    public void applySavedSettings(PomodoroSettings settings) {
        if (disposed || settingsEdited || settings == null) {
            return;
        }
        session.applySettings(settings);
        syncSettingsUi();
        syncUi();
    }

    public void toggleStartPause() {
        if (disposed) {
            return;
        }
        if (session.getState() == TimerState.RUNNING) {
            tickTimeline.stop();
            if (session.pause()) {
                handlePhaseFinished();
                return;
            }
            syncUi();
            publishStatus(session.getPhase().getLabel() + " paused at " + session.formatRemaining() + ".");
            return;
        }
        session.start();
        tickTimeline.playFromStart();
        syncUi();
        publishStatus(session.getPhase().getLabel() + " running (" + session.formatRemaining() + ").");
    }

    public void resetPhase() {
        if (disposed) {
            return;
        }
        tickTimeline.stop();
        session.reset();
        syncUi();
        publishStatus(session.getPhase().getLabel() + " reset to " + session.formatRemaining() + ".");
    }

    public void skipPhase() {
        if (disposed) {
            return;
        }
        String skipped = session.getPhase().getLabel();
        tickTimeline.stop();
        session.skip();
        syncUi();
        publishStatus(skipped + " skipped. Next: " + session.getPhase().getLabel() + ".");
    }

    public void selectPhase(PomodoroPhase phase) {
        if (disposed) {
            return;
        }
        tickTimeline.stop();
        session.selectPhase(phase);
        syncUi();
        publishStatus(phase.getLabel() + " selected (" + session.formatRemaining() + ").");
    }

    public void setMuted(boolean muted) {
        updateSettings(session.getSettings().withSoundOn(!muted));
    }

    public boolean isMuted() {
        return !session.getSettings().soundOn();
    }

    public PomodoroSession getSession() {
        return session;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    /**
     * @return text for the bottom bar, or an empty string when there is nothing to show
     */
    public String getCompactSummary() {
        String label = session.getPhase().getLabel();
        if (session.isNextPhaseReady()) {
            return session.getPhase().isBreak() ? "Break ready" : "Focus ready";
        }
        return switch (session.getState()) {
            case RUNNING -> label + " " + session.formatRemaining();
            case PAUSED -> label + " paused " + session.formatRemaining();
            case IDLE, COMPLETED -> "";
        };
    }

    public void setOnStatusChanged(Consumer<String> listener) {
        this.onStatusChanged = listener;
    }

    public void setOnStateChanged(Runnable listener) {
        this.onStateChanged = listener;
    }

    public void setOnSettingsChanged(Consumer<PomodoroSettings> listener) {
        this.onSettingsChanged = listener;
    }

    public void shutdown() {
        if (disposed) {
            return;
        }
        for (PomodoroPhase phase : lengthFields.keySet()) {
            commitLength(phase);
        }
        disposed = true;
        tickTimeline.stop();
        readyPulse.stop();
    }

    private void onTick() {
        if (disposed) {
            tickTimeline.stop();
            return;
        }
        if (session.tick()) {
            tickTimeline.stop();
            handlePhaseFinished();
            return;
        }
        progressBar.setProgress(session.getProgress());
        long currentSecond = session.getRemainingWholeSeconds();
        if (currentSecond != lastRenderedSecond) {
            lastRenderedSecond = currentSecond;
            displayLabel.setText(session.formatRemaining());
            notifyStateChanged();
        }
    }

    private void handlePhaseFinished() {
        syncUi();
        soundCue.playChime();
        publishStatus(session.getPhase().isBreak()
                ? "Focus finished. Start your " + session.getPhase().getLabel().toLowerCase(Locale.ROOT) + " when ready."
                : "Break finished. Start focusing when ready.");
    }

    private void syncUi() {
        TimerState state = session.getState();
        boolean ready = session.isNextPhaseReady();
        PomodoroSettings settings = session.getSettings();

        lastRenderedSecond = session.getRemainingWholeSeconds();
        displayLabel.setText(session.formatRemaining());
        progressBar.setProgress(session.getProgress());
        phaseButtons.forEach((phase, btn) -> setStyle(btn, "lc-segment-active", phase == session.getPhase()));

        stateLabel.setText(ready
                ? (session.getPhase().isBreak() ? "Focus finished. Break ready" : "Break finished. Focus ready")
                : switch (state) {
                    case IDLE, COMPLETED -> "Ready";
                    case RUNNING -> "Running";
                    case PAUSED -> "Paused";
                });
        startPauseBtn.setText(switch (state) {
            case IDLE, COMPLETED -> "Start";
            case RUNNING -> "Pause";
            case PAUSED -> "Resume";
        });
        setStyle(startPauseBtn, "lc-btn-primary", state != TimerState.RUNNING);

        roundLabel.setText("Round " + session.getRound() + " of " + settings.rounds());
        int completed = session.getCompletedFocusCount();
        completedLabel.setText(completed + (completed == 1 ? " focus session done" : " focus sessions done"));

        setStyle(displayLabel, READY_STYLE_CLASS, ready);
        if (ready) {
            readyPulse.playFromStart();
        } else {
            readyPulse.stop();
            displayLabel.setOpacity(1.0);
        }
        notifyStateChanged();
    }

    private void syncSettingsUi() {
        PomodoroSettings settings = session.getSettings();
        syncingSettings = true;
        try {
            lengthFields.forEach((phase, field) -> {
                if (!field.isFocused() || FocusTimerEngine.parseDurationSeconds(field.getText()).isPresent()) {
                    field.setText(formatLength(settings.secondsFor(phase)));
                }
            });
            roundsBox.setValue(settings.rounds());
        } finally {
            syncingSettings = false;
        }
        soundCue.setMuted(!settings.soundOn());
        muteBtn.setText(settings.soundOn() ? "Sound: On" : "Muted");
    }

    static String formatLength(long seconds) {
        return seconds % 60L == 0L ? (seconds / 60L) + " min" : FocusTimerEngine.formatSeconds(seconds);
    }

    private static void setStyle(Node node, String styleClass, boolean enabled) {
        node.getStyleClass().remove(styleClass);
        if (enabled) {
            node.getStyleClass().add(styleClass);
        }
    }

    private void clearFeedback() {
        feedbackLabel.setText("");
        feedbackLabel.setVisible(false);
        feedbackLabel.setManaged(false);
    }

    private void publishStatus(String status) {
        lastStatus = status;
        if (onStatusChanged != null) {
            onStatusChanged.accept(status);
        }
    }

    private void notifyStateChanged() {
        if (onStateChanged != null) {
            onStateChanged.run();
        }
    }
}
