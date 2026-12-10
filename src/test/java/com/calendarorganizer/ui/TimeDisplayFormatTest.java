package com.calendarorganizer.ui;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeDisplayFormatTest {

    @Test
    void formats24HourTimesRangesAndGutterHours() {
        assertEquals("00:00", TimeDisplayFormat.formatTime(LocalTime.of(0, 0), true));
        assertEquals("12:00", TimeDisplayFormat.formatTime(LocalTime.of(12, 0), true));
        assertEquals("14:30", TimeDisplayFormat.formatTime(LocalTime.of(14, 30), true));

        assertEquals("09:15-14:30", TimeDisplayFormat.formatRange(
                LocalDateTime.of(2026, 5, 4, 9, 15),
                LocalDateTime.of(2026, 5, 4, 14, 30),
                true));

        assertEquals("00:00", TimeDisplayFormat.formatGutterHour(0, true));
        assertEquals("12:00", TimeDisplayFormat.formatGutterHour(12, true));
        assertEquals("14:00", TimeDisplayFormat.formatGutterHour(14, true));
    }

    @Test
    void formats12HourTimesRangesAndGutterHours() {
        assertEquals("12:00 AM", TimeDisplayFormat.formatTime(LocalTime.of(0, 0), false));
        assertEquals("12:00 PM", TimeDisplayFormat.formatTime(LocalTime.of(12, 0), false));
        assertEquals("2:30 PM", TimeDisplayFormat.formatTime(LocalTime.of(14, 30), false));

        assertEquals("9:15 AM-2:30 PM", TimeDisplayFormat.formatRange(
                LocalDateTime.of(2026, 5, 4, 9, 15),
                LocalDateTime.of(2026, 5, 4, 14, 30),
                false));

        assertEquals("12 AM", TimeDisplayFormat.formatGutterHour(0, false));
        assertEquals("12 PM", TimeDisplayFormat.formatGutterHour(12, false));
        assertEquals("2 PM", TimeDisplayFormat.formatGutterHour(14, false));
    }
}
