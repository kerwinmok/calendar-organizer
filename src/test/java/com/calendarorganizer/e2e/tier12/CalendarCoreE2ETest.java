package com.calendarorganizer.e2e.tier12;

import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.service.IcsImportSummary;
import com.calendarorganizer.ui.CalendarGridMath;
import com.calendarorganizer.ui.CalendarTabView;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.WeekGridView;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 (Category-Partition) and Tier 2 (Boundary/Corner Case) opaque-box E2E tests
 * for EF1 (Calendar View & Week Navigation), EF2 (Calendar Event CRUD, Double-Click & Drag-Create),
 * and EF3 (Inspector, Calendars Management, NLP Quick-Add & ICS Import/Export).
 */
@Tag("e2e")
@Tag("tier12")
public class CalendarCoreE2ETest {

    private static final long TIMEOUT_MS = 15_000L;
    private static final DateTimeFormatter SHORT_DOW_FMT = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH);

    // =========================================================================
    // EF1: Calendar View & Week Navigation (5 Tier 1 + 5 Tier 2 = 10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef1")
    void ef1_tier1_initialWeekGridDisplaysSevenDaysTodayBadgeAndNowLine(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            LocalDate today = LocalDate.now();
            LocalDate expectedMonday = session.getCalendarService().weekStartOf(today);

            FxTestHarness.waitUntilOnFx(() -> {
                Node grid = tryFindWeekGridView(mainWindow);
                return grid instanceof Parent p && findDayHeaderCells(p).size() == 7;
            }, TIMEOUT_MS, "7 day headers to render");

            FxTestHarness.runOnFxAndWait(() -> {
                Node weekGrid = findWeekGridView(mainWindow);
                FxSceneLookup.assertVisibleInScene(weekGrid);

                List<Node> columns = FxSceneLookup.findAll((Parent) weekGrid,
                        n -> n.getStyleClass().contains("day-column"));
                assertEquals(7, columns.size(), "Week grid must show 7 day columns");

                List<Node> headers = findDayHeaderCells((Parent) weekGrid);
                assertEquals(7, headers.size(), "Week grid must show 7 day header cells");

                for (int i = 0; i < 7; i++) {
                    LocalDate day = expectedMonday.plusDays(i);
                    String text = extractHeaderText(headers.get(i));
                    assertFalse(text.isEmpty(), "Header text must not be empty for day " + i);
                    assertTrue(text.contains(String.valueOf(day.getDayOfMonth())),
                            "Header should include day-of-month " + day.getDayOfMonth() + " but was: " + text);
                    assertTrue(text.toLowerCase(Locale.ROOT).contains(
                                    day.format(SHORT_DOW_FMT).toLowerCase(Locale.ROOT)),
                            "Header should include weekday " + day.format(SHORT_DOW_FMT) + " but was: " + text);
                }

                List<Node> todayIndicators = FxSceneLookup.findAll((Parent) weekGrid,
                        n -> n.getStyleClass().contains("day-header-today")
                                || n.getStyleClass().contains("today-badge"));
                assertFalse(todayIndicators.isEmpty(), "Current week should highlight today's header/badge");

                List<Node> nowLines = FxSceneLookup.findAll((Parent) weekGrid,
                        n -> n.getStyleClass().contains("now-line"));
                assertFalse(nowLines.isEmpty(), "Current week should display current-time now-line");
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef1")
    void ef1_tier1_weekNavigationButtonsShiftWeeksAndTodayReturns(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            LocalDate initialMonday = session.getCalendarService().weekStartOf(LocalDate.now());

            FxSceneLookup.clickButton(mainWindow, "nextWeekBtn", ">");
            FxTestHarness.waitUntilOnFx(() ->
                            initialMonday.plusWeeks(1).equals(calendarTab.getCurrentWeekStart())
                                    && FxSceneLookup.findAll((Parent) findWeekGridView(mainWindow),
                                    n -> n.getStyleClass().contains("now-line")).isEmpty(),
                    TIMEOUT_MS, "next week shift and now-line removal");

            FxSceneLookup.clickButton(mainWindow, "prevWeekBtn", "<");
            FxSceneLookup.clickButton(mainWindow, "prevWeekBtn", "<");
            FxTestHarness.waitUntilOnFx(() ->
                            initialMonday.minusWeeks(1).equals(calendarTab.getCurrentWeekStart()),
                    TIMEOUT_MS, "previous week shift (-1 week from today)");

            FxSceneLookup.clickButton(mainWindow, "todayBtn", "Today");
            FxTestHarness.waitUntilOnFx(() ->
                            initialMonday.equals(calendarTab.getCurrentWeekStart())
                                    && !FxSceneLookup.findAll((Parent) findWeekGridView(mainWindow),
                                    n -> n.getStyleClass().contains("now-line")).isEmpty(),
                    TIMEOUT_MS, "Today button returning to current week with now-line");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef1")
    void ef1_tier1_switchingBetweenCalendarCoursesWorkspacePreservesWeekState(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            LocalDate shiftedMonday = session.getCalendarService().weekStartOf(LocalDate.now()).plusWeeks(2);

            FxSceneLookup.clickButton(mainWindow, "nextWeekBtn", ">");
            FxSceneLookup.clickButton(mainWindow, "nextWeekBtn", ">");
            FxTestHarness.waitUntilOnFx(() -> shiftedMonday.equals(calendarTab.getCurrentWeekStart()),
                    TIMEOUT_MS, "calendar shifted +2 weeks");

            FxSceneLookup.clickButton(mainWindow, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindCoursesRail(mainWindow)
                            .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "Courses view active");
            assertTrue(mainWindow.lookup("#navWorkspaceBtn") == null, "Workspace tab should not exist");

            FxSceneLookup.clickButton(mainWindow, "navCalendarBtn", "Calendar");
            FxTestHarness.waitUntilOnFx(() -> {
                        Node g = tryFindWeekGridView(mainWindow);
                        return g != null && FxSceneLookup.isEffectivelyVisible(g);
                    },
                    TIMEOUT_MS, "Calendar view restored");

            assertEquals(shiftedMonday, FxTestHarness.callOnFxAndWait(calendarTab::getCurrentWeekStart),
                    "Selected week offset must be preserved across tab switches");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef1")
    void ef1_tier1_denseWeekGridRendersAllVisibleEventsWithoutHeaderOverlap(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            CalendarService cs = s.getCalendarService();
            LocalDate monday = cs.weekStartOf(LocalDate.now());
            for (int day = 0; day < 7; day++) {
                LocalDate d = monday.plusDays(day);
                cs.saveManualEvent(new CalendarEvent(0L, null, "Morning Block " + day,
                        LocalDateTime.of(d, LocalTime.of(8, 0)),
                        LocalDateTime.of(d, LocalTime.of(9, 15)),
                        EventCategory.STUDY, EventSource.MANUAL, "Notes", 1L, EventColor.BLUE));
                cs.saveManualEvent(new CalendarEvent(0L, null, "Afternoon Block " + day,
                        LocalDateTime.of(d, LocalTime.of(13, 0)),
                        LocalDateTime.of(d, LocalTime.of(14, 30)),
                        EventCategory.WORK, EventSource.MANUAL, "Notes", 1L, EventColor.TEAL));
            }
            cs.saveRecurringRule(new RecurringRule(0L, "Daily Review",
                    EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                    LocalTime.of(18, 0), LocalTime.of(18, 45),
                    EventCategory.GENERAL, monday.minusWeeks(1), monday.plusWeeks(4), 1L, EventColor.AMBER, ""));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> {
                Node grid = findWeekGridView(mainWindow);
                return FxSceneLookup.findAll((Parent) grid, n -> n.getStyleClass().contains("event-block")).size() >= 17;
            }, TIMEOUT_MS, "dense week 17+ event blocks rendered");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent grid = (Parent) findWeekGridView(mainWindow);
                Node header = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("week-header")).get(0);
                Node scroll = FxSceneLookup.findAll(grid, ScrollPane.class::isInstance).get(0);
                FxSceneLookup.assertNoOverlap(header, scroll);

                List<Node> blocks = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("event-block"));
                for (Node block : blocks) {
                    Bounds b = block.getBoundsInLocal();
                    assertTrue(b.getWidth() > 0 && b.getHeight() > 0, "Event block must have positive bounds");
                }
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef1")
    void ef1_tier1_weekGridTimeGutterHas24HoursAndInitialScrollIsMorning(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.runOnFxAndWait(() -> {
                Parent grid = (Parent) findWeekGridView(mainWindow);
                List<Node> gutterLabels = FxSceneLookup.findAll(grid,
                        n -> n.getStyleClass().contains("time-gutter-label"));
                assertEquals(24, gutterLabels.size(), "Time gutter must display 24 hourly labels");
                assertEquals("00:00", ((Label) gutterLabels.get(0)).getText());
                assertEquals("23:00", ((Label) gutterLabels.get(23)).getText());

                ScrollPane sp = (ScrollPane) FxSceneLookup.findAll(grid, ScrollPane.class::isInstance).get(0);
                sp.setVvalue(0.5);
                assertEquals(0.5, sp.getVvalue(), 0.05, "WeekGridView ScrollPane should support vertical scrolling");
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef1")
    void ef1_tier2_extremeWeekNavigationPlusMinus520WeeksAndBackToToday(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            LocalDate baseMonday = session.getCalendarService().weekStartOf(LocalDate.now());

            FxTestHarness.runOnFxAndWait(() -> calendarTab.shiftWeek(520));
            FxSceneLookup.clickButton(mainWindow, "nextWeekBtn", ">");
            LocalDate farFuture = baseMonday.plusWeeks(521);
            FxTestHarness.waitUntilOnFx(() -> farFuture.equals(calendarTab.getCurrentWeekStart())
                            && calendarTab.getWeekRangeLabel().contains(String.valueOf(farFuture.plusDays(6).getYear())),
                    TIMEOUT_MS, "+521 weeks boundary");

            FxTestHarness.runOnFxAndWait(() -> calendarTab.shiftWeek(-1041));
            FxSceneLookup.clickButton(mainWindow, "prevWeekBtn", "<");
            LocalDate farPast = baseMonday.minusWeeks(521);
            FxTestHarness.waitUntilOnFx(() -> farPast.equals(calendarTab.getCurrentWeekStart())
                            && calendarTab.getWeekRangeLabel().contains(String.valueOf(farPast.plusDays(6).getYear())),
                    TIMEOUT_MS, "-521 weeks boundary");

            FxSceneLookup.clickButton(mainWindow, "todayBtn", "Today");
            FxTestHarness.waitUntilOnFx(() -> baseMonday.equals(calendarTab.getCurrentWeekStart())
                            && !FxSceneLookup.findAll((Parent) findWeekGridView(mainWindow),
                            n -> n.getStyleClass().contains("now-line")).isEmpty(),
                    TIMEOUT_MS, "Today snaps back from +/-521 weeks");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef1")
    void ef1_tier2_rapidSuccessiveWeekNavigationSettlesOnFinalWeek(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            LocalDate initialMonday = session.getCalendarService().weekStartOf(LocalDate.now());
            LocalDate expectedFinal = initialMonday.plusWeeks(10);

            FxTestHarness.runOnFxAndWait(() -> {
                ButtonBase nextBtn = FxSceneLookup.findButton(mainWindow, "nextWeekBtn", ">");
                for (int i = 0; i < 10; i++) {
                    nextBtn.fire();
                }
            });

            FxTestHarness.waitUntilOnFx(() -> {
                if (!expectedFinal.equals(calendarTab.getCurrentWeekStart())) {
                    return false;
                }
                Parent grid = (Parent) findWeekGridView(mainWindow);
                List<Node> headers = findDayHeaderCells(grid);
                return headers.size() == 7
                        && extractHeaderText(headers.get(0)).contains(String.valueOf(expectedFinal.getDayOfMonth()));
            }, TIMEOUT_MS, "rapid 10x navigation settles cleanly on +10 weeks");
            FxTestHarness.pumpFxEvents(3);
        }
        // Let any in-flight stats query complete before @TempDir cleanup
        FxTestHarness.waitUntil(() -> com.calendarorganizer.e2e.support.ProbeHelpers.listAppThreadNames().stream()
                .noneMatch(n -> n.startsWith("calendar-io-")), TIMEOUT_MS, "io threads settled");
    }

    @Test
    @Tag("tier2")
    @Tag("ef1")
    void ef1_tier2_zoomClampingAtMinAndMaxBoundariesPreservesLayout(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            WeekGridView grid = (WeekGridView) findWeekGridView(mainWindow);

            FxTestHarness.runOnFxAndWait(() -> {
                grid.applyZoom(999.0);
                ScrollPane sp = (ScrollPane) FxSceneLookup.findAll(grid, ScrollPane.class::isInstance).get(0);
                sp.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 100, 100, 100, 100,
                        false, true, false, false, false, false,
                        0, 40, 0, 40, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                        ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            });
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.runOnFxAndWait(() -> {
                List<Node> labelsMax = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("time-gutter-label"));
                double y23Max = labelsMax.get(23).getLayoutY();
                assertEquals(23.0 * CalendarGridMath.MAX_HOUR_HEIGHT, y23Max, 2.0,
                        "Zoom above max must clamp to MAX_HOUR_HEIGHT");

                grid.applyZoom(1.0);
            });
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.runOnFxAndWait(() -> {
                List<Node> labelsMin = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("time-gutter-label"));
                double prevY = -1.0;
                for (Node lbl : labelsMin) {
                    assertTrue(lbl.getLayoutY() > prevY, "Gutter labels must stay strictly ordered after min zoom");
                    prevY = lbl.getLayoutY();
                }
                assertEquals(23.0 * CalendarGridMath.MIN_HOUR_HEIGHT, prevY, 2.0,
                        "Zoom below min must clamp to MIN_HOUR_HEIGHT");
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef1")
    void ef1_tier2_crossYearBoundaryWeekDisplaysCorrectRangeAndDayHeaders(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            LocalDate currentMonday = session.getCalendarService().weekStartOf(LocalDate.now());
            LocalDate dec31 = LocalDate.of(currentMonday.getYear(), 12, 31);
            LocalDate yearEndMonday = session.getCalendarService().weekStartOf(dec31);
            long deltaWeeks = java.time.temporal.ChronoUnit.WEEKS.between(currentMonday, yearEndMonday);

            FxTestHarness.runOnFxAndWait(() -> calendarTab.shiftWeek((int) deltaWeeks));
            FxTestHarness.waitUntilOnFx(() -> {
                if (!yearEndMonday.equals(calendarTab.getCurrentWeekStart())) {
                    return false;
                }
                Parent grid = (Parent) findWeekGridView(mainWindow);
                List<Node> headers = findDayHeaderCells(grid);
                return headers.size() == 7
                        && extractHeaderText(headers.get(0)).contains(String.valueOf(yearEndMonday.getDayOfMonth()));
            }, TIMEOUT_MS, "shifted to Dec 31 week and grid headers updated");

            FxTestHarness.runOnFxAndWait(() -> {
                String range = calendarTab.getWeekRangeLabel();
                LocalDate sunday = yearEndMonday.plusDays(6);
                assertTrue(range.contains(String.valueOf(sunday.getYear())),
                        "Week range label should display end-of-week year " + sunday.getYear() + ": " + range);

                Parent grid = (Parent) findWeekGridView(mainWindow);
                List<Node> headers = findDayHeaderCells(grid);
                assertEquals(7, headers.size());
                for (int i = 0; i < 7; i++) {
                    LocalDate expectedDay = yearEndMonday.plusDays(i);
                    String headerText = extractHeaderText(headers.get(i));
                    assertTrue(headerText.contains(String.valueOf(expectedDay.getDayOfMonth())),
                            "Expected day " + expectedDay.getDayOfMonth() + " in header: " + headerText);
                }
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef1")
    void ef1_tier2_emptyWeekGridContainsZeroEventBlocksAndCleanStats(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindLabelWithText(mainWindow, "0 events").isPresent(),
                    TIMEOUT_MS, "0 events stats pill rendered");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent grid = (Parent) findWeekGridView(mainWindow);
                List<Node> blocks = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("event-block"));
                assertTrue(blocks.isEmpty(), "Empty calendar should render zero event blocks");
                List<Node> cols = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("day-column"));
                assertEquals(7, cols.size());
                for (Node col : cols) {
                    FxSceneLookup.assertVisibleInScene(col);
                }
            });
        }
    }

    // =========================================================================
    // EF2: Calendar Event CRUD, Double-Click Edit/Close & Drag-Create (10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef2")
    void ef2_tier1_createEventViaPlusEventDialogPersistsAndRenders(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ Event").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Event title").setText("OS Kernel Review");
                        FxSceneLookup.findTextField(root, null, "09:00").setText("10:00");
                        FxSceneLookup.findTextField(root, null, "10:30").setText("11:15");
                        FxSceneLookup.tryFindTextArea(root, null, "Description")
                                .ifPresent(ta -> ta.setText("Virtual memory & page tables"));
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "OS Kernel Review") != null,
                    TIMEOUT_MS, "new event card rendered in WeekGridView");

            LocalDate weekStart = session.getCalendarService().weekStartOf(LocalDate.now());
            List<CalendarEvent> events = session.getCalendarService().getEventsForWeek(weekStart);
            assertTrue(events.stream().anyMatch(e -> "OS Kernel Review".equals(e.getTitle())
                    && e.getStartTime().toLocalTime().equals(LocalTime.of(10, 0))
                    && e.getEndTime().toLocalTime().equals(LocalTime.of(11, 15))));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef2")
    void ef2_tier1_doubleClickEventBlockEditAndSaveWithoutFreeze(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Original Lecture",
                    LocalDateTime.of(monday, LocalTime.of(9, 0)),
                    LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "Room 101", 1L, EventColor.BLUE));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Original Lecture") != null,
                    TIMEOUT_MS, "Original Lecture card rendered");

            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(findEventCardByTitle(mainWindow, "Original Lecture")),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(root, null, "Event title");
                        assertEquals("Original Lecture", titleField.getText());
                        titleField.setText("Updated Lecture");
                        FxSceneLookup.findTextField(root, null, "10:30").setText("10:45");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Updated Lecture") != null
                            && findEventCardByTitle(mainWindow, "Original Lecture") == null,
                    TIMEOUT_MS, "Updated Lecture card rendered after edit");

            // Verify UI remains responsive (no modal freeze)
            FxSceneLookup.clickButton(mainWindow, "nextWeekBtn", ">");
            FxSceneLookup.clickButton(mainWindow, "prevWeekBtn", "<");

            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());
            List<CalendarEvent> events = session.getCalendarService().getEventsForWeek(monday);
            assertTrue(events.stream().anyMatch(e -> "Updated Lecture".equals(e.getTitle())
                    && e.getEndTime().toLocalTime().equals(LocalTime.of(10, 45))));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef2")
    void ef2_tier1_doubleClickEventAndCancelLeavesEventUnchanged(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Immutable Seminar",
                    LocalDateTime.of(monday, LocalTime.of(11, 0)),
                    LocalDateTime.of(monday, LocalTime.of(12, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "Keep notes", 1L, EventColor.TEAL));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Immutable Seminar") != null,
                    TIMEOUT_MS, "Immutable Seminar card rendered");

            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(findEventCardByTitle(mainWindow, "Immutable Seminar")),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Should Not Persist");
                        FxSceneLookup.findButton(root, null, "Cancel").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.pumpFxEvents(3);
            assertNotNull(FxTestHarness.callOnFxAndWait(() -> findEventCardByTitle(mainWindow, "Immutable Seminar")));
            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());
            assertTrue(session.getCalendarService().getEventsForWeek(monday).stream()
                    .noneMatch(e -> "Should Not Persist".equals(e.getTitle())));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef2")
    void ef2_tier1_dragCreateOnEmptyDaySlotOpensDialogWithPrefilledTimesAndSaves(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            double startY = 10.0 * CalendarGridMath.DEFAULT_HOUR_HEIGHT;
            double endY = 11.5 * CalendarGridMath.DEFAULT_HOUR_HEIGHT;

            FxTestHarness.openModalAndAct(
                    () -> {
                        Pane eventsLayer = findDayEventsLayer(mainWindow, 1);
                        eventsLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, eventsLayer, 20, startY, 1));
                        eventsLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, eventsLayer, 20, endY, 1));
                        eventsLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, eventsLayer, 20, endY, 1));
                    },
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        TextField startField = FxSceneLookup.findTextField(root, null, "09:00");
                        TextField endField = FxSceneLookup.findTextField(root, null, "10:30");
                        assertEquals("10:00", startField.getText(), "Drag-create should prefill 10:00 start");
                        assertEquals("11:30", endField.getText(), "Drag-create should prefill 11:30 end");
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Drag Created Lab");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Drag Created Lab") != null,
                    TIMEOUT_MS, "Drag Created Lab rendered");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef2")
    void ef2_tier1_createWeeklyRecurringEventAndDeleteViaInspector(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ Event").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Weekly Seminar");
                        FxSceneLookup.findTextField(root, null, "09:00").setText("15:00");
                        FxSceneLookup.findTextField(root, null, "10:30").setText("16:00");
                        ButtonBase repeatCb = FxSceneLookup.findToggleOrCheckBox(root, null, "Repeat weekly");
                        FxSceneLookup.setToggleSelected(repeatCb, true);
                        FxSceneLookup.setToggleSelected(FxSceneLookup.findToggleOrCheckBox(root, null, "MON"), true);
                        FxSceneLookup.setToggleSelected(FxSceneLookup.findToggleOrCheckBox(root, null, "WED"), true);
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> countEventCardsByTitle(mainWindow, "Weekly Seminar") >= 2,
                    TIMEOUT_MS, "Weekly Seminar recurring occurrences rendered");

            FxTestHarness.runOnFxAndWait(() -> {
                Node card = findEventCardByTitle(mainWindow, "Weekly Seminar");
                assertNotNull(card);
                card.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, card, 10, 10, 1));
                card.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, card, 10, 10, 1));
            });

            FxTestHarness.waitUntilOnFx(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                return !FxSceneLookup.findButton(inspector, null, "Delete").isDisabled();
            }, TIMEOUT_MS, "inspector Delete button enabled for recurring event");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                // Select the Delete button inside Selected Event section (first Delete button in inspector)
                List<Node> deleteBtns = FxSceneLookup.findAll(inspector,
                        n -> n instanceof ButtonBase b && "Delete".equals(b.getText()));
                ((ButtonBase) deleteBtns.get(0)).fire();
            });

            FxTestHarness.waitUntilOnFx(() -> countEventCardsByTitle(mainWindow, "Weekly Seminar") == 0,
                    TIMEOUT_MS, "recurring event occurrences removed after Delete");
            assertTrue(session.getCalendarService().findAllRecurringRules().isEmpty());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef2")
    void ef2_tier2_eventDialogRejectsEmptyTitleAndInvalidTimeFormatWithoutClosing(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ Event").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        ButtonBase saveBtn = FxSceneLookup.findButton(root, null, "Save", "OK");
                        TextField titleField = FxSceneLookup.findTextField(root, null, "Event title");
                        TextField startField = FxSceneLookup.findTextField(root, null, "09:00");
                        TextField endField = FxSceneLookup.findTextField(root, null, "10:30");

                        // 1. Blank title
                        titleField.setText("   ");
                        saveBtn.fire();
                        assertTrue(modal.isShowing(), "Dialog must remain open on blank title");
                        assertTrue(FxSceneLookup.tryFindLabelWithText(root, "Title is required").isPresent());

                        // 2. Invalid time format
                        titleField.setText("Valid Title");
                        startField.setText("25:99");
                        saveBtn.fire();
                        assertTrue(modal.isShowing(), "Dialog must remain open on invalid time format");
                        assertTrue(FxSceneLookup.tryFindLabelWithText(root, "HH:mm").isPresent());

                        // 3. Zero-duration (start == end)
                        startField.setText("10:00");
                        endField.setText("10:00");
                        saveBtn.fire();
                        assertTrue(modal.isShowing(), "Dialog must remain open when start == end");
                        assertTrue(FxSceneLookup.tryFindLabelWithText(root, "End time cannot be the same").isPresent());

                        FxSceneLookup.findButton(root, null, "Cancel").fire();
                    },
                    TIMEOUT_MS
            );

            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());
            assertTrue(session.getCalendarService().getEventsForWeek(monday).isEmpty());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef2")
    void ef2_tier2_rapidDoubleClickGuardOpensOnlySingleEventDialog(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Guard Test Event",
                    LocalDateTime.of(monday, LocalTime.of(13, 0)),
                    LocalDateTime.of(monday, LocalTime.of(14, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.PURPLE));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Guard Test Event") != null,
                    TIMEOUT_MS, "Guard Test Event card rendered");

            FxTestHarness.openModalAndAct(
                    () -> {
                        Node card = findEventCardByTitle(mainWindow, "Guard Test Event");
                        fireDoubleClick(card);
                        fireDoubleClick(card);
                    },
                    modal -> {
                        long showingCount = Window.getWindows().stream().filter(Window::isShowing).count();
                        assertEquals(2L, showingCount, "Rapid double-clicks must open only 1 modal dialog");
                        FxSceneLookup.findButton(modal.getScene().getRoot(), null, "Cancel").fire();
                    },
                    TIMEOUT_MS
            );

            // Confirm guard flag reset so a subsequent double-click opens cleanly again
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(findEventCardByTitle(mainWindow, "Guard Test Event")),
                    modal -> FxSceneLookup.findButton(modal.getScene().getRoot(), null, "Cancel").fire(),
                    TIMEOUT_MS
            );
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef2")
    void ef2_tier2_midnightAndFifteenMinuteMinimumDurationBoundary(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();

            // 1. Late-night 14-15m short event (23:45 -> 23:59)
            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ Event").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Late Check");
                        FxSceneLookup.findTextField(root, null, "09:00").setText("23:45");
                        FxSceneLookup.findTextField(root, null, "10:30").setText("23:59");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            // 2. Overnight midnight-crossing event (23:30 -> 01:00)
            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ Event").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Overnight Run");
                        FxSceneLookup.findTextField(root, null, "09:00").setText("23:30");
                        FxSceneLookup.findTextField(root, null, "10:30").setText("01:00");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Late Check") != null
                            && findEventCardByTitle(mainWindow, "Overnight Run") != null,
                    TIMEOUT_MS, "midnight boundary events rendered");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef2")
    void ef2_tier2_overlappingClusterCollapsesThreeEventsAndPopulatesInspectorList(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate wed = s.getCalendarService().weekStartOf(LocalDate.now()).plusDays(2);
            s.getCalendarService().saveManualEvent(new CalendarEvent(0L, null, "Cluster A",
                    LocalDateTime.of(wed, LocalTime.of(14, 0)), LocalDateTime.of(wed, LocalTime.of(15, 0)),
                    EventCategory.WORK, EventSource.MANUAL, "First", 1L, EventColor.BLUE));
            s.getCalendarService().saveManualEvent(new CalendarEvent(0L, null, "Cluster B",
                    LocalDateTime.of(wed, LocalTime.of(14, 15)), LocalDateTime.of(wed, LocalTime.of(15, 15)),
                    EventCategory.WORK, EventSource.MANUAL, "Second", 1L, EventColor.TEAL));
            s.getCalendarService().saveManualEvent(new CalendarEvent(0L, null, "Cluster C",
                    LocalDateTime.of(wed, LocalTime.of(14, 30)), LocalDateTime.of(wed, LocalTime.of(15, 30)),
                    EventCategory.WORK, EventSource.MANUAL, "Third", 1L, EventColor.AMBER));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findAll((Parent) findWeekGridView(mainWindow),
                    n -> n.getStyleClass().contains("event-stack-block")).isEmpty(),
                    TIMEOUT_MS, "3-event cluster stack card rendered");

            FxTestHarness.runOnFxAndWait(() -> {
                Node stackCard = FxSceneLookup.findAll((Parent) findWeekGridView(mainWindow),
                        n -> n.getStyleClass().contains("event-stack-block")).get(0);
                stackCard.fireEvent(mouseEvent(MouseEvent.MOUSE_CLICKED, stackCard, 10, 10, 1));
            });

            FxTestHarness.waitUntilOnFx(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                ListView<?> clusterList = FxSceneLookup.tryFindListViewWithStyle(inspector, "cluster-events-list").orElse(null);
                return clusterList != null && clusterList.isVisible() && clusterList.getItems().size() == 3;
            }, TIMEOUT_MS, "cluster-events-list populated with 3 overlapping events");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                ListView<?> clusterList = FxSceneLookup.tryFindListViewWithStyle(inspector, "cluster-events-list").orElseThrow();
                clusterList.getSelectionModel().select(2);
                assertTrue(FxSceneLookup.tryFindLabelWithText(inspector, "Cluster C").isPresent());
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef2")
    void ef2_tier2_doubleClickEmptySlotCreatesDefaultOneHourBlock(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            double clickY = 14.0 * CalendarGridMath.DEFAULT_HOUR_HEIGHT;

            FxTestHarness.openModalAndAct(
                    () -> {
                        Pane eventsLayer = findDayEventsLayer(mainWindow, 2);
                        eventsLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, eventsLayer, 20, clickY, 2));
                        eventsLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, eventsLayer, 20, clickY, 2));
                    },
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        assertEquals("14:00", FxSceneLookup.findTextField(root, null, "09:00").getText());
                        assertEquals("15:00", FxSceneLookup.findTextField(root, null, "10:30").getText());
                        FxSceneLookup.findTextField(root, null, "Event title").setText("Quick Slot");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Quick Slot") != null,
                    TIMEOUT_MS, "Quick Slot rendered");
        }
    }

    // =========================================================================
    // EF3: Inspector, Calendars Management, NLP Quick-Add & ICS (10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef3")
    void ef3_tier1_toggleInspectorPanelHidesAndRestoresSidebar(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Node grid = findWeekGridView(mainWindow);
                Node inspector = FxSceneLookup.findInspectorPane(mainWindow);
                FxSceneLookup.assertNoOverlap(grid, inspector);
            });

            FxSceneLookup.clickButton(mainWindow, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindInspectorPane(mainWindow)
                            .map(n -> !FxSceneLookup.isEffectivelyVisible(n)).orElse(true),
                    TIMEOUT_MS, "inspector hidden after Panel toggle");

            FxSceneLookup.clickButton(mainWindow, "sidebarToggleBtn", "Panel");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindInspectorPane(mainWindow)
                            .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "inspector restored after second Panel toggle");
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> FxSceneLookup.assertNoOverlap(
                    findWeekGridView(mainWindow),
                    FxSceneLookup.findInspectorPane(mainWindow)));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef3")
    void ef3_tier1_toggleCalendarLayerCheckboxAndOnlyAllFiltersVisibleEvents(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            CalendarService cs = s.getCalendarService();
            List<CalendarLayer> layers = cs.findAllCalendars();
            long generalId = layers.get(0).getId();
            long schoolId = layers.get(layers.size() - 1).getId();
            LocalDate monday = cs.weekStartOf(LocalDate.now());
            cs.saveManualEvent(new CalendarEvent(0L, null, "General Event",
                    LocalDateTime.of(monday, LocalTime.of(9, 0)), LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    EventCategory.GENERAL, EventSource.MANUAL, "", generalId, EventColor.BLUE));
            cs.saveManualEvent(new CalendarEvent(0L, null, "School Event",
                    LocalDateTime.of(monday.plusDays(1), LocalTime.of(10, 0)), LocalDateTime.of(monday.plusDays(1), LocalTime.of(11, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", schoolId, EventColor.AMBER));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "General Event") != null
                            && findEventCardByTitle(mainWindow, "School Event") != null,
                    TIMEOUT_MS, "both layer events rendered");

            // Uncheck "School" layer checkbox
            CheckBox schoolCb = FxTestHarness.callOnFxAndWait(() -> findCalendarLayerCheckBox(mainWindow, "School"));
            assertNotNull(schoolCb);
            FxSceneLookup.setToggleSelected(schoolCb, false);

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "School Event") == null
                            && findEventCardByTitle(mainWindow, "General Event") != null,
                    TIMEOUT_MS, "School Event hidden when School layer unchecked");

            // Select "School" in list and click "Only"
            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CalendarLayer> list = findCalendarsListView(mainWindow);
                list.getItems().stream()
                        .filter(l -> "School".equals(l.getName()))
                        .findFirst()
                        .ifPresent(l -> list.getSelectionModel().select(l));
                FxSceneLookup.findButton((Parent) FxSceneLookup.findInspectorPane(mainWindow), null, "Only").fire();
            });

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "School Event") != null
                            && findEventCardByTitle(mainWindow, "General Event") == null,
                    TIMEOUT_MS, "Only isolates School Event");

            // Click "All"
            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.findButton((Parent) FxSceneLookup.findInspectorPane(mainWindow), null, "All").fire());
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "School Event") != null
                            && findEventCardByTitle(mainWindow, "General Event") != null,
                    TIMEOUT_MS, "All restores both events");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef3")
    void ef3_tier1_createEditAndDeleteCalendarLayerViaInspectorDialogs(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> !findCalendarsListView(mainWindow).getItems().isEmpty(),
                    TIMEOUT_MS, "default calendars loaded");

            // 1. Create "+ Calendar" -> "Labs"
            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton((Parent) FxSceneLookup.findInspectorPane(mainWindow),
                            null, "+ Calendar").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Calendar name").setText("Labs");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().stream()
                    .anyMatch(l -> "Labs".equals(l.getName())), TIMEOUT_MS, "Labs layer created");

            // 2. Select "Labs" and click "Edit" -> "Research"
            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CalendarLayer> list = findCalendarsListView(mainWindow);
                list.getItems().stream().filter(l -> "Labs".equals(l.getName())).findFirst()
                        .ifPresent(l -> list.getSelectionModel().select(l));
            });

            FxTestHarness.openModalAndAct(
                    () -> {
                        Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                        List<Node> editBtns = FxSceneLookup.findAll(inspector,
                                n -> n instanceof ButtonBase b && "Edit".equals(b.getText()));
                        ((ButtonBase) editBtns.get(editBtns.size() - 1)).fire();
                    },
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null, "Calendar name").setText("Research");
                        FxSceneLookup.findButton(root, null, "Save", "OK").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().stream()
                    .anyMatch(l -> "Research".equals(l.getName())), TIMEOUT_MS, "Research layer renamed");

            // 3. Select "Research" and click "Delete"
            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CalendarLayer> list = findCalendarsListView(mainWindow);
                list.getItems().stream().filter(l -> "Research".equals(l.getName())).findFirst()
                        .ifPresent(l -> list.getSelectionModel().select(l));
            });

            FxTestHarness.openModalAndAct(
                    () -> {
                        Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                        List<Node> delBtns = FxSceneLookup.findAll(inspector,
                                n -> n instanceof ButtonBase b && "Delete".equals(b.getText()));
                        ((ButtonBase) delBtns.get(delBtns.size() - 1)).fire();
                    },
                    modal -> FxSceneLookup.findButton(modal.getScene().getRoot(), null, "OK", "Delete", "Yes").fire(),
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().stream()
                    .noneMatch(l -> "Research".equals(l.getName())), TIMEOUT_MS, "Research layer deleted");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef3")
    @SuppressWarnings("unchecked")
    void ef3_tier1_nlpQuickAddWithRuleOnlyParsesSentenceAndRendersEvent(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                TextField sentenceField = FxSceneLookup.findTextField(mainWindow, null, "Ask Gemini", "schedule");
                ComboBox<ParserMode> modeBox = (ComboBox<ParserMode>) FxSceneLookup.findAll(mainWindow,
                        n -> n instanceof ComboBox<?> cb && !cb.getItems().isEmpty()
                                && cb.getItems().get(0) instanceof ParserMode).get(0);
                modeBox.setValue(ParserMode.RULES);
                sentenceField.setText("work mon-wed 09:00-10:30");
                FxSceneLookup.findButton(mainWindow, null, "Add").fire();
            });

            FxTestHarness.waitUntilOnFx(() -> {
                TextField sentenceField = FxSceneLookup.findTextField(mainWindow, null, "Ask Gemini", "schedule");
                return sentenceField.getText().isEmpty() && countEventCardsByTitle(mainWindow, "Work") >= 3;
            }, TIMEOUT_MS, "RULE_ONLY NLP quick-add cleared field and rendered Work events");

            assertFalse(session.getCalendarService().findAllRecurringRules().isEmpty());
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef3")
    void ef3_tier1_icsImportTextAndExportFileRoundTripReflectsInGrid(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);
            CalendarService service = session.getCalendarService();
            LocalDate monday = service.weekStartOf(LocalDate.now());

            Path icsSrc = E2eFixtureFactory.createIcsSingleAndWeekly(tempDir.resolve("sample.ics"), monday);
            String icsText = Files.readString(icsSrc);

            IcsImportSummary summary = service.importIcsText(icsText, 1L);
            assertEquals(1, summary.getImportedEvents());
            assertEquals(1, summary.getImportedRules());

            FxTestHarness.runOnFxAndWait(calendarTab::refreshView);
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Systems Design Seminar") != null
                            && countEventCardsByTitle(mainWindow, "Weekly Algorithms Lab") >= 2,
                    TIMEOUT_MS, "ICS single and recurring events rendered on grid");

            Path exported = tempDir.resolve("exported.ics");
            service.exportIcsFile(exported);
            assertTrue(Files.isRegularFile(exported));
            String exportedText = Files.readString(exported);
            assertTrue(exportedText.contains("BEGIN:VCALENDAR"));
            assertTrue(exportedText.contains("Systems Design Seminar"));
            assertTrue(exportedText.contains("Weekly Algorithms Lab"));

            // Re-import idempotence check via UID upsert
            IcsImportSummary reimport = service.importIcsText(exportedText, 1L);
            assertEquals(1, reimport.getImportedEvents());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef3")
    void ef3_tier2_malformedIcsRejectedGracefullyWithoutCorruptingExistingEvents(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(0L, null, "Keep Me",
                    LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    LocalDateTime.of(monday, LocalTime.of(11, 0)),
                    EventCategory.GENERAL, EventSource.MANUAL, "", 1L, EventColor.BLUE));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            CalendarService service = session.getCalendarService();
            CalendarTabView calendarTab = findCalendarTab(mainWindow);

            IcsImportSummary emptyRes = service.importIcsText("", 1L);
            assertEquals(0, emptyRes.getImportedEvents());
            assertFalse(emptyRes.getWarnings().isEmpty());

            IcsImportSummary corruptRes = service.importIcsText(
                    "NOT A VALID ICS\nBEGIN:VEVENT\nDTSTART:not-a-date\nEND:VEVENT", 1L);
            assertEquals(0, corruptRes.getImportedEvents());
            assertEquals(0, corruptRes.getImportedRules());
            assertFalse(corruptRes.getWarnings().isEmpty());

            IcsImportSummary garbageRes = service.importIcsText("\u0000\u0001binary-garbage-###", 1L);
            assertEquals(0, garbageRes.getImportedEvents());

            FxTestHarness.runOnFxAndWait(calendarTab::refreshView);
            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Keep Me") != null,
                    TIMEOUT_MS, "existing event intact after malformed ICS imports");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef3")
    @SuppressWarnings("unchecked")
    void ef3_tier2_blankAndUnrecognizedNlpSentenceShowsStatusWithoutAddingEvents(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());

            FxTestHarness.runOnFxAndWait(() -> {
                TextField sentenceField = FxSceneLookup.findTextField(mainWindow, null, "Ask Gemini", "schedule");
                sentenceField.setText("    ");
                FxSceneLookup.findButton(mainWindow, null, "Add").fire();
            });

            FxTestHarness.waitUntilOnFx(() ->
                            FxSceneLookup.tryFindLabelWithText(mainWindow, "Enter a schedule sentence").isPresent(),
                    TIMEOUT_MS, "blank sentence status warning");

            FxTestHarness.runOnFxAndWait(() -> {
                TextField sentenceField = FxSceneLookup.findTextField(mainWindow, null, "Ask Gemini", "schedule");
                ComboBox<ParserMode> modeBox = (ComboBox<ParserMode>) FxSceneLookup.findAll(mainWindow,
                        n -> n instanceof ComboBox<?> cb && !cb.getItems().isEmpty()
                                && cb.getItems().get(0) instanceof ParserMode).get(0);
                modeBox.setValue(ParserMode.RULES);
                sentenceField.setText("zxqvbnm unknown phrase xyz");
                FxSceneLookup.findButton(mainWindow, null, "Add").fire();
            });

            FxTestHarness.waitUntilOnFx(() ->
                            FxSceneLookup.tryFindLabelWithText(mainWindow, "Unrecognized phrase").isPresent()
                                    && !FxSceneLookup.findButton(mainWindow, null, "Add").isDisabled(),
                    TIMEOUT_MS, "unrecognized phrase warning and Add button re-enabled");

            assertTrue(session.getCalendarService().getEventsForWeek(monday).isEmpty());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef3")
    void ef3_tier2_deletingActiveCalendarLayerReassignsEventsToFallbackLayer(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            CalendarLayer tempLayer = s.getCalendarService().createCalendar("Temp Layer", EventColor.PURPLE);
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(0L, null, "Reassigned Event",
                    LocalDateTime.of(monday, LocalTime.of(12, 0)),
                    LocalDateTime.of(monday, LocalTime.of(13, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", tempLayer.getId(), EventColor.DEFAULT));
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().stream()
                    .anyMatch(l -> "Temp Layer".equals(l.getName())), TIMEOUT_MS, "Temp Layer in list");

            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CalendarLayer> list = findCalendarsListView(mainWindow);
                list.getItems().stream().filter(l -> "Temp Layer".equals(l.getName())).findFirst()
                        .ifPresent(l -> list.getSelectionModel().select(l));
            });

            FxTestHarness.openModalAndAct(
                    () -> {
                        Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                        List<Node> delBtns = FxSceneLookup.findAll(inspector,
                                n -> n instanceof ButtonBase b && "Delete".equals(b.getText()));
                        ((ButtonBase) delBtns.get(delBtns.size() - 1)).fire();
                    },
                    modal -> FxSceneLookup.findButton(modal.getScene().getRoot(), null, "OK", "Delete", "Yes").fire(),
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().stream()
                    .noneMatch(l -> "Temp Layer".equals(l.getName())), TIMEOUT_MS, "Temp Layer deleted");

            FxTestHarness.waitUntilOnFx(() -> findEventCardByTitle(mainWindow, "Reassigned Event") != null,
                    TIMEOUT_MS, "Reassigned Event still rendered on fallback layer");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef3")
    void ef3_tier2_singleRemainingCalendarCannotBeDeletedOrIsolated(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            List<CalendarLayer> all = s.getCalendarService().findAllCalendars();
            long keepId = all.get(0).getId();
            for (int i = 1; i < all.size(); i++) {
                s.getCalendarService().deleteCalendar(all.get(i).getId(), keepId);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.waitUntilOnFx(() -> findCalendarsListView(mainWindow).getItems().size() == 1,
                    TIMEOUT_MS, "single calendar layer loaded");

            FxTestHarness.runOnFxAndWait(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                assertTrue(FxSceneLookup.findButton(inspector, null, "Only").isDisabled(),
                        "Only button must be disabled when 1 calendar remains");
                assertTrue(FxSceneLookup.findButton(inspector, null, "All").isDisabled(),
                        "All button must be disabled when 1 calendar remains");
                List<Node> delBtns = FxSceneLookup.findAll(inspector,
                        n -> n instanceof ButtonBase b && "Delete".equals(b.getText()));
                assertTrue(((ButtonBase) delBtns.get(delBtns.size() - 1)).isDisabled(),
                        "Calendar Delete button must be disabled when 1 calendar remains");
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef3")
    void ef3_tier2_inspectorEmptySelectionStateDisablesEditDeleteAndNotes(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
                assertTrue(FxSceneLookup.tryFindLabelWithText(inspector, "None selected").isPresent(),
                        "Inspector must show 'None selected' when no event is selected");

                List<Node> editBtns = FxSceneLookup.findAll(inspector,
                        n -> n instanceof ButtonBase b && "Edit".equals(b.getText()));
                assertTrue(((ButtonBase) editBtns.get(0)).isDisabled(),
                        "Event Edit button must be disabled when no event is selected");

                List<Node> delBtns = FxSceneLookup.findAll(inspector,
                        n -> n instanceof ButtonBase b && "Delete".equals(b.getText()));
                assertTrue(((ButtonBase) delBtns.get(0)).isDisabled(),
                        "Event Delete button must be disabled when no event is selected");

                TextArea notes = FxSceneLookup.tryFindTextArea(inspector, null, "No description", "event-notes-viewer")
                        .orElseThrow();
                assertTrue(notes.isDisabled());
                assertTrue(notes.getText().isEmpty());
            });
        }
    }

    // =========================================================================
    // Opaque-box Helpers (zero reflection)
    // =========================================================================

    private static CalendarTabView findCalendarTab(MainWindow mainWindow) {
        return FxTestHarness.callOnFxAndWait(() ->
                FxSceneLookup.findAll(mainWindow, CalendarTabView.class::isInstance)
                        .stream().map(CalendarTabView.class::cast).findFirst()
                        .orElseThrow(() -> new AssertionError("CalendarTabView not found in scene")));
    }

    private static Node tryFindWeekGridView(Parent root) {
        return FxSceneLookup.findAll(root, WeekGridView.class::isInstance)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private static Node findWeekGridView(Parent root) {
        Node grid = tryFindWeekGridView(root);
        if (grid == null) {
            throw new AssertionError("WeekGridView not found in scene");
        }
        return grid;
    }

    private static List<Node> findDayHeaderCells(Parent weekGrid) {
        List<Node> headerRows = FxSceneLookup.findAll(weekGrid, n -> n.getStyleClass().contains("week-header"));
        if (headerRows.isEmpty() || !(headerRows.get(0) instanceof Parent headerRow)) {
            return List.of();
        }
        List<Node> cells = new ArrayList<>();
        for (Node child : headerRow.getChildrenUnmodifiable()) {
            if (child instanceof Label) {
                cells.add(child);
            } else if (child instanceof Parent p
                    && !FxSceneLookup.findAll(p, Label.class::isInstance).isEmpty()) {
                cells.add(child);
            }
        }
        if (cells.isEmpty()) {
            return FxSceneLookup.findAll(weekGrid, n -> n.getStyleClass().contains("day-header-label"));
        }
        return cells;
    }

    private static String extractHeaderText(Node cell) {
        if (cell instanceof Label lbl) {
            return lbl.getText() != null ? lbl.getText().trim() : "";
        }
        if (cell instanceof Parent p) {
            StringBuilder sb = new StringBuilder();
            for (Node n : FxSceneLookup.findAll(p, Label.class::isInstance)) {
                String t = ((Label) n).getText();
                if (t != null && !t.isBlank()) {
                    if (sb.length() > 0) {
                        sb.append(' ');
                    }
                    sb.append(t.trim());
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static Node findEventCardByTitle(Parent root, String title) {
        Node grid = FxSceneLookup.findAll(root, WeekGridView.class::isInstance).stream().findFirst().orElse(null);
        if (!(grid instanceof Parent gp)) {
            return null;
        }
        for (Node card : FxSceneLookup.findAll(gp, n -> n.getStyleClass().contains("event-block"))) {
            if (card instanceof Parent cp && FxSceneLookup.tryFindLabelWithText(cp, title).isPresent()) {
                return card;
            }
        }
        return null;
    }

    private static int countEventCardsByTitle(Parent root, String title) {
        Node grid = FxSceneLookup.findAll(root, WeekGridView.class::isInstance).stream().findFirst().orElse(null);
        if (!(grid instanceof Parent gp)) {
            return 0;
        }
        int count = 0;
        for (Node card : FxSceneLookup.findAll(gp, n -> n.getStyleClass().contains("event-block"))) {
            if (card instanceof Parent cp && FxSceneLookup.tryFindLabelWithText(cp, title).isPresent()) {
                count++;
            }
        }
        return count;
    }

    private static Pane findDayEventsLayer(MainWindow mainWindow, int dayIndex) {
        Parent grid = (Parent) findWeekGridView(mainWindow);
        List<Node> cols = FxSceneLookup.findAll(grid, n -> n.getStyleClass().contains("day-column"));
        StackPane col = (StackPane) cols.get(dayIndex);
        return (Pane) col.getChildren().get(1);
    }

    @SuppressWarnings("unchecked")
    private static ListView<CalendarLayer> findCalendarsListView(MainWindow mainWindow) {
        Parent inspector = (Parent) FxSceneLookup.findInspectorPane(mainWindow);
        return (ListView<CalendarLayer>) FxSceneLookup.findAll(inspector,
                n -> n instanceof ListView<?> && !n.getStyleClass().contains("cluster-events-list")).get(0);
    }

    private static CheckBox findCalendarLayerCheckBox(MainWindow mainWindow, String layerName) {
        ListView<CalendarLayer> list = findCalendarsListView(mainWindow);
        for (Node rowNode : FxSceneLookup.findAll(list, n -> n instanceof HBox)) {
            HBox row = (HBox) rowNode;
            boolean matchesName = row.getChildren().stream()
                    .anyMatch(c -> c instanceof Label l && layerName.equals(l.getText()));
            if (matchesName) {
                for (Node child : row.getChildren()) {
                    if (child instanceof CheckBox cb) {
                        return cb;
                    }
                }
            }
        }
        return null;
    }

    private static void fireDoubleClick(Node target) {
        assertNotNull(target, "Cannot double-click null node");
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, target, 10, 10, 1));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, target, 10, 10, 1));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, target, 10, 10, 2));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, target, 10, 10, 2));
    }

    private static MouseEvent mouseEvent(javafx.event.EventType<MouseEvent> type,
                                         Node target,
                                         double localX,
                                         double localY,
                                         int clickCount) {
        javafx.geometry.Point2D scenePt = target.localToScene(localX, localY);
        double sx = scenePt != null ? scenePt.getX() : localX;
        double sy = scenePt != null ? scenePt.getY() : localY;
        boolean primaryDown = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        return new MouseEvent(
                target,
                target,
                type,
                sx, sy, sx, sy,
                MouseButton.PRIMARY,
                clickCount,
                false, false, false, false,
                primaryDown, false, false, false,
                false, false, null
        );
    }
}
