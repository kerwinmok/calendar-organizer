package com.calendarorganizer.timer;

/**
 * Pomodoro cycle on top of {@link FocusTimerEngine}. When a phase runs out, the next one is loaded
 * but not started, and {@link #isNextPhaseReady()} stays true until the user acts on it.
 */
public class PomodoroSession {

    private final FocusTimerEngine engine;
    private PomodoroSettings settings;
    private PomodoroPhase phase = PomodoroPhase.FOCUS;
    private int round = 1;
    private int completedFocusCount;
    private boolean nextPhaseReady;

    public PomodoroSession() {
        this(new FocusTimerEngine(), PomodoroSettings.DEFAULTS);
    }

    public PomodoroSession(FocusTimerEngine engine, PomodoroSettings settings) {
        this.engine = engine;
        this.settings = settings;
        loadPhase(PomodoroPhase.FOCUS);
    }

    public void start() {
        nextPhaseReady = false;
        engine.start();
    }

    /**
     * @return {@code true} if the phase had already run out, so the session moved on instead of pausing
     */
    public boolean pause() {
        engine.pause();
        return finishPhaseIfCompleted();
    }

    /**
     * @return {@code true} only on the tick that finishes the current phase
     */
    public boolean tick() {
        engine.tick();
        return finishPhaseIfCompleted();
    }

    public void reset() {
        loadPhase(phase);
    }

    public void skip() {
        advance();
    }

    public void selectPhase(PomodoroPhase newPhase) {
        loadPhase(newPhase);
    }

    /**
     * A new length applies now if the current phase has not started, otherwise the next time it is loaded.
     */
    public void applySettings(PomodoroSettings newSettings) {
        settings = newSettings;
        round = Math.min(round, newSettings.rounds());
        if (engine.getState() == TimerState.IDLE) {
            engine.setDurationSeconds(newSettings.secondsFor(phase));
        }
    }

    public PomodoroSettings getSettings() {
        return settings;
    }

    public PomodoroPhase getPhase() {
        return phase;
    }

    public int getRound() {
        return round;
    }

    public int getCompletedFocusCount() {
        return completedFocusCount;
    }

    public boolean isNextPhaseReady() {
        return nextPhaseReady;
    }

    public TimerState getState() {
        return engine.getState();
    }

    public long getRemainingWholeSeconds() {
        return engine.getRemainingWholeSeconds();
    }

    public double getProgress() {
        return engine.getProgress();
    }

    public String formatRemaining() {
        return engine.formatRemaining();
    }

    private boolean finishPhaseIfCompleted() {
        if (engine.getState() != TimerState.COMPLETED) {
            return false;
        }
        if (phase == PomodoroPhase.FOCUS) {
            completedFocusCount++;
        }
        advance();
        nextPhaseReady = true;
        return true;
    }

    private void advance() {
        boolean lastRound = round >= settings.rounds();
        if (phase == PomodoroPhase.FOCUS) {
            loadPhase(lastRound ? PomodoroPhase.LONG_BREAK : PomodoroPhase.SHORT_BREAK);
            return;
        }
        round = phase == PomodoroPhase.LONG_BREAK || lastRound ? 1 : round + 1;
        loadPhase(PomodoroPhase.FOCUS);
    }

    private void loadPhase(PomodoroPhase newPhase) {
        phase = newPhase;
        nextPhaseReady = false;
        engine.setDurationSeconds(settings.secondsFor(newPhase));
    }
}
