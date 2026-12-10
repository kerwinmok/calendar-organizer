package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.LectureRenderModel;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.service.AppExecutors;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.util.Duration;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class LectureRenderPane extends BorderPane {

    private static final double MIN_ZOOM = 0.5;
    private static final double MAX_ZOOM = 2.5;
    private static final double ZOOM_STEP = 0.15;
    private static final double BASE_ZOOM_WIDTH = 720.0;
    private static final int MAX_TEXT_CACHE_ENTRIES = 8;
    private static final int MAX_IMAGE_CACHE_ENTRIES = 4;
    private static final int MAX_PPTX_SLIDE_CACHE_ENTRIES = 12;

    private final CourseManager courseManager;
    private final CourseFilePreviewer previewer;
    private final AtomicLong loadSeq = new AtomicLong(0L);

    private final Map<Path, String> textCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Path, String> eldest) {
                    return size() > MAX_TEXT_CACHE_ENTRIES;
                }
            }
    );

    private final Map<Path, Image> imageCache = Collections.synchronizedMap(
            new LinkedHashMap<>(12, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Path, Image> eldest) {
                    return size() > MAX_IMAGE_CACHE_ENTRIES;
                }
            }
    );

    private final Map<String, String> pptxSlideCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX_PPTX_SLIDE_CACHE_ENTRIES;
                }
            }
    );

    private final Label titleLabel = new Label("Lecture");
    private final ComboBox<LectureRenderModel.Scope> scopeBox = new ComboBox<>();
    private final Button refreshBtn = new Button("↻");
    private final Button fullScreenBtn = new Button("Full");
    private final Button closeBtn = new Button("✕ Close");

    private final Button prevFileBtn = new Button("<");
    private final ComboBox<CourseItem> filePickerBox = new ComboBox<>();
    private final Button nextFileBtn = new Button(">");
    private final Label summaryLabel = new Label("");
    private final Tooltip summaryTooltip = new Tooltip("");
    private final Button zoomOutBtn = new Button("-");
    private final Button zoomInBtn = new Button("+");
    private final Button zoomFitBtn = new Button("Fit");

    private final ProgressBar renderProgressBar = new ProgressBar(0.0);
    private final Timeline progressSmoothTimeline = new Timeline();
    private final Timeline progressCreepTimeline = new Timeline();
    private final PauseTransition progressHideDelay = new PauseTransition(Duration.millis(130));
    private final PauseTransition postBuildSettleDelay = new PauseTransition(Duration.millis(70));
    private boolean buildInProgress;
    private int activeRenderTasks;
    private int completedRenderTasks;
    private int renderBatchTotal;

    private final ListView<LectureRenderModel.RenderEntry> entriesListView = new ListView<>();
    private final StackPane contentHost = new StackPane();
    private final Label emptyPlaceholder = new Label("Select a course and click Render to view lectures.");
    private final Map<RenderCell, Boolean> activeCells = new WeakHashMap<>();
    private final Set<CourseItem> expandingItems = new LinkedHashSet<>();

    private Course currentCourse;
    private CourseSection currentSection = CourseSection.LECTURES;
    private CourseItem preferredItem;
    private CourseSortOrder currentSortOrder = CourseSortOrder.NAME_ASC;
    private List<CourseItem> pickerItems = List.of();
    private Map<CourseItem, Integer> itemStartIndices = Map.of();

    private boolean zoomFit = true;
    private double zoomFactor = 1.0;
    private boolean updatingPicker;
    private final PauseTransition pickerSyncDebounce = new PauseTransition(Duration.millis(120));
    private final PauseTransition resizeDebounce = new PauseTransition(Duration.millis(180));
    private double lastMeasuredWidth = -1.0;
    private boolean fullScreenActive;
    private boolean embeddedMode;
    private HBox toolbarRef;
    private HBox zoomGroupRef;

    private Consumer<Boolean> onFullScreenToggle;
    private Runnable onCloseRequested;
    private Consumer<String> onStatusChanged;
    private Consumer<LectureRenderModel.RenderLoadProgress> onLoadProgress;

    public LectureRenderPane(CourseManager courseManager, CourseFilePreviewer previewer) {
        this.courseManager = courseManager;
        this.previewer = previewer;
        this.pickerSyncDebounce.setOnFinished(e -> syncPickerToTopVisibleCell());
        getStyleClass().add("render-pane");
        setMinWidth(190);

        setTop(buildToolbar());
        configureListView();

        renderProgressBar.setId("renderProgressBar");
        renderProgressBar.getStyleClass().add("render-progress-bar");
        renderProgressBar.setMinWidth(0.0);
        renderProgressBar.setPrefWidth(0.0);
        renderProgressBar.setMaxWidth(Double.MAX_VALUE);
        renderProgressBar.setMinHeight(3.0);
        renderProgressBar.setPrefHeight(3.0);
        renderProgressBar.setMaxHeight(3.0);
        renderProgressBar.setVisible(false);
        renderProgressBar.setManaged(false);

        contentHost.getChildren().setAll(entriesListView, renderProgressBar);
        StackPane.setAlignment(renderProgressBar, Pos.TOP_CENTER);
        contentHost.widthProperty().addListener((obs, oldW, newW) -> syncProgressBarWidthToHost());
        setCenter(contentHost);
    }

    private HBox buildToolbar() {
        titleLabel.getStyleClass().add("section-heading");
        titleLabel.setMinWidth(0);
        titleLabel.setMaxWidth(115);
        titleLabel.setTextOverrun(OverrunStyle.ELLIPSIS);

        prevFileBtn.setMinWidth(Region.USE_PREF_SIZE);
        prevFileBtn.setOnAction(e -> stepPickerFile(-1));
        nextFileBtn.setMinWidth(Region.USE_PREF_SIZE);
        nextFileBtn.setOnAction(e -> stepPickerFile(1));

        filePickerBox.setMaxWidth(260);
        filePickerBox.setMinWidth(50);
        filePickerBox.setPrefWidth(130);
        HBox.setHgrow(filePickerBox, Priority.ALWAYS);
        filePickerBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CourseItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText("[" + item.getSection().getLabel() + "] " + item.getFileName());
                }
            }
        });
        filePickerBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CourseItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("No files");
                } else {
                    setText("[" + item.getSection().getLabel() + "] " + item.getFileName());
                }
            }
        });
        filePickerBox.setOnAction(e -> {
            if (updatingPicker) {
                return;
            }
            CourseItem chosen = filePickerBox.getValue();
            if (chosen != null) {
                jumpToCourseItem(chosen);
            }
        });

        scopeBox.getItems().setAll(LectureRenderModel.Scope.values());
        scopeBox.setValue(LectureRenderModel.Scope.ALL_IN_COURSE);
        scopeBox.setMinWidth(62);
        scopeBox.setPrefWidth(98);
        scopeBox.setOnAction(e -> reloadCurrentContext());

        summaryLabel.getStyleClass().add("dim-label");
        summaryLabel.setMinWidth(Region.USE_PREF_SIZE);
        summaryLabel.setTooltip(summaryTooltip);

        zoomOutBtn.getStyleClass().add("lc-segment");
        zoomOutBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomOutBtn.setOnAction(e -> adjustZoom(-ZOOM_STEP));

        zoomFitBtn.getStyleClass().add("lc-segment");
        zoomFitBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomFitBtn.setTooltip(new Tooltip("Reset zoom to Fit width"));
        zoomFitBtn.setOnAction(e -> resetZoomToFit());

        zoomInBtn.getStyleClass().add("lc-segment");
        zoomInBtn.setMinWidth(Region.USE_PREF_SIZE);
        zoomInBtn.setOnAction(e -> adjustZoom(ZOOM_STEP));

        HBox zoomGroup = new HBox(2, zoomOutBtn, zoomFitBtn, zoomInBtn);
        zoomGroup.getStyleClass().add("lc-segment-group");
        zoomGroup.setAlignment(Pos.CENTER);
        zoomGroup.setMinWidth(Region.USE_PREF_SIZE);
        this.zoomGroupRef = zoomGroup;

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.SOMETIMES);

        refreshBtn.setMinWidth(Region.USE_PREF_SIZE);
        refreshBtn.setTooltip(new Tooltip("Refresh rendered files"));
        refreshBtn.setOnAction(e -> reloadCurrentContext());

        fullScreenBtn.setMinWidth(Region.USE_PREF_SIZE);
        fullScreenBtn.setTooltip(new Tooltip("Toggle Full Screen (F11)"));
        fullScreenBtn.setOnAction(e -> {
            if (onFullScreenToggle != null) {
                onFullScreenToggle.accept(!fullScreenActive);
            }
        });

        closeBtn.setId("renderPaneCloseBtn");
        closeBtn.getStyleClass().add("render-close-btn");
        closeBtn.setMinWidth(Region.USE_PREF_SIZE);
        closeBtn.setTooltip(new Tooltip("Close Render pane"));
        closeBtn.setOnAction(e -> {
            if (onCloseRequested != null) {
                onCloseRequested.run();
            }
        });

        HBox toolbar = new HBox(
                4,
                titleLabel,
                prevFileBtn,
                filePickerBox,
                nextFileBtn,
                scopeBox,
                summaryLabel,
                zoomGroup,
                spacer,
                refreshBtn,
                fullScreenBtn,
                closeBtn
        );
        toolbar.setMinWidth(0);
        toolbar.getStyleClass().addAll("lc-subbar", "render-toolbar");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.widthProperty().addListener((obs, oldW, newW) -> updateResponsiveToolbarVisibility(newW.doubleValue()));
        this.toolbarRef = toolbar;

        updatePickerButtons();
        updateZoomReadout();
        return toolbar;
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        if (w > 0.0 && toolbarRef != null) {
            updateResponsiveToolbarVisibility(w);
        }
        super.layoutChildren();
        syncProgressBarWidthToHost();
        syncActiveCellsGeometry();
    }

    private void updateResponsiveToolbarVisibility(double toolbarWidth) {
        boolean knownWidth = toolbarWidth > 0.0;
        boolean showTitle = !embeddedMode && (!knownWidth || toolbarWidth >= 500.0);
        boolean showSummary = !knownWidth || toolbarWidth >= 500.0;
        boolean showFullScreen = !embeddedMode && (!knownWidth || toolbarWidth >= 435.0);
        boolean showClose = !embeddedMode;
        boolean showRefresh = !knownWidth || (embeddedMode ? toolbarWidth >= 230.0 : toolbarWidth >= 320.0);
        boolean showPrevNext = !knownWidth || (embeddedMode ? toolbarWidth >= 275.0 : toolbarWidth >= 345.0);
        boolean showZoom = !knownWidth || (embeddedMode ? toolbarWidth >= 230.0 : toolbarWidth >= 280.0);

        setToolbarNodeShown(titleLabel, showTitle);
        setToolbarNodeShown(summaryLabel, showSummary);
        setToolbarNodeShown(fullScreenBtn, showFullScreen);
        setToolbarNodeShown(closeBtn, showClose);
        setToolbarNodeShown(refreshBtn, showRefresh);
        setToolbarNodeShown(prevFileBtn, showPrevNext);
        setToolbarNodeShown(nextFileBtn, showPrevNext);
        if (zoomGroupRef != null) {
            setToolbarNodeShown(zoomGroupRef, showZoom);
        }

        boolean compactPickers = knownWidth && toolbarWidth < 435.0;
        double pickerMin = compactPickers ? 34.0 : (embeddedMode ? 40.0 : 50.0);
        double pickerPref = compactPickers ? 90.0 : 130.0;
        double scopeMin = compactPickers ? 44.0 : (embeddedMode ? 55.0 : 62.0);
        double scopePref = compactPickers ? 72.0 : 98.0;
        if (filePickerBox.getMinWidth() != pickerMin) {
            filePickerBox.setMinWidth(pickerMin);
        }
        if (filePickerBox.getPrefWidth() != pickerPref) {
            filePickerBox.setPrefWidth(pickerPref);
        }
        if (scopeBox.getMinWidth() != scopeMin) {
            scopeBox.setMinWidth(scopeMin);
        }
        if (scopeBox.getPrefWidth() != scopePref) {
            scopeBox.setPrefWidth(scopePref);
        }
    }

    private static void setToolbarNodeShown(javafx.scene.Node node, boolean show) {
        if (node.isVisible() != show) {
            node.setVisible(show);
        }
        if (node.isManaged() != show) {
            node.setManaged(show);
        }
    }

    private void configureListView() {
        entriesListView.getStyleClass().add("pdf-pages-list");
        emptyPlaceholder.getStyleClass().add("dim-label");
        entriesListView.setPlaceholder(emptyPlaceholder);
        entriesListView.setCellFactory(list -> new RenderCell());

        entriesListView.addEventFilter(ScrollEvent.SCROLL, ev -> {
            if (ev.isControlDown() && ev.getDeltaY() != 0.0) {
                adjustZoom(ev.getDeltaY() > 0 ? ZOOM_STEP : -ZOOM_STEP);
                ev.consume();
                return;
            }
            scheduleVisiblePickerSync();
        });
        entriesListView.setOnKeyReleased(ev -> scheduleVisiblePickerSync());
        entriesListView.setOnMouseReleased(ev -> scheduleVisiblePickerSync());

        resizeDebounce.setOnFinished(e -> {
            double currentW = entriesListView.getWidth();
            if (zoomFit && !entriesListView.getItems().isEmpty()
                    && (lastMeasuredWidth < 0.0 || Math.abs(currentW - lastMeasuredWidth) >= 8.0)) {
                lastMeasuredWidth = currentW;
                entriesListView.refresh();
            }
        });
        entriesListView.widthProperty().addListener((obs, oldW, newW) -> {
            double next = newW.doubleValue();
            if (next > 0.0 && !entriesListView.getItems().isEmpty()) {
                syncActiveCellsGeometry();
            }
            if (zoomFit && !entriesListView.getItems().isEmpty()
                    && (lastMeasuredWidth < 0.0 || Math.abs(next - lastMeasuredWidth) >= 8.0)) {
                resizeDebounce.playFromStart();
            }
        });
    }

    public void setOnFullScreenToggle(Consumer<Boolean> listener) {
        this.onFullScreenToggle = listener;
    }

    public void setOnCloseRequested(Runnable listener) {
        this.onCloseRequested = listener;
    }

    public void setOnStatusChanged(Consumer<String> listener) {
        this.onStatusChanged = listener;
    }

    public void setOnLoadProgress(Consumer<LectureRenderModel.RenderLoadProgress> listener) {
        this.onLoadProgress = listener;
    }

    public void setEmbeddedMode(boolean embedded) {
        this.embeddedMode = embedded;
        setMinWidth(embedded ? 0 : 190);
        updateResponsiveToolbarVisibility(toolbarRef != null ? toolbarRef.getWidth() : 0.0);
    }

    public Course getCurrentCourse() {
        return currentCourse;
    }

    public void setFullScreenState(boolean fullScreen) {
        this.fullScreenActive = fullScreen;
        if (fullScreen) {
            fullScreenBtn.setText("Exit");
        } else {
            fullScreenBtn.setText("Full");
        }
    }

    public boolean isFullScreenActive() {
        return fullScreenActive;
    }

    public void loadCourseContext(Course course,
                                  CourseSection section,
                                  CourseItem selectedItem,
                                  CourseSortOrder sortOrder) {
        this.currentCourse = course;
        this.currentSection = section != null ? section : CourseSection.LECTURES;
        this.preferredItem = selectedItem;
        this.currentSortOrder = sortOrder != null ? sortOrder : CourseSortOrder.NAME_ASC;

        if (course != null) {
            titleLabel.setText(course.getDisplayName());
        } else {
            titleLabel.setText("Lecture Reader");
        }
        reloadCurrentContext();
    }

    public void reloadCurrentContext() {
        reloadCurrentContext(0);
    }

    private void reloadCurrentContext(int generationRetryAttempt) {
        expandingItems.clear();
        long seq = clearLocalTransientCaches();

        if (currentCourse == null) {
            resetProgressBarImmediate();
            entriesListView.getItems().clear();
            emptyPlaceholder.setText("Select a course first to render its files.");
            setPickerItems(List.of(), Map.of(), 0);
            return;
        }

        Course targetCourse = currentCourse;
        CourseSection targetSection = currentSection;
        CourseItem targetPreferred = preferredItem;
        CourseSortOrder targetSort = currentSortOrder;
        LectureRenderModel.Scope targetScope = scopeBox.getValue() != null
                ? scopeBox.getValue()
                : LectureRenderModel.Scope.ALL_IN_COURSE;

        entriesListView.getItems().clear();
        emptyPlaceholder.setText("Preparing lecture files for " + targetCourse.getDisplayName() + "...");
        summaryLabel.setText("Loading...");
        summaryTooltip.setText("Preparing lecture files...");
        beginBuildProgress(seq);

        AtomicReference<LectureRenderModel.RenderLoadProgress> latestProgress = new AtomicReference<>();
        AtomicBoolean progressUiScheduled = new AtomicBoolean(false);
        long expectedGen = previewer.getPdfRenderService().getRenderGeneration();

        try {
            AppExecutors.ioExecutor().execute(() -> {
                try {
                    List<CourseItem> items = LectureRenderModel.collectRenderableItems(
                            courseManager,
                            targetCourse,
                            targetSection,
                            targetPreferred,
                            targetSort,
                            targetScope
                    );
                    if (loadSeq.get() != seq) {
                        return;
                    }
                    LectureRenderModel.RenderBuildResult result = LectureRenderModel.buildLazyEntriesForItems(
                            items,
                            previewer,
                            targetPreferred,
                            expectedGen,
                            progress -> {
                                if (loadSeq.get() != seq) {
                                    return;
                                }
                                latestProgress.set(progress);
                                if (progressUiScheduled.compareAndSet(false, true)) {
                                    Platform.runLater(() -> {
                                        progressUiScheduled.set(false);
                                        if (loadSeq.get() != seq) {
                                            return;
                                        }
                                        LectureRenderModel.RenderLoadProgress p = latestProgress.get();
                                        if (p != null) {
                                            if (p.totalUnits() > 0) {
                                                summaryLabel.setText("Loading " + p.completedUnits() + "/" + p.totalUnits());
                                                summaryTooltip.setText("Loading " + p.completedUnits() + " of " + p.totalUnits() + " files...");
                                            }
                                            updateBuildProgress(seq, p);
                                            if (onLoadProgress != null) {
                                                onLoadProgress.accept(p);
                                            }
                                        }
                                    });
                                }
                            },
                            () -> loadSeq.get() != seq
                    );
                    if (result == null || result.isCancelled() || loadSeq.get() != seq) {
                        boolean generationChanged = previewer.getPdfRenderService().getRenderGeneration() != expectedGen;
                        Platform.runLater(() -> {
                            if (loadSeq.get() != seq) {
                                return;
                            }
                            if (generationChanged && currentCourse != null && generationRetryAttempt < 2) {
                                reloadCurrentContext(generationRetryAttempt + 1);
                                return;
                            }
                            finishBuildProgress(seq, true);
                            entriesListView.getItems().clear();
                            emptyPlaceholder.setText("Render interrupted. Click ↻ to reload.");
                            setPickerItems(List.of(), Map.of(), 0);
                            publishStatus("Render interrupted.");
                        });
                        return;
                    }
                    Platform.runLater(() -> {
                        if (loadSeq.get() != seq) {
                            return;
                        }
                        applyBuildResult(seq, result, targetPreferred);
                    });
                } catch (IOException ex) {
                    Platform.runLater(() -> {
                        if (loadSeq.get() != seq) {
                            return;
                        }
                        finishBuildProgress(seq, true);
                        entriesListView.getItems().clear();
                        emptyPlaceholder.setText("Could not load files: " + ex.getMessage());
                        setPickerItems(List.of(), Map.of(), 0);
                        publishStatus("Render failed: " + ex.getMessage());
                    });
                } catch (Throwable ex) {
                    Platform.runLater(() -> {
                        if (loadSeq.get() != seq) {
                            return;
                        }
                        finishBuildProgress(seq, true);
                        entriesListView.getItems().clear();
                        emptyPlaceholder.setText("Could not load files.");
                        setPickerItems(List.of(), Map.of(), 0);
                        publishStatus("Render failed.");
                    });
                }
            });
        } catch (Throwable rejected) {
            if (loadSeq.get() == seq) {
                resetProgressBarImmediate();
                entriesListView.getItems().clear();
                emptyPlaceholder.setText("Could not start render task.");
                setPickerItems(List.of(), Map.of(), 0);
                publishStatus("Render failed to start.");
            }
        }
    }

    private void applyBuildResult(long seq, LectureRenderModel.RenderBuildResult result, CourseItem scrollTarget) {
        if (loadSeq.get() != seq || currentCourse == null) {
            finishBuildProgress(seq, true);
            return;
        }
        if (result.getEntries().isEmpty()) {
            entriesListView.getItems().clear();
            emptyPlaceholder.setText("No lecture files in this selection.");
            setPickerItems(List.of(), Map.of(), 0);
            finishBuildProgress(seq, true);
            return;
        }

        setPickerItems(result.getPickerItems(), result.getItemStartIndices(), result.getTotalContentUnits());
        entriesListView.getItems().setAll(result.getEntries());

        CourseItem target = scrollTarget;
        if (target == null || !result.getItemStartIndices().containsKey(target)) {
            target = result.getPickerItems().get(0);
        }
        selectPickerItemSilently(target);
        Integer startIdx = result.getItemStartIndices().get(target);
        if (startIdx != null) {
            scrollToEntrySafely(startIdx, seq);
        }
        publishStatus("Rendered " + result.getPickerItems().size() + " file(s) (" + result.getTotalContentUnits() + " page/item units).");
        finishBuildProgress(seq, false);
    }

    private void animateProgressTo(double target, double millis) {
        double clamped = Math.max(0.0, Math.min(1.0, target));
        progressSmoothTimeline.stop();
        if (millis <= 0.0) {
            renderProgressBar.setProgress(clamped);
            return;
        }
        progressSmoothTimeline.getKeyFrames().setAll(
                new KeyFrame(Duration.millis(millis),
                        new KeyValue(renderProgressBar.progressProperty(), clamped, Interpolator.EASE_OUT))
        );
        progressSmoothTimeline.playFromStart();
    }

    private void beginBuildProgress(long seq) {
        if (loadSeq.get() != seq) {
            return;
        }
        progressHideDelay.stop();
        postBuildSettleDelay.stop();
        progressCreepTimeline.stop();
        progressSmoothTimeline.stop();
        buildInProgress = true;
        activeRenderTasks = 0;
        completedRenderTasks = 0;
        renderBatchTotal = 0;
        renderProgressBar.setProgress(0.0);
        syncProgressBarWidthToHost();
        renderProgressBar.setManaged(true);
        renderProgressBar.setVisible(true);
        animateProgressTo(0.12, 120.0);
    }

    private void updateBuildProgress(long seq, LectureRenderModel.RenderLoadProgress p) {
        if (loadSeq.get() != seq || !buildInProgress || p == null || p.totalUnits() <= 0) {
            return;
        }
        double ratio = Math.max(0.0, Math.min(1.0, (double) p.completedUnits() / p.totalUnits()));
        double target = 0.12 + 0.58 * ratio;
        animateProgressTo(Math.max(renderProgressBar.getProgress(), target), 90.0);
    }

    private void finishBuildProgress(long seq, boolean emptyOrFailed) {
        if (loadSeq.get() != seq) {
            return;
        }
        buildInProgress = false;
        if (emptyOrFailed) {
            resetProgressBarImmediate();
            return;
        }
        postBuildSettleDelay.setOnFinished(e -> {
            if (loadSeq.get() == seq && !buildInProgress && activeRenderTasks == 0) {
                completeAndHideProgressBar(seq);
            }
        });
        postBuildSettleDelay.playFromStart();
    }

    private void onRenderTaskStarted(long seqSnapshot) {
        if (loadSeq.get() != seqSnapshot) {
            return;
        }
        progressHideDelay.stop();
        postBuildSettleDelay.stop();
        if (activeRenderTasks == 0) {
            completedRenderTasks = 0;
            renderBatchTotal = 0;
            double base = Math.max(renderProgressBar.getProgress(), 0.22);
            renderProgressBar.setProgress(base);
            syncProgressBarWidthToHost();
            renderProgressBar.setManaged(true);
            renderProgressBar.setVisible(true);
        }
        activeRenderTasks++;
        renderBatchTotal++;
        if (completedRenderTasks == 0) {
            double current = Math.max(0.0, renderProgressBar.getProgress());
            double creepTarget = Math.max(current, 0.88);
            progressCreepTimeline.stop();
            progressCreepTimeline.getKeyFrames().setAll(
                    new KeyFrame(Duration.millis(1200),
                            new KeyValue(renderProgressBar.progressProperty(), creepTarget, Interpolator.EASE_OUT))
            );
            progressCreepTimeline.playFromStart();
        }
    }

    private void onRenderTaskFinished(long seqSnapshot) {
        if (loadSeq.get() != seqSnapshot) {
            return;
        }
        activeRenderTasks = Math.max(0, activeRenderTasks - 1);
        completedRenderTasks++;
        progressCreepTimeline.stop();
        if (activeRenderTasks == 0 && !buildInProgress) {
            completeAndHideProgressBar(seqSnapshot);
        } else {
            double target = 0.22 + 0.70 * Math.min(1.0, (double) completedRenderTasks / Math.max(1, renderBatchTotal));
            animateProgressTo(Math.max(renderProgressBar.getProgress(), target), 100.0);
        }
    }

    private void completeAndHideProgressBar(long seqSnapshot) {
        progressCreepTimeline.stop();
        animateProgressTo(1.0, 110.0);
        progressHideDelay.setOnFinished(e -> {
            if (loadSeq.get() == seqSnapshot && !buildInProgress && activeRenderTasks == 0) {
                resetProgressBarImmediate();
            }
        });
        progressHideDelay.playFromStart();
    }

    private void syncProgressBarWidthToHost() {
        double hostW = contentHost.getWidth();
        if (hostW <= 0.0) {
            return;
        }
        Insets insets = contentHost.getInsets();
        double insetLeft = insets != null ? insets.getLeft() : 0.0;
        double insetTop = insets != null ? insets.getTop() : 0.0;
        double insetRight = insets != null ? insets.getRight() : 0.0;
        double clampedW = Math.max(0.0, hostW - insetLeft - insetRight);
        if (Math.abs(renderProgressBar.getMaxWidth() - clampedW) > 0.25) {
            renderProgressBar.setMaxWidth(clampedW);
        }
        if (!renderProgressBar.isManaged()
                || Math.abs(renderProgressBar.getWidth() - clampedW) > 0.5
                || renderProgressBar.getBoundsInLocal().getWidth() > clampedW + 0.5) {
            double h = renderProgressBar.getHeight() > 0.0 ? renderProgressBar.getHeight() : 3.0;
            renderProgressBar.resizeRelocate(insetLeft, insetTop, clampedW, h);
            if (renderProgressBar.getScene() != null && renderProgressBar.getSkin() != null) {
                renderProgressBar.layout();
            }
        }
    }

    private void resetProgressBarImmediate() {
        progressSmoothTimeline.stop();
        progressCreepTimeline.stop();
        progressHideDelay.stop();
        postBuildSettleDelay.stop();
        buildInProgress = false;
        activeRenderTasks = 0;
        completedRenderTasks = 0;
        renderBatchTotal = 0;
        renderProgressBar.setProgress(0.0);
        renderProgressBar.setVisible(false);
        renderProgressBar.setManaged(false);
    }

    private void setPickerItems(List<CourseItem> items, Map<CourseItem, Integer> startIndices, int totalUnits) {
        this.pickerItems = items;
        this.itemStartIndices = startIndices;
        updatingPicker = true;
        try {
            filePickerBox.getItems().setAll(items);
            if (!items.isEmpty()) {
                filePickerBox.getSelectionModel().selectFirst();
            } else {
                filePickerBox.getSelectionModel().clearSelection();
                filePickerBox.setValue(null);
            }
        } finally {
            updatingPicker = false;
        }
        if (items.isEmpty()) {
            summaryLabel.setText("0 files");
            summaryTooltip.setText("0 files");
        } else {
            summaryLabel.setText(items.size() + " · " + totalUnits + "u");
            summaryTooltip.setText(items.size() + " file(s) · " + totalUnits + " units");
        }
        updatePickerButtons();
    }

    private void selectPickerItemSilently(CourseItem item) {
        updatingPicker = true;
        try {
            filePickerBox.getSelectionModel().select(item);
        } finally {
            updatingPicker = false;
        }
        updatePickerButtons();
    }

    private void stepPickerFile(int delta) {
        if (pickerItems.isEmpty()) {
            return;
        }
        CourseItem current = filePickerBox.getValue();
        int currentIndex = current != null ? pickerItems.indexOf(current) : 0;
        if (currentIndex < 0) {
            currentIndex = 0;
        }
        int nextIndex = Math.max(0, Math.min(pickerItems.size() - 1, currentIndex + delta));
        if (nextIndex != currentIndex) {
            CourseItem target = pickerItems.get(nextIndex);
            selectPickerItemSilently(target);
            jumpToCourseItem(target);
        }
    }

    private void jumpToCourseItem(CourseItem item) {
        preferredItem = item;
        Integer entryIndex = itemStartIndices.get(item);
        List<LectureRenderModel.RenderEntry> entries = entriesListView.getItems();
        if (entryIndex != null && entryIndex >= 0 && entryIndex < entries.size()) {
            scrollToEntrySafely(entryIndex, loadSeq.get());
            if (entryIndex + 1 < entries.size()) {
                LectureRenderModel.RenderEntry next = entries.get(entryIndex + 1);
                if (next.getEntryKind() == LectureRenderModel.EntryKind.DEFERRED_FILE
                        && item.equals(next.getCourseItem())) {
                    requestDeferredFileExpansion(item, loadSeq.get());
                }
            }
        }
        updatePickerButtons();
    }

    private boolean isInShowingScene() {
        javafx.scene.Scene scene = getScene();
        if (scene == null) {
            return false;
        }
        javafx.stage.Window win = scene.getWindow();
        return win == null || win.isShowing();
    }

    private void scrollToEntrySafely(int entryIndex, long seqSnapshot) {
        if (entryIndex < 0 || entryIndex >= entriesListView.getItems().size() || loadSeq.get() != seqSnapshot) {
            return;
        }
        if (!isInShowingScene()) {
            deferScrollUntilShowing(entryIndex, seqSnapshot);
            return;
        }
        Platform.runLater(() -> {
            javafx.scene.Scene scene = entriesListView.getScene();
            if (loadSeq.get() != seqSnapshot
                    || entryIndex < 0
                    || entryIndex >= entriesListView.getItems().size()) {
                return;
            }
            if (scene == null || !isInShowingScene()) {
                deferScrollUntilShowing(entryIndex, seqSnapshot);
                return;
            }
            if (scene.getRoot() != null && entriesListView.getSkin() == null) {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
            entriesListView.scrollTo(entryIndex);
        });
    }

    private void deferScrollUntilShowing(int entryIndex, long seqSnapshot) {
        if (loadSeq.get() != seqSnapshot) {
            return;
        }
        javafx.scene.Scene currentScene = entriesListView.getScene();
        if (currentScene == null) {
            AtomicReference<javafx.beans.value.ChangeListener<javafx.scene.Scene>> listenerRef = new AtomicReference<>();
            javafx.beans.value.ChangeListener<javafx.scene.Scene> listener = (obs, oldScene, newScene) -> {
                if (newScene != null || loadSeq.get() != seqSnapshot) {
                    entriesListView.sceneProperty().removeListener(listenerRef.get());
                    if (newScene != null && loadSeq.get() == seqSnapshot) {
                        scrollToEntrySafely(entryIndex, seqSnapshot);
                    }
                }
            };
            listenerRef.set(listener);
            entriesListView.sceneProperty().addListener(listener);
            return;
        }
        javafx.stage.Window win = currentScene.getWindow();
        if (win == null) {
            AtomicReference<javafx.beans.value.ChangeListener<javafx.stage.Window>> listenerRef = new AtomicReference<>();
            javafx.beans.value.ChangeListener<javafx.stage.Window> listener = (obs, oldWin, newWin) -> {
                if (newWin != null || loadSeq.get() != seqSnapshot) {
                    currentScene.windowProperty().removeListener(listenerRef.get());
                    if (newWin != null && loadSeq.get() == seqSnapshot) {
                        scrollToEntrySafely(entryIndex, seqSnapshot);
                    }
                }
            };
            listenerRef.set(listener);
            currentScene.windowProperty().addListener(listener);
            return;
        }
        if (!win.isShowing()) {
            AtomicReference<javafx.beans.value.ChangeListener<Boolean>> listenerRef = new AtomicReference<>();
            javafx.beans.value.ChangeListener<Boolean> listener = (obs, wasShowing, isShowing) -> {
                if (isShowing || loadSeq.get() != seqSnapshot) {
                    win.showingProperty().removeListener(listenerRef.get());
                    if (isShowing && loadSeq.get() == seqSnapshot) {
                        scrollToEntrySafely(entryIndex, seqSnapshot);
                    }
                }
            };
            listenerRef.set(listener);
            win.showingProperty().addListener(listener);
        }
    }

    private void requestDeferredFileExpansion(CourseItem item, long seqSnapshot) {
        if (item == null || loadSeq.get() != seqSnapshot || !expandingItems.add(item)) {
            return;
        }
        onRenderTaskStarted(seqSnapshot);
        long expectedGen = previewer.getPdfRenderService().getRenderGeneration();
        try {
            AppExecutors.ioExecutor().execute(() -> {
                List<LectureRenderModel.RenderEntry> expanded = null;
                boolean succeeded = false;
                try {
                    if (loadSeq.get() != seqSnapshot
                            || previewer.getPdfRenderService().getRenderGeneration() != expectedGen) {
                        return;
                    }
                    expanded = LectureRenderModel.expandItemEntries(
                            item,
                            previewer,
                            expectedGen,
                            () -> loadSeq.get() != seqSnapshot
                    );
                    succeeded = true;
                } catch (Throwable ignored) {
                } finally {
                    final List<LectureRenderModel.RenderEntry> finalExpanded = expanded;
                    final boolean ok = succeeded;
                    Platform.runLater(() -> {
                        try {
                            if (loadSeq.get() != seqSnapshot) {
                                return;
                            }
                            expandingItems.remove(item);
                            if (!ok || finalExpanded == null
                                    || (finalExpanded.isEmpty()
                                    && previewer.getPdfRenderService().getRenderGeneration() != expectedGen)) {
                                return;
                            }
                            List<LectureRenderModel.RenderEntry> items = entriesListView.getItems();
                            int deferredIdx = -1;
                            for (int i = 0; i < items.size(); i++) {
                                LectureRenderModel.RenderEntry candidate = items.get(i);
                                if (candidate.getEntryKind() == LectureRenderModel.EntryKind.DEFERRED_FILE
                                        && item.equals(candidate.getCourseItem())) {
                                    deferredIdx = i;
                                    break;
                                }
                            }
                            if (deferredIdx < 0) {
                                return;
                            }
                            items.remove(deferredIdx);
                            if (!finalExpanded.isEmpty()) {
                                items.addAll(deferredIdx, finalExpanded);
                            }
                            Map<CourseItem, Integer> updatedStarts = new LinkedHashMap<>();
                            int totalUnits = 0;
                            for (int i = 0; i < items.size(); i++) {
                                LectureRenderModel.RenderEntry e = items.get(i);
                                if (e.getEntryKind() == LectureRenderModel.EntryKind.FILE_HEADER) {
                                    updatedStarts.put(e.getCourseItem(), i);
                                } else {
                                    totalUnits++;
                                }
                            }
                            this.itemStartIndices = updatedStarts;
                            if (!pickerItems.isEmpty()) {
                                summaryLabel.setText(pickerItems.size() + " · " + totalUnits + "u");
                                summaryTooltip.setText(pickerItems.size() + " file(s) · " + totalUnits + " units");
                            }
                        } finally {
                            onRenderTaskFinished(seqSnapshot);
                        }
                    });
                }
            });
        } catch (Throwable rejected) {
            Runnable cleanup = () -> {
                if (loadSeq.get() == seqSnapshot) {
                    expandingItems.remove(item);
                    onRenderTaskFinished(seqSnapshot);
                }
            };
            if (Platform.isFxApplicationThread()) {
                cleanup.run();
            } else {
                Platform.runLater(cleanup);
            }
        }
    }

    private void updatePickerButtons() {
        int count = pickerItems.size();
        CourseItem current = filePickerBox.getValue();
        int idx = current != null ? pickerItems.indexOf(current) : -1;
        prevFileBtn.setDisable(count <= 1 || idx <= 0);
        nextFileBtn.setDisable(count <= 1 || idx >= count - 1);
        filePickerBox.setDisable(count == 0);
    }

    private void scheduleVisiblePickerSync() {
        if (pickerItems.isEmpty()) {
            return;
        }
        pickerSyncDebounce.playFromStart();
    }

    private void syncPickerToTopVisibleCell() {
        Bounds listBounds = entriesListView.localToScene(entriesListView.getBoundsInLocal());
        if (listBounds == null) {
            return;
        }
        double topThreshold = listBounds.getMinY() + 8.0;
        int bestIndex = Integer.MAX_VALUE;
        LectureRenderModel.RenderEntry bestEntry = null;

        for (RenderCell cell : activeCells.keySet()) {
            if (cell == null || cell.isEmpty() || cell.getItem() == null || !cell.isVisible()) {
                continue;
            }
            Bounds cellBounds = cell.localToScene(cell.getBoundsInLocal());
            if (cellBounds != null && cellBounds.getMaxY() > topThreshold) {
                int idx = cell.getIndex();
                if (idx >= 0 && idx < bestIndex) {
                    bestIndex = idx;
                    bestEntry = cell.getItem();
                }
            }
        }

        if (bestEntry != null && !bestEntry.getCourseItem().equals(filePickerBox.getValue())) {
            selectPickerItemSilently(bestEntry.getCourseItem());
        }
    }

    private double computeLiveViewportWidth() {
        double lvWidth = entriesListView.getWidth();
        if (lvWidth <= 0.0) {
            return 520.0;
        }
        return Math.max(120.0, lvWidth - 40.0);
    }

    private double computeTargetWidth() {
        double viewportW = computeLiveViewportWidth();
        if (zoomFit) {
            return Math.min(760.0, viewportW);
        }
        return Math.max(120.0, Math.min(1800.0, BASE_ZOOM_WIDTH * zoomFactor));
    }

    private void syncActiveCellsGeometry() {
        if (activeCells.isEmpty()) {
            return;
        }
        for (RenderCell cell : List.copyOf(activeCells.keySet())) {
            if (cell != null && !cell.isEmpty()) {
                cell.syncLiveGeometry();
            }
        }
    }

    private void adjustZoom(double delta) {
        if (zoomFit) {
            zoomFactor = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, computeTargetWidth() / BASE_ZOOM_WIDTH));
            zoomFit = false;
        }
        zoomFactor = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoomFactor + delta));
        updateZoomReadout();
        entriesListView.refresh();
    }

    private void resetZoomToFit() {
        zoomFit = true;
        zoomFactor = 1.0;
        updateZoomReadout();
        entriesListView.refresh();
    }

    private void updateZoomReadout() {
        if (zoomFit) {
            zoomFitBtn.setText("Fit");
        } else {
            zoomFitBtn.setText(Math.round(zoomFactor * 100.0) + "%");
        }
    }

    private long clearLocalTransientCaches() {
        synchronized (textCache) {
            synchronized (imageCache) {
                synchronized (pptxSlideCache) {
                    long seq = loadSeq.incrementAndGet();
                    textCache.clear();
                    imageCache.clear();
                    pptxSlideCache.clear();
                    return seq;
                }
            }
        }
    }

    public void releaseResources() {
        loadSeq.incrementAndGet();
        resetProgressBarImmediate();
        pickerSyncDebounce.stop();
        resizeDebounce.stop();
        lastMeasuredWidth = -1.0;
        expandingItems.clear();
        for (RenderCell cell : activeCells.keySet()) {
            if (cell != null) {
                cell.clearVisualState();
            }
        }
        activeCells.clear();
        entriesListView.getSelectionModel().clearSelection();
        entriesListView.getFocusModel().focus(-1);
        entriesListView.getItems().clear();
        clearLocalTransientCaches();
        currentCourse = null;
        preferredItem = null;
        currentSection = CourseSection.LECTURES;
        currentSortOrder = CourseSortOrder.NAME_ASC;
        setFullScreenState(false);
        zoomFit = true;
        zoomFactor = 1.0;
        updateZoomReadout();
        titleLabel.setText("Lecture");
        emptyPlaceholder.setText("Select a course and click Render to view lectures.");
        setPickerItems(List.of(), Map.of(), 0);
        previewer.clearPdfMemory();
    }

    Animation.Status getResizeDebounceStatus() {
        return resizeDebounce.getStatus();
    }

    Animation.Status getPickerSyncDebounceStatus() {
        return pickerSyncDebounce.getStatus();
    }

    ProgressBar getRenderProgressBar() {
        return renderProgressBar;
    }

    ListView<LectureRenderModel.RenderEntry> getEntriesListView() {
        return entriesListView;
    }

    ComboBox<CourseItem> getFilePickerBox() {
        return filePickerBox;
    }

    Label getTitleLabel() {
        return titleLabel;
    }

    Button getFullScreenBtn() {
        return fullScreenBtn;
    }

    Button getCloseBtn() {
        return closeBtn;
    }

    Button getZoomFitBtn() {
        return zoomFitBtn;
    }

    int getActiveCellsCount() {
        return activeCells.size();
    }

    private void openExternally(Path path) {
        if (path == null || !Files.exists(path)) {
            publishStatus("File does not exist.");
            return;
        }
        AppExecutors.ioExecutor().execute(() -> {
            try {
                new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler", path.toAbsolutePath().toString()).start();
            } catch (IOException ex) {
                Platform.runLater(() -> publishStatus("Could not open file: " + ex.getMessage()));
            }
        });
    }

    private void publishStatus(String message) {
        if (onStatusChanged != null) {
            onStatusChanged.accept(message);
        }
    }

    private final class RenderCell extends ListCell<LectureRenderModel.RenderEntry> {
        private final VBox container = new VBox(6);

        private final Label sectionPill = new Label();
        private final Label headerTitleLabel = new Label();
        private final Button openExtBtn = new Button("Open Externally");
        private final Region headerSpacer = new Region();
        private final HBox headerTopRow = new HBox(8);
        private final HBox headerBottomRow = new HBox(0);
        private final VBox headerBanner = new VBox(0, headerTopRow, headerBottomRow);

        private final Label pageTitleLabel = new Label();
        private final Label pageLoadingHint = new Label();
        private final ImageView pageImageView = new ImageView();
        private final StackPane pageFrame = new StackPane(pageLoadingHint, pageImageView);
        private final VBox pageCard = new VBox(4, pageTitleLabel, pageFrame);

        private final Label textTitleLabel = new Label();
        private final Label textBodyLabel = new Label();
        private final VBox textCard = new VBox(6, textTitleLabel, textBodyLabel);
        private final FadeTransition imageRevealFade = new FadeTransition(Duration.millis(120), pageImageView);

        private final AtomicLong cellTicket = new AtomicLong(0L);
        private volatile boolean cellVisible;
        private LectureRenderModel.RenderEntry boundEntry;
        private int boundRenderWidth;
        private int boundWidthBucket;
        private long boundSeq;
        private Boolean lastCompactHeader;
        private double lastAppliedTargetWidth = -1.0;
        private double lastAppliedBannerWidth = -1.0;
        private double lastAppliedContainerMaxWidth = -1.0;
        private double lastAppliedFontPx = -1.0;
        private LectureRenderModel.RenderEntry lastGeometryEntry;

        RenderCell() {
            sectionPill.getStyleClass().add("render-section-pill");
            sectionPill.setMinWidth(Region.USE_PREF_SIZE);
            headerTitleLabel.getStyleClass().add("section-heading");
            headerTitleLabel.setMinWidth(0);
            headerTitleLabel.setMaxWidth(Double.MAX_VALUE);
            headerTitleLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
            openExtBtn.setMinWidth(Region.USE_PREF_SIZE);
            openExtBtn.setTooltip(new Tooltip("Open Externally"));
            HBox.setHgrow(headerSpacer, Priority.ALWAYS);

            headerTopRow.setAlignment(Pos.CENTER_LEFT);
            headerTopRow.setMinWidth(0);
            headerBottomRow.setAlignment(Pos.CENTER_LEFT);
            headerBottomRow.setMinWidth(0);
            headerBottomRow.setVisible(false);
            headerBottomRow.setManaged(false);

            headerBanner.getStyleClass().add("render-file-banner");
            headerBanner.setMinWidth(0);
            headerBanner.setAlignment(Pos.CENTER_LEFT);
            applyHeaderBannerLayout(false);

            pageTitleLabel.getStyleClass().add("dim-label");
            pageLoadingHint.getStyleClass().add("dim-label");
            pageImageView.setPreserveRatio(true);
            pageImageView.setSmooth(true);
            pageFrame.getStyleClass().add("pdf-page-frame");
            pageFrame.setAlignment(Pos.CENTER);
            pageCard.setAlignment(Pos.TOP_CENTER);
            pageCard.setMinWidth(0);

            textTitleLabel.getStyleClass().add("dim-label");
            textBodyLabel.getStyleClass().add("render-text-body");
            textBodyLabel.setWrapText(true);
            textCard.getStyleClass().add("render-text-card");
            textCard.setMinWidth(0);

            container.setAlignment(Pos.TOP_CENTER);
            container.setMinWidth(0);
            container.getChildren().setAll(headerBanner, pageCard, textCard);

            imageRevealFade.setFromValue(0.0);
            imageRevealFade.setToValue(1.0);
            imageRevealFade.setInterpolator(Interpolator.EASE_OUT);
            imageRevealFade.setOnFinished(e -> pageImageView.setOpacity(1.0));

            visibleProperty().addListener((obs, wasVisible, isNowVisible) -> {
                cellVisible = isNowVisible;
                if (!isNowVisible) {
                    cellTicket.incrementAndGet();
                    stopImageFade();
                    pageImageView.setImage(null);
                } else if (boundEntry != null && !isEmpty()) {
                    loadVisibleContentIfNeeded();
                }
            });
            parentProperty().addListener((obs, oldParent, newParent) -> {
                if (newParent == null) {
                    cellTicket.incrementAndGet();
                    cellVisible = false;
                    stopImageFade();
                    pageImageView.setImage(null);
                } else {
                    cellVisible = isVisible();
                }
            });
        }

        private void stopImageFade() {
            imageRevealFade.stop();
            pageImageView.setOpacity(1.0);
        }

        private void revealImageSmoothly(Image image) {
            stopImageFade();
            pageImageView.setImage(image);
            if (image != null && cellVisible && !isEmpty()) {
                pageImageView.setOpacity(0.0);
                imageRevealFade.playFromStart();
            }
        }

        void clearVisualState() {
            cellTicket.incrementAndGet();
            cellVisible = false;
            boundEntry = null;
            boundRenderWidth = 0;
            boundWidthBucket = 0;
            boundSeq = 0L;
            resetCachedGeometryState();
            stopImageFade();
            pageImageView.setImage(null);
            pageTitleLabel.setText(null);
            pageLoadingHint.setText(null);
            pageLoadingHint.setVisible(false);
            pageLoadingHint.setManaged(false);
            headerTitleLabel.setText(null);
            sectionPill.setText(null);
            textTitleLabel.setText(null);
            textBodyLabel.setText(null);
            showCard(null);
            container.setMaxWidth(Region.USE_COMPUTED_SIZE);
            setGraphic(null);
        }

        private void resetCachedGeometryState() {
            lastAppliedTargetWidth = -1.0;
            lastAppliedBannerWidth = -1.0;
            lastAppliedContainerMaxWidth = -1.0;
            lastAppliedFontPx = -1.0;
            lastGeometryEntry = null;
        }

        @Override
        protected void layoutChildren() {
            if (!isEmpty() && boundEntry != null) {
                syncLiveGeometry();
            }
            super.layoutChildren();
        }

        @Override
        protected void updateItem(LectureRenderModel.RenderEntry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                activeCells.remove(this);
                cellTicket.incrementAndGet();
                cellVisible = false;
                boundEntry = null;
                boundRenderWidth = 0;
                boundWidthBucket = 0;
                resetCachedGeometryState();
                stopImageFade();
                pageImageView.setImage(null);
                pageLoadingHint.setText(null);
                pageLoadingHint.setVisible(false);
                pageLoadingHint.setManaged(false);
                showCard(null);
                container.setMaxWidth(Region.USE_COMPUTED_SIZE);
                setGraphic(null);
                return;
            }

            activeCells.put(this, Boolean.TRUE);
            double targetWidth = computeTargetWidth();
            int nextRenderWidth = (int) Math.round(targetWidth);
            int nextBucket = PdfRenderService.toWidthBucket(nextRenderWidth);
            long seqSnapshot = loadSeq.get();
            cellVisible = isVisible();

            if (entry.getEntryKind() == LectureRenderModel.EntryKind.PDF_PAGE
                    && entry == boundEntry
                    && boundSeq == seqSnapshot
                    && nextBucket == boundWidthBucket
                    && pageImageView.getImage() != null
                    && !pageLoadingHint.isVisible()) {
                boundRenderWidth = nextRenderWidth;
                showCard(pageCard);
                pageTitleLabel.setText(entry.getTitle());
                syncLiveGeometry();
                setGraphic(container);
                return;
            }

            cellTicket.incrementAndGet();
            boundEntry = entry;
            boundRenderWidth = nextRenderWidth;
            boundWidthBucket = nextBucket;
            boundSeq = seqSnapshot;

            switch (entry.getEntryKind()) {
                case FILE_HEADER:
                    pageImageView.setImage(null);
                    showCard(headerBanner);
                    sectionPill.setText(entry.getDetailText());
                    headerTitleLabel.setText(entry.getTitle());
                    Path filePath = entry.getCourseItem().getFilePath();
                    openExtBtn.setOnAction(e -> openExternally(filePath));
                    syncLiveGeometry();
                    break;
                case PDF_PAGE:
                    showCard(pageCard);
                    pageTitleLabel.setText(entry.getTitle());
                    syncLiveGeometry();

                    Path pdfPath = entry.getCourseItem().getFilePath();
                    long pdfMtime = entry.getFileLastModifiedMillis();
                    WritableImage cached = previewer.getCachedPdfPageFxImage(
                            pdfPath,
                            pdfMtime,
                            entry.getIndexInFile(),
                            boundRenderWidth
                    );
                    if (cached != null) {
                        pageLoadingHint.setVisible(false);
                        pageLoadingHint.setManaged(false);
                        pageImageView.setImage(cached);
                    } else {
                        WritableImage fallback = previewer.getClosestCachedPdfPageFxImage(
                                pdfPath,
                                pdfMtime,
                                entry.getIndexInFile(),
                                boundRenderWidth
                        );
                        if (fallback != null) {
                            pageLoadingHint.setVisible(false);
                            pageLoadingHint.setManaged(false);
                            pageImageView.setImage(fallback);
                        } else {
                            pageImageView.setImage(null);
                            pageLoadingHint.setText("Rendering page " + (entry.getIndexInFile() + 1) + "...");
                            pageLoadingHint.setManaged(true);
                            pageLoadingHint.setVisible(true);
                        }
                        if (cellVisible) {
                            loadVisibleContentIfNeeded();
                        }
                    }
                    break;
                case IMAGE:
                    showCard(pageCard);
                    pageTitleLabel.setText(entry.getTitle());
                    syncLiveGeometry();

                    Image cachedImg = imageCache.get(entry.getCourseItem().getFilePath());
                    if (cachedImg != null) {
                        pageLoadingHint.setVisible(false);
                        pageLoadingHint.setManaged(false);
                        pageImageView.setImage(cachedImg);
                    } else {
                        pageImageView.setImage(null);
                        pageLoadingHint.setText("Loading image...");
                        pageLoadingHint.setManaged(true);
                        pageLoadingHint.setVisible(true);
                        if (cellVisible) {
                            loadVisibleContentIfNeeded();
                        }
                    }
                    break;
                case PPTX_SLIDE:
                    pageImageView.setImage(null);
                    showCard(textCard);
                    syncLiveGeometry();
                    textTitleLabel.setText(entry.getTitle());
                    if (entry.getDetailText() != null) {
                        textBodyLabel.setText(entry.getDetailText());
                    } else {
                        String cachedSlide = pptxSlideCache.get(pptxCacheKey(entry));
                        if (cachedSlide != null) {
                            textBodyLabel.setText(cachedSlide);
                        } else {
                            textBodyLabel.setText("Loading slide " + (entry.getIndexInFile() + 1) + "...");
                            if (cellVisible) {
                                loadVisibleContentIfNeeded();
                            }
                        }
                    }
                    break;
                case DEFERRED_FILE:
                    pageImageView.setImage(null);
                    showCard(textCard);
                    syncLiveGeometry();
                    textTitleLabel.setText(entry.getTitle());
                    textBodyLabel.setText("Loading " + entry.getTitle() + "...");
                    if (cellVisible) {
                        requestDeferredFileExpansion(entry.getCourseItem(), seqSnapshot);
                    }
                    break;
                case TEXT_DOC:
                    pageImageView.setImage(null);
                    showCard(textCard);
                    syncLiveGeometry();
                    textTitleLabel.setText(entry.getTitle());

                    String cachedText = textCache.get(entry.getCourseItem().getFilePath());
                    if (cachedText != null) {
                        textBodyLabel.setText(cachedText);
                    } else {
                        textBodyLabel.setText("Loading text...");
                        if (cellVisible) {
                            loadVisibleContentIfNeeded();
                        }
                    }
                    break;
                case UNSUPPORTED:
                default:
                    pageImageView.setImage(null);
                    showCard(textCard);
                    syncLiveGeometry();
                    textTitleLabel.setText(entry.getTitle());
                    if (entry.getDetailText() != null) {
                        textBodyLabel.setText(entry.getDetailText());
                    } else {
                        textBodyLabel.setText("");
                    }
                    break;
            }

            setGraphic(container);
        }

        void syncLiveGeometry() {
            LectureRenderModel.RenderEntry entry = boundEntry;
            if (entry == null || isEmpty()) {
                return;
            }
            double viewportW = computeLiveViewportWidth();
            double targetWidth = computeTargetWidth();
            double bannerWidth = Math.min(760.0, viewportW);

            switch (entry.getEntryKind()) {
                case FILE_HEADER:
                    setContainerMaxWidthIfChanged(viewportW);
                    applyHeaderBannerLayout(bannerWidth < 240.0);
                    if (Math.abs(bannerWidth - lastAppliedBannerWidth) > 0.25) {
                        lastAppliedBannerWidth = bannerWidth;
                        headerBanner.setPrefWidth(bannerWidth);
                        headerBanner.setMaxWidth(bannerWidth);
                    }
                    break;
                case PDF_PAGE:
                    setContainerMaxWidthIfChanged(zoomFit ? viewportW : Math.max(viewportW, targetWidth + 24.0));
                    if (Math.abs(targetWidth - lastAppliedTargetWidth) > 0.25 || entry != lastGeometryEntry) {
                        lastAppliedTargetWidth = targetWidth;
                        lastGeometryEntry = entry;
                        applyPdfGeometry(targetWidth, entry);
                    }
                    break;
                case IMAGE:
                    setContainerMaxWidthIfChanged(zoomFit ? viewportW : Math.max(viewportW, targetWidth + 24.0));
                    if (Math.abs(targetWidth - lastAppliedTargetWidth) > 0.25 || entry != lastGeometryEntry) {
                        lastAppliedTargetWidth = targetWidth;
                        lastGeometryEntry = entry;
                        double imgBoxHeight = Math.max(180.0, targetWidth * 0.65);
                        pageFrame.setMinSize(targetWidth, imgBoxHeight);
                        pageFrame.setPrefSize(targetWidth, Region.USE_COMPUTED_SIZE);
                        pageFrame.setMaxSize(targetWidth, Region.USE_PREF_SIZE);
                        pageImageView.setFitWidth(targetWidth);
                        pageImageView.setFitHeight(0.0);
                    }
                    break;
                case PPTX_SLIDE:
                case DEFERRED_FILE:
                case TEXT_DOC:
                case UNSUPPORTED:
                default:
                    double textWidth = Math.min(targetWidth, viewportW);
                    setContainerMaxWidthIfChanged(viewportW);
                    configureTextCardGeometry(textWidth, entry);
                    break;
            }
        }

        private void setContainerMaxWidthIfChanged(double maxW) {
            if (Math.abs(maxW - lastAppliedContainerMaxWidth) > 0.25) {
                lastAppliedContainerMaxWidth = maxW;
                container.setMaxWidth(maxW);
            }
        }

        private void applyHeaderBannerLayout(boolean compact) {
            if (Boolean.valueOf(compact).equals(lastCompactHeader)) {
                return;
            }
            lastCompactHeader = compact;
            if (compact) {
                if (!headerBanner.getStyleClass().contains("render-file-banner-compact")) {
                    headerBanner.getStyleClass().add("render-file-banner-compact");
                }
                headerBanner.setSpacing(4.0);
                headerTopRow.setSpacing(4.0);
                headerTopRow.getChildren().setAll(sectionPill, headerSpacer, openExtBtn);
                headerBottomRow.getChildren().setAll(headerTitleLabel);
                HBox.setHgrow(headerTitleLabel, Priority.ALWAYS);
                openExtBtn.setText("Open");
            } else {
                headerBanner.getStyleClass().remove("render-file-banner-compact");
                headerBanner.setSpacing(0.0);
                headerTopRow.setSpacing(8.0);
                headerBottomRow.getChildren().clear();
                headerTopRow.getChildren().setAll(sectionPill, headerTitleLabel, headerSpacer, openExtBtn);
                HBox.setHgrow(headerTitleLabel, Priority.NEVER);
                openExtBtn.setText("Open Externally");
            }
            boolean isHeader = headerBanner.isVisible();
            headerTopRow.setVisible(isHeader);
            headerTopRow.setManaged(isHeader);
            headerBottomRow.setVisible(isHeader && compact);
            headerBottomRow.setManaged(isHeader && compact);
        }

        private void applyPdfGeometry(double targetWidth, LectureRenderModel.RenderEntry entry) {
            double pdfHeight = Math.max(120.0, targetWidth * entry.getAspectRatio());
            pageFrame.setMinSize(targetWidth, pdfHeight);
            pageFrame.setPrefSize(targetWidth, pdfHeight);
            pageFrame.setMaxSize(targetWidth, pdfHeight);
            pageImageView.setFitWidth(targetWidth);
            pageImageView.setFitHeight(pdfHeight);
        }

        private void loadVisibleContentIfNeeded() {
            LectureRenderModel.RenderEntry entry = boundEntry;
            int renderWidth = boundRenderWidth;
            long seqSnapshot = boundSeq;
            if (entry == null || loadSeq.get() != seqSnapshot) {
                return;
            }
            switch (entry.getEntryKind()) {
                case PDF_PAGE:
                    if (renderWidth <= 0) {
                        return;
                    }
                    Path pdfPath = entry.getCourseItem().getFilePath();
                    long pdfMtime = entry.getFileLastModifiedMillis();
                    WritableImage cached = previewer.getCachedPdfPageFxImage(pdfPath, pdfMtime, entry.getIndexInFile(), renderWidth);
                    if (cached != null) {
                        pageLoadingHint.setVisible(false);
                        pageLoadingHint.setManaged(false);
                        if (pageImageView.getImage() != cached) {
                            pageImageView.setImage(cached);
                        }
                        return;
                    }
                    if (pageImageView.getImage() == null) {
                        WritableImage fallback = previewer.getClosestCachedPdfPageFxImage(pdfPath, pdfMtime, entry.getIndexInFile(), renderWidth);
                        if (fallback != null) {
                            pageLoadingHint.setVisible(false);
                            pageLoadingHint.setManaged(false);
                            pageImageView.setImage(fallback);
                        }
                    }
                    long pdfTicket = cellTicket.incrementAndGet();
                    onRenderTaskStarted(seqSnapshot);
                    long expectedGen = previewer.getPdfRenderService().getRenderGeneration();
                    try {
                        AppExecutors.renderExecutor().execute(() -> {
                            boolean finishDelegatedToFx = false;
                            try {
                                if (loadSeq.get() != seqSnapshot
                                        || cellTicket.get() != pdfTicket
                                        || !cellVisible
                                        || previewer.getPdfRenderService().getRenderGeneration() != expectedGen) {
                                    return;
                                }
                                WritableImage img = previewer.renderPdfPageFxImage(
                                        pdfPath,
                                        entry.getIndexInFile(),
                                        renderWidth,
                                        expectedGen,
                                        () -> loadSeq.get() != seqSnapshot
                                                || cellTicket.get() != pdfTicket
                                                || !cellVisible
                                );
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == pdfTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && isVisible()
                                                && getItem() == entry) {
                                            if (img == null) {
                                                pageLoadingHint.setText("");
                                                pageLoadingHint.setVisible(false);
                                                pageLoadingHint.setManaged(false);
                                                return;
                                            }
                                            pageLoadingHint.setVisible(false);
                                            pageLoadingHint.setManaged(false);
                                            revealImageSmoothly(img);
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } catch (Throwable ex) {
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == pdfTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && getItem() == entry) {
                                            pageLoadingHint.setText("Could not render page " + (entry.getIndexInFile() + 1));
                                            pageLoadingHint.setManaged(true);
                                            pageLoadingHint.setVisible(true);
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } finally {
                                if (!finishDelegatedToFx) {
                                    Platform.runLater(() -> onRenderTaskFinished(seqSnapshot));
                                }
                            }
                        });
                    } catch (Throwable rejected) {
                        onRenderTaskFinished(seqSnapshot);
                    }
                    break;
                case IMAGE:
                    if (pageImageView.getImage() != null) {
                        return;
                    }
                    Path imgPath = entry.getCourseItem().getFilePath();
                    Image cachedImg = imageCache.get(imgPath);
                    if (cachedImg != null) {
                        pageLoadingHint.setVisible(false);
                        pageLoadingHint.setManaged(false);
                        pageImageView.setImage(cachedImg);
                        return;
                    }
                    long imgTicket = cellTicket.incrementAndGet();
                    onRenderTaskStarted(seqSnapshot);
                    try {
                        AppExecutors.renderExecutor().execute(() -> {
                            boolean finishDelegatedToFx = false;
                            try {
                                if (loadSeq.get() != seqSnapshot || cellTicket.get() != imgTicket || !cellVisible) {
                                    return;
                                }
                                try (InputStream is = Files.newInputStream(imgPath)) {
                                    Image loaded = new Image(is, 900, 0, true, true);
                                    if (loaded.isError()) {
                                        throw new IOException("Corrupt or unreadable image", loaded.getException());
                                    }
                                    synchronized (imageCache) {
                                        if (loadSeq.get() == seqSnapshot) {
                                            imageCache.put(imgPath, loaded);
                                        }
                                    }
                                    Platform.runLater(() -> {
                                        try {
                                            if (cellTicket.get() == imgTicket
                                                    && loadSeq.get() == seqSnapshot
                                                    && !isEmpty()
                                                    && isVisible()
                                                    && getItem() == entry) {
                                                pageLoadingHint.setVisible(false);
                                                pageLoadingHint.setManaged(false);
                                                revealImageSmoothly(loaded);
                                            }
                                        } finally {
                                            onRenderTaskFinished(seqSnapshot);
                                        }
                                    });
                                    finishDelegatedToFx = true;
                                }
                            } catch (Throwable ex) {
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == imgTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && getItem() == entry) {
                                            pageLoadingHint.setText("Could not load image.");
                                            pageLoadingHint.setManaged(true);
                                            pageLoadingHint.setVisible(true);
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } finally {
                                if (!finishDelegatedToFx) {
                                    Platform.runLater(() -> onRenderTaskFinished(seqSnapshot));
                                }
                            }
                        });
                    } catch (Throwable rejected) {
                        onRenderTaskFinished(seqSnapshot);
                    }
                    break;
                case PPTX_SLIDE:
                    if (entry.getDetailText() != null) {
                        textBodyLabel.setText(entry.getDetailText());
                        return;
                    }
                    String cacheKey = pptxCacheKey(entry);
                    String cachedSlide = pptxSlideCache.get(cacheKey);
                    if (cachedSlide != null) {
                        textBodyLabel.setText(cachedSlide);
                        return;
                    }
                    Path pptxPath = entry.getCourseItem().getFilePath();
                    int slideIdx = entry.getIndexInFile();
                    long pptxTicket = cellTicket.incrementAndGet();
                    onRenderTaskStarted(seqSnapshot);
                    try {
                        AppExecutors.ioExecutor().execute(() -> {
                            boolean finishDelegatedToFx = false;
                            try {
                                if (loadSeq.get() != seqSnapshot || cellTicket.get() != pptxTicket || !cellVisible) {
                                    return;
                                }
                                String slideContent = previewer.extractPptxSlide(pptxPath, slideIdx);
                                synchronized (pptxSlideCache) {
                                    if (loadSeq.get() == seqSnapshot) {
                                        pptxSlideCache.put(cacheKey, slideContent);
                                    }
                                }
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == pptxTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && isVisible()
                                                && getItem() == entry) {
                                            textBodyLabel.setText(slideContent);
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } catch (Throwable ex) {
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == pptxTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && getItem() == entry) {
                                            textBodyLabel.setText("Could not read slide: " + ex.getMessage());
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } finally {
                                if (!finishDelegatedToFx) {
                                    Platform.runLater(() -> onRenderTaskFinished(seqSnapshot));
                                }
                            }
                        });
                    } catch (Throwable rejected) {
                        onRenderTaskFinished(seqSnapshot);
                    }
                    break;
                case DEFERRED_FILE:
                    requestDeferredFileExpansion(entry.getCourseItem(), seqSnapshot);
                    break;
                case TEXT_DOC:
                    Path textPath = entry.getCourseItem().getFilePath();
                    String cachedText = textCache.get(textPath);
                    if (cachedText != null) {
                        textBodyLabel.setText(cachedText);
                        return;
                    }
                    long textTicket = cellTicket.incrementAndGet();
                    onRenderTaskStarted(seqSnapshot);
                    try {
                        AppExecutors.ioExecutor().execute(() -> {
                            boolean finishDelegatedToFx = false;
                            try {
                                if (loadSeq.get() != seqSnapshot || cellTicket.get() != textTicket || !cellVisible) {
                                    return;
                                }
                                String content = previewer.extractTextPreview(textPath);
                                synchronized (textCache) {
                                    if (loadSeq.get() == seqSnapshot) {
                                        textCache.put(textPath, content);
                                    }
                                }
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == textTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && isVisible()
                                                && getItem() == entry) {
                                            textBodyLabel.setText(content);
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } catch (Throwable ex) {
                                Platform.runLater(() -> {
                                    try {
                                        if (cellTicket.get() == textTicket
                                                && loadSeq.get() == seqSnapshot
                                                && !isEmpty()
                                                && getItem() == entry) {
                                            textBodyLabel.setText("Could not read file: " + ex.getMessage());
                                        }
                                    } finally {
                                        onRenderTaskFinished(seqSnapshot);
                                    }
                                });
                                finishDelegatedToFx = true;
                            } finally {
                                if (!finishDelegatedToFx) {
                                    Platform.runLater(() -> onRenderTaskFinished(seqSnapshot));
                                }
                            }
                        });
                    } catch (Throwable rejected) {
                        onRenderTaskFinished(seqSnapshot);
                    }
                    break;
                default:
                    break;
            }
        }

        private String pptxCacheKey(LectureRenderModel.RenderEntry entry) {
            Path path = entry.getCourseItem().getFilePath();
            String pathStr = path != null ? path.toAbsolutePath().normalize().toString() : "";
            return pathStr + "\0" + entry.getFileLastModifiedMillis() + "\0" + entry.getIndexInFile();
        }

        private void configureTextCardGeometry(double textWidth, LectureRenderModel.RenderEntry entry) {
            double fontPx = zoomFit ? 13.5 : Math.max(10.0, Math.min(24.0, 13.5 * zoomFactor));
            if (Math.abs(textWidth - lastAppliedTargetWidth) > 0.25 || entry != lastGeometryEntry) {
                lastAppliedTargetWidth = textWidth;
                lastGeometryEntry = entry;
                textCard.setMinWidth(0);
                textCard.setPrefWidth(textWidth);
                textCard.setMaxWidth(textWidth);
                textBodyLabel.setMaxWidth(Math.max(96.0, textWidth - 24.0));
            }
            if (Math.abs(fontPx - lastAppliedFontPx) > 0.05) {
                lastAppliedFontPx = fontPx;
                textBodyLabel.setStyle("-fx-font-size: " + String.format(Locale.ROOT, "%.1f", fontPx) + "px;");
            }
        }

        private void showCard(Region active) {
            Region[] cards = new Region[]{headerBanner, pageCard, textCard};
            boolean isHeader = active == headerBanner;
            boolean isPage = active == pageCard;
            boolean isText = active == textCard;
            for (Region card : cards) {
                boolean match = card == active;
                card.setVisible(match);
                card.setManaged(match);
            }
            if (!isHeader) {
                headerBanner.setPrefWidth(Region.USE_COMPUTED_SIZE);
                headerBanner.setMaxWidth(Region.USE_COMPUTED_SIZE);
                lastAppliedBannerWidth = -1.0;
                openExtBtn.setOnAction(null);
            }
            boolean compact = Boolean.TRUE.equals(lastCompactHeader);
            headerTopRow.setVisible(isHeader);
            headerTopRow.setManaged(isHeader);
            headerBottomRow.setVisible(isHeader && compact);
            headerBottomRow.setManaged(isHeader && compact);
            openExtBtn.setVisible(isHeader);
            openExtBtn.setManaged(isHeader);

            if (isPage) {
                pageFrame.setVisible(true);
                pageFrame.setManaged(true);
                pageImageView.setVisible(true);
                pageImageView.setManaged(true);
            } else {
                pageFrame.setMinSize(0.0, 0.0);
                pageFrame.setPrefSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
                pageFrame.setMaxSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
                pageFrame.setVisible(false);
                pageFrame.setManaged(false);
                pageImageView.setFitWidth(0.0);
                pageImageView.setFitHeight(0.0);
                pageImageView.setVisible(false);
                pageImageView.setManaged(false);
                if (lastGeometryEntry != null
                        && (lastGeometryEntry.getEntryKind() == LectureRenderModel.EntryKind.PDF_PAGE
                        || lastGeometryEntry.getEntryKind() == LectureRenderModel.EntryKind.IMAGE)) {
                    lastAppliedTargetWidth = -1.0;
                    lastGeometryEntry = null;
                }
            }

            if (isText) {
                textBodyLabel.setVisible(true);
                textBodyLabel.setManaged(true);
            } else {
                textCard.setMinWidth(0.0);
                textCard.setPrefWidth(Region.USE_COMPUTED_SIZE);
                textCard.setMaxWidth(Region.USE_COMPUTED_SIZE);
                textBodyLabel.setMaxWidth(Region.USE_COMPUTED_SIZE);
                textBodyLabel.setVisible(false);
                textBodyLabel.setManaged(false);
                if (lastGeometryEntry != null
                        && lastGeometryEntry.getEntryKind() != LectureRenderModel.EntryKind.PDF_PAGE
                        && lastGeometryEntry.getEntryKind() != LectureRenderModel.EntryKind.IMAGE) {
                    lastAppliedTargetWidth = -1.0;
                    lastGeometryEntry = null;
                }
            }

            if (active == null) {
                resetCachedGeometryState();
            }
        }
    }
}
