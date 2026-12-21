package com.calendarorganizer.timer;

import java.util.Locale;
import java.util.OptionalLong;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FocusTimerEngine {

    public static final long MIN_DURATION_SECONDS = 1L;
    public static final long MAX_DURATION_SECONDS = 12L * 3600L;
    public static final long DEFAULT_DURATION_SECONDS = 25L * 60L;

    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final Pattern PLAIN_INT_PATTERN = Pattern.compile("^(\\d+)$");
    private static final Pattern UNIT_PATTERN = Pattern.compile(
            "^(?:(\\d+)\\s*(?:h|hr|hrs|hour|hours))?\\s*"
                    + "(?:(\\d+)\\s*(?:m|min|mins|minute|minutes))?\\s*"
                    + "(?:(\\d+)\\s*(?:s|sec|secs|second|seconds))?$"
    );
    private static final Pattern MM_SS_PATTERN = Pattern.compile("^(\\d{1,3}):(\\d{1,2})$");
    private static final Pattern H_MM_SS_PATTERN = Pattern.compile("^(\\d{1,2}):(\\d{1,2}):(\\d{1,2})$");

    private final LongSupplier nanoTimeSource;

    private long configuredDurationMillis;
    private long remainingMillis;
    private long endNanoTime;
    private TimerState state = TimerState.IDLE;

    private String attachedEventTitle;
    private long attachedEventId = -1L;
    private String attachedEventUid;

    public FocusTimerEngine() {
        this(System::nanoTime);
    }

    public FocusTimerEngine(LongSupplier nanoTimeSource) {
        if (nanoTimeSource == null) {
            throw new IllegalArgumentException("nanoTimeSource must not be null");
        }
        this.nanoTimeSource = nanoTimeSource;
        this.configuredDurationMillis = DEFAULT_DURATION_SECONDS * 1000L;
        this.remainingMillis = this.configuredDurationMillis;
    }

    public void start() {
        if (state == TimerState.RUNNING) {
            return;
        }
        if (state == TimerState.COMPLETED || remainingMillis <= 0L) {
            remainingMillis = configuredDurationMillis;
        }
        endNanoTime = nanoTimeSource.getAsLong() + remainingMillis * NANOS_PER_MILLI;
        state = TimerState.RUNNING;
    }

    public void pause() {
        if (state != TimerState.RUNNING) {
            return;
        }
        remainingMillis = computeRemainingMillis();
        if (remainingMillis > 0L) {
            state = TimerState.PAUSED;
        } else {
            state = TimerState.COMPLETED;
        }
    }

    public void reset() {
        remainingMillis = configuredDurationMillis;
        state = TimerState.IDLE;
    }

    public void setDurationSeconds(long seconds) {
        long clamped = clampDurationSeconds(seconds);
        configuredDurationMillis = clamped * 1000L;
        remainingMillis = configuredDurationMillis;
        state = TimerState.IDLE;
    }

    public void attachToEvent(String title, long eventId, String eventUid, long durationSeconds) {
        String normalizedTitle = title == null ? "" : title.trim();
        this.attachedEventTitle = normalizedTitle.isEmpty() ? null : normalizedTitle;
        this.attachedEventId = eventId;
        String normalizedUid = eventUid == null ? "" : eventUid.trim();
        this.attachedEventUid = normalizedUid.isEmpty() ? null : normalizedUid;
        long effectiveSeconds = durationSeconds > 0L ? durationSeconds : DEFAULT_DURATION_SECONDS;
        setDurationSeconds(effectiveSeconds);
    }

    public void clearAttachedEvent() {
        this.attachedEventTitle = null;
        this.attachedEventId = -1L;
        this.attachedEventUid = null;
    }

    /**
     * Advances the countdown from the monotonic clock.
     *
     * @return {@code true} only on the single tick that transitions from RUNNING to COMPLETED
     */
    public boolean tick() {
        if (state != TimerState.RUNNING) {
            return false;
        }
        remainingMillis = computeRemainingMillis();
        if (remainingMillis == 0L) {
            state = TimerState.COMPLETED;
            return true;
        }
        return false;
    }

    public TimerState getState() {
        return state;
    }

    public long getConfiguredDurationSeconds() {
        return configuredDurationMillis / 1000L;
    }

    public long getConfiguredDurationMillis() {
        return configuredDurationMillis;
    }

    public long getRemainingMillis() {
        return remainingMillis;
    }

    public long getRemainingWholeSeconds() {
        if (remainingMillis <= 0L) {
            return 0L;
        }
        return (remainingMillis + 999L) / 1000L;
    }

    public double getProgress() {
        if (state == TimerState.IDLE) {
            return 0.0;
        }
        if (state == TimerState.COMPLETED || configuredDurationMillis <= 0L) {
            return 1.0;
        }
        double elapsed = 1.0 - ((double) remainingMillis / (double) configuredDurationMillis);
        return Math.max(0.0, Math.min(1.0, elapsed));
    }

    public String getAttachedEventTitle() {
        return attachedEventTitle;
    }

    public long getAttachedEventId() {
        return attachedEventId;
    }

    public String getAttachedEventUid() {
        return attachedEventUid;
    }

    public boolean hasAttachedEvent() {
        return attachedEventTitle != null && !attachedEventTitle.isEmpty();
    }

    public String formatRemaining() {
        return formatSeconds(getRemainingWholeSeconds());
    }

    public static String formatSeconds(long totalSeconds) {
        long safe = Math.max(0L, totalSeconds);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long seconds = safe % 60L;
        if (hours > 0L) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    public static OptionalLong parseDurationSeconds(String raw) {
        if (raw == null) {
            return OptionalLong.empty();
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return OptionalLong.empty();
        }

        Matcher plainMatcher = PLAIN_INT_PATTERN.matcher(trimmed);
        if (plainMatcher.matches()) {
            return toBoundedSeconds(parseLongSafe(plainMatcher.group(1)), 60L);
        }

        Matcher hmsMatcher = H_MM_SS_PATTERN.matcher(trimmed);
        if (hmsMatcher.matches()) {
            long hours = parseLongSafe(hmsMatcher.group(1));
            long minutes = parseLongSafe(hmsMatcher.group(2));
            long seconds = parseLongSafe(hmsMatcher.group(3));
            if (hours < 0 || minutes < 0 || seconds < 0 || minutes >= 60 || seconds >= 60) {
                return OptionalLong.empty();
            }
            return checkBounds(hours * 3600L + minutes * 60L + seconds);
        }

        Matcher msMatcher = MM_SS_PATTERN.matcher(trimmed);
        if (msMatcher.matches()) {
            long minutes = parseLongSafe(msMatcher.group(1));
            long seconds = parseLongSafe(msMatcher.group(2));
            if (minutes < 0 || seconds < 0 || seconds >= 60) {
                return OptionalLong.empty();
            }
            return checkBounds(minutes * 60L + seconds);
        }

        Matcher unitMatcher = UNIT_PATTERN.matcher(trimmed);
        if (unitMatcher.matches()) {
            String h = unitMatcher.group(1);
            String m = unitMatcher.group(2);
            String s = unitMatcher.group(3);
            if (h == null && m == null && s == null) {
                return OptionalLong.empty();
            }
            long hours = h == null ? 0L : parseLongSafe(h);
            long minutes = m == null ? 0L : parseLongSafe(m);
            long seconds = s == null ? 0L : parseLongSafe(s);
            if (hours < 0 || minutes < 0 || seconds < 0) {
                return OptionalLong.empty();
            }
            if (hours > MAX_DURATION_SECONDS / 3600L
                    || minutes > MAX_DURATION_SECONDS / 60L
                    || seconds > MAX_DURATION_SECONDS) {
                return OptionalLong.empty();
            }
            return checkBounds(hours * 3600L + minutes * 60L + seconds);
        }

        return OptionalLong.empty();
    }

    private long computeRemainingMillis() {
        long deltaNanos = endNanoTime - nanoTimeSource.getAsLong();
        if (deltaNanos <= 0L) {
            return 0L;
        }
        return deltaNanos / NANOS_PER_MILLI;
    }

    private static long clampDurationSeconds(long seconds) {
        if (seconds < MIN_DURATION_SECONDS) {
            return MIN_DURATION_SECONDS;
        }
        return Math.min(seconds, MAX_DURATION_SECONDS);
    }

    private static long parseLongSafe(String digits) {
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    private static OptionalLong toBoundedSeconds(long value, long multiplier) {
        if (value <= 0L || value > MAX_DURATION_SECONDS / multiplier) {
            return OptionalLong.empty();
        }
        return checkBounds(value * multiplier);
    }

    private static OptionalLong checkBounds(long totalSeconds) {
        if (totalSeconds < MIN_DURATION_SECONDS || totalSeconds > MAX_DURATION_SECONDS) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(totalSeconds);
    }
}
