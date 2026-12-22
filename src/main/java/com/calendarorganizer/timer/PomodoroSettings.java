package com.calendarorganizer.timer;

/**
 * Phase lengths, rounds per cycle, and sound choice. Out-of-range values are clamped.
 */
public record PomodoroSettings(long focusSeconds,
                               long shortBreakSeconds,
                               long longBreakSeconds,
                               int rounds,
                               boolean soundOn) {

    public static final int MIN_ROUNDS = 1;
    public static final int MAX_ROUNDS = 12;
    public static final PomodoroSettings DEFAULTS =
            new PomodoroSettings(25L * 60L, 5L * 60L, 15L * 60L, 4, true);

    public PomodoroSettings {
        focusSeconds = clampSeconds(focusSeconds);
        shortBreakSeconds = clampSeconds(shortBreakSeconds);
        longBreakSeconds = clampSeconds(longBreakSeconds);
        rounds = Math.max(MIN_ROUNDS, Math.min(MAX_ROUNDS, rounds));
    }

    public long secondsFor(PomodoroPhase phase) {
        return switch (phase) {
            case FOCUS -> focusSeconds;
            case SHORT_BREAK -> shortBreakSeconds;
            case LONG_BREAK -> longBreakSeconds;
        };
    }

    public PomodoroSettings withSeconds(PomodoroPhase phase, long seconds) {
        return new PomodoroSettings(
                phase == PomodoroPhase.FOCUS ? seconds : focusSeconds,
                phase == PomodoroPhase.SHORT_BREAK ? seconds : shortBreakSeconds,
                phase == PomodoroPhase.LONG_BREAK ? seconds : longBreakSeconds,
                rounds,
                soundOn
        );
    }

    public PomodoroSettings withRounds(int newRounds) {
        return new PomodoroSettings(focusSeconds, shortBreakSeconds, longBreakSeconds, newRounds, soundOn);
    }

    public PomodoroSettings withSoundOn(boolean newSoundOn) {
        return new PomodoroSettings(focusSeconds, shortBreakSeconds, longBreakSeconds, rounds, newSoundOn);
    }

    public String encode() {
        return focusSeconds + "," + shortBreakSeconds + "," + longBreakSeconds + "," + rounds + "," + soundOn;
    }

    /**
     * Reads a value written by {@link #encode()}, returning {@link #DEFAULTS} if it is missing or malformed.
     */
    public static PomodoroSettings decode(String raw) {
        if (raw == null) {
            return DEFAULTS;
        }
        String[] parts = raw.trim().split(",", -1);
        if (parts.length != 5) {
            return DEFAULTS;
        }
        try {
            return new PomodoroSettings(
                    Long.parseLong(parts[0].trim()),
                    Long.parseLong(parts[1].trim()),
                    Long.parseLong(parts[2].trim()),
                    Integer.parseInt(parts[3].trim()),
                    !"false".equalsIgnoreCase(parts[4].trim())
            );
        } catch (NumberFormatException ex) {
            return DEFAULTS;
        }
    }

    private static long clampSeconds(long seconds) {
        return Math.max(FocusTimerEngine.MIN_DURATION_SECONDS,
                Math.min(FocusTimerEngine.MAX_DURATION_SECONDS, seconds));
    }
}
