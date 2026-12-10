package com.calendarorganizer.e2e.tier5;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.ics.IcsExporter;
import com.calendarorganizer.ics.IcsParseResult;
import com.calendarorganizer.ics.IcsParser;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.ui.CalendarGridMath;
import com.calendarorganizer.ui.MainWindow;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@Tag("e2e")
@Tag("tier5")
public class WeekGridAndModalAdversarialE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;

    @Test
    void c2_g2_rightClickDragOnEventCardDoesNotMutatePositionOrTimeLabel(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Morning Block",
                    LocalDateTime.of(monday, LocalTime.of(9, 0)),
                    LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE
            ));
        })) {
            MainWindow root = session.getMainWindow();
            Node card = waitForEventCard(root, "Morning Block");

            double beforeY = FxTestHarness.callOnFxAndWait(card::getLayoutY);
            String beforeTime = FxTestHarness.callOnFxAndWait(() -> findEventTimeText(card));

            FxTestHarness.runOnFxAndWait(() -> {
                card.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, card, MouseButton.SECONDARY, 12, 12, 1, false, true));
                card.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, card, MouseButton.SECONDARY, 12, 108, 1, false, true));
                card.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, card, MouseButton.SECONDARY, 12, 108, 1, false, false));
            });
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertEquals(beforeY, card.getLayoutY(), 0.01, "Right-click drag must not shift card layoutY");
                assertEquals(beforeTime, findEventTimeText(card), "Right-click drag must not mutate event time label");
            });

            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());
            List<CalendarEvent> persisted = session.getCalendarService().getEventsForWeek(monday);
            assertEquals(1, persisted.size());
            assertEquals(LocalTime.of(9, 0), persisted.get(0).getStartTime().toLocalTime());
            assertEquals(LocalTime.of(10, 0), persisted.get(0).getEndTime().toLocalTime());
        }
    }

    @Test
    void c2_g9_weekGridDragMoveBottomResizeInvertedDragCreateAndSmallDragCancel(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Draggable Block",
                    LocalDateTime.of(monday, LocalTime.of(9, 0)),
                    LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE
            ));
        })) {
            MainWindow root = session.getMainWindow();
            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());

            // 1. Vertical drag-move (+48px = +1h -> 10:00-11:00)
            Node cardToMove = waitForEventCard(root, "Draggable Block");
            FxTestHarness.runOnFxAndWait(() -> {
                cardToMove.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, cardToMove, MouseButton.PRIMARY, 12, 10, 1, true, false));
                cardToMove.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, cardToMove, MouseButton.PRIMARY, 12, 58, 1, true, false));
                cardToMove.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, cardToMove, MouseButton.PRIMARY, 12, 58, 1, false, false));
            });
            FxTestHarness.waitUntil(() -> {
                List<CalendarEvent> events = session.getCalendarService().getEventsForWeek(monday);
                return events.size() == 1 && LocalTime.of(10, 0).equals(events.get(0).getStartTime().toLocalTime())
                        && LocalTime.of(11, 0).equals(events.get(0).getEndTime().toLocalTime());
            }, TIMEOUT_MS, "Card drag-move persisted 10:00-11:00");

            FxTestHarness.waitUntilOnFx(() -> findEventCard(root, "Draggable Block")
                    .map(c -> "10:00-11:00".equals(findEventTimeText(c)))
                    .orElse(false), TIMEOUT_MS, "Moved card refreshed to 10:00-11:00 on WeekGridView");
            FxTestHarness.pumpFxEvents(2);

            // 2. Bottom-edge drag-resize (+24px = +30m -> 10:00-11:30)
            Node cardToResize = waitForEventCard(root, "Draggable Block");
            double cardH = FxTestHarness.callOnFxAndWait(() -> ((javafx.scene.layout.Region) cardToResize).getHeight());
            double resizeHandleY = Math.max(4.0, cardH - 2.0);
            FxTestHarness.runOnFxAndWait(() -> {
                cardToResize.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, cardToResize, MouseButton.PRIMARY, 12, resizeHandleY, 1, true, false));
                cardToResize.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, cardToResize, MouseButton.PRIMARY, 12, resizeHandleY + 24.0, 1, true, false));
                cardToResize.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, cardToResize, MouseButton.PRIMARY, 12, resizeHandleY + 24.0, 1, false, false));
            });
            FxTestHarness.waitUntil(() -> {
                List<CalendarEvent> events = session.getCalendarService().getEventsForWeek(monday);
                return events.size() == 1 && LocalTime.of(10, 0).equals(events.get(0).getStartTime().toLocalTime())
                        && LocalTime.of(11, 30).equals(events.get(0).getEndTime().toLocalTime());
            }, TIMEOUT_MS, "Card bottom-edge resize persisted 10:00-11:30");

            // 3. Small drag (< 8px) on empty day layer must NOT open dialog
            FxTestHarness.runOnFxAndWait(() -> {
                Pane tuesdayLayer = findDayEventsLayer(root, 1);
                tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, tuesdayLayer, MouseButton.PRIMARY, 20, 14.0 * 48.0, 1, true, false));
                tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, tuesdayLayer, MouseButton.PRIMARY, 20, 14.0 * 48.0 + 4.0, 1, true, false));
                tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, tuesdayLayer, MouseButton.PRIMARY, 20, 14.0 * 48.0 + 4.0, 1, false, false));
            });
            FxTestHarness.pumpFxEvents(3);
            assertEquals(1L, FxTestHarness.callOnFxAndWait(() -> Window.getWindows().stream().filter(Window::isShowing).count()),
                    "Drag < 8px must not open event dialog");

            // 4. Inverted drag-create (startY > endY: 16:00 -> 14:30) opens dialog with 14:30-16:00 and saves
            FxTestHarness.openModalAndAct(
                    () -> {
                        Pane tuesdayLayer = findDayEventsLayer(root, 1);
                        double startY = 16.0 * 48.0;
                        double endY = 14.5 * 48.0;
                        tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, tuesdayLayer, MouseButton.PRIMARY, 20, startY, 1, true, false));
                        tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_DRAGGED, tuesdayLayer, MouseButton.PRIMARY, 20, endY, 1, true, false));
                        tuesdayLayer.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, tuesdayLayer, MouseButton.PRIMARY, 20, endY, 1, false, false));
                    },
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        assertEquals("14:30", FxSceneLookup.findTextField(dialogRoot, null, "09:00").getText());
                        assertEquals("16:00", FxSceneLookup.findTextField(dialogRoot, null, "10:30").getText());
                        FxSceneLookup.findTextField(dialogRoot, null, "Event title").setText("Inverted Drag Block");
                        FxSceneLookup.findButton(dialogRoot, null, "Save").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntil(() -> session.getCalendarService().getEventsForWeek(monday).stream()
                            .anyMatch(e -> "Inverted Drag Block".equals(e.getTitle())
                                    && LocalTime.of(14, 30).equals(e.getStartTime().toLocalTime())
                                    && LocalTime.of(16, 0).equals(e.getEndTime().toLocalTime())),
                    TIMEOUT_MS, "Inverted drag-create event persisted");
        }
    }

    @Test
    void c2_g9_recurringRuleEditDialogAndClusterListAndContextMenuEdit(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveRecurringRule(new RecurringRule(
                    0L,
                    "Weekly Standup",
                    EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
                    LocalTime.of(8, 30),
                    LocalTime.of(9, 0),
                    EventCategory.WORK,
                    monday.minusWeeks(1),
                    monday.plusWeeks(4),
                    1L,
                    EventColor.TEAL,
                    "Initial rule notes"
            ));
            LocalDate tue = monday.plusDays(1);
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Alpha Overlap",
                    LocalDateTime.of(tue, LocalTime.of(14, 0)),
                    LocalDateTime.of(tue, LocalTime.of(15, 0)),
                    EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.BLUE
            ));
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Beta Overlap",
                    LocalDateTime.of(tue, LocalTime.of(14, 15)),
                    LocalDateTime.of(tue, LocalTime.of(15, 15)),
                    EventCategory.WORK, EventSource.MANUAL, "", 1L, EventColor.PURPLE
            ));
            try {
                Course c = s.getCourseManager().createCourse("CMPT 299");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "notes", "# Notes");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            LocalDate monday = session.getCalendarService().weekStartOf(LocalDate.now());

            // 1. Double-click recurring occurrence -> showRecurringRuleDialog edit + save
            Node standupCard = waitForEventCard(root, "Weekly Standup");
            FxTestHarness.openModalAndAct(
                    () -> fireDoubleClick(standupCard),
                    modal -> {
                        Stage s = (Stage) modal;
                        assertEquals("Edit Recurring Event", s.getTitle());
                        Parent dialogRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findAll(dialogRoot, TextField.class::isInstance).stream()
                                .map(TextField.class::cast)
                                .filter(tf -> "Weekly Standup".equals(tf.getText()))
                                .findFirst()
                                .orElseThrow();
                        titleField.setText("Weekly Standup Updated");
                        TextArea notesArea = FxSceneLookup.tryFindTextArea(dialogRoot, null, "Description").orElseThrow();
                        notesArea.setText("Updated recurring notes");
                        FxSceneLookup.findButton(dialogRoot, null, "Save").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntil(() -> session.getCalendarService().findAllRecurringRules().stream()
                            .anyMatch(r -> "Weekly Standup Updated".equals(r.getTitle())
                                    && "Updated recurring notes".equals(r.getNotes())),
                    TIMEOUT_MS, "Recurring rule edit persisted");

            // 2. Collapse Tuesday cluster (at narrow width if needed) -> click stack card -> double-click clusterEventsList
            FxTestHarness.runOnFxAndWait(() -> {
                session.getStage().setWidth(900);
                session.getStage().setHeight(660);
            });
            FxTestHarness.waitUntilOnFx(() -> Math.abs(session.getStage().getWidth() - 900.0) <= 5.0
                            && FxSceneLookup.findAll(root,
                                    n -> n.getStyleClass().contains("event-stack-block")
                                            && FxSceneLookup.isEffectivelyVisible(n))
                            .stream().findFirst().isPresent(),
                    TIMEOUT_MS, "Stage resized to 900px and collapsed stack card rendered");

            Node stackCard = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findAll(root,
                            n -> n.getStyleClass().contains("event-stack-block") && FxSceneLookup.isEffectivelyVisible(n))
                    .stream().findFirst().orElseThrow(() -> new AssertionError("Expected collapsed stack card")));

            FxTestHarness.runOnFxAndWait(() -> stackCard.fireEvent(
                    mouseEvent(MouseEvent.MOUSE_CLICKED, stackCard, MouseButton.PRIMARY, 10, 10, 1, false, false)));
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindListViewWithStyle(root, "cluster-events-list")
                    .map(lv -> FxSceneLookup.isEffectivelyVisible(lv) && lv.getItems().size() == 2)
                    .orElse(false), TIMEOUT_MS, "clusterEventsList populated");

            FxTestHarness.openModalAndAct(
                    () -> {
                        ListView<?> clusterList = FxSceneLookup.tryFindListViewWithStyle(root, "cluster-events-list").orElseThrow();
                        clusterList.getSelectionModel().selectFirst();
                        fireDoubleClick(clusterList);
                    },
                    modal -> {
                        Parent dialogRoot = modal.getScene().getRoot();
                        TextField titleField = FxSceneLookup.findTextField(dialogRoot, null, "Event title");
                        titleField.setText("Alpha Cluster Edited");
                        FxSceneLookup.findButton(dialogRoot, null, "Save").fire();
                    },
                    TIMEOUT_MS
            );
            FxTestHarness.waitUntil(() -> session.getCalendarService().getEventsForWeek(monday).stream()
                            .anyMatch(e -> "Alpha Cluster Edited".equals(e.getTitle())),
                    TIMEOUT_MS, "Cluster list double-click edit persisted");

            // 3. Calendar+Render open -> click stack card -> clusterContextMenu "Edit Selected..."
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindButton(root, "renderBtn", "Render")
                    .map(b -> !b.isDisabled()).orElse(false), TIMEOUT_MS, "Render button ready");
            FxSceneLookup.clickButton(root, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(root)
                    .map(FxSceneLookup::isEffectivelyVisible).orElse(false), TIMEOUT_MS, "Render opened");
            FxSceneLookup.clickButton(root, "navCalendarBtn", "Calendar");
            FxTestHarness.pumpFxEvents(3);

            Node stackInCoexist = FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findAll(root,
                            n -> n.getStyleClass().contains("event-stack-block") && FxSceneLookup.isEffectivelyVisible(n))
                    .stream().findFirst().orElseThrow());
            FxTestHarness.runOnFxAndWait(() -> stackInCoexist.fireEvent(
                    mouseEvent(MouseEvent.MOUSE_CLICKED, stackInCoexist, MouseButton.PRIMARY, 10, 10, 1, false, false)));
            FxTestHarness.waitUntilOnFx(() -> Window.getWindows().stream()
                    .anyMatch(w -> w instanceof ContextMenu cm && cm.isShowing()), TIMEOUT_MS, "clusterContextMenu showing");

            FxTestHarness.openModalAndAct(
                    () -> {
                        ContextMenu menu = Window.getWindows().stream()
                                .filter(w -> w instanceof ContextMenu cm && cm.isShowing())
                                .map(ContextMenu.class::cast)
                                .findFirst()
                                .orElseThrow();
                        MenuItem editItem = menu.getItems().stream()
                                .filter(mi -> "Edit Selected...".equals(mi.getText()))
                                .findFirst()
                                .orElseThrow();
                        editItem.fire();
                    },
                    modal -> FxSceneLookup.findButton(modal.getScene().getRoot(), null, "Cancel").fire(),
                    TIMEOUT_MS
            );

            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(FxSceneLookup.tryFindRenderPane(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false));
                assertFalse(FxSceneLookup.tryFindInspectorPane(root).map(FxSceneLookup::isEffectivelyVisible).orElse(false));
            });
        }
    }

    @Test
    void c2_g3_queuedDoubleClickDoesNotOpenSecondModalWhileSettingsOrCalendarDialogOpen(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            LocalDate monday = s.getCalendarService().weekStartOf(LocalDate.now());
            s.getCalendarService().saveManualEvent(new CalendarEvent(
                    0L, null, "Modal Guard Event",
                    LocalDateTime.of(monday, LocalTime.of(9, 0)),
                    LocalDateTime.of(monday, LocalTime.of(10, 0)),
                    EventCategory.STUDY, EventSource.MANUAL, "", 1L, EventColor.BLUE
            ));
        })) {
            MainWindow root = session.getMainWindow();
            Node card = waitForEventCard(root, "Modal Guard Event");

            // 1. Queued card double-click + SettingsDialog
            FxTestHarness.openModalAndAct(
                    () -> {
                        fireDoubleClick(card);
                        FxSceneLookup.findButton(root, "settingsBtn", "Settings").fire();
                    },
                    modal -> {
                        long showingCount = Window.getWindows().stream().filter(Window::isShowing).count();
                        assertTrue(showingCount <= 2, "Must not open nested EventDialog over SettingsDialog; showing=" + showingCount);
                        assertEquals("Settings", ((Stage) modal).getTitle());
                        FxSceneLookup.findButton(modal.getScene().getRoot(), null, "Close").fire();
                    },
                    TIMEOUT_MS
            );
            FxTestHarness.pumpFxEvents(3);
            assertEquals(1L, FxTestHarness.callOnFxAndWait(() -> Window.getWindows().stream().filter(Window::isShowing).count()));

            // 2. Queued card double-click + "+ Calendar" dialog
            FxTestHarness.openModalAndAct(
                    () -> {
                        fireDoubleClick(card);
                        FxSceneLookup.findButton(root, null, "+ Calendar").fire();
                    },
                    modal -> {
                        long showingCount = Window.getWindows().stream().filter(Window::isShowing).count();
                        assertTrue(showingCount <= 2, "Must not open nested EventDialog over New Calendar dialog; showing=" + showingCount);
                        assertEquals("New Calendar", ((Stage) modal).getTitle());
                        FxSceneLookup.findButton(modal.getScene().getRoot(), null, "Cancel").fire();
                    },
                    TIMEOUT_MS
            );
        }
    }

    @Test
    void c2_g8_coursesRenderHasNoTripleClose(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 280");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "lec", "# Lecture");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();

            // Courses+Render has no redundant 3rd "Close Render" button on CourseTabView (#renderBtn hidden)
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindButton(root, "renderBtn", "Render")
                    .map(b -> !b.isDisabled()).orElse(false), TIMEOUT_MS, "Render button ready");
            FxSceneLookup.clickButton(root, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(root)
                    .map(FxSceneLookup::isEffectivelyVisible).orElse(false), TIMEOUT_MS, "Render opened");

            FxTestHarness.runOnFxAndWait(() -> {
                long visibleCloseCount = FxSceneLookup.findAll(root, ButtonBase.class::isInstance).stream()
                        .map(ButtonBase.class::cast)
                        .filter(FxSceneLookup::isEffectivelyVisible)
                        .filter(b -> b.getText() != null && b.getText().toLowerCase().contains("close"))
                        .count();
                assertTrue(visibleCloseCount <= 2,
                        "Courses+Render should show at most 2 close buttons (#closeRenderBtn + #renderPaneCloseBtn), found "
                                + visibleCloseCount);
                ButtonBase courseRenderBtn = FxSceneLookup.findButton(root, "renderBtn", "Render", "Close Render");
                assertFalse("renderBtn".equals(courseRenderBtn.getId()) && FxSceneLookup.isEffectivelyVisible(courseRenderBtn),
                        "CourseTabView #renderBtn must be hidden while Render is open");
            });
        }
    }

    @Test
    void c2_g6_c2_g7_midnightDragAlignmentAndIcsRecurringRuleNotesRoundTrip(@TempDir Path tempDir) throws Exception {
        // 1. CalendarGridMath midnight drag alignment
        double hourHeight = 48.0;
        int[] r1 = CalendarGridMath.computeDragCreateRange(23.85 * hourHeight, 23.98 * hourHeight, hourHeight);
        assertEquals(0, r1[0] % 15, "Start minute near midnight must be 15-min aligned, got " + r1[0]);
        assertTrue(r1[1] - r1[0] >= 15, "Duration must be >= 15 min");
        assertTrue(r1[1] <= CalendarGridMath.MAX_DAY_MINUTE);

        int[] r2 = CalendarGridMath.computeDragCreateRange(23.99 * hourHeight, 23.99 * hourHeight, hourHeight);
        assertEquals(0, r2[0] % 15, "Point drag at 23:59 must be 15-min aligned, got " + r2[0]);
        assertTrue(r2[1] - r2[0] >= 15);

        // 2. IcsExporter / IcsParser RecurringRule.notes round-trip
        String expectedNotes = "Room AQ 3150 - Bring textbook\nBring calculator; check syllabus";
        RecurringRule rule = new RecurringRule(
                7L,
                "Algorithms Lecture",
                EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                LocalTime.of(10, 30),
                LocalTime.of(11, 20),
                EventCategory.STUDY,
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 12, 4),
                1L,
                EventColor.BLUE,
                expectedNotes
        );
        IcsExporter exporter = new IcsExporter();
        Path icsFile = tempDir.resolve("rule-notes.ics");
        exporter.exportToFile(List.of(), List.of(rule), icsFile);
        String icsText = exporter.exportToText(List.of(), List.of(rule));
        assertTrue(icsText.contains("DESCRIPTION:"), "Exported recurring rule must emit DESCRIPTION:");

        IcsParseResult parsed = new IcsParser().parseFile(icsFile);
        assertEquals(1, parsed.getRecurringRules().size());
        assertEquals(expectedNotes, parsed.getRecurringRules().get(0).getNotes());
    }

    private static Node waitForEventCard(Parent root, String exactTitle) {
        FxTestHarness.waitUntilOnFx(() -> findEventCard(root, exactTitle).isPresent(),
                TIMEOUT_MS, "Event card '" + exactTitle + "' visible");
        return FxTestHarness.callOnFxAndWait(() -> findEventCard(root, exactTitle).orElseThrow());
    }

    private static Optional<Node> findEventCard(Parent root, String exactTitle) {
        Node grid = FxSceneLookup.tryFindWeekGrid(root).orElse(null);
        if (!(grid instanceof Parent gp)) {
            return Optional.empty();
        }
        return FxSceneLookup.findAll(gp, n -> n.getStyleClass().contains("event-block")
                        && FxSceneLookup.isEffectivelyVisible(n)
                        && n.getUserData() instanceof CalendarEvent ev
                        && exactTitle.equals(ev.getTitle()))
                .stream().findFirst();
    }

    private static String findEventTimeText(Node card) {
        return FxSceneLookup.findAll((Parent) card, n -> n instanceof Label l && l.getStyleClass().contains("event-time"))
                .stream()
                .map(n -> ((Label) n).getText())
                .findFirst()
                .orElse("");
    }

    private static Pane findDayEventsLayer(Parent root, int dayIndex) {
        Node grid = FxSceneLookup.findWeekGrid(root);
        List<Node> columns = FxSceneLookup.findAll((Parent) grid, n -> n.getStyleClass().contains("day-column"));
        StackPane col = (StackPane) columns.get(dayIndex);
        return (Pane) col.getChildren().get(1);
    }

    private static void fireDoubleClick(Node target) {
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, target, MouseButton.PRIMARY, 10, 10, 1, true, false));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, target, MouseButton.PRIMARY, 10, 10, 1, false, false));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_CLICKED, target, MouseButton.PRIMARY, 10, 10, 1, false, false));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_PRESSED, target, MouseButton.PRIMARY, 10, 10, 2, true, false));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_RELEASED, target, MouseButton.PRIMARY, 10, 10, 2, false, false));
        target.fireEvent(mouseEvent(MouseEvent.MOUSE_CLICKED, target, MouseButton.PRIMARY, 10, 10, 2, false, false));
    }

    private static MouseEvent mouseEvent(EventType<MouseEvent> type,
                                         Node target,
                                         MouseButton button,
                                         double localX,
                                         double localY,
                                         int clickCount,
                                         boolean primaryDown,
                                         boolean secondaryDown) {
        Point2D scenePt = target.localToScene(localX, localY);
        double sx = scenePt != null ? scenePt.getX() : localX;
        double sy = scenePt != null ? scenePt.getY() : localY;
        return new MouseEvent(
                target,
                target,
                type,
                localX,
                localY,
                sx,
                sy,
                button,
                clickCount,
                false,
                false,
                false,
                false,
                primaryDown,
                false,
                secondaryDown,
                false,
                false,
                false,
                new PickResult(target, sx, sy)
        );
    }
}
