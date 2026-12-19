package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.RecurringRule;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class EventDialog {

    public static final class EventDialogResult {
        private final CalendarEvent event;
        private final RecurringRule recurringRule;

        private EventDialogResult(CalendarEvent event, RecurringRule recurringRule) {
            this.event = event;
            this.recurringRule = recurringRule;
        }

        public static EventDialogResult singleEvent(CalendarEvent event) {
            return new EventDialogResult(event, null);
        }

        public static EventDialogResult recurringRule(RecurringRule rule) {
            return new EventDialogResult(null, rule);
        }

        public boolean isRecurring() {
            return recurringRule != null;
        }

        public CalendarEvent getEvent() {
            return event;
        }

        public RecurringRule getRecurringRule() {
            return recurringRule;
        }
    }

    public static Optional<CalendarEvent> showEventDialog(Window owner,
                                                          UiTheme activeTheme,
                                                          CalendarEvent existing,
                                                          LocalDate defaultDate,
                                                          LocalTime defaultStart,
                                                          LocalTime defaultEnd) {
        long defCalId = 1L;
        if (existing != null) {
            defCalId = existing.getCalendarId();
        }
        Optional<EventDialogResult> res = showUnifiedEventDialog(
                owner,
                activeTheme,
                existing,
                defaultDate,
                defaultStart,
                defaultEnd,
                List.of(),
                defCalId
        );
        if (res.isPresent() && !res.get().isRecurring()) {
            return Optional.ofNullable(res.get().getEvent());
        }
        return Optional.empty();
    }

    public static Optional<EventDialogResult> showUnifiedEventDialog(Window owner,
                                                                     UiTheme activeTheme,
                                                                     CalendarEvent existing,
                                                                     LocalDate defaultDate,
                                                                     LocalTime defaultStart,
                                                                     LocalTime defaultEnd,
                                                                     List<CalendarLayer> calendars,
                                                                     long defaultCalendarId) {
        Dialog<EventDialogResult> dialog = new Dialog<>();
        dialog.initOwner(owner);
        if (existing == null) {
            dialog.setTitle("New Event");
            dialog.setHeaderText("Add Calendar Event");
        } else {
            dialog.setTitle("Edit Event");
            dialog.setHeaderText("Edit Event Details & Timing");
        }

        DialogPane pane = dialog.getDialogPane();
        WindowsTitleBar.styleDialog(dialog, activeTheme);
        ButtonType saveButtonType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);
        pane.setPrefWidth(480);

        TextField titleField = new TextField();
        titleField.setPromptText("Event title (e.g. CMPT 210 Lecture)");

        long initialCalId = defaultCalendarId;
        if (existing != null) {
            initialCalId = existing.getCalendarId();
        }
        ComboBox<CalendarLayer> calendarBox = createCalendarComboBox(calendars, initialCalId);

        EventColor initialColor = EventColor.DEFAULT;
        if (existing != null && existing.getColor() != null) {
            initialColor = existing.getColor();
        }
        ColorSwatchPicker colorPicker = new ColorSwatchPicker(EventColor.values(), initialColor);

        DatePicker datePicker = new DatePicker();
        datePicker.setMaxWidth(Double.MAX_VALUE);
        TextField startField = new TextField();
        startField.setPromptText("HH:mm (e.g. 09:00)");
        TextField endField = new TextField();
        endField.setPromptText("HH:mm (e.g. 10:30)");

        CheckBox repeatWeeklyCheck = new CheckBox("Repeat weekly");
        Map<DayOfWeek, ToggleButton> dayChips = new EnumMap<>(DayOfWeek.class);
        HBox daysRow = buildDaysRow(dayChips);
        daysRow.setVisible(false);
        daysRow.setManaged(false);
        repeatWeeklyCheck.setVisible(existing == null);
        repeatWeeklyCheck.setManaged(existing == null);

        TextArea notesArea = new TextArea();
        notesArea.setPrefRowCount(4);
        notesArea.setWrapText(true);
        notesArea.setPromptText("Description, location, links, or notes...");

        Label errorLabel = new Label("");
        errorLabel.getStyleClass().add("caution-label");
        errorLabel.setWrapText(true);

        if (existing != null) {
            titleField.setText(existing.getTitle());
            datePicker.setValue(existing.getStartTime().toLocalDate());
            startField.setText(existing.getStartTime().toLocalTime().format(EventFormValidator.TIME_DISPLAY_FMT));
            endField.setText(existing.getEndTime().toLocalTime().format(EventFormValidator.TIME_DISPLAY_FMT));
            notesArea.setText(existing.getNotes());
            Platform.runLater(() -> {
                titleField.requestFocus();
                titleField.selectAll();
            });
        } else {
            datePicker.setValue(defaultDate);
            startField.setText(defaultStart.format(EventFormValidator.TIME_DISPLAY_FMT));
            endField.setText(defaultEnd.format(EventFormValidator.TIME_DISPLAY_FMT));
            Platform.runLater(titleField::requestFocus);
        }

        repeatWeeklyCheck.selectedProperty().addListener((obs, wasSelected, isNowSelected) -> {
            daysRow.setVisible(isNowSelected);
            daysRow.setManaged(isNowSelected);
            datePicker.setDisable(isNowSelected);
            if (isNowSelected && collectSelectedDays(dayChips).isEmpty() && datePicker.getValue() != null) {
                ToggleButton dayChip = dayChips.get(datePicker.getValue().getDayOfWeek());
                if (dayChip != null) {
                    dayChip.setSelected(true);
                }
            }
            if (pane.getScene() != null && pane.getScene().getWindow() != null) {
                pane.getScene().getWindow().sizeToScene();
            }
        });

        GridPane detailsGrid = createFormGrid();
        int dRow = 0;
        detailsGrid.add(new Label("Title"), 0, dRow);
        detailsGrid.add(titleField, 1, dRow++);
        if (!calendars.isEmpty()) {
            detailsGrid.add(new Label("Calendar"), 0, dRow);
            detailsGrid.add(calendarBox, 1, dRow++);
        }
        detailsGrid.add(new Label("Color"), 0, dRow);
        detailsGrid.add(colorPicker.getNode(), 1, dRow);
        GridPane.setHgrow(titleField, Priority.ALWAYS);
        GridPane.setHgrow(calendarBox, Priority.ALWAYS);
        GridPane.setHgrow(colorPicker.getNode(), Priority.ALWAYS);
        VBox detailsCard = createSectionCard("DETAILS", detailsGrid);

        HBox timeRangeRow = buildTimeRangeRow(startField, endField);
        HBox durationChipsRow = buildDurationChipsRow(startField, endField);

        GridPane scheduleGrid = createFormGrid();
        int sRow = 0;
        scheduleGrid.add(new Label("Date"), 0, sRow);
        scheduleGrid.add(datePicker, 1, sRow++);
        scheduleGrid.add(new Label("Time (HH:mm)"), 0, sRow);
        scheduleGrid.add(new VBox(6, timeRangeRow, durationChipsRow), 1, sRow++);
        if (existing == null) {
            scheduleGrid.add(new Label("Recurrence"), 0, sRow);
            scheduleGrid.add(new VBox(8, repeatWeeklyCheck, daysRow), 1, sRow);
        }
        GridPane.setHgrow(datePicker, Priority.ALWAYS);
        VBox scheduleCard = createSectionCard("SCHEDULE", scheduleGrid);

        VBox notesCard = createSectionCard("NOTES", notesArea);

        VBox content = new VBox(12, detailsCard, scheduleCard, notesCard, errorLabel);
        content.setPadding(new Insets(14, 16, 8, 16));
        pane.setContent(content);

        final long fallbackCalId = initialCalId;
        final EventDialogResult[] builtHolder = new EventDialogResult[1];
        Button saveBtn = (Button) pane.lookupButton(saveButtonType);
        saveBtn.getStyleClass().add("lc-btn-primary");
        saveBtn.setDefaultButton(true);
        saveBtn.addEventFilter(ActionEvent.ACTION, ev -> {
            try {
                long chosenCalId = resolveCalendarId(calendarBox, fallbackCalId);
                EventColor chosenColor = colorPicker.getSelectedColor();
                EventCategory preservedCat = EventCategory.GENERAL;
                if (existing != null) {
                    preservedCat = existing.getCategory();
                }

                if (existing == null && repeatWeeklyCheck.isSelected()) {
                    RecurringRule rule = EventFormValidator.buildRecurringRule(
                            null,
                            titleField.getText(),
                            collectSelectedDays(dayChips),
                            startField.getText(),
                            endField.getText(),
                            preservedCat,
                            chosenCalId,
                            chosenColor,
                            notesArea.getText()
                    );
                    builtHolder[0] = EventDialogResult.recurringRule(rule);
                } else {
                    CalendarEvent event = EventFormValidator.buildEvent(
                            existing,
                            titleField.getText(),
                            datePicker.getValue(),
                            startField.getText(),
                            endField.getText(),
                            preservedCat,
                            chosenCalId,
                            chosenColor,
                            notesArea.getText()
                    );
                    builtHolder[0] = EventDialogResult.singleEvent(event);
                }
                errorLabel.setText("");
            } catch (IllegalArgumentException ex) {
                builtHolder[0] = null;
                errorLabel.setText(ex.getMessage());
                ev.consume();
            }
        });

        dialog.setResultConverter(btn -> {
            if (btn == saveButtonType) {
                return builtHolder[0];
            }
            return null;
        });

        try {
            return dialog.showAndWait();
        } finally {
            restoreOwnerFocus(owner);
        }
    }

    public static Optional<RecurringRule> showRecurringRuleDialog(Window owner,
                                                                  UiTheme activeTheme,
                                                                  RecurringRule existing) {
        return showRecurringRuleDialog(owner, activeTheme, existing, List.of());
    }

    public static Optional<RecurringRule> showRecurringRuleDialog(Window owner,
                                                                  UiTheme activeTheme,
                                                                  RecurringRule existing,
                                                                  List<CalendarLayer> calendars) {
        Dialog<RecurringRule> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Edit Recurring Event");
        dialog.setHeaderText("Edit Recurring Days, Color & Timing");

        DialogPane pane = dialog.getDialogPane();
        WindowsTitleBar.styleDialog(dialog, activeTheme);
        ButtonType saveButtonType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);
        pane.setPrefWidth(480);

        TextField titleField = new TextField(existing.getTitle());
        ComboBox<CalendarLayer> calendarBox = createCalendarComboBox(calendars, existing.getCalendarId());
        ColorSwatchPicker colorPicker = new ColorSwatchPicker(EventColor.values(), existing.getColor());
        TextField startField = new TextField(existing.getStartTime().format(EventFormValidator.TIME_DISPLAY_FMT));
        startField.setPromptText("HH:mm (e.g. 09:00)");
        TextField endField = new TextField(existing.getEndTime().format(EventFormValidator.TIME_DISPLAY_FMT));
        endField.setPromptText("HH:mm (e.g. 10:30)");
        TextArea notesArea = new TextArea(existing.getNotes());
        notesArea.setPrefRowCount(3);
        notesArea.setWrapText(true);
        notesArea.setPromptText("Description, location, links, or notes...");

        Map<DayOfWeek, ToggleButton> dayChips = new EnumMap<>(DayOfWeek.class);
        HBox daysRow = buildDaysRow(dayChips);
        for (Map.Entry<DayOfWeek, ToggleButton> entry : dayChips.entrySet()) {
            entry.getValue().setSelected(existing.getDaysOfWeek().contains(entry.getKey()));
        }

        Label errorLabel = new Label("");
        errorLabel.getStyleClass().add("caution-label");
        errorLabel.setWrapText(true);

        Platform.runLater(() -> {
            titleField.requestFocus();
            titleField.selectAll();
        });

        GridPane detailsGrid = createFormGrid();
        int dRow = 0;
        detailsGrid.add(new Label("Title"), 0, dRow);
        detailsGrid.add(titleField, 1, dRow++);
        if (!calendars.isEmpty()) {
            detailsGrid.add(new Label("Calendar"), 0, dRow);
            detailsGrid.add(calendarBox, 1, dRow++);
        }
        detailsGrid.add(new Label("Color"), 0, dRow);
        detailsGrid.add(colorPicker.getNode(), 1, dRow);
        GridPane.setHgrow(titleField, Priority.ALWAYS);
        GridPane.setHgrow(calendarBox, Priority.ALWAYS);
        GridPane.setHgrow(colorPicker.getNode(), Priority.ALWAYS);
        VBox detailsCard = createSectionCard("DETAILS", detailsGrid);

        HBox timeRangeRow = buildTimeRangeRow(startField, endField);
        HBox durationChipsRow = buildDurationChipsRow(startField, endField);

        GridPane scheduleGrid = createFormGrid();
        scheduleGrid.add(new Label("Days"), 0, 0);
        scheduleGrid.add(daysRow, 1, 0);
        scheduleGrid.add(new Label("Time (HH:mm)"), 0, 1);
        scheduleGrid.add(new VBox(6, timeRangeRow, durationChipsRow), 1, 1);
        VBox scheduleCard = createSectionCard("SCHEDULE", scheduleGrid);

        VBox notesCard = createSectionCard("NOTES", notesArea);

        VBox content = new VBox(12, detailsCard, scheduleCard, notesCard, errorLabel);
        content.setPadding(new Insets(14, 16, 8, 16));
        pane.setContent(content);

        final RecurringRule[] builtHolder = new RecurringRule[1];
        Button saveBtn = (Button) pane.lookupButton(saveButtonType);
        saveBtn.getStyleClass().add("lc-btn-primary");
        saveBtn.setDefaultButton(true);
        saveBtn.addEventFilter(ActionEvent.ACTION, ev -> {
            try {
                long chosenCalId = resolveCalendarId(calendarBox, existing.getCalendarId());
                EventColor chosenColor = colorPicker.getSelectedColor();
                builtHolder[0] = EventFormValidator.buildRecurringRule(
                        existing,
                        titleField.getText(),
                        collectSelectedDays(dayChips),
                        startField.getText(),
                        endField.getText(),
                        existing.getCategory(),
                        chosenCalId,
                        chosenColor,
                        notesArea.getText()
                );
                errorLabel.setText("");
            } catch (IllegalArgumentException ex) {
                builtHolder[0] = null;
                errorLabel.setText(ex.getMessage());
                ev.consume();
            }
        });

        dialog.setResultConverter(btn -> {
            if (btn == saveButtonType) {
                return builtHolder[0];
            }
            return null;
        });

        try {
            return dialog.showAndWait();
        } finally {
            restoreOwnerFocus(owner);
        }
    }

    public static Optional<CalendarLayer> showCalendarLayerDialog(Window owner,
                                                                  UiTheme activeTheme,
                                                                  CalendarLayer existing) {
        Dialog<CalendarLayer> dialog = new Dialog<>();
        dialog.initOwner(owner);
        if (existing == null) {
            dialog.setTitle("New Calendar");
            dialog.setHeaderText("Add Calendar Layer");
        } else {
            dialog.setTitle("Edit Calendar");
            dialog.setHeaderText("Rename or Recolor Calendar Layer");
        }

        DialogPane pane = dialog.getDialogPane();
        WindowsTitleBar.styleDialog(dialog, activeTheme);
        ButtonType saveButtonType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);
        pane.setPrefWidth(400);

        TextField nameField = new TextField();
        nameField.setPromptText("Calendar name (e.g. Work, School, Personal)");
        EventColor initialColor = EventColor.BLUE;
        if (existing != null) {
            nameField.setText(existing.getName());
            initialColor = existing.getColor();
            Platform.runLater(() -> {
                nameField.requestFocus();
                nameField.selectAll();
            });
        } else {
            Platform.runLater(nameField::requestFocus);
        }

        ComboBox<EventColor> colorBox = createColorComboBox(EventColor.layerPalette(), initialColor);
        Label errorLabel = new Label("");
        errorLabel.getStyleClass().add("caution-label");
        errorLabel.setWrapText(true);

        GridPane grid = createFormGrid();
        grid.add(new Label("Name"), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(new Label("Color"), 0, 1);
        grid.add(colorBox, 1, 1);
        GridPane.setHgrow(nameField, Priority.ALWAYS);
        GridPane.setHgrow(colorBox, Priority.ALWAYS);

        VBox content = new VBox(10, createSectionCard("CALENDAR", grid), errorLabel);
        content.setPadding(new Insets(14, 16, 8, 16));
        pane.setContent(content);

        final CalendarLayer[] holder = new CalendarLayer[1];
        Button saveBtn = (Button) pane.lookupButton(saveButtonType);
        saveBtn.getStyleClass().add("lc-btn-primary");
        saveBtn.setDefaultButton(true);
        saveBtn.addEventFilter(ActionEvent.ACTION, ev -> {
            try {
                String rawName = nameField.getText();
                if (rawName == null || rawName.isBlank()) {
                    throw new IllegalArgumentException("Calendar name is required.");
                }
                EventColor chosenColor = colorBox.getValue();
                if (chosenColor == null || chosenColor == EventColor.DEFAULT) {
                    chosenColor = EventColor.BLUE;
                }
                if (existing == null) {
                    holder[0] = new CalendarLayer(0L, rawName, chosenColor, true);
                } else {
                    holder[0] = existing.withNameAndColor(rawName, chosenColor);
                }
                errorLabel.setText("");
            } catch (IllegalArgumentException ex) {
                holder[0] = null;
                errorLabel.setText(ex.getMessage());
                ev.consume();
            }
        });

        dialog.setResultConverter(btn -> {
            if (btn == saveButtonType) {
                return holder[0];
            }
            return null;
        });

        try {
            return dialog.showAndWait();
        } finally {
            restoreOwnerFocus(owner);
        }
    }

    private static GridPane createFormGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(9);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(96);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);
        return grid;
    }

    private static VBox createSectionCard(String title, javafx.scene.Node body) {
        Label heading = new Label(title);
        heading.getStyleClass().add("lc-form-section-title");
        VBox card = new VBox(8, heading, body);
        card.getStyleClass().addAll("lc-dialog-card", "lc-form-card");
        return card;
    }

    private static void restoreOwnerFocus(Window owner) {
        if (owner != null) {
            Platform.runLater(() -> {
                if (owner.isShowing()) {
                    owner.requestFocus();
                }
            });
        }
    }

    private static HBox buildDaysRow(Map<DayOfWeek, ToggleButton> dayChips) {
        HBox daysRow = new HBox(6);
        daysRow.setAlignment(Pos.CENTER_LEFT);
        for (DayOfWeek day : DayOfWeek.values()) {
            String shortLabel = day.name().substring(0, 1);
            ToggleButton chip = new ToggleButton(shortLabel);
            chip.getStyleClass().add("lc-day-chip");
            chip.setAccessibleText(day.name().substring(0, 3));
            dayChips.put(day, chip);
            daysRow.getChildren().add(chip);
        }
        return daysRow;
    }

    private static ComboBox<CalendarLayer> createCalendarComboBox(List<CalendarLayer> calendars, long preferredId) {
        ComboBox<CalendarLayer> box = new ComboBox<>();
        box.setMaxWidth(Double.MAX_VALUE);
        if (calendars != null && !calendars.isEmpty()) {
            box.getItems().setAll(calendars);
            CalendarLayer match = null;
            for (CalendarLayer layer : calendars) {
                if (layer.getId() == preferredId) {
                    match = layer;
                    break;
                }
            }
            if (match == null) {
                match = calendars.get(0);
            }
            box.setValue(match);
        }
        return box;
    }

    private static ComboBox<EventColor> createColorComboBox(EventColor[] palette, EventColor initial) {
        ComboBox<EventColor> box = new ComboBox<>();
        box.setMaxWidth(Double.MAX_VALUE);
        box.getItems().setAll(palette);
        if (initial != null) {
            box.setValue(initial);
        } else if (palette.length > 0) {
            box.setValue(palette[0]);
        }
        box.setCellFactory(list -> new ColorSwatchCell());
        box.setButtonCell(new ColorSwatchCell());
        return box;
    }

    private static long resolveCalendarId(ComboBox<CalendarLayer> calendarBox, long fallbackId) {
        CalendarLayer chosen = calendarBox.getValue();
        if (chosen != null && chosen.getId() > 0L) {
            return chosen.getId();
        }
        if (fallbackId > 0L) {
            return fallbackId;
        }
        return 1L;
    }

    private static Set<DayOfWeek> collectSelectedDays(Map<DayOfWeek, ToggleButton> dayChips) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (Map.Entry<DayOfWeek, ToggleButton> entry : dayChips.entrySet()) {
            if (entry.getValue().isSelected()) {
                days.add(entry.getKey());
            }
        }
        return days;
    }

    private static HBox buildTimeRangeRow(TextField startField, TextField endField) {
        Label arrow = new Label("->");
        arrow.getStyleClass().add("dim-label");
        HBox.setHgrow(startField, Priority.ALWAYS);
        HBox.setHgrow(endField, Priority.ALWAYS);
        HBox row = new HBox(8, startField, arrow, endField);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static HBox buildDurationChipsRow(TextField startField, TextField endField) {
        Button m30 = createDurationChip("30m", "durationChip_30m", 30, startField, endField);
        Button h1 = createDurationChip("1h", "durationChip_1h", 60, startField, endField);
        Button h15 = createDurationChip("1.5h", "durationChip_90m", 90, startField, endField);
        Button h2 = createDurationChip("2h", "durationChip_2h", 120, startField, endField);
        HBox row = new HBox(6, m30, h1, h15, h2);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Button createDurationChip(String text,
                                             String id,
                                             int minutes,
                                             TextField startField,
                                             TextField endField) {
        Button btn = new Button(text);
        btn.setId(id);
        btn.getStyleClass().add("lc-duration-chip");
        btn.setFocusTraversable(false);
        btn.setOnAction(e -> applyQuickDuration(startField, endField, minutes));
        return btn;
    }

    private static void applyQuickDuration(TextField startField, TextField endField, int durationMinutes) {
        LocalTime start;
        try {
            start = EventFormValidator.parseTime(startField.getText());
        } catch (IllegalArgumentException ex) {
            start = LocalTime.of(9, 0);
            startField.setText(start.format(EventFormValidator.TIME_DISPLAY_FMT));
        }
        int startMin = start.getHour() * 60 + start.getMinute();
        int clampedEndMin = Math.min(23 * 60 + 59, startMin + durationMinutes);
        if (clampedEndMin <= startMin) {
            clampedEndMin = Math.min(23 * 60 + 59, startMin + 15);
        }
        LocalTime end = LocalTime.of(clampedEndMin / 60, clampedEndMin % 60);
        endField.setText(end.format(EventFormValidator.TIME_DISPLAY_FMT));
    }

    private static final class ColorSwatchPicker {
        private final VBox container = new VBox(5);
        private final ToggleGroup group = new ToggleGroup();
        private final Label activeLabel = new Label();
        private EventColor selected;

        ColorSwatchPicker(EventColor[] palette, EventColor initial) {
            if (initial != null) {
                this.selected = initial;
            } else if (palette.length > 0) {
                this.selected = palette[0];
            } else {
                this.selected = EventColor.DEFAULT;
            }
            HBox swatchRow = new HBox(6);
            swatchRow.setAlignment(Pos.CENTER_LEFT);
            for (EventColor color : palette) {
                ToggleButton btn = new ToggleButton();
                btn.setId("colorSwatch_" + color.name());
                btn.setToggleGroup(group);
                btn.setUserData(color);
                btn.getStyleClass().add("color-swatch-btn");
                Region dot = new Region();
                dot.setMinSize(14, 14);
                dot.setPrefSize(14, 14);
                dot.setMaxSize(14, 14);
                dot.setStyle("-fx-background-color: " + color.getSwatchHex() + "; -fx-background-radius: 999;");
                btn.setGraphic(dot);
                btn.setTooltip(new Tooltip(color.getLabel()));
                if (color == this.selected) {
                    btn.setSelected(true);
                }
                swatchRow.getChildren().add(btn);
            }
            activeLabel.getStyleClass().add("dim-label");
            activeLabel.setText(this.selected.getLabel());
            group.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
                if (newToggle == null) {
                    if (oldToggle != null) {
                        oldToggle.setSelected(true);
                    }
                    return;
                }
                Object data = newToggle.getUserData();
                if (data instanceof EventColor chosen) {
                    this.selected = chosen;
                    activeLabel.setText(chosen.getLabel());
                }
            });
            container.getChildren().addAll(swatchRow, activeLabel);
        }

        VBox getNode() {
            return container;
        }

        EventColor getSelectedColor() {
            return selected;
        }
    }

    private static final class ColorSwatchCell extends ListCell<EventColor> {
        private final Region dot = new Region();
        private final Label nameLabel = new Label();
        private final HBox row = new HBox(8, dot, nameLabel);

        ColorSwatchCell() {
            dot.setMinSize(10, 10);
            dot.setPrefSize(10, 10);
            dot.setMaxSize(10, 10);
            row.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(EventColor item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
            } else {
                dot.setStyle("-fx-background-color: " + item.getSwatchHex() + "; -fx-background-radius: 3;");
                nameLabel.setText(item.getLabel());
                setGraphic(row);
                setText(null);
            }
        }
    }
}
