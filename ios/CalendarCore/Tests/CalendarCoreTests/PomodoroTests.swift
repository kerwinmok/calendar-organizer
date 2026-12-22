import XCTest
@testable import CalendarCore

final class PomodoroTests: XCTestCase {
    private var now = Date(timeIntervalSince1970: 1_000_000)
    private var session = PomodoroSession()

    private func runToEnd() {
        session.start(now: now)
        now += session.remaining(now: now)
        XCTAssertTrue(session.tick(now: now))
    }

    private func assertAt(_ phase: PomodoroPhase, _ round: Int, _ done: Int, _ time: String, line: UInt = #line) {
        XCTAssertEqual(session.phase, phase, line: line)
        XCTAssertEqual(session.round, round, line: line)
        XCTAssertEqual(session.completedFocusCount, done, line: line)
        XCTAssertEqual(Durations.clock(session.wholeSeconds(now: now)), time, line: line)
    }

    private func change(_ edit: (inout PomodoroSettings) -> Void) {
        var settings = session.settings
        edit(&settings)
        session.apply(settings)
    }

    func testFullCycle() {
        assertAt(.focus, 1, 0, "25:00")
        for round in 1...3 {
            runToEnd()
            assertAt(.shortBreak, round, round, "05:00")
            runToEnd()
            assertAt(.focus, round + 1, round, "25:00")
        }
        runToEnd()
        assertAt(.longBreak, 4, 4, "15:00")
        runToEnd()
        assertAt(.focus, 1, 4, "25:00")
    }

    func testWaitsForUserWhenPhaseEnds() {
        runToEnd()
        XCTAssertTrue(session.nextPhaseReady)
        XCTAssertEqual(session.state, .idle)
        now += 600
        XCTAssertFalse(session.tick(now: now))
        assertAt(.shortBreak, 1, 1, "05:00")
        session.start(now: now)
        XCTAssertFalse(session.nextPhaseReady)
        XCTAssertEqual(session.state, .running)
    }

    func testClosedMidPhaseAndReopened() throws {
        session.start(now: now)
        let saved = try JSONEncoder().encode(session)

        var midway = try JSONDecoder().decode(PomodoroSession.self, from: saved)
        XCTAssertFalse(midway.tick(now: now + 600))
        XCTAssertEqual(midway.wholeSeconds(now: now + 600), 900)

        var late = try JSONDecoder().decode(PomodoroSession.self, from: saved)
        XCTAssertTrue(late.tick(now: now + 50_000))
        XCTAssertEqual(late.phase, .shortBreak)
        XCTAssertEqual(late.completedFocusCount, 1)
        XCTAssertEqual(late.state, .idle)
    }

    func testPauseResumeAndPauseAfterEnd() {
        session.start(now: now)
        now += 60
        XCTAssertFalse(session.pause(now: now))
        now += 5000
        assertAt(.focus, 1, 0, "24:00")
        session.start(now: now)
        now += 60
        assertAt(.focus, 1, 0, "23:00")
        now += 5000
        XCTAssertTrue(session.pause(now: now))
        assertAt(.shortBreak, 1, 1, "05:00")
    }

    func testClockMovedBackNeverShowsMoreThanThePhase() {
        session.start(now: now)
        XCTAssertEqual(session.wholeSeconds(now: now - 9999), 1500)
        XCTAssertEqual(session.progress(now: now - 9999), 0)
    }

    func testSkipResetAndSelect() {
        session.start(now: now)
        session.skip()
        XCTAssertEqual(session.state, .idle)
        XCTAssertFalse(session.nextPhaseReady)
        assertAt(.shortBreak, 1, 0, "05:00")
        session.skip()
        assertAt(.focus, 2, 0, "25:00")
        session.start(now: now)
        now += 60
        session.reset()
        assertAt(.focus, 2, 0, "25:00")
        session.start(now: now)
        session.select(.longBreak)
        XCTAssertEqual(session.state, .idle)
        assertAt(.longBreak, 2, 0, "15:00")
    }

    func testLengthChangeAppliesNowOnlyWhenIdle() {
        change { $0.set(.focus, seconds: 600) }
        assertAt(.focus, 1, 0, "10:00")
        session.start(now: now)
        change { $0.set(.focus, seconds: 1200) }
        assertAt(.focus, 1, 0, "10:00")
        session.pause(now: now)
        change { $0.set(.focus, seconds: 1800) }
        assertAt(.focus, 1, 0, "10:00")
        session.reset()
        assertAt(.focus, 1, 0, "30:00")
    }

    func testRoundLimits() {
        for _ in 0..<6 { session.skip() }
        XCTAssertEqual(session.round, 4)
        change { $0.set(rounds: 2) }
        XCTAssertEqual(session.round, 2)
        change { $0.set(rounds: 1) }
        session.select(.shortBreak)
        session.skip()
        assertAt(.focus, 1, 0, "25:00")
    }

    func testSettingsAreClamped() {
        let s = PomodoroSettings(focus: 0, shortBreak: -5, longBreak: 999_999, rounds: 50)
        XCTAssertEqual(PomodoroPhase.allCases.map { s.seconds(for: $0) }, [1, 1, 43_200])
        XCTAssertEqual(s.rounds, 12)
    }

    func testShortLengthsReadBackTheSame() {
        for seconds in [1, 45, 60, 90, 1500, 3600, 3661, 5400, 43_200] {
            XCTAssertEqual(Durations.parse(Durations.short(seconds)), seconds)
        }
    }
}
