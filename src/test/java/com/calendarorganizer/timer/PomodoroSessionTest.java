package com.calendarorganizer.timer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PomodoroSessionTest {

    private static final long SECOND = 1_000_000_000L;

    private AtomicLong clock;
    private PomodoroSession session;

    @BeforeEach
    void setUp() {
        clock = new AtomicLong(5L * SECOND);
        session = new PomodoroSession(new FocusTimerEngine(clock::get), PomodoroSettings.DEFAULTS);
    }

    private void runPhaseToEnd() {
        session.start();
        clock.addAndGet(session.getRemainingWholeSeconds() * SECOND);
        assertTrue(session.tick());
    }

    private void assertAt(PomodoroPhase phase, int round, int completed, String time) {
        assertEquals(phase, session.getPhase());
        assertEquals(round, session.getRound());
        assertEquals(completed, session.getCompletedFocusCount());
        assertEquals(time, session.formatRemaining());
    }

    @Test
    void fullCycleTakesLongBreakAfterLastRoundThenRestarts() {
        assertAt(PomodoroPhase.FOCUS, 1, 0, "25:00");
        for (int round = 1; round <= 3; round++) {
            runPhaseToEnd();
            assertAt(PomodoroPhase.SHORT_BREAK, round, round, "05:00");
            runPhaseToEnd();
            assertAt(PomodoroPhase.FOCUS, round + 1, round, "25:00");
        }
        runPhaseToEnd();
        assertAt(PomodoroPhase.LONG_BREAK, 4, 4, "15:00");
        runPhaseToEnd();
        assertAt(PomodoroPhase.FOCUS, 1, 4, "25:00");
    }

    @Test
    void waitsForUserWhenPhaseEnds() {
        runPhaseToEnd();
        assertTrue(session.isNextPhaseReady());
        assertEquals(TimerState.IDLE, session.getState());

        clock.addAndGet(600L * SECOND);
        assertFalse(session.tick());
        assertAt(PomodoroPhase.SHORT_BREAK, 1, 1, "05:00");

        session.start();
        assertFalse(session.isNextPhaseReady());
        assertEquals(TimerState.RUNNING, session.getState());
    }

    @Test
    void pausingAfterTimeRanOutFinishesThePhase() {
        session.start();
        clock.addAndGet(1500L * SECOND);
        assertTrue(session.pause());
        assertAt(PomodoroPhase.SHORT_BREAK, 1, 1, "05:00");
    }

    @Test
    void skipAdvancesWithoutCounting() {
        session.start();
        session.skip();
        assertEquals(TimerState.IDLE, session.getState());
        assertFalse(session.isNextPhaseReady());
        assertAt(PomodoroPhase.SHORT_BREAK, 1, 0, "05:00");
        session.skip();
        assertAt(PomodoroPhase.FOCUS, 2, 0, "25:00");
    }

    @Test
    void resetRestartsOnlyTheCurrentPhase() {
        runPhaseToEnd();
        session.start();
        clock.addAndGet(60L * SECOND);
        session.tick();
        assertEquals("04:00", session.formatRemaining());
        session.reset();
        assertEquals(TimerState.IDLE, session.getState());
        assertAt(PomodoroPhase.SHORT_BREAK, 1, 1, "05:00");
    }

    @Test
    void selectingPhaseStopsClockAndKeepsRound() {
        session.skip();
        session.skip();
        session.start();
        session.selectPhase(PomodoroPhase.LONG_BREAK);
        assertEquals(TimerState.IDLE, session.getState());
        assertAt(PomodoroPhase.LONG_BREAK, 2, 0, "15:00");
    }

    @Test
    void shortBreakPickedInLastRoundDoesNotOverrunTheRoundCount() {
        session.applySettings(PomodoroSettings.DEFAULTS.withRounds(1));
        session.selectPhase(PomodoroPhase.SHORT_BREAK);
        session.skip();
        assertAt(PomodoroPhase.FOCUS, 1, 0, "25:00");
    }

    @Test
    void lengthChangeAppliesNowWhenIdleAndNextRunOtherwise() {
        session.applySettings(session.getSettings().withSeconds(PomodoroPhase.FOCUS, 600L));
        assertEquals("10:00", session.formatRemaining());

        session.start();
        session.applySettings(session.getSettings().withSeconds(PomodoroPhase.FOCUS, 1200L));
        assertEquals("10:00", session.formatRemaining());
        session.pause();
        session.applySettings(session.getSettings().withSeconds(PomodoroPhase.FOCUS, 1800L));
        assertEquals("10:00", session.formatRemaining());
        session.reset();
        assertEquals("30:00", session.formatRemaining());
    }

    @Test
    void loweringRoundsKeepsCurrentRoundInRange() {
        for (int i = 0; i < 6; i++) {
            session.skip();
        }
        assertEquals(4, session.getRound());
        session.applySettings(session.getSettings().withRounds(2));
        assertEquals(2, session.getRound());
    }

    @Test
    void settingsClampAndRoundTrip() {
        PomodoroSettings clamped = new PomodoroSettings(0L, -5L, 999_999L, 50, true);
        assertEquals(1L, clamped.focusSeconds());
        assertEquals(1L, clamped.shortBreakSeconds());
        assertEquals(FocusTimerEngine.MAX_DURATION_SECONDS, clamped.longBreakSeconds());
        assertEquals(12, clamped.rounds());
        assertEquals(1, clamped.withRounds(0).rounds());
        assertEquals(clamped, PomodoroSettings.decode(clamped.encode()));
        assertEquals(PomodoroSettings.DEFAULTS, PomodoroSettings.decode(null));
    }
}
