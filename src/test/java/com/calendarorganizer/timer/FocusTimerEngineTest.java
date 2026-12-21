package com.calendarorganizer.timer;

import org.junit.jupiter.api.Test;

import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FocusTimerEngineTest {

    private static final long MS = 1_000_000L;

    @Test
    void defaultsTo25MinutesIdle() {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        FocusTimerEngine engine = new FocusTimerEngine(clock::get);

        assertEquals(TimerState.IDLE, engine.getState());
        assertEquals(1500L, engine.getConfiguredDurationSeconds());
        assertEquals("25:00", engine.formatRemaining());
        assertEquals(0.0, engine.getProgress(), 1e-6);
        assertFalse(engine.hasAttachedEvent());
    }

    @Test
    void monotonicClockResistsDriftAndFiresCompletionOnce() {
        AtomicLong clock = new AtomicLong(500L * MS);
        FocusTimerEngine engine = new FocusTimerEngine(clock::get);
        engine.setDurationSeconds(10L);
        engine.start();

        assertEquals(TimerState.RUNNING, engine.getState());
        assertEquals("00:10", engine.formatRemaining());

        // Simulate a large frame hitch / sleep jump of 4,200 ms.
        clock.addAndGet(4_200L * MS);
        assertFalse(engine.tick());
        assertEquals(5_800L, engine.getRemainingMillis());
        assertEquals("00:06", engine.formatRemaining());
        assertEquals(0.42, engine.getProgress(), 1e-3);

        // Advance just past the end.
        clock.addAndGet(6_000L * MS);
        assertTrue(engine.tick());
        assertEquals(TimerState.COMPLETED, engine.getState());
        assertEquals(0L, engine.getRemainingMillis());
        assertEquals("00:00", engine.formatRemaining());
        assertEquals(1.0, engine.getProgress(), 1e-6);

        // Subsequent ticks must not fire completion again.
        clock.addAndGet(5_000L * MS);
        assertFalse(engine.tick());
    }

    @Test
    void pauseAndResumePreserveExactRemainingTime() {
        AtomicLong clock = new AtomicLong(0L);
        FocusTimerEngine engine = new FocusTimerEngine(clock::get);
        engine.setDurationSeconds(60L);
        engine.start();

        clock.addAndGet(15_300L * MS);
        engine.pause();
        assertEquals(TimerState.PAUSED, engine.getState());
        assertEquals(44_700L, engine.getRemainingMillis());

        // Time passing while paused must not reduce remaining time.
        clock.addAndGet(120_000L * MS);
        assertFalse(engine.tick());
        assertEquals(44_700L, engine.getRemainingMillis());

        engine.start();
        clock.addAndGet(44_700L * MS);
        assertTrue(engine.tick());
        assertEquals(TimerState.COMPLETED, engine.getState());
    }

    @Test
    void resetAndAttachAndClampBehaveCleanly() {
        AtomicLong clock = new AtomicLong(0L);
        FocusTimerEngine engine = new FocusTimerEngine(clock::get);

        engine.attachToEvent("  CMPT 201 Study  ", 42L, "uid-42", 45L * 60L);
        assertTrue(engine.hasAttachedEvent());
        assertEquals("CMPT 201 Study", engine.getAttachedEventTitle());
        assertEquals(42L, engine.getAttachedEventId());
        assertEquals("uid-42", engine.getAttachedEventUid());
        assertEquals("45:00", engine.formatRemaining());

        engine.start();
        clock.addAndGet(60_000L * MS);
        engine.tick();
        engine.reset();

        assertEquals(TimerState.IDLE, engine.getState());
        assertEquals("45:00", engine.formatRemaining());
        assertTrue(engine.hasAttachedEvent());

        engine.clearAttachedEvent();
        assertFalse(engine.hasAttachedEvent());
        assertNull(engine.getAttachedEventTitle());
        assertEquals("45:00", engine.formatRemaining());

        engine.setDurationSeconds(0L);
        assertEquals(FocusTimerEngine.MIN_DURATION_SECONDS, engine.getConfiguredDurationSeconds());
        engine.setDurationSeconds(99_999L);
        assertEquals(FocusTimerEngine.MAX_DURATION_SECONDS, engine.getConfiguredDurationSeconds());
        assertEquals("12:00:00", engine.formatRemaining());
    }

    @Test
    void parsesHumanDurationInputsAndRejectsInvalidOnes() {
        assertEquals(OptionalLong.of(25L * 60L), FocusTimerEngine.parseDurationSeconds("25"));
        assertEquals(OptionalLong.of(15L * 60L), FocusTimerEngine.parseDurationSeconds("15m"));
        assertEquals(OptionalLong.of(15L * 60L), FocusTimerEngine.parseDurationSeconds("15 min"));
        assertEquals(OptionalLong.of(90L), FocusTimerEngine.parseDurationSeconds("90s"));
        assertEquals(OptionalLong.of(5400L), FocusTimerEngine.parseDurationSeconds("1h 30m"));
        assertEquals(OptionalLong.of(5400L), FocusTimerEngine.parseDurationSeconds("1h30m"));
        assertEquals(OptionalLong.of(150L), FocusTimerEngine.parseDurationSeconds("2m 30s"));
        assertEquals(OptionalLong.of(330L), FocusTimerEngine.parseDurationSeconds("05:30"));
        assertEquals(OptionalLong.of(3723L), FocusTimerEngine.parseDurationSeconds("1:02:03"));

        assertTrue(FocusTimerEngine.parseDurationSeconds(null).isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("").isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("0").isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("-5").isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("abc").isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("20h").isEmpty());
        assertTrue(FocusTimerEngine.parseDurationSeconds("1:99").isEmpty());
    }
}
