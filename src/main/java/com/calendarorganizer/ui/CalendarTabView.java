package com.calendarorganizer.ui;

import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.ApplySentenceResult;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.service.IcsImportSummary;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.File;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class CalendarTabView extends BorderPane {

    private static final DateTimeFormatter WEEK_RANGE_FMT = DateTimeFormatter.ofPattern("MMM d");

    private final CalendarService service;
    private final WeekGridView weekGridView;
    private final HBox weekHeaderBar;
    private final Label weekLabel = new Label();
    private final ScrollPane inspectorScroll;
    private final FadeTransition inspectorRevealFade = new FadeTransition(Duration.millis(130));
    private final AtomicLong refreshSeq = new AtomicLong(0L);

    private final Label clusterHeaderLabel = new Label("");
    private final ListView<CalendarEvent> clusterEventsList = new ListView<>();
    private final Label selectedTitleLabel = new Label("None selected");
    private final Label selectedTimeLabel = new Label("");
    private final Label selectedMetaLabel = new Label("");
    private final TextArea selectedNotesArea = new TextArea();
    private final HBox selectedNotesEditBar = new HBox(6);
    private final Button editEventButton = new Button("Edit");
    private final Button deleteEventButton = new Button("Delete");
    private final Button focusSelectedEventBtn = new Button("Focus Timer");
    private final FocusTimerPanel focusTimerPanel = new FocusTimerPanel();

    private final ListView<CalendarLayer> calendarsList = new ListView<>();
    private final Button addCalendarBtn = new Button("+ Calendar");
    private final Button editCalendarBtn = new Button("Edit");
    private final Button onlyCalendarBtn = new Button("Only");
    private final Button allCalendarsBtn = new Button("All");
    private final Button deleteCalendarBtn = new Button("Delete");

    private LocalDate currentWeekStart;
    private CalendarEvent selectedEvent;
    private List<CalendarEvent> selectedClusterEvents = List.of();
    private List<CalendarLayer> currentCalendars = List.of();
    private List<RecurringRule> cachedRules = List.of();
    private Map<Long, EventColor> calendarColorMap = Map.of();
    private Map<Long, String> calendarNameMap = Map.of();
    private boolean updatingClusterList;
    private boolean updatingCalendarsList;
    private boolean eventDialogOpen;
    private UiTheme activeTheme = UiTheme.CHARCOAL;
    private boolean use24HourFormat = true;
    private boolean editingSelectedNotes;
    private boolean inspectorVisible = true;
    private boolean externalSidePanelActive;
    private volatile boolean disposed;
    private ContextMenu clusterContextMenu;
    private String lastStatus = "Ready.";
    private Consumer<String> onStatusChanged;
    private Runnable onDataChanged;
    private Consumer<Boolean> onInspectorVisibilityChanged;

    public CalendarTabView(CalendarService service) {
        this.service = service;
        this.currentWeekStart = service.weekStartOf(LocalDate.now());
        this.weekGridView = new WeekGridView();
        this.weekGridView.setOnEventSelected(this::onEventClicked);
        this.weekGridView.setOnEventGroupSelected(this::onEventGroupClicked);
        this.weekGridView.setOnEventGroupActivated(this::onEventGroupClicked);
        this.weekGridView.setOnEventEditRequested(this::handleEditEventOrRule);
        this.weekGridView.setOnEventTimesChanged(this::handleDragUpdateEvent);
        this.weekGridView.setOnSlotCreateRequested(this::openNewEventDialog);
        this.weekHeaderBar = buildWeekHeaderBar();
        this.inspectorScroll = buildInspector();

        setTop(weekHeaderBar);
        setCenter(weekGridView);
        setRight(inspectorScroll);

        refreshView();
    }

    private HBox buildWeekHeaderBar() {
        Button prevWeekBtn = new Button("<");
        prevWeekBtn.setId("calendarPrevWeekBtn");
        prevWeekBtn.getStyleClass().add("lc-segment");
        prevWeekBtn.setMinWidth(Region.USE_PREF_SIZE);
        prevWeekBtn.setOnAction(e -> shiftWeek(-1));

        Button todayWeekBtn = new Button("Today");
        todayWeekBtn.setId("calendarTodayBtn");
        todayWeekBtn.getStyleClass().add("lc-segment");
        todayWeekBtn.setMinWidth(Region.USE_PREF_SIZE);
        todayWeekBtn.setOnAction(e -> goToday());

        Button nextWeekBtn = new Button(">");
        nextWeekBtn.setId("calendarNextWeekBtn");
        nextWeekBtn.getStyleClass().add("lc-segment");
        nextWeekBtn.setMinWidth(Region.USE_PREF_SIZE);
        nextWeekBtn.setOnAction(e -> shiftWeek(1));

        HBox navSeg = new HBox(2, prevWeekBtn, todayWeekBtn, nextWeekBtn);
        navSeg.getStyleClass().add("lc-segment-group");
        navSeg.setMinWidth(Region.USE_PREF_SIZE);

        weekLabel.setId("calendarWeekLabel");
        weekLabel.getStyleClass().addAll("section-heading", "calendar-week-title");
        weekLabel.setMinWidth(0);
        weekLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
        weekLabel.setText(getWeekRangeLabel());

        HBox bar = new HBox(10, navSeg, weekLabel);
        bar.getStyleClass().addAll("lc-subbar", "calendar-subbar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    public void setHeaderVisible(boolean visible) {
        weekHeaderBar.setVisible(visible);
        weekHeaderBar.setManaged(visible);
    }

    public void setCompactWorkspaceMode(boolean compact) {
        weekGridView.setCompactWorkspaceMode(compact);
    }

    private ScrollPane buildInspector() {
        clusterHeaderLabel.getStyleClass().add("caution-label");
        clusterHeaderLabel.setVisible(false);
        clusterHeaderLabel.setManaged(false);

        clusterEventsList.getStyleClass().add("cluster-events-list");
        clusterEventsList.setPrefHeight(135);
        clusterEventsList.setVisible(false);
        clusterEventsList.setManaged(false);
        clusterEventsList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CalendarEvent item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(TimeDisplayFormat.formatRange(item.getStartTime(), item.getEndTime(), use24HourFormat)
                            + "  " + item.getTitle());
                }
            }
        });
        clusterEventsList.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (updatingClusterList || newVal == null) {
                return;
            }
            selectedEvent = newVal;
            weekGridView.setSelectedEvent(newVal);
            updateSelectedPanel();
        });
        clusterEventsList.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                CalendarEvent chosen = clusterEventsList.getSelectionModel().getSelectedItem();
                if (chosen != null) {
                    Platform.runLater(() -> handleEditEventOrRule(chosen));
                }
            }
        });

        selectedTitleLabel.getStyleClass().add("section-heading");
        selectedTitleLabel.setWrapText(true);
        selectedTimeLabel.setWrapText(true);
        selectedMetaLabel.getStyleClass().add("dim-label");
        selectedMetaLabel.setWrapText(true);

        selectedNotesArea.setId("selectedNotesArea");
        selectedNotesArea.getStyleClass().add("event-notes-viewer");
        selectedNotesArea.setEditable(false);
        selectedNotesArea.setWrapText(true);
        selectedNotesArea.setPrefRowCount(5);
        selectedNotesArea.setPromptText("No description — double-click to edit");
        selectedNotesArea.setDisable(true);
        selectedNotesArea.setOnMouseClicked(ev -> {
            if (ev.getButton() == MouseButton.PRIMARY
                    && ev.getClickCount() == 2
                    && !editingSelectedNotes
                    && isSelectedEventNotesEditable()) {
                enterSelectedNotesEditMode();
                ev.consume();
            }
        });
        selectedNotesArea.addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
            if (!editingSelectedNotes) {
                return;
            }
            if (ev.getCode() == KeyCode.S && ev.isControlDown()) {
                ev.consume();
                commitSelectedNotesEdit();
            } else if (ev.getCode() == KeyCode.ESCAPE) {
                ev.consume();
                cancelSelectedNotesEdit();
            }
        });

        Button saveNotesBtn = new Button("Save");
        saveNotesBtn.setId("saveNotesBtn");
        saveNotesBtn.getStyleClass().add("lc-btn-primary");
        saveNotesBtn.setOnAction(e -> commitSelectedNotesEdit());
        Button cancelNotesBtn = new Button("Cancel");
        cancelNotesBtn.setId("cancelNotesBtn");
        cancelNotesBtn.setOnAction(e -> cancelSelectedNotesEdit());
        selectedNotesEditBar.setId("selectedNotesEditBar");
        selectedNotesEditBar.getChildren().setAll(saveNotesBtn, cancelNotesBtn);
        selectedNotesEditBar.setVisible(false);
        selectedNotesEditBar.setManaged(false);

        editEventButton.setDisable(true);
        editEventButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(editEventButton, Priority.ALWAYS);
        editEventButton.setOnAction(e -> {
            if (selectedEvent != null) {
                handleEditEventOrRule(selectedEvent);
            }
        });
        deleteEventButton.setDisable(true);
        deleteEventButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(deleteEventButton, Priority.ALWAYS);
        deleteEventButton.setOnAction(e -> handleDeleteSelectedEvent());
        HBox selectedActions = new HBox(6, editEventButton, deleteEventButton);

        focusSelectedEventBtn.setId("focusSelectedEventBtn");
        focusSelectedEventBtn.setDisable(true);
        focusSelectedEventBtn.setMaxWidth(Double.MAX_VALUE);
        focusSelectedEventBtn.setOnAction(e -> {
            if (selectedEvent != null) {
                focusTimerPanel.startForEvent(selectedEvent);
            }
        });

        Label selectedSectionHeader = new Label("SELECTED EVENT");
        selectedSectionHeader.getStyleClass().add("inspector-section-title");

        VBox selectedBox = new VBox(
                6,
                selectedSectionHeader,
                clusterHeaderLabel,
                clusterEventsList,
                selectedTitleLabel,
                selectedTimeLabel,
                selectedMetaLabel,
                selectedNotesArea,
                selectedNotesEditBar,
                selectedActions,
                focusSelectedEventBtn
        );
        selectedBox.setPadding(new Insets(10, 12, 10, 12));

        calendarsList.setPrefHeight(140);
        calendarsList.setCellFactory(list -> new ListCell<>() {
            private final CheckBox visibleCheck = new CheckBox();
            private final Region swatch = new Region();
            private final Label nameLabel = new Label();
            private final HBox row = new HBox(8, visibleCheck, swatch, nameLabel);
            private CalendarLayer boundLayer;

            {
                swatch.getStyleClass().add("calendar-color-dot");
                row.setAlignment(Pos.CENTER_LEFT);
                visibleCheck.setOnAction(e -> {
                    if (updatingCalendarsList || boundLayer == null) {
                        return;
                    }
                    long layerId = boundLayer.getId();
                    boolean nextVisible = visibleCheck.isSelected();
                    runCalendarMutation(null, () -> service.setCalendarVisible(layerId, nextVisible));
                });
            }

            @Override
            protected void updateItem(CalendarLayer item, boolean empty) {
                super.updateItem(item, empty);
                boundLayer = item;
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    boolean prevUpdating = updatingCalendarsList;
                    updatingCalendarsList = true;
                    try {
                        visibleCheck.setSelected(item.isVisible());
                    } finally {
                        updatingCalendarsList = prevUpdating;
                    }
                    swatch.setStyle("-fx-background-color: " + item.getColor().getSwatchHex() + ";");
                    nameLabel.setText(item.getName());
                    setGraphic(row);
                    setText(null);
                }
            }
        });
        calendarsList.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) ->
                updateCalendarActionButtons());

        addCalendarBtn.setOnAction(e -> handleCreateCalendarLayer());
        editCalendarBtn.setOnAction(e -> handleEditCalendarLayer());
        onlyCalendarBtn.setOnAction(e -> handleIsolateSelectedCalendar());
        allCalendarsBtn.setOnAction(e -> runCalendarMutation("Showing all calendars.", () -> service.setAllCalendarsVisible(true)));
        deleteCalendarBtn.setOnAction(e -> handleDeleteCalendarLayer());

        addCalendarBtn.setMaxWidth(Double.MAX_VALUE);
        editCalendarBtn.setMaxWidth(Double.MAX_VALUE);
        onlyCalendarBtn.setMaxWidth(Double.MAX_VALUE);
        allCalendarsBtn.setMaxWidth(Double.MAX_VALUE);
        deleteCalendarBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(addCalendarBtn, Priority.ALWAYS);
        HBox.setHgrow(editCalendarBtn, Priority.ALWAYS);
        HBox.setHgrow(onlyCalendarBtn, Priority.ALWAYS);
        HBox.setHgrow(allCalendarsBtn, Priority.ALWAYS);
        HBox.setHgrow(deleteCalendarBtn, Priority.ALWAYS);

        HBox calRowTop = new HBox(6, addCalendarBtn, editCalendarBtn, deleteCalendarBtn);
        HBox calRowBottom = new HBox(6, onlyCalendarBtn, allCalendarsBtn);
        Label calendarsSectionHeader = new Label("CALENDARS");
        calendarsSectionHeader.getStyleClass().add("inspector-section-title");
        VBox calendarsBox = new VBox(6, calendarsSectionHeader, calendarsList, calRowTop, calRowBottom);
        calendarsBox.setPadding(new Insets(10, 12, 12, 12));

        focusTimerPanel.setOnStatusChanged(this::publishStatus);

        VBox sections = new VBox(0, selectedBox, new Separator(), focusTimerPanel, new Separator(), calendarsBox);
        sections.setFillWidth(true);
        VBox.setVgrow(sections, Priority.ALWAYS);

        ScrollPane scroll = new ScrollPane(sections);
        scroll.setId("inspectorPane");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefWidth(265);
        scroll.setMinWidth(220);
        scroll.getStyleClass().add("lc-sidebar");
        updateCalendarActionButtons();
        return scroll;
    }

    public void setOnStatusChanged(Consumer<String> listener) {
        this.onStatusChanged = listener;
    }

    public void setOnDataChanged(Runnable listener) {
        this.onDataChanged = listener;
    }

    public void setActiveTheme(UiTheme theme) {
        this.activeTheme = theme;
    }

    public void openNewEventDialogDefault() {
        LocalDate date = LocalDate.now();
        if (date.isBefore(currentWeekStart) || date.isAfter(currentWeekStart.plusDays(6))) {
            date = currentWeekStart;
        }
        openNewEventDialog(date, LocalTime.of(9, 0), LocalTime.of(10, 0));
    }

    public void openNewEventDialog(LocalDate date, LocalTime start, LocalTime end) {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        eventDialogOpen = true;
        try {
            long defaultCalId = resolvePreferredCalendarId();
            Optional<EventDialog.EventDialogResult> created = EventDialog.showUnifiedEventDialog(
                    getScene().getWindow(),
                    activeTheme,
                    null,
                    date,
                    start,
                    end,
                    currentCalendars,
                    defaultCalId
            );
            if (created.isPresent()) {
                EventDialog.EventDialogResult result = created.get();
                if (result.isRecurring()) {
                    RecurringRule draftRule = result.getRecurringRule();
                    runAsyncWeekMutation(() -> {
                        RecurringRule savedRule = service.saveRecurringRule(draftRule);
                        ensureCalendarVisibleOnIo(savedRule.getCalendarId());
                        return new MutationOutcome(null, false,
                                "Added weekly event: " + savedRule.getTitle() + " (" + formatDays(savedRule) + ")");
                    });
                } else {
                    CalendarEvent draftEvent = result.getEvent();
                    runAsyncWeekMutation(() -> {
                        CalendarEvent saved = service.saveManualEvent(draftEvent);
                        ensureCalendarVisibleOnIo(saved.getCalendarId());
                        return new MutationOutcome(saved, true,
                                "Added event: " + saved.getTitle() + " ("
                                        + TimeDisplayFormat.formatRange(saved.getStartTime(), saved.getEndTime(), use24HourFormat)
                                        + ")");
                    });
                }
            }
        } finally {
            eventDialogOpen = false;
        }
    }

    private void handleEditEventOrRule(CalendarEvent event) {
        if (disposed || event == null || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        if (event.getSource() == EventSource.RECURRING) {
            RecurringRule matchingRule = findRuleForOccurrence(event);
            if (matchingRule != null) {
                openEditRuleDialog(matchingRule);
                return;
            }
        }
        if (event.getId() <= 0) {
            return;
        }
        eventDialogOpen = true;
        try {
            Optional<EventDialog.EventDialogResult> updated = EventDialog.showUnifiedEventDialog(
                    getScene().getWindow(),
                    activeTheme,
                    event,
                    event.getStartTime().toLocalDate(),
                    event.getStartTime().toLocalTime(),
                    event.getEndTime().toLocalTime(),
                    currentCalendars,
                    event.getCalendarId()
            );
            if (updated.isPresent() && !updated.get().isRecurring()) {
                CalendarEvent saved = updated.get().getEvent();
                LocalDate activeWeek = currentWeekStart;
                boolean inDisplayedWeek = saved.getEndTime().isAfter(activeWeek.atStartOfDay())
                        && saved.getStartTime().isBefore(activeWeek.plusDays(7).atStartOfDay());
                runAsyncWeekMutation(() -> {
                    service.updateEvent(saved);
                    ensureCalendarVisibleOnIo(saved.getCalendarId());
                    return new MutationOutcome(
                            inDisplayedWeek ? saved : null,
                            true,
                            "Updated event: " + saved.getTitle()
                    );
                });
            }
        } finally {
            eventDialogOpen = false;
        }
    }

    private void handleDeleteSelectedEvent() {
        if (selectedEvent == null) {
            return;
        }
        if (selectedEvent.getSource() == EventSource.RECURRING) {
            RecurringRule matchingRule = findRuleForOccurrence(selectedEvent);
            if (matchingRule != null) {
                long ruleId = matchingRule.getId();
                String ruleTitle = matchingRule.getTitle();
                runAsyncWeekMutation(() -> {
                    service.deleteRecurringRule(ruleId);
                    return new MutationOutcome(null, true, "Deleted weekly event: " + ruleTitle);
                });
            }
            return;
        }
        if (selectedEvent.getId() > 0) {
            long eventId = selectedEvent.getId();
            String title = selectedEvent.getTitle();
            runAsyncWeekMutation(() -> {
                service.deleteEvent(eventId);
                return new MutationOutcome(null, true, "Deleted event: " + title);
            });
        }
    }

    private void openEditRuleDialog(RecurringRule rule) {
        if (disposed || rule == null || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        eventDialogOpen = true;
        try {
            Optional<RecurringRule> updated = EventDialog.showRecurringRuleDialog(
                    getScene().getWindow(), activeTheme, rule, currentCalendars
            );
            if (updated.isPresent()) {
                RecurringRule saved = updated.get();
                runAsyncWeekMutation(() -> {
                    service.updateRecurringRule(saved);
                    ensureCalendarVisibleOnIo(saved.getCalendarId());
                    return new MutationOutcome(null, true, "Updated weekly event: " + saved.getTitle());
                });
            }
        } finally {
            eventDialogOpen = false;
        }
    }

    private void handleDragUpdateEvent(CalendarEvent updated) {
        if (disposed || updated == null) {
            return;
        }
        this.selectedEvent = updated;
        updateSelectedPanel();
        publishStatus("Moved " + updated.getTitle() + " to "
                + TimeDisplayFormat.formatRange(updated.getStartTime(), updated.getEndTime(), use24HourFormat));
        service.updateEventAsync(updated).whenComplete((v, err) -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            if (err != null) {
                publishStatus("Failed to move event: " + err.getMessage());
            }
            refreshView();
        }));
    }

    private void ensureCalendarVisibleOnIo(long calendarId) {
        for (CalendarLayer layer : service.findAllCalendars()) {
            if (layer.getId() == calendarId && !layer.isVisible()) {
                service.setCalendarVisible(calendarId, true);
                return;
            }
        }
    }

    private void runAsyncWeekMutation(Callable<MutationOutcome> mutation) {
        if (disposed) {
            return;
        }
        LocalDate targetWeek = currentWeekStart;
        long seq = refreshSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed) {
                return;
            }
            try {
                MutationOutcome outcome = mutation.call();
                List<CalendarLayer> calendars = service.findAllCalendars();
                List<RecurringRule> rules = service.findAllRecurringRules();
                List<CalendarEvent> events = service.getVisibleEventsForWeek(targetWeek, calendars, rules);
                Map<Long, EventColor> colorMap = new HashMap<>();
                Map<Long, String> nameMap = new HashMap<>();
                for (CalendarLayer layer : calendars) {
                    colorMap.put(layer.getId(), layer.getColor());
                    nameMap.put(layer.getId(), layer.getName());
                }
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    if (outcome != null && outcome.updateSelection) {
                        this.selectedEvent = outcome.nextSelected;
                    }
                    if (refreshSeq.get() == seq && targetWeek.equals(currentWeekStart)) {
                        applyLoadedWeekData(targetWeek, calendars, rules, events, colorMap, nameMap);
                    } else {
                        refreshView();
                    }
                    if (outcome != null && outcome.statusMessage != null) {
                        publishStatus(outcome.statusMessage);
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (!disposed) {
                        publishStatus("Error: " + ex.getMessage());
                        refreshView();
                    }
                });
            }
        });
    }

    private RecurringRule findRuleForOccurrence(CalendarEvent occurrence) {
        String uid = occurrence.getUid();
        if (uid != null && uid.startsWith("rule-")) {
            int secondDash = uid.indexOf('-', 5);
            if (secondDash > 5) {
                try {
                    long ruleId = Long.parseLong(uid.substring(5, secondDash));
                    for (RecurringRule rule : cachedRules) {
                        if (rule.getId() == ruleId) {
                            return rule;
                        }
                    }
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    public boolean isInspectorVisible() {
        return inspectorVisible;
    }

    public void setInspectorVisible(boolean visible) {
        if (this.inspectorVisible == visible) {
            return;
        }
        this.inspectorVisible = visible;
        inspectorRevealFade.stop();
        inspectorScroll.setOpacity(1.0);
        setRight(visible ? inspectorScroll : null);
        if (visible && !disposed) {
            inspectorScroll.setOpacity(0.0);
            inspectorRevealFade.setNode(inspectorScroll);
            inspectorRevealFade.setFromValue(0.0);
            inspectorRevealFade.setToValue(1.0);
            inspectorRevealFade.setInterpolator(Interpolator.EASE_OUT);
            inspectorRevealFade.setOnFinished(e -> inspectorScroll.setOpacity(1.0));
            inspectorRevealFade.playFromStart();
        }
        if (onInspectorVisibilityChanged != null) {
            onInspectorVisibilityChanged.accept(visible);
        }
    }

    public void toggleInspector() {
        setInspectorVisible(!inspectorVisible);
    }

    public void setOnInspectorVisibilityChanged(Consumer<Boolean> listener) {
        this.onInspectorVisibilityChanged = listener;
    }

    public void setExternalSidePanelActive(boolean active) {
        this.externalSidePanelActive = active;
        if (!active) {
            hideClusterContextMenu();
        }
    }

    public void submitSentence(String text, ParserMode mode, Consumer<Boolean> onFinished) {
        if (text == null || text.isBlank()) {
            publishStatus("Enter a schedule sentence first.");
            if (onFinished != null) {
                onFinished.accept(false);
            }
            return;
        }

        LocalDate refDate = LocalDate.now();
        if (refDate.isBefore(currentWeekStart) || refDate.isAfter(currentWeekStart.plusDays(6))) {
            refDate = currentWeekStart;
        }
        LocalDate effectiveRef = refDate;
        long targetCalendarId = resolvePreferredCalendarId();
        publishStatus("Parsing schedule request...");

        Task<ApplySentenceResult> task = new Task<>() {
            @Override
            protected ApplySentenceResult call() {
                return service.applySentence(text, effectiveRef, mode, targetCalendarId);
            }
        };

        task.setOnSucceeded(ev -> {
            if (disposed) {
                return;
            }
            ApplySentenceResult res = task.getValue();
            ensureCalendarVisibleIfHidden(targetCalendarId);
            refreshView();
            publishStatus(formatApplySummary(res));
            if (onFinished != null) {
                onFinished.accept(true);
            }
        });

        task.setOnFailed(ev -> {
            if (disposed) {
                return;
            }
            Throwable err = task.getException();
            if (err != null) {
                publishStatus("Error: " + err.getMessage());
            } else {
                publishStatus("Failed to parse sentence.");
            }
            if (onFinished != null) {
                onFinished.accept(false);
            }
        });

        CalendarService.backgroundExecutor().execute(task);
    }

    public void importIcsFile() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        File file;
        Optional<CalendarLayer> target;
        eventDialogOpen = true;
        try {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Import .ics Calendar");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("iCalendar files (*.ics)", "*.ics"));
            file = chooser.showOpenDialog(getScene().getWindow());
            if (file == null) {
                return;
            }
            target = chooseTargetCalendarForImport("Import .ics into Calendar");
            if (target.isEmpty()) {
                return;
            }
        } finally {
            eventDialogOpen = false;
        }
        long targetId = target.get().getId();
        String targetName = target.get().getName();
        publishStatus("Importing " + file.getName() + " into " + targetName + "...");
        Task<IcsImportSummary> task = new Task<>() {
            @Override
            protected IcsImportSummary call() throws Exception {
                return service.importIcsFile(file.toPath(), targetId);
            }
        };
        task.setOnSucceeded(ev -> {
            if (disposed) {
                return;
            }
            ensureCalendarVisibleIfHidden(targetId);
            refreshView();
            publishStatus(formatImportSummary(task.getValue(), targetName));
        });
        task.setOnFailed(ev -> {
            if (disposed) {
                return;
            }
            Throwable err = task.getException();
            if (err != null) {
                publishStatus("Import failed: " + err.getMessage());
            } else {
                publishStatus("Import failed.");
            }
        });
        CalendarService.backgroundExecutor().execute(task);
    }

    public void pasteIcsText() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        Optional<String> pasted;
        Optional<CalendarLayer> target;
        eventDialogOpen = true;
        try {
            Dialog<String> dialog = new Dialog<>();
            dialog.initOwner(getScene().getWindow());
            dialog.setTitle("Paste .ics Text");
            dialog.setHeaderText("Paste raw iCalendar (.ics) content below:");
            WindowsTitleBar.styleDialog(dialog, activeTheme);

            TextArea area = new TextArea();
            area.setPrefRowCount(14);
            area.setPrefColumnCount(56);
            dialog.getDialogPane().setContent(area);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.setResultConverter(btn -> {
                if (btn == ButtonType.OK) {
                    return area.getText();
                }
                return null;
            });

            pasted = dialog.showAndWait();
            if (pasted.isEmpty()) {
                return;
            }
            target = chooseTargetCalendarForImport("Import .ics into Calendar");
            if (target.isEmpty()) {
                return;
            }
        } finally {
            eventDialogOpen = false;
        }
        long targetId = target.get().getId();
        String targetName = target.get().getName();
        String rawText = pasted.get();
        publishStatus("Importing pasted .ics into " + targetName + "...");
        Task<IcsImportSummary> task = new Task<>() {
            @Override
            protected IcsImportSummary call() {
                return service.importIcsText(rawText, targetId);
            }
        };
        task.setOnSucceeded(ev -> {
            if (disposed) {
                return;
            }
            ensureCalendarVisibleIfHidden(targetId);
            refreshView();
            publishStatus(formatImportSummary(task.getValue(), targetName));
        });
        task.setOnFailed(ev -> {
            if (disposed) {
                return;
            }
            Throwable err = task.getException();
            if (err != null && err.getMessage() != null && !err.getMessage().isBlank()) {
                publishStatus("Import failed: " + err.getMessage());
            } else {
                publishStatus("Import failed.");
            }
        });
        CalendarService.backgroundExecutor().execute(task);
    }

    public void exportIcsFile() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        File file;
        eventDialogOpen = true;
        try {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Export Calendar to .ics");
            chooser.setInitialFileName("calendar-organizer.ics");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("iCalendar files (*.ics)", "*.ics"));
            file = chooser.showSaveDialog(getScene().getWindow());
            if (file == null) {
                return;
            }
        } finally {
            eventDialogOpen = false;
        }
        publishStatus("Exporting .ics...");
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                service.exportIcsFile(file.toPath());
                return null;
            }
        };
        task.setOnSucceeded(ev -> {
            if (!disposed) {
                publishStatus("Exported calendar to " + file.getAbsolutePath());
            }
        });
        task.setOnFailed(ev -> {
            if (disposed) {
                return;
            }
            Throwable err = task.getException();
            if (err != null) {
                publishStatus("Export failed: " + err.getMessage());
            } else {
                publishStatus("Export failed.");
            }
        });
        CalendarService.backgroundExecutor().execute(task);
    }

    public void shiftWeek(int deltaWeeks) {
        currentWeekStart = currentWeekStart.plusWeeks(deltaWeeks);
        weekLabel.setText(getWeekRangeLabel());
        refreshView(false);
    }

    public void goToday() {
        currentWeekStart = service.weekStartOf(LocalDate.now());
        weekLabel.setText(getWeekRangeLabel());
        refreshView(false);
    }

    public LocalDate getCurrentWeekStart() {
        return currentWeekStart;
    }

    public String getWeekRangeLabel() {
        LocalDate weekEnd = currentWeekStart.plusDays(6);
        return currentWeekStart.format(WEEK_RANGE_FMT) + " – " + weekEnd.format(WEEK_RANGE_FMT) + ", " + weekEnd.getYear();
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public void refreshView() {
        refreshView(true);
    }

    private void refreshView(boolean notifyDataChanged) {
        if (disposed) {
            return;
        }
        LocalDate targetWeek = currentWeekStart;
        long seq = refreshSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || refreshSeq.get() != seq) {
                return;
            }
            try {
                if (notifyDataChanged) {
                    service.invalidateCache();
                }
                List<CalendarLayer> calendars = service.findAllCalendars();
                List<RecurringRule> rules = service.findAllRecurringRules();
                List<CalendarEvent> events = service.getVisibleEventsForWeek(targetWeek, calendars, rules);
                Map<Long, EventColor> colorMap = new HashMap<>();
                Map<Long, String> nameMap = new HashMap<>();
                for (CalendarLayer layer : calendars) {
                    colorMap.put(layer.getId(), layer.getColor());
                    nameMap.put(layer.getId(), layer.getName());
                }
                Platform.runLater(() -> {
                    if (disposed || refreshSeq.get() != seq) {
                        return;
                    }
                    applyLoadedWeekData(targetWeek, calendars, rules, events, colorMap, nameMap, notifyDataChanged);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (!disposed && refreshSeq.get() == seq) {
                        String msg = ex.getMessage();
                        publishStatus("Could not load calendar" + (msg != null && !msg.isBlank() ? ": " + msg : "."));
                    }
                });
            }
        });
    }

    private void applyLoadedWeekData(LocalDate targetWeek,
                                     List<CalendarLayer> calendars,
                                     List<RecurringRule> rules,
                                     List<CalendarEvent> events,
                                     Map<Long, EventColor> colorMap,
                                     Map<Long, String> nameMap) {
        applyLoadedWeekData(targetWeek, calendars, rules, events, colorMap, nameMap, true);
    }

    private void applyLoadedWeekData(LocalDate targetWeek,
                                     List<CalendarLayer> calendars,
                                     List<RecurringRule> rules,
                                     List<CalendarEvent> events,
                                     Map<Long, EventColor> colorMap,
                                     Map<Long, String> nameMap,
                                     boolean notifyDataChanged) {
        this.currentCalendars = calendars;
        this.cachedRules = rules;
        this.calendarColorMap = colorMap;
        this.calendarNameMap = nameMap;
        weekLabel.setText(getWeekRangeLabel());
        syncCalendarsList(calendars);

        reconcileSelectedCluster(events);
        weekGridView.setWeekData(targetWeek, events, selectedEvent, colorMap);

        updateSelectedPanel();
        if (notifyDataChanged && onDataChanged != null) {
            onDataChanged.run();
        }
    }

    private void syncCalendarsList(List<CalendarLayer> calendars) {
        if (calendarsListMatches(calendars)) {
            return;
        }
        CalendarLayer previouslySelected = calendarsList.getSelectionModel().getSelectedItem();
        long prevId = -1L;
        if (previouslySelected != null) {
            prevId = previouslySelected.getId();
        }
        updatingCalendarsList = true;
        try {
            calendarsList.getItems().setAll(calendars);
            CalendarLayer match = null;
            for (CalendarLayer layer : calendars) {
                if (layer.getId() == prevId) {
                    match = layer;
                    break;
                }
            }
            if (match != null) {
                calendarsList.getSelectionModel().select(match);
            } else if (!calendars.isEmpty()) {
                calendarsList.getSelectionModel().selectFirst();
            }
        } finally {
            updatingCalendarsList = false;
        }
        updateCalendarActionButtons();
    }

    private boolean calendarsListMatches(List<CalendarLayer> calendars) {
        List<CalendarLayer> current = calendarsList.getItems();
        if (current.size() != calendars.size()) {
            return false;
        }
        for (int i = 0; i < current.size(); i++) {
            CalendarLayer a = current.get(i);
            CalendarLayer b = calendars.get(i);
            if (a.getId() != b.getId()
                    || a.isVisible() != b.isVisible()
                    || a.getColor() != b.getColor()
                    || !Objects.equals(a.getName(), b.getName())) {
                return false;
            }
        }
        return true;
    }

    private void updateCalendarActionButtons() {
        CalendarLayer sel = calendarsList.getSelectionModel().getSelectedItem();
        boolean hasSel = sel != null;
        boolean multiple = currentCalendars.size() > 1;
        editCalendarBtn.setDisable(!hasSel);
        onlyCalendarBtn.setDisable(!hasSel || !multiple);
        allCalendarsBtn.setDisable(!multiple);
        deleteCalendarBtn.setDisable(!hasSel || !multiple);
    }

    private long resolvePreferredCalendarId() {
        CalendarLayer selected = calendarsList.getSelectionModel().getSelectedItem();
        if (selected != null && selected.isVisible()) {
            return selected.getId();
        }
        for (CalendarLayer layer : currentCalendars) {
            if (layer.isVisible()) {
                return layer.getId();
            }
        }
        if (selected != null) {
            return selected.getId();
        }
        if (!currentCalendars.isEmpty()) {
            return currentCalendars.get(0).getId();
        }
        return 1L;
    }

    private void ensureCalendarVisibleIfHidden(long calendarId) {
        if (disposed) {
            return;
        }
        for (CalendarLayer layer : currentCalendars) {
            if (layer.getId() == calendarId && !layer.isVisible()) {
                AppExecutors.ioExecutor().execute(() -> {
                    if (disposed) {
                        return;
                    }
                    try {
                        service.setCalendarVisible(calendarId, true);
                        Platform.runLater(() -> {
                            if (!disposed) {
                                refreshView();
                            }
                        });
                    } catch (Exception ex) {
                        Platform.runLater(() -> {
                            if (!disposed) {
                                publishStatus("Error: " + ex.getMessage());
                            }
                        });
                    }
                });
                return;
            }
        }
    }

    private Optional<CalendarLayer> chooseTargetCalendarForImport(String headerTitle) {
        if (currentCalendars.isEmpty()) {
            return Optional.of(new CalendarLayer(1L, "General", EventColor.BLUE, true));
        }
        if (currentCalendars.size() == 1) {
            return Optional.of(currentCalendars.get(0));
        }
        long preferredId = resolvePreferredCalendarId();
        CalendarLayer defaultChoice = currentCalendars.get(0);
        for (CalendarLayer layer : currentCalendars) {
            if (layer.getId() == preferredId) {
                defaultChoice = layer;
                break;
            }
        }
        ChoiceDialog<CalendarLayer> dialog = new ChoiceDialog<>(defaultChoice, currentCalendars);
        dialog.initOwner(getScene().getWindow());
        dialog.setTitle(headerTitle);
        dialog.setHeaderText("Select the target calendar layer");
        dialog.setContentText("Calendar:");
        WindowsTitleBar.styleDialog(dialog, activeTheme);
        return dialog.showAndWait();
    }

    private void handleCreateCalendarLayer() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        Optional<CalendarLayer> created;
        eventDialogOpen = true;
        try {
            created = EventDialog.showCalendarLayerDialog(
                    getScene().getWindow(), activeTheme, null
            );
        } finally {
            eventDialogOpen = false;
        }
        if (created.isEmpty()) {
            return;
        }
        CalendarLayer draft = created.get();
        runCalendarMutation("Created calendar: " + draft.getName(), () ->
                service.createCalendar(draft.getName(), draft.getColor()));
    }

    private void handleEditCalendarLayer() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        CalendarLayer selected = calendarsList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        Optional<CalendarLayer> updated;
        eventDialogOpen = true;
        try {
            updated = EventDialog.showCalendarLayerDialog(
                    getScene().getWindow(), activeTheme, selected
            );
        } finally {
            eventDialogOpen = false;
        }
        if (updated.isEmpty()) {
            return;
        }
        CalendarLayer modified = updated.get();
        runCalendarMutation("Updated calendar: " + modified.getName(), () ->
                service.updateCalendar(modified));
    }

    private void handleIsolateSelectedCalendar() {
        CalendarLayer selected = calendarsList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        runCalendarMutation("Viewing only: " + selected.getName(), () ->
                service.setOnlyCalendarVisible(selected.getId()));
    }

    private void handleDeleteCalendarLayer() {
        if (disposed || eventDialogOpen || MainWindow.isModalDialogShowing()) {
            return;
        }
        CalendarLayer selected = calendarsList.getSelectionModel().getSelectedItem();
        if (selected == null || currentCalendars.size() <= 1) {
            return;
        }
        CalendarLayer fallback = null;
        for (CalendarLayer candidate : currentCalendars) {
            if (candidate.getId() != selected.getId()) {
                fallback = candidate;
                break;
            }
        }
        if (fallback == null) {
            return;
        }
        Optional<ButtonType> choice;
        eventDialogOpen = true;
        try {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.initOwner(getScene().getWindow());
            confirm.setTitle("Delete Calendar");
            confirm.setHeaderText("Delete calendar \"" + selected.getName() + "\"?");
            confirm.setContentText("Existing events in this calendar will move to \"" + fallback.getName() + "\".");
            WindowsTitleBar.styleDialog(confirm, activeTheme);
            choice = confirm.showAndWait();
        } finally {
            eventDialogOpen = false;
        }
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }
        long deleteId = selected.getId();
        long fallbackId = fallback.getId();
        String msg = "Deleted calendar \"" + selected.getName() + "\" (events moved to " + fallback.getName() + ").";
        runCalendarMutation(msg, () -> service.deleteCalendar(deleteId, fallbackId));
    }

    private void runCalendarMutation(String successStatus, Runnable action) {
        if (disposed) {
            return;
        }
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed) {
                return;
            }
            try {
                action.run();
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    refreshView();
                    if (successStatus != null && !successStatus.isBlank()) {
                        publishStatus(successStatus);
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (!disposed) {
                        publishStatus(ex.getMessage());
                    }
                });
            }
        });
    }

    void selectEvent(CalendarEvent event) {
        onEventClicked(event);
    }

    private void onEventClicked(CalendarEvent event) {
        clearClusterSelection();
        selectedEvent = event;
        weekGridView.setSelectedEvent(event);
        updateSelectedPanel();
        inspectorScroll.setVvalue(0.0);
    }

    private void onEventGroupClicked(List<CalendarEvent> group) {
        onEventGroupClicked(group, null);
    }

    void onEventGroupClicked(List<CalendarEvent> group, Node anchor) {
        if (group == null || group.isEmpty()) {
            return;
        }
        this.selectedClusterEvents = new ArrayList<>(group);
        CalendarEvent active = null;
        if (selectedEvent != null) {
            for (CalendarEvent candidate : selectedClusterEvents) {
                if (isSameOccurrence(selectedEvent, candidate)) {
                    active = candidate;
                    break;
                }
            }
        }
        if (active == null) {
            active = selectedClusterEvents.get(0);
        }
        this.selectedEvent = active;
        syncClusterListUi();
        weekGridView.setSelectedEvent(active);
        updateSelectedPanel();
        if (!externalSidePanelActive) {
            if (!inspectorVisible) {
                setInspectorVisible(true);
            }
            inspectorScroll.setVvalue(0.0);
        } else {
            showClusterContextMenu(active, anchor);
        }
    }

    private void showClusterContextMenu(CalendarEvent active, Node anchor) {
        hideClusterContextMenu();
        if (selectedClusterEvents.isEmpty()) {
            return;
        }
        ContextMenu menu = new ContextMenu();
        for (CalendarEvent item : selectedClusterEvents) {
            String prefix = isSameOccurrence(item, active) ? "✓ " : "";
            String label = prefix
                    + TimeDisplayFormat.formatRange(item.getStartTime(), item.getEndTime(), use24HourFormat)
                    + "  " + item.getTitle();
            MenuItem entry = new MenuItem(label);
            entry.setOnAction(e -> {
                selectedEvent = item;
                weekGridView.setSelectedEvent(item);
                syncClusterListUi();
                updateSelectedPanel();
            });
            menu.getItems().add(entry);
        }
        menu.getItems().add(new SeparatorMenuItem());

        boolean canEditOrDelete = active != null
                && (active.getId() > 0
                || (active.getSource() == EventSource.RECURRING && findRuleForOccurrence(active) != null));
        MenuItem editItem = new MenuItem("Edit Selected...");
        editItem.setDisable(!canEditOrDelete);
        editItem.setOnAction(e -> {
            if (selectedEvent != null) {
                Platform.runLater(() -> handleEditEventOrRule(selectedEvent));
            }
        });

        MenuItem deleteItem = new MenuItem("Delete Selected");
        deleteItem.setDisable(!canEditOrDelete);
        deleteItem.setOnAction(e -> handleDeleteSelectedEvent());

        menu.getItems().addAll(editItem, deleteItem);
        this.clusterContextMenu = menu;
        if (anchor != null
                && anchor.getScene() != null
                && anchor.getScene().getWindow() != null
                && anchor.getScene().getWindow().isShowing()) {
            menu.show(anchor, Side.BOTTOM, 0, 4);
        }
    }

    private void hideClusterContextMenu() {
        if (clusterContextMenu != null) {
            clusterContextMenu.hide();
            clusterContextMenu = null;
        }
    }

    ContextMenu getClusterContextMenu() {
        return clusterContextMenu;
    }

    public FocusTimerPanel getFocusTimerPanel() {
        return focusTimerPanel;
    }

    public void shutdown() {
        disposed = true;
        refreshSeq.incrementAndGet();
        inspectorRevealFade.stop();
        inspectorScroll.setOpacity(1.0);
        focusTimerPanel.shutdown();
        weekGridView.shutdown();
        hideClusterContextMenu();
    }

    public void setUse24HourFormat(boolean use24Hour) {
        if (this.use24HourFormat == use24Hour) {
            return;
        }
        this.use24HourFormat = use24Hour;
        weekGridView.setUse24HourFormat(use24Hour);
        clusterEventsList.refresh();
        updateSelectedPanel();
    }

    public void clearSelection() {
        exitSelectedNotesEditMode();
        hideClusterContextMenu();
        clearClusterSelection();
        selectedEvent = null;
        weekGridView.setSelectedEvent(null);
        updateSelectedPanel();
    }

    private void clearClusterSelection() {
        selectedClusterEvents = List.of();
        syncClusterListUi();
    }

    private void reconcileSelectedCluster(List<CalendarEvent> loadedEvents) {
        if (selectedClusterEvents.isEmpty()) {
            return;
        }
        List<CalendarEvent> refreshed = new ArrayList<>();
        for (CalendarEvent oldItem : selectedClusterEvents) {
            for (CalendarEvent candidate : loadedEvents) {
                if (isSameOccurrence(oldItem, candidate)) {
                    refreshed.add(candidate);
                    break;
                }
            }
        }
        refreshed.sort(Comparator.comparing(CalendarEvent::getStartTime).thenComparing(CalendarEvent::getEndTime));
        selectedClusterEvents = refreshed;

        if (selectedEvent != null) {
            CalendarEvent matchedSelected = null;
            for (CalendarEvent candidate : refreshed) {
                if (isSameOccurrence(selectedEvent, candidate)) {
                    matchedSelected = candidate;
                    break;
                }
            }
            if (matchedSelected != null) {
                selectedEvent = matchedSelected;
            } else if (!refreshed.isEmpty()) {
                selectedEvent = refreshed.get(0);
            } else {
                selectedEvent = null;
            }
        } else if (!refreshed.isEmpty()) {
            selectedEvent = refreshed.get(0);
        }

        if (selectedClusterEvents.size() <= 1) {
            selectedClusterEvents = List.of();
        }
        syncClusterListUi();
    }

    private void syncClusterListUi() {
        boolean showCluster = selectedClusterEvents.size() > 1;
        clusterHeaderLabel.setVisible(showCluster);
        clusterHeaderLabel.setManaged(showCluster);
        clusterEventsList.setVisible(showCluster);
        clusterEventsList.setManaged(showCluster);

        updatingClusterList = true;
        try {
            if (showCluster) {
                clusterHeaderLabel.setText(selectedClusterEvents.size() + " events in this slot");
                clusterEventsList.getItems().setAll(selectedClusterEvents);
                if (selectedEvent != null) {
                    clusterEventsList.getSelectionModel().select(selectedEvent);
                } else {
                    clusterEventsList.getSelectionModel().selectFirst();
                }
            } else {
                clusterHeaderLabel.setText("");
                clusterEventsList.getItems().clear();
            }
        } finally {
            updatingClusterList = false;
        }
    }

    private boolean isSameOccurrence(CalendarEvent a, CalendarEvent b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.getId() > 0 && b.getId() > 0) {
            return a.getId() == b.getId();
        }
        return Objects.equals(a.getUid(), b.getUid()) && Objects.equals(a.getStartTime(), b.getStartTime());
    }

    private void updateSelectedPanel() {
        exitSelectedNotesEditMode();
        if (selectedEvent == null) {
            selectedTitleLabel.setText("None selected");
            selectedTimeLabel.setText("");
            selectedMetaLabel.setText("");
            selectedNotesArea.clear();
            selectedNotesArea.setDisable(true);
            editEventButton.setDisable(true);
            deleteEventButton.setDisable(true);
            focusSelectedEventBtn.setDisable(true);
            return;
        }
        focusSelectedEventBtn.setDisable(false);
        selectedTitleLabel.setText(selectedEvent.getTitle());
        selectedTimeLabel.setText(selectedEvent.getStartTime().toLocalDate() + " "
                + TimeDisplayFormat.formatTime(selectedEvent.getStartTime(), use24HourFormat) + " -> "
                + TimeDisplayFormat.formatTime(selectedEvent.getEndTime(), use24HourFormat));

        String calName = calendarNameMap.getOrDefault(selectedEvent.getCalendarId(), "General");
        selectedNotesArea.setDisable(false);
        String notes = selectedEvent.getNotes();
        if (notes != null && !notes.isBlank()) {
            selectedNotesArea.setText(notes);
        } else {
            selectedNotesArea.clear();
        }

        if (selectedEvent.getSource() == EventSource.RECURRING) {
            RecurringRule matchingRule = findRuleForOccurrence(selectedEvent);
            if (matchingRule != null) {
                selectedMetaLabel.setText(calName + " · Weekly (" + formatDays(matchingRule) + ")");
                editEventButton.setDisable(false);
                deleteEventButton.setDisable(false);
            } else {
                selectedMetaLabel.setText(calName + " · Weekly");
                editEventButton.setDisable(true);
                deleteEventButton.setDisable(true);
            }
        } else {
            selectedMetaLabel.setText(calName + " · " + selectedEvent.getSource().name());
            boolean hasId = selectedEvent.getId() > 0;
            editEventButton.setDisable(!hasId);
            deleteEventButton.setDisable(!hasId);
        }
    }

    private boolean isSelectedEventNotesEditable() {
        if (selectedEvent == null) {
            return false;
        }
        if (selectedEvent.getSource() == EventSource.RECURRING) {
            return findRuleForOccurrence(selectedEvent) != null;
        }
        return selectedEvent.getId() > 0;
    }

    private void enterSelectedNotesEditMode() {
        editingSelectedNotes = true;
        selectedNotesArea.setEditable(true);
        selectedNotesEditBar.setVisible(true);
        selectedNotesEditBar.setManaged(true);
        selectedNotesArea.requestFocus();
        String text = selectedNotesArea.getText();
        int len = 0;
        if (text != null) {
            len = text.length();
        }
        selectedNotesArea.positionCaret(len);
    }

    private void exitSelectedNotesEditMode() {
        editingSelectedNotes = false;
        selectedNotesArea.setEditable(false);
        selectedNotesEditBar.setVisible(false);
        selectedNotesEditBar.setManaged(false);
    }

    private void cancelSelectedNotesEdit() {
        exitSelectedNotesEditMode();
        if (selectedEvent == null) {
            selectedNotesArea.clear();
            return;
        }
        String notes = selectedEvent.getNotes();
        if (notes != null && !notes.isBlank()) {
            selectedNotesArea.setText(notes);
        } else {
            selectedNotesArea.clear();
        }
    }

    private void commitSelectedNotesEdit() {
        if (!editingSelectedNotes || selectedEvent == null || disposed) {
            exitSelectedNotesEditMode();
            return;
        }
        CalendarEvent target = selectedEvent;
        String raw = selectedNotesArea.getText();
        String newNotes;
        if (raw == null) {
            newNotes = "";
        } else {
            newNotes = raw.trim();
        }
        exitSelectedNotesEditMode();
        if (target.getSource() == EventSource.RECURRING) {
            RecurringRule matchingRule = findRuleForOccurrence(target);
            if (matchingRule == null) {
                return;
            }
            RecurringRule updatedRule = new RecurringRule(
                    matchingRule.getId(),
                    matchingRule.getTitle(),
                    matchingRule.getDaysOfWeek(),
                    matchingRule.getStartTime(),
                    matchingRule.getEndTime(),
                    matchingRule.getCategory(),
                    matchingRule.getStartDate(),
                    matchingRule.getEndDate(),
                    matchingRule.getCalendarId(),
                    matchingRule.getColor(),
                    newNotes
            );
            CalendarEvent updatedSelection = new CalendarEvent(
                    target.getId(),
                    target.getUid(),
                    target.getTitle(),
                    target.getStartTime(),
                    target.getEndTime(),
                    target.getCategory(),
                    target.getSource(),
                    newNotes,
                    target.getCalendarId(),
                    target.getColor()
            );
            runAsyncWeekMutation(() -> {
                service.updateRecurringRule(updatedRule);
                return new MutationOutcome(updatedSelection, true, "Description updated");
            });
        } else if (target.getId() > 0) {
            CalendarEvent updatedEvent = new CalendarEvent(
                    target.getId(),
                    target.getUid(),
                    target.getTitle(),
                    target.getStartTime(),
                    target.getEndTime(),
                    target.getCategory(),
                    target.getSource(),
                    newNotes,
                    target.getCalendarId(),
                    target.getColor()
            );
            runAsyncWeekMutation(() -> {
                service.updateEvent(updatedEvent);
                return new MutationOutcome(updatedEvent, true, "Description updated");
            });
        }
    }

    private void publishStatus(String status) {
        this.lastStatus = status;
        if (onStatusChanged != null) {
            onStatusChanged.accept(status);
        }
    }

    private String formatDays(RecurringRule rule) {
        List<DayOfWeek> sorted = new ArrayList<>(rule.getDaysOfWeek());
        sorted.sort(Comparator.comparingInt(DayOfWeek::getValue));
        StringJoiner joiner = new StringJoiner(",");
        for (DayOfWeek day : sorted) {
            joiner.add(day.name().substring(0, 3));
        }
        return joiner.toString();
    }

    private String formatApplySummary(ApplySentenceResult res) {
        StringBuilder sb = new StringBuilder();
        sb.append("Added via ").append(res.getParseResult().getParserUsed()).append(": ");
        sb.append(res.getAddedEvents()).append(" event(s), ");
        sb.append(res.getAddedRules()).append(" weekly event(s)");
        if (!res.getParseResult().getWarnings().isEmpty()) {
            sb.append(" · ").append(String.join("; ", res.getParseResult().getWarnings()));
        }
        return sb.toString();
    }

    private String formatImportSummary(IcsImportSummary summary, String calendarName) {
        String text = "Imported " + summary.getImportedEvents() + " events and "
                + summary.getImportedRules() + " weekly events into " + calendarName + ".";
        if (!summary.getWarnings().isEmpty()) {
            text = text + " Warnings: " + String.join("; ", summary.getWarnings());
        }
        return text;
    }

    private static final class MutationOutcome {
        final CalendarEvent nextSelected;
        final boolean updateSelection;
        final String statusMessage;

        MutationOutcome(CalendarEvent nextSelected, boolean updateSelection, String statusMessage) {
            this.nextSelected = nextSelected;
            this.updateSelection = updateSelection;
            this.statusMessage = statusMessage;
        }
    }
}
