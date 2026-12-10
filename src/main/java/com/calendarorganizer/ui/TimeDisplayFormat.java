package com.calendarorganizer.ui;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class TimeDisplayFormat {

    private static final DateTimeFormatter FMT_24H = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FMT_12H = DateTimeFormatter.ofPattern("h:mm a", Locale.US);

    private TimeDisplayFormat() {
    }

    public static String formatTime(LocalTime time, boolean use24Hour) {
        if (time == null) {
            return "";
        }
        if (use24Hour) {
            return time.format(FMT_24H);
        }
        return time.format(FMT_12H);
    }

    public static String formatTime(LocalDateTime dateTime, boolean use24Hour) {
        if (dateTime == null) {
            return "";
        }
        return formatTime(dateTime.toLocalTime(), use24Hour);
    }

    public static String formatRange(LocalTime start, LocalTime end, boolean use24Hour) {
        return formatTime(start, use24Hour) + "-" + formatTime(end, use24Hour);
    }

    public static String formatRange(LocalDateTime start, LocalDateTime end, boolean use24Hour) {
        return formatTime(start, use24Hour) + "-" + formatTime(end, use24Hour);
    }

    public static String formatGutterHour(int hour, boolean use24Hour) {
        if (use24Hour) {
            return String.format("%02d:00", hour);
        }
        int normalized = ((hour % 24) + 24) % 24;
        if (normalized == 0) {
            return "12 AM";
        }
        if (normalized < 12) {
            return normalized + " AM";
        }
        if (normalized == 12) {
            return "12 PM";
        }
        return (normalized - 12) + " PM";
    }
}
