package com.calendarorganizer.ui;

import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class WeekGridView extends VBox {

    public interface SlotCreateHandler {
        void onSlotSelected(LocalDate date, LocalTime startTime, LocalTime endTime);
    }

    private static final double GUTTER_WIDTH = 48.0;
    private static final double NORMAL_COLUMN_MIN_WIDTH = 40.0;
    private static final double COMPACT_COLUMN_MIN_WIDTH = 24.0;
    private static final double NARROW_HEADER_THRESHOLD_PX = 60.0;
    private static final double STACKED_HEADER_THRESHOLD_PX = 45.0;
    private static final double RESIZE_HANDLE_PX = 7.0;
    private static final double BOTTOM_PADDING_PX = 40.0;
    private static final int MAX_POOLED_CARDS = 160;
    private static final DateTimeFormatter HEADER_DAY_NAME_FORMAT = DateTimeFormatter.ofPattern("EEE");

    private final List<DayHeaderCell> dayHeaders = new ArrayList<>();
    private final List<Label> gutterLabels = new ArrayList<>();
    private final List<Pane> gridLayers = new ArrayList<>();
    private final List<List<Line>> gridLinesByDay = new ArrayList<>();
    private final List<Pane> eventLayers = new ArrayList<>();
    private final List<StackPane> dayColumns = new ArrayList<>();
    private final List<VBox> renderedCards = new ArrayList<>();
    private final ArrayDeque<PooledEventCard> cardPool = new ArrayDeque<>();
    private final List<List<DayCardRef>> cardsByDay = new ArrayList<>(7);
    private final List<List<ClusterMeta>> clustersByDay = new ArrayList<>(7);
    private final List<List<DaySlice>> slicesByDay = new ArrayList<>(7);
    private final HBox headerRow = new HBox();
    private final Pane gutterPane;
    private final HBox bodyColumns;
    private final ScrollPane scrollPane;
    private final Line nowLine = new Line();
    private final Circle nowDot = new Circle(4.0);
    private final PauseTransition resizeRelayoutDebounce = new PauseTransition(javafx.util.Duration.millis(16));

    private double hourHeight = CalendarGridMath.DEFAULT_HOUR_HEIGHT;
    private double lastRelayoutWidth = -1.0;
    private final double[] lastColumnWidths = new double[]{-1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0};
    private LocalDate weekStart;
    private LocalDate todayOverrideForTest;
    private List<CalendarEvent> currentEvents = List.of();
    private Map<Long, EventColor> calendarColors = Map.of();
    private boolean use24HourFormat = true;
    private CalendarEvent selectedEvent;
    private Consumer<CalendarEvent> onEventSelected;
    private Consumer<List<CalendarEvent>> onEventGroupSelected;
    private BiConsumer<List<CalendarEvent>, Node> onEventGroupActivated;
    private Consumer<CalendarEvent> onEventEditRequested;
    private Consumer<CalendarEvent> onEventTimesChanged;
    private SlotCreateHandler onSlotCreateRequested;

    public WeekGridView() {
        headerRow.getStyleClass().add("week-header");
        headerRow.setMinWidth(0);
        Region gutterSpacer = new Region();
        gutterSpacer.setMinWidth(GUTTER_WIDTH);
        gutterSpacer.setPrefWidth(GUTTER_WIDTH);
        gutterSpacer.setMaxWidth(GUTTER_WIDTH);
        gutterSpacer.setMaxHeight(Double.MAX_VALUE);
        headerRow.getChildren().add(gutterSpacer);

        gutterPane = buildTimeGutter();
        this.bodyColumns = new HBox();
        bodyColumns.getChildren().add(gutterPane);
        resizeRelayoutDebounce.setOnFinished(e -> relayoutForWidth());

        nowLine.getStyleClass().add("now-line");
        nowLine.setStartX(0);
        nowLine.setMouseTransparent(true);
        nowDot.getStyleClass().add("now-dot");
        nowDot.setCenterX(4.0);
        nowDot.setMouseTransparent(true);

        double totalHeight = totalGridHeight();
        for (int i = 0; i < 7; i++) {
            int dayIndex = i;
            cardsByDay.add(new ArrayList<>());
            clustersByDay.add(new ArrayList<>());
            slicesByDay.add(new ArrayList<>());

            Label dayNameLabel = new Label();
            dayNameLabel.getStyleClass().add("day-header-name");
            dayNameLabel.setMinWidth(0);
            Label dayNumLabel = new Label();
            dayNumLabel.getStyleClass().add("day-header-num");
            dayNumLabel.setMinWidth(Region.USE_PREF_SIZE);

            DayHeaderCellBox dayHeaderBox = new DayHeaderCellBox(dayNameLabel, dayNumLabel);

            StackPane columnStack = new StackPane();
            columnStack.getStyleClass().add("day-column");
            columnStack.setMinWidth(NORMAL_COLUMN_MIN_WIDTH);
            columnStack.setPrefWidth(120);
            columnStack.setMaxWidth(Double.MAX_VALUE);
            setFixedPaneHeight(columnStack, totalHeight);
            HBox.setHgrow(columnStack, Priority.ALWAYS);

            List<Line> dayLines = new ArrayList<>();
            Pane gridLayer = createStaticGridLayer(columnStack, dayLines);
            Pane eventsLayer = new Pane();
            setFixedPaneHeight(eventsLayer, totalHeight);
            Rectangle eventsClip = new Rectangle();
            eventsClip.widthProperty().bind(columnStack.widthProperty());
            eventsClip.heightProperty().bind(columnStack.heightProperty());
            eventsLayer.setClip(eventsClip);
            installEmptySlotCreateHandlers(eventsLayer, dayIndex);
            columnStack.getChildren().addAll(gridLayer, eventsLayer);

            columnStack.widthProperty().addListener((obs, oldW, newW) -> {
                double colW = newW.doubleValue();
                if (colW > 0.0 && (lastColumnWidths[dayIndex] < 0.0 || Math.abs(colW - lastColumnWidths[dayIndex]) >= 0.5)) {
                    relayoutDayForWidth(dayIndex);
                } else {
                    updateDayHeaderCompactness(dayIndex, effectiveColumnWidth(colW));
                }
                if (dayIndex == 6) {
                    syncHeaderLayoutAfterCompactnessChange();
                }
            });

            dayHeaderBox.minWidthProperty().bind(columnStack.widthProperty());
            dayHeaderBox.prefWidthProperty().bind(columnStack.widthProperty());
            dayHeaderBox.maxWidthProperty().bind(columnStack.widthProperty());

            dayHeaders.add(new DayHeaderCell(dayHeaderBox, dayNameLabel, dayNumLabel));
            dayColumns.add(columnStack);
            gridLayers.add(gridLayer);
            gridLinesByDay.add(dayLines);
            eventLayers.add(eventsLayer);
            headerRow.getChildren().add(dayHeaderBox);
            bodyColumns.getChildren().add(columnStack);
        }

        // Update synchronously when container width changes; keep debounce field harmlessly stopped in shutdown
        bodyColumns.widthProperty().addListener((obs, oldW, newW) -> {
            double width = newW.doubleValue();
            if (width > 0.0 && (lastRelayoutWidth < 0.0 || Math.abs(width - lastRelayoutWidth) >= 0.5)) {
                lastRelayoutWidth = width;
                relayoutForWidth();
            }
        });

        scrollPane = new ScrollPane(bodyColumns);
        scrollPane.getStyleClass().add("week-grid-scroll");
        scrollPane.setFitToWidth(true);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (event.isControlDown() && event.getDeltaY() != 0) {
                double step = -6.0;
                if (event.getDeltaY() > 0) {
                    step = 6.0;
                }
                applyZoom(hourHeight + step);
                event.consume();
                return;
            }
            if (event.getDeltaY() != 0 && !event.isControlDown()) {
                double contentHeight = totalGridHeight() - scrollPane.getViewportBounds().getHeight();
                if (contentHeight > 0) {
                    double step = -(event.getDeltaY() * 2.4) / contentHeight;
                    double nextV = Math.max(0.0, Math.min(1.0, scrollPane.getVvalue() + step));
                    scrollPane.setVvalue(nextV);
                    event.consume();
                }
            }
        });
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(headerRow, scrollPane);
        Platform.runLater(() -> scrollPane.setVvalue(6.0 / 24.0));
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        scrollPane.applyCss();
        scrollPane.layout();
        if (scrollPane.isNeedsLayout()) {
            scrollPane.layout();
        }
        headerRow.applyCss();
        double neededHeaderH = snapSizeY(headerRow.prefHeight(getWidth()));
        if (getWidth() > 0.0 && Math.abs(neededHeaderH - headerRow.getHeight()) >= 0.5) {
            super.layoutChildren();
            scrollPane.layout();
            if (scrollPane.isNeedsLayout()) {
                scrollPane.layout();
            }
        }
        headerRow.layout();
    }

    private double dayGridHeight() {
        return 24.0 * hourHeight;
    }

    private double totalGridHeight() {
        return dayGridHeight() + BOTTOM_PADDING_PX;
    }

    private void setFixedPaneHeight(Region region, double height) {
        region.setMinHeight(height);
        region.setPrefHeight(height);
        region.setMaxHeight(height);
    }

    public void applyZoom(double newHourHeight) {
        double clamped = CalendarGridMath.clampHourHeight(newHourHeight);
        if (Math.abs(clamped - hourHeight) < 0.1) {
            return;
        }
        double previousV = scrollPane.getVvalue();
        this.hourHeight = clamped;
        double totalHeight = totalGridHeight();

        setFixedPaneHeight(gutterPane, totalHeight);
        for (int hour = 0; hour < 24; hour++) {
            gutterLabels.get(hour).setLayoutY(hour * hourHeight);
        }
        for (int d = 0; d < 7; d++) {
            setFixedPaneHeight(dayColumns.get(d), totalHeight);
            setFixedPaneHeight(gridLayers.get(d), totalHeight);
            setFixedPaneHeight(eventLayers.get(d), totalHeight);
            List<Line> lines = gridLinesByDay.get(d);
            for (int hour = 0; hour <= 24; hour++) {
                double y = hour * hourHeight;
                Line line = lines.get(hour);
                line.setStartY(y);
                line.setEndY(y);
            }
        }
        renderEvents();
        Platform.runLater(() -> scrollPane.setVvalue(previousV));
    }

    private Pane createStaticGridLayer(StackPane owner, List<Line> lineCollector) {
        Pane grid = new Pane();
        grid.setMouseTransparent(true);
        setFixedPaneHeight(grid, totalGridHeight());
        for (int hour = 0; hour <= 24; hour++) {
            double y = hour * hourHeight;
            Line line = new Line();
            line.setStartX(0);
            line.setStartY(y);
            line.setEndY(y);
            line.endXProperty().bind(owner.widthProperty());
            line.getStyleClass().add("hour-line");
            grid.getChildren().add(line);
            lineCollector.add(line);
        }
        return grid;
    }

    private Pane buildTimeGutter() {
        Pane gutter = new Pane();
        gutter.getStyleClass().add("time-gutter");
        gutter.setMinWidth(GUTTER_WIDTH);
        gutter.setPrefWidth(GUTTER_WIDTH);
        gutter.setMaxWidth(GUTTER_WIDTH);
        setFixedPaneHeight(gutter, totalGridHeight());
        for (int hour = 0; hour < 24; hour++) {
            Label label = new Label(TimeDisplayFormat.formatGutterHour(hour, use24HourFormat));
            label.getStyleClass().add("time-gutter-label");
            label.setPrefWidth(GUTTER_WIDTH);
            label.setLayoutY(hour * hourHeight);
            gutter.getChildren().add(label);
            gutterLabels.add(label);
        }
        return gutter;
    }

    private void installEmptySlotCreateHandlers(Pane layer, int dayIndex) {
        final double[] dragStartY = new double[]{-1.0};
        final Region previewBox = new Region();
        previewBox.getStyleClass().addAll("event-block", "event-general");
        previewBox.setOpacity(0.55);
        previewBox.setMouseTransparent(true);

        layer.setOnMousePressed(ev -> {
            if (ev.getButton() != MouseButton.PRIMARY || ev.getTarget() != layer || weekStart == null) {
                return;
            }
            dragStartY[0] = clampY(ev.getY());
        });

        layer.setOnMouseDragged(ev -> {
            if (dragStartY[0] < 0) {
                return;
            }
            double curY = clampY(ev.getY());
            int[] range = CalendarGridMath.computeDragCreateRange(dragStartY[0], curY, hourHeight);
            int m1 = range[0];
            int m2 = range[1];
            double topY = (m1 / 60.0) * hourHeight;
            double boxH = ((m2 - m1) / 60.0) * hourHeight;
            previewBox.setLayoutX(3);
            previewBox.setLayoutY(topY);
            previewBox.setPrefWidth(Math.max(40, layer.getWidth() - 6));
            previewBox.setPrefHeight(Math.max(12, boxH));
            if (!layer.getChildren().contains(previewBox)) {
                layer.getChildren().add(previewBox);
            }
        });

        layer.setOnMouseReleased(ev -> {
            if (dragStartY[0] < 0) {
                return;
            }
            double startY = dragStartY[0];
            dragStartY[0] = -1.0;
            boolean hadPreview = layer.getChildren().remove(previewBox);
            if (weekStart == null || onSlotCreateRequested == null) {
                return;
            }
            if (hadPreview && Math.abs(ev.getY() - startY) >= 8.0) {
                double curY = clampY(ev.getY());
                int[] range = CalendarGridMath.computeDragCreateRange(startY, curY, hourHeight);
                LocalDate date = weekStart.plusDays(dayIndex);
                LocalTime slotStart = CalendarGridMath.minutesToTime(range[0]);
                LocalTime slotEnd = CalendarGridMath.minutesToTime(range[1]);
                Platform.runLater(() -> onSlotCreateRequested.onSlotSelected(date, slotStart, slotEnd));
            } else if (ev.getClickCount() == 2 && ev.getTarget() == layer) {
                int[] range = CalendarGridMath.computeDoubleClickRange(clampY(ev.getY()), hourHeight);
                LocalDate date = weekStart.plusDays(dayIndex);
                LocalTime slotStart = CalendarGridMath.minutesToTime(range[0]);
                LocalTime slotEnd = CalendarGridMath.minutesToTime(range[1]);
                Platform.runLater(() -> onSlotCreateRequested.onSlotSelected(date, slotStart, slotEnd));
            }
        });
    }

    public void setCompactWorkspaceMode(boolean compact) {
        double minColWidth = compact ? COMPACT_COLUMN_MIN_WIDTH : NORMAL_COLUMN_MIN_WIDTH;
        for (int i = 0; i < dayColumns.size(); i++) {
            dayColumns.get(i).setMinWidth(minColWidth);
            dayHeaders.get(i).numLabel.setMinWidth(Region.USE_PREF_SIZE);
        }
    }

    public void shutdown() {
        resizeRelayoutDebounce.stop();
    }

    public void setOnEventSelected(Consumer<CalendarEvent> listener) {
        this.onEventSelected = listener;
    }

    public void setOnEventGroupSelected(Consumer<List<CalendarEvent>> listener) {
        this.onEventGroupSelected = listener;
    }

    public void setOnEventGroupActivated(BiConsumer<List<CalendarEvent>, Node> listener) {
        this.onEventGroupActivated = listener;
    }

    public void setOnEventEditRequested(Consumer<CalendarEvent> listener) {
        this.onEventEditRequested = listener;
    }

    public void setOnEventTimesChanged(Consumer<CalendarEvent> listener) {
        this.onEventTimesChanged = listener;
    }

    public void setUse24HourFormat(boolean use24Hour) {
        if (this.use24HourFormat == use24Hour) {
            return;
        }
        this.use24HourFormat = use24Hour;
        for (int hour = 0; hour < gutterLabels.size(); hour++) {
            gutterLabels.get(hour).setText(TimeDisplayFormat.formatGutterHour(hour, use24Hour));
        }
        renderEvents();
    }

    public void setOnSlotCreateRequested(SlotCreateHandler listener) {
        this.onSlotCreateRequested = listener;
    }

    public void setWeekData(LocalDate weekStart, List<CalendarEvent> events, CalendarEvent selectedEvent) {
        setWeekData(weekStart, events, selectedEvent, Map.of());
    }

    public void setWeekData(LocalDate weekStart,
                            List<CalendarEvent> events,
                            CalendarEvent selectedEvent,
                            Map<Long, EventColor> calendarColors) {
        this.todayOverrideForTest = null;
        applyWeekData(weekStart, events, selectedEvent, calendarColors);
    }

    void setWeekDataForTest(LocalDate weekStart, LocalDate todayOverride, List<CalendarEvent> events) {
        this.todayOverrideForTest = todayOverride;
        applyWeekData(weekStart, events, null, Map.of());
    }

    private void applyWeekData(LocalDate weekStart,
                               List<CalendarEvent> events,
                               CalendarEvent selectedEvent,
                               Map<Long, EventColor> calendarColors) {
        this.weekStart = weekStart;
        if (events == null) {
            this.currentEvents = List.of();
        } else {
            this.currentEvents = events;
        }
        if (calendarColors == null) {
            this.calendarColors = Map.of();
        } else {
            this.calendarColors = Map.copyOf(calendarColors);
        }
        this.selectedEvent = selectedEvent;
        updateHeaders();
        renderEvents();
    }

    private LocalDate effectiveToday() {
        return todayOverrideForTest != null ? todayOverrideForTest : LocalDate.now();
    }

    public void setSelectedEvent(CalendarEvent selectedEvent) {
        this.selectedEvent = selectedEvent;
        for (VBox card : renderedCards) {
            card.getStyleClass().remove("event-selected");
            if (cardContainsOccurrence(card.getUserData(), selectedEvent)) {
                card.getStyleClass().add("event-selected");
            }
        }
    }

    private boolean cardContainsOccurrence(Object userData, CalendarEvent target) {
        if (target == null || userData == null) {
            return false;
        }
        if (userData instanceof CalendarEvent) {
            return isSameOccurrence(target, (CalendarEvent) userData);
        }
        if (userData instanceof List<?>) {
            for (Object item : (List<?>) userData) {
                if (item instanceof CalendarEvent && isSameOccurrence(target, (CalendarEvent) item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isSameOccurrence(CalendarEvent a, CalendarEvent b) {
        if (a == null || b == null) {
            return false;
        }
        return a.getUid().equals(b.getUid()) && a.getStartTime().equals(b.getStartTime());
    }

    private double effectiveColumnWidth(double fallbackColWidth) {
        double bodyW = bodyColumns.getWidth();
        if (bodyW > GUTTER_WIDTH) {
            return (bodyW - GUTTER_WIDTH) / 7.0;
        }
        return fallbackColWidth;
    }

    private void syncHeaderLayoutAfterCompactnessChange() {
        if (!headerRow.isNeedsLayout()) {
            return;
        }
        headerRow.layout();
        if (getWidth() > 0.0 && Math.abs(snapSizeY(headerRow.prefHeight(getWidth())) - headerRow.getHeight()) >= 0.5) {
            requestLayout();
        }
    }

    private void updateHeaders() {
        if (weekStart == null) {
            return;
        }
        LocalDate today = effectiveToday();
        for (int d = 0; d < 7; d++) {
            LocalDate day = weekStart.plusDays(d);
            DayHeaderCell header = dayHeaders.get(d);
            header.nameLabel.setText(day.format(HEADER_DAY_NAME_FORMAT));
            header.numLabel.setText(String.valueOf(day.getDayOfMonth()));
            header.cell.getStyleClass().remove("day-header-today");
            header.numLabel.getStyleClass().remove("today-badge");
            if (day.equals(today)) {
                header.cell.getStyleClass().add("day-header-today");
                header.numLabel.getStyleClass().add("today-badge");
            }
            updateDayHeaderCompactness(d, effectiveColumnWidth(dayColumns.get(d).getWidth()));
        }
        headerRow.requestLayout();
        requestLayout();
    }

    private void updateDayHeaderCompactness(int d, double colWidth) {
        if (d < 0 || d >= dayHeaders.size()) {
            return;
        }
        DayHeaderCell header = dayHeaders.get(d);
        boolean stacked = colWidth > 0.0 && colWidth < STACKED_HEADER_THRESHOLD_PX;
        boolean narrow = !stacked && colWidth > 0.0 && colWidth < NARROW_HEADER_THRESHOLD_PX;
        boolean hasStacked = header.cell.getStyleClass().contains("day-header-stacked");
        boolean hasNarrow = header.cell.getStyleClass().contains("day-header-narrow");
        boolean changed = false;

        if (stacked && !hasStacked) {
            header.cell.getStyleClass().add("day-header-stacked");
            changed = true;
        } else if (!stacked && hasStacked) {
            header.cell.getStyleClass().remove("day-header-stacked");
            changed = true;
        }

        if (narrow && !hasNarrow) {
            header.cell.getStyleClass().add("day-header-narrow");
            changed = true;
        } else if (!narrow && hasNarrow) {
            header.cell.getStyleClass().remove("day-header-narrow");
            changed = true;
        }

        double targetSpacing = (stacked || narrow) ? 1.5 : 4.0;
        if (header.cell.setMode(stacked, targetSpacing)) {
            changed = true;
        }
        if (changed) {
            header.cell.requestLayout();
            headerRow.requestLayout();
        }
    }

    private void renderEvents() {
        if (weekStart == null) {
            return;
        }
        lastRelayoutWidth = bodyColumns.getWidth();
        renderedCards.clear();
        LocalDate today = effectiveToday();
        List<List<DaySlice>> weekSlices = collectWeekSlices(weekStart);
        for (int d = 0; d < 7; d++) {
            lastColumnWidths[d] = dayColumns.get(d).getWidth();
            slicesByDay.set(d, weekSlices.get(d));
            renderDay(d, today, true);
        }
    }

    void clearCardPoolForBenchmark() {
        cardPool.clear();
    }

    private void renderDay(int dayIndex, LocalDate today, boolean bulkRender) {
        List<DayCardRef> existingRefs = cardsByDay.get(dayIndex);
        for (DayCardRef ref : existingRefs) {
            if (!bulkRender) {
                renderedCards.remove(ref.card);
            }
            if (ref.pooledCard != null) {
                ref.pooledCard.resetForPool();
                if (cardPool.size() < MAX_POOLED_CARDS) {
                    cardPool.addLast(ref.pooledCard);
                }
            }
        }
        existingRefs.clear();
        List<ClusterMeta> clusterMetas = clustersByDay.get(dayIndex);
        clusterMetas.clear();

        Pane layer = eventLayers.get(dayIndex);
        layer.getChildren().clear();

        LocalDate day = weekStart.plusDays(dayIndex);
        List<DaySlice> slices = slicesByDay.get(dayIndex);
        layoutDaySlices(dayIndex, dayColumns.get(dayIndex), layer, slices, day);

        if (day.equals(today)) {
            addNowLine(dayColumns.get(dayIndex), layer);
        }
    }

    private void relayoutForWidth() {
        if (weekStart == null) {
            return;
        }
        lastRelayoutWidth = bodyColumns.getWidth();
        for (int d = 0; d < 7; d++) {
            relayoutDayForWidth(d);
        }
        syncHeaderLayoutAfterCompactnessChange();
    }

    private void relayoutDayForWidth(int d) {
        if (weekStart == null) {
            return;
        }
        StackPane col = dayColumns.get(d);
        double colWidth = col.getWidth();
        if (colWidth <= 0) {
            colWidth = 120.0;
        }
        lastColumnWidths[d] = colWidth;
        updateDayHeaderCompactness(d, effectiveColumnWidth(colWidth));
        LocalDate today = effectiveToday();
        boolean collapseFlipped = false;
        for (ClusterMeta meta : clustersByDay.get(d)) {
            if (CalendarGridMath.shouldCollapseCluster(meta.sliceCount, colWidth) != meta.collapsed) {
                collapseFlipped = true;
                break;
            }
        }
        if (collapseFlipped) {
            renderDay(d, today, false);
            return;
        }
        for (DayCardRef ref : cardsByDay.get(d)) {
            if (ref.stacked) {
                double width = Math.max(16.0, colWidth - 4.0);
                ref.card.setLayoutX(2.0);
                ref.card.setPrefWidth(width);
                ref.card.setMaxWidth(width);
                updateCardClipWidth(ref.card, width);
            } else {
                double xGap = 3.0;
                double laneWidth = Math.max(16.0, (colWidth - xGap * (ref.totalLanes + 1)) / ref.totalLanes);
                double x = xGap + ref.lane * (laneWidth + xGap);
                ref.card.setLayoutX(x);
                ref.card.setPrefWidth(laneWidth);
                ref.card.setMaxWidth(laneWidth);
                updateCardClipWidth(ref.card, laneWidth);
                if (ref.titleLabel != null && !ref.compactHeight) {
                    ref.titleLabel.setWrapText(laneWidth >= 85.0);
                }
            }
        }
        if (weekStart.plusDays(d).equals(today)) {
            nowLine.setEndX(colWidth);
        }
    }

    private void addNowLine(StackPane column, Pane layer) {
        LocalTime now = LocalTime.now();
        double y = ((now.getHour() * 60.0 + now.getMinute()) / 60.0) * hourHeight;
        double width = column.getWidth();
        if (width <= 0) {
            width = 120.0;
        }
        nowLine.setStartY(y);
        nowLine.setEndY(y);
        nowLine.setEndX(width);
        nowDot.setCenterX(4.0);
        nowDot.setCenterY(y);
        layer.getChildren().addAll(nowLine, nowDot);
    }

    private List<List<DaySlice>> collectWeekSlices(LocalDate start) {
        List<List<DaySlice>> byDay = new ArrayList<>(7);
        for (int d = 0; d < 7; d++) {
            byDay.add(new ArrayList<>());
        }
        LocalDate end = start.plusDays(7);
        for (CalendarEvent event : currentEvents) {
            LocalDateTime evStart = event.getStartTime();
            LocalDateTime evEnd = event.getEndTime();
            if (!evEnd.isAfter(start.atStartOfDay()) || !evStart.isBefore(end.atStartOfDay())) {
                continue;
            }
            LocalDate evStartDate = evStart.toLocalDate();
            LocalDate evEndDate = evEnd.toLocalDate();
            if (evEnd.toLocalTime().equals(LocalTime.MIDNIGHT) && evEndDate.isAfter(evStartDate)) {
                evEndDate = evEndDate.minusDays(1);
            }
            int firstDayIdx = (int) Math.max(0L, java.time.temporal.ChronoUnit.DAYS.between(start, evStartDate));
            int lastDayIdx = (int) Math.min(6L, java.time.temporal.ChronoUnit.DAYS.between(start, evEndDate));
            for (int d = firstDayIdx; d <= lastDayIdx; d++) {
                LocalDate day = start.plusDays(d);
                long startMin;
                if (evStartDate.isBefore(day)) {
                    startMin = 0L;
                } else {
                    startMin = evStart.getHour() * 60L + evStart.getMinute();
                }
                long endMin;
                if (evEndDate.isAfter(day) || (evEndDate.equals(day) && evEnd.toLocalTime().equals(LocalTime.MIDNIGHT) && evEnd.isAfter(day.atStartOfDay()))) {
                    endMin = 24L * 60L;
                } else {
                    endMin = evEnd.getHour() * 60L + evEnd.getMinute();
                }
                if (endMin > startMin) {
                    byDay.get(d).add(new DaySlice(event, startMin, endMin));
                }
            }
        }
        for (int d = 0; d < 7; d++) {
            List<DaySlice> daySlices = byDay.get(d);
            if (daySlices.size() > 1) {
                daySlices.sort(Comparator.comparingLong((DaySlice s) -> s.startMin).thenComparingLong(s -> s.endMin));
            }
        }
        return byDay;
    }

    private void layoutDaySlices(int dayIndex, StackPane column, Pane layer, List<DaySlice> slices, LocalDate day) {
        if (slices.isEmpty()) {
            return;
        }
        double colWidth = column.getWidth();
        if (colWidth <= 0) {
            colWidth = 120.0;
        }

        List<DayCardRef> dayRefs = cardsByDay.get(dayIndex);
        List<ClusterMeta> dayClusterMetas = clustersByDay.get(dayIndex);

        List<long[]> intervals = new ArrayList<>(slices.size());
        for (DaySlice slice : slices) {
            intervals.add(new long[]{slice.startMin, slice.endMin});
        }
        List<CalendarGridMath.ClusterRange> clusters = CalendarGridMath.computeVisualClusters(intervals, hourHeight);

        for (CalendarGridMath.ClusterRange cluster : clusters) {
            List<DaySlice> clusterSlices = slices.subList(cluster.getStartIndex(), cluster.getEndIndexExclusive());
            List<CalendarEvent> clusterEvents = new ArrayList<>(clusterSlices.size());
            for (DaySlice slice : clusterSlices) {
                clusterEvents.add(slice.event);
            }
            List<CalendarEvent> immutableGroup = Collections.unmodifiableList(clusterEvents);

            boolean collapsed = CalendarGridMath.shouldCollapseCluster(clusterSlices.size(), colWidth);
            dayClusterMetas.add(new ClusterMeta(clusterSlices.size(), collapsed));

            if (collapsed) {
                VBox stackBox = buildStackCard(cluster, immutableGroup, colWidth);
                renderedCards.add(stackBox);
                dayRefs.add(new DayCardRef(stackBox, null, true, 0, 1, null, false));
                layer.getChildren().add(stackBox);
                continue;
            }

            List<Long> laneEnds = new ArrayList<>();
            for (DaySlice slice : clusterSlices) {
                int assignedLane = -1;
                for (int lane = 0; lane < laneEnds.size(); lane++) {
                    if (laneEnds.get(lane) <= slice.startMin) {
                        assignedLane = lane;
                        laneEnds.set(lane, slice.endMin);
                        break;
                    }
                }
                if (assignedLane < 0) {
                    assignedLane = laneEnds.size();
                    laneEnds.add(slice.endMin);
                }
                slice.lane = assignedLane;
            }

            int totalLanes = Math.max(1, laneEnds.size());
            for (DaySlice slice : clusterSlices) {
                double xGap = 3.0;
                double laneWidth = (colWidth - xGap * (totalLanes + 1)) / totalLanes;
                if (laneWidth < 16.0) {
                    laneWidth = 16.0;
                }
                double x = xGap + slice.lane * (laneWidth + xGap);
                double y = (slice.startMin / 60.0) * hourHeight;
                double height = ((slice.endMin - slice.startMin) / 60.0) * hourHeight;
                if (height < CalendarGridMath.MIN_EVENT_CARD_HEIGHT_PX) {
                    height = CalendarGridMath.MIN_EVENT_CARD_HEIGHT_PX;
                }

                PooledEventCard pooled = cardPool.pollLast();
                if (pooled == null) {
                    pooled = new PooledEventCard();
                }
                pooled.bind(
                        slice,
                        day,
                        x,
                        y,
                        laneWidth,
                        height,
                        resolveEventColorClass(slice.event),
                        isSameOccurrence(selectedEvent, slice.event),
                        immutableGroup
                );
                renderedCards.add(pooled.box);
                dayRefs.add(new DayCardRef(pooled.box, pooled, false, slice.lane, totalLanes, pooled.titleLabel, height < 34.0));
                layer.getChildren().add(pooled.box);
            }
        }
    }

    private VBox buildStackCard(CalendarGridMath.ClusterRange cluster,
                                List<CalendarEvent> clusterEvents,
                                double colWidth) {
        double x = 2.0;
        double width = Math.max(16.0, colWidth - 4.0);
        double y = (cluster.getStartMin() / 60.0) * hourHeight;
        double height = ((cluster.getEndMin() - cluster.getStartMin()) / 60.0) * hourHeight;
        if (height < CalendarGridMath.MIN_EVENT_CARD_HEIGHT_PX) {
            height = CalendarGridMath.MIN_EVENT_CARD_HEIGHT_PX;
        }

        VBox box = new VBox(2);
        box.setMinWidth(0.0);
        box.setUserData(clusterEvents);
        box.getStyleClass().addAll("event-block", "event-stack-block");
        for (CalendarEvent event : clusterEvents) {
            if (isSameOccurrence(selectedEvent, event)) {
                box.getStyleClass().add("event-selected");
                break;
            }
        }

        Label countBadge = new Label(clusterEvents.size() + " events");
        countBadge.getStyleClass().add("event-stack-badge");
        countBadge.setMinWidth(0.0);

        String spanText = TimeDisplayFormat.formatRange(
                CalendarGridMath.minutesToTime((int) cluster.getStartMin()),
                CalendarGridMath.minutesToTime((int) cluster.getEndMin()),
                use24HourFormat);

        if (height < 38.0) {
            Label compactTitle = new Label(clusterEvents.get(0).getTitle());
            compactTitle.getStyleClass().add("event-title");
            compactTitle.setWrapText(false);
            compactTitle.setMinWidth(0.0);
            HBox topRow = new HBox(5, countBadge, compactTitle);
            topRow.setMinWidth(0.0);
            topRow.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(topRow);
        } else {
            Label spanLabel = new Label(spanText);
            spanLabel.getStyleClass().add("event-time");
            spanLabel.setMinWidth(0.0);
            HBox topRow = new HBox(5, countBadge, spanLabel);
            topRow.setMinWidth(0.0);
            topRow.setAlignment(Pos.CENTER_LEFT);

            int extraCount = clusterEvents.size() - 1;
            Label previewTitle = new Label(clusterEvents.get(0).getTitle() + " (+" + extraCount + " more)");
            previewTitle.getStyleClass().add("event-title");
            previewTitle.setWrapText(false);
            previewTitle.setMinWidth(0.0);
            box.getChildren().addAll(topRow, previewTitle);
        }

        StringBuilder tip = new StringBuilder();
        for (CalendarEvent event : clusterEvents) {
            if (tip.length() > 0) {
                tip.append('\n');
            }
            tip.append(TimeDisplayFormat.formatRange(event.getStartTime(), event.getEndTime(), use24HourFormat))
                    .append(' ')
                    .append(event.getTitle());
        }
        tip.append("\n\nClick to view & manage all on the right");
        Tooltip.install(box, new Tooltip(tip.toString()));

        box.setLayoutX(x);
        box.setLayoutY(y);
        box.setMinHeight(0.0);
        box.setPrefWidth(width);
        box.setMaxWidth(width);
        box.setPrefHeight(height);
        box.setMaxHeight(height);
        applyCardClip(box, width, height);

        box.setOnMouseClicked(ev -> {
            if (ev.getButton() != MouseButton.PRIMARY) {
                return;
            }
            ev.consume();
            if (onEventGroupActivated != null) {
                onEventGroupActivated.accept(clusterEvents, box);
            } else if (onEventGroupSelected != null) {
                onEventGroupSelected.accept(clusterEvents);
            } else if (onEventSelected != null && !clusterEvents.isEmpty()) {
                onEventSelected.accept(clusterEvents.get(0));
            }
        });
        return box;
    }

    private void applyCardClip(Region card, double width, double height) {
        Rectangle clip = new Rectangle(Math.max(0.0, width), Math.max(0.0, height));
        card.setClip(clip);
    }

    private void updateCardClipWidth(Region card, double width) {
        if (card.getClip() instanceof Rectangle clip) {
            clip.setWidth(Math.max(0.0, width));
        }
    }

    private final class PooledEventCard {
        final VBox box = new VBox(1);
        final Label titleLabel = new Label();
        final Label timeLabel = new Label();
        final Rectangle clip = new Rectangle();
        Tooltip lazyTooltip;
        String tooltipText = "";
        String boundColorClass = "";
        boolean boundSelected;
        boolean compactMode;
        boolean childrenInitialized;

        CalendarEvent event;
        DaySlice slice;
        LocalDate day;
        boolean canDragTiming;
        List<CalendarEvent> clusterEvents;

        boolean draggingPrimary;
        boolean resizing;
        boolean moved;
        double pressSceneY;
        int newStartMin;
        int newEndMin;
        int lastDraggedStart;
        int lastDraggedEnd;

        PooledEventCard() {
            box.setMinWidth(0.0);
            box.setMinHeight(0.0);
            box.getStyleClass().add("event-block");
            box.setClip(clip);

            titleLabel.getStyleClass().add("event-title");
            titleLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
            titleLabel.setMinWidth(0.0);

            timeLabel.getStyleClass().add("event-time");
            timeLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
            timeLabel.setMinWidth(0.0);

            box.setOnMouseEntered(ev -> {
                if (event == null) {
                    return;
                }
                box.toFront();
                if (lazyTooltip == null) {
                    lazyTooltip = new Tooltip(tooltipText);
                    Tooltip.install(box, lazyTooltip);
                } else if (!tooltipText.equals(lazyTooltip.getText())) {
                    lazyTooltip.setText(tooltipText);
                }
            });

            box.setOnMouseMoved(ev -> {
                if (!canDragTiming) {
                    box.setCursor(Cursor.HAND);
                    return;
                }
                if (ev.getY() >= box.getHeight() - RESIZE_HANDLE_PX) {
                    box.setCursor(Cursor.S_RESIZE);
                } else {
                    box.setCursor(Cursor.OPEN_HAND);
                }
            });

            box.setOnMousePressed(ev -> {
                if (event == null || slice == null || ev.getButton() != MouseButton.PRIMARY) {
                    draggingPrimary = false;
                    return;
                }
                ev.consume();
                draggingPrimary = true;
                pressSceneY = ev.getSceneY();
                moved = false;
                newStartMin = (int) slice.startMin;
                newEndMin = (int) slice.endMin;
                lastDraggedStart = (int) slice.startMin;
                lastDraggedEnd = (int) slice.endMin;
                resizing = canDragTiming && ev.getY() >= box.getHeight() - RESIZE_HANDLE_PX;
            });

            box.setOnMouseDragged(ev -> {
                if (event == null || slice == null || !canDragTiming || !draggingPrimary
                        || ev.getButton() == MouseButton.SECONDARY
                        || ev.getButton() == MouseButton.MIDDLE
                        || (!ev.isPrimaryButtonDown() && ev.getButton() != MouseButton.PRIMARY)) {
                    return;
                }
                ev.consume();
                double deltaY = ev.getSceneY() - pressSceneY;
                if (Math.abs(deltaY) < 4.0 && !moved) {
                    return;
                }
                moved = true;
                int deltaMinutes = CalendarGridMath.snapMinutes15((int) Math.round((deltaY / hourHeight) * 60.0));

                int candStart;
                int candEnd;
                if (resizing) {
                    candStart = (int) slice.startMin;
                    candEnd = CalendarGridMath.computeResizeEnd((int) slice.startMin, (int) slice.endMin, deltaMinutes);
                } else {
                    int[] movedRange = CalendarGridMath.computeDragMoveRange((int) slice.startMin, (int) slice.endMin, deltaMinutes);
                    candStart = movedRange[0];
                    candEnd = movedRange[1];
                }

                if (candStart == lastDraggedStart && candEnd == lastDraggedEnd) {
                    return;
                }
                lastDraggedStart = candStart;
                lastDraggedEnd = candEnd;
                newStartMin = candStart;
                newEndMin = candEnd;

                double nextY = (candStart / 60.0) * hourHeight;
                double nextH = Math.max(18.0, ((candEnd - candStart) / 60.0) * hourHeight);
                box.setLayoutY(nextY);
                box.setPrefHeight(nextH);
                box.setMaxHeight(nextH);
                clip.setHeight(nextH);
                timeLabel.setText(TimeDisplayFormat.formatRange(
                        CalendarGridMath.minutesToTime(candStart),
                        CalendarGridMath.minutesToTime(candEnd),
                        use24HourFormat));
            });

            box.setOnMouseReleased(ev -> {
                if (event == null || slice == null || ev.getButton() != MouseButton.PRIMARY) {
                    return;
                }
                draggingPrimary = false;
                ev.consume();
                CalendarEvent currentEventRef = event;
                DaySlice currentSliceRef = slice;
                LocalDate currentDayRef = day;
                List<CalendarEvent> currentClusterRef = clusterEvents;
                if (moved && canDragTiming && (newStartMin != currentSliceRef.startMin || newEndMin != currentSliceRef.endMin)) {
                    CalendarEvent updated = new CalendarEvent(
                            currentEventRef.getId(),
                            currentEventRef.getUid(),
                            currentEventRef.getTitle(),
                            currentDayRef.atTime(CalendarGridMath.minutesToTime(newStartMin)),
                            currentDayRef.atTime(CalendarGridMath.minutesToTime(newEndMin)),
                            currentEventRef.getCategory(),
                            currentEventRef.getSource(),
                            currentEventRef.getNotes(),
                            currentEventRef.getCalendarId(),
                            currentEventRef.getColor()
                    );
                    if (onEventTimesChanged != null) {
                        onEventTimesChanged.accept(updated);
                    }
                    return;
                }
                box.toFront();
                if (currentClusterRef != null && currentClusterRef.size() > 1 && onEventGroupSelected != null) {
                    if (onEventSelected != null) {
                        onEventSelected.accept(currentEventRef);
                    }
                    onEventGroupSelected.accept(currentClusterRef);
                } else if (onEventSelected != null) {
                    onEventSelected.accept(currentEventRef);
                }
                if (ev.getClickCount() == 2 && onEventEditRequested != null) {
                    Platform.runLater(() -> onEventEditRequested.accept(currentEventRef));
                }
            });
        }

        void bind(DaySlice nextSlice,
                  LocalDate nextDay,
                  double x,
                  double y,
                  double width,
                  double height,
                  String colorClass,
                  boolean selected,
                  List<CalendarEvent> nextClusterEvents) {
            this.slice = nextSlice;
            this.event = nextSlice.event;
            this.day = nextDay;
            this.clusterEvents = nextClusterEvents;
            this.canDragTiming = event.getId() > 0
                    && event.getStartTime().toLocalDate().equals(event.getEndTime().toLocalDate());
            this.draggingPrimary = false;
            this.moved = false;
            this.resizing = false;
            this.newStartMin = (int) nextSlice.startMin;
            this.newEndMin = (int) nextSlice.endMin;
            this.lastDraggedStart = (int) nextSlice.startMin;
            this.lastDraggedEnd = (int) nextSlice.endMin;

            box.setUserData(event);
            if (!colorClass.equals(boundColorClass)) {
                if (!boundColorClass.isEmpty()) {
                    box.getStyleClass().remove(boundColorClass);
                }
                box.getStyleClass().add(colorClass);
                boundColorClass = colorClass;
            }
            if (selected != boundSelected) {
                if (selected) {
                    box.getStyleClass().add("event-selected");
                } else {
                    box.getStyleClass().remove("event-selected");
                }
                boundSelected = selected;
            }

            String timeRange = TimeDisplayFormat.formatRange(event.getStartTime(), event.getEndTime(), use24HourFormat);
            boolean nextCompact = height < 34.0;
            if (!childrenInitialized || nextCompact != compactMode) {
                if (nextCompact) {
                    box.getChildren().setAll(titleLabel);
                } else {
                    box.getChildren().setAll(titleLabel, timeLabel);
                }
                compactMode = nextCompact;
                childrenInitialized = true;
            }
            if (nextCompact) {
                titleLabel.setText(event.getTitle() + " · " + timeRange);
                titleLabel.setWrapText(false);
            } else {
                titleLabel.setText(event.getTitle());
                titleLabel.setWrapText(width >= 85.0);
                timeLabel.setText(timeRange);
            }

            String hint = "double-click to edit";
            if (canDragTiming) {
                hint = "double-click to edit, drag to move/resize";
            } else if (event.getSource() == EventSource.RECURRING) {
                hint = "double-click to edit recurring rule";
            }
            this.tooltipText = event.getTitle() + " (" + timeRange + ") — " + hint;
            if (lazyTooltip != null && !this.tooltipText.equals(lazyTooltip.getText())) {
                lazyTooltip.setText(this.tooltipText);
            }

            box.setLayoutX(x);
            box.setLayoutY(y);
            box.setPrefWidth(width);
            box.setMaxWidth(width);
            box.setPrefHeight(height);
            box.setMaxHeight(height);
            clip.setWidth(Math.max(0.0, width));
            clip.setHeight(Math.max(0.0, height));
        }

        void resetForPool() {
            this.draggingPrimary = false;
            this.moved = false;
            this.resizing = false;
            this.event = null;
            this.slice = null;
            this.day = null;
            this.clusterEvents = null;
            box.setUserData(null);
        }
    }

    private double clampY(double y) {
        return Math.max(0.0, Math.min(dayGridHeight() - 1.0, y));
    }

    private String resolveEventColorClass(CalendarEvent event) {
        if (event.getColor() != null && event.getColor() != EventColor.DEFAULT) {
            return event.getColor().getStyleClass();
        }
        EventColor layerColor = calendarColors.get(event.getCalendarId());
        if (layerColor != null && layerColor != EventColor.DEFAULT) {
            return layerColor.getStyleClass();
        }
        return EventColor.fallbackForCategory(event.getCategory()).getStyleClass();
    }

    private static final class DayHeaderCellBox extends StackPane {
        final Label nameLabel;
        final Label numLabel;
        private boolean stacked;
        private double spacing = 4.0;

        DayHeaderCellBox(Label nameLabel, Label numLabel) {
            this.nameLabel = nameLabel;
            this.numLabel = numLabel;
            getStyleClass().addAll("day-header-cell", "day-header-label");
            setAlignment(Pos.CENTER);
            setMinWidth(0);
            getChildren().addAll(nameLabel, numLabel);
        }

        boolean setMode(boolean stacked, double spacing) {
            if (this.stacked == stacked && Math.abs(this.spacing - spacing) <= 0.01) {
                return false;
            }
            this.stacked = stacked;
            this.spacing = spacing;
            requestLayout();
            return true;
        }

        @Override
        protected double computeMinWidth(double height) {
            double hInsets = snappedLeftInset() + snappedRightInset();
            double nameMin = Math.max(0.0, nameLabel.minWidth(-1));
            double numMin = Math.max(0.0, numLabel.minWidth(-1));
            if (stacked) {
                return hInsets + Math.max(nameMin, numMin);
            }
            return hInsets + nameMin + spacing + numMin;
        }

        @Override
        protected double computePrefWidth(double height) {
            double hInsets = snappedLeftInset() + snappedRightInset();
            double nameW = Math.max(0.0, nameLabel.prefWidth(-1));
            double numW = Math.max(0.0, numLabel.prefWidth(-1));
            if (stacked) {
                return hInsets + Math.max(nameW, numW);
            }
            return hInsets + nameW + spacing + numW;
        }

        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override
        protected double computePrefHeight(double width) {
            double vInsets = snappedTopInset() + snappedBottomInset();
            double nameH = Math.max(0.0, nameLabel.prefHeight(-1));
            double numH = Math.max(0.0, numLabel.prefHeight(-1));
            if (stacked) {
                return vInsets + nameH + spacing + numH;
            }
            return vInsets + Math.max(nameH, numH);
        }

        @Override
        protected void layoutChildren() {
            double left = snappedLeftInset();
            double right = snappedRightInset();
            double top = snappedTopInset();
            double bottom = snappedBottomInset();
            double availW = Math.max(0.0, getWidth() - left - right);
            double availH = Math.max(0.0, getHeight() - top - bottom);

            double namePrefW = Math.max(0.0, nameLabel.prefWidth(-1));
            double numPrefW = Math.max(0.0, numLabel.prefWidth(-1));

            if (stacked) {
                double nameW = Math.min(namePrefW, availW);
                double numW = Math.min(numPrefW, availW);
                double nameH = Math.max(0.0, nameLabel.prefHeight(nameW));
                double numH = Math.max(0.0, numLabel.prefHeight(numW));
                double totalH = nameH + spacing + numH;
                double startY = top + Math.max(0.0, (availH - totalH) / 2.0);
                double nameX = left + Math.max(0.0, (availW - nameW) / 2.0);
                double numX = left + Math.max(0.0, (availW - numW) / 2.0);
                nameLabel.resizeRelocate(snapPositionX(nameX), snapPositionY(startY), snapSizeX(nameW), snapSizeY(nameH));
                numLabel.resizeRelocate(snapPositionX(numX), snapPositionY(startY + nameH + spacing), snapSizeX(numW), snapSizeY(numH));
            } else {
                double numMinW = Math.max(0.0, numLabel.minWidth(-1));
                double numW = Math.min(numPrefW, Math.max(numMinW, availW));
                double nameW = Math.min(namePrefW, Math.max(0.0, availW - spacing - numW));
                double totalW = nameW + spacing + numW;
                double startX = left + Math.max(0.0, (availW - totalW) / 2.0);
                double nameH = Math.max(0.0, nameLabel.prefHeight(nameW));
                double numH = Math.max(0.0, numLabel.prefHeight(numW));
                double nameY = top + Math.max(0.0, (availH - nameH) / 2.0);
                double numY = top + Math.max(0.0, (availH - numH) / 2.0);
                nameLabel.resizeRelocate(snapPositionX(startX), snapPositionY(nameY), snapSizeX(nameW), snapSizeY(nameH));
                numLabel.resizeRelocate(snapPositionX(startX + nameW + spacing), snapPositionY(numY), snapSizeX(numW), snapSizeY(numH));
            }
        }
    }

    private static final class DayHeaderCell {
        final DayHeaderCellBox cell;
        final Label nameLabel;
        final Label numLabel;

        DayHeaderCell(DayHeaderCellBox cell, Label nameLabel, Label numLabel) {
            this.cell = cell;
            this.nameLabel = nameLabel;
            this.numLabel = numLabel;
        }
    }

    private static final class DayCardRef {
        final VBox card;
        final PooledEventCard pooledCard;
        final boolean stacked;
        final int lane;
        final int totalLanes;
        final Label titleLabel;
        final boolean compactHeight;

        DayCardRef(VBox card,
                   PooledEventCard pooledCard,
                   boolean stacked,
                   int lane,
                   int totalLanes,
                   Label titleLabel,
                   boolean compactHeight) {
            this.card = card;
            this.pooledCard = pooledCard;
            this.stacked = stacked;
            this.lane = lane;
            this.totalLanes = totalLanes;
            this.titleLabel = titleLabel;
            this.compactHeight = compactHeight;
        }
    }

    private static final class ClusterMeta {
        final int sliceCount;
        final boolean collapsed;

        ClusterMeta(int sliceCount, boolean collapsed) {
            this.sliceCount = sliceCount;
            this.collapsed = collapsed;
        }
    }

    private static class DaySlice {
        final CalendarEvent event;
        final long startMin;
        final long endMin;
        int lane;

        DaySlice(CalendarEvent event, long startMin, long endMin) {
            this.event = event;
            this.startMin = startMin;
            this.endMin = endMin;
        }
    }
}
