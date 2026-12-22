package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseExporter;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.StorageStats;
import com.calendarorganizer.timer.PomodoroSettings;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.stage.Modality;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class MainWindow extends BorderPane {

    private enum ViewMode {
        CALENDAR,
        COURSES,
        TIMER
    }

    private static final double VIEW_SLIDE = 18.0;
    private static final String GEAR_PATH = "M8.33 3.30 L8.64 0.90 L11.36 0.90 L11.67 3.30 L13.55 4.09 L15.47 2.60 L17.40 4.53 L15.91"
            + " 6.45 L16.70 8.33 L19.10 8.64 L19.10 11.36 L16.70 11.67 L15.91 13.55 L17.40 15.47 L15.47"
            + " 17.40 L13.55 15.91 L11.67 16.70 L11.36 19.10 L8.64 19.10 L8.33 16.70 L6.45 15.91 L4.53 "
            + "17.40 L2.60 15.47 L4.09 13.55 L3.30 11.67 L0.90 11.36 L0.90 8.64 L3.30 8.33 L4.09 6.45 L"
            + "2.60 4.53 L4.53 2.60 L6.45 4.09 Z M13 10 A3 3 0 1 0 7 10 A3 3 0 1 0 13 10 Z";
    private static final double MIN_WIDTH_FOR_COURSE_RAIL_WITH_RENDER = 960.0;

    private final CalendarService calendarService;
    private final CourseManager courseManager;
    private final CourseExporter courseExporter;
    private final CalendarTabView calendarTabView;
    private final TimerTabView timerTabView = new TimerTabView();
    private CourseTabView courseTabView;
    private CourseFilePreviewer sharedPreviewer;
    private LectureRenderPane lectureRenderPane;
    private final Object timerSettingsSaveLock = new Object();
    private final AtomicLong statsRequestSeq = new AtomicLong(0L);

    private final StackPane mainContentHost = new StackPane();
    private final SplitPane workspaceSplit = new SplitPane();
    private final HBox topBar;
    private final HBox bottomBar;

    private final Button sidebarToggleBtn = new Button("Panel");
    private final Button calendarNavBtn = new Button("Calendar");
    private final Button coursesNavBtn = new Button("Courses");
    private final Button timerNavBtn = new Button("Timer");

    private final TextField sentenceField = new TextField();
    private final ComboBox<ParserMode> parserModeBox = new ComboBox<>();
    private final Button addSentenceBtn = new Button("Add");
    private final HBox calendarCommandBox;

    private final TextField courseSearchField = new TextField();
    private final HBox courseCommandBox;

    private final MenuButton icsMenuBtn = new MenuButton("ICS");
    private final HBox calendarActionsBox;

    private final Button renderCourseBtn = new Button("Render");
    private final Button closeRenderBtn = new Button("Close Render");
    private final MenuButton exportMenuBtn = new MenuButton("Export");
    private final MenuItem exportCourseItem = new MenuItem("Export Course...");
    private final MenuItem exportAllItem = new MenuItem("Export All...");
    private final HBox courseActionsBox;

    private final Label coursePathBottomLabel = new Label();

    private final Label statusLabel = new Label("Ready.");
    private final Button timerStatusPill = new Button();
    private final Label statsPill = new Label();

    private UiTheme activeTheme;
    private boolean use24HourFormat;
    private final WindowsThemeDetector themeDetector;
    private volatile boolean systemDarkMode;
    private SettingsDialog openSettingsDialog;
    private ViewMode activeMode = ViewMode.CALENDAR;
    private double savedSplitDivider = 0.50;
    private boolean renderFullScreen;
    private boolean appFullScreen;
    private boolean preFullScreenMaximized;
    private boolean fullScreenListenerAttached;
    private boolean restoreCourseRailOnRenderClose;
    private boolean suppressingRailSync;
    private volatile boolean shuttingDown;
    private volatile boolean shutdownCompleted;
    private final PauseTransition titleBarAfterFullScreen = new PauseTransition(Duration.millis(140));
    private final PauseTransition fullScreenVerify = new PauseTransition(Duration.millis(100));
    private final Tooltip sidebarToggleTooltip = new Tooltip("Toggle side panel");
    private final RevealAnimation viewSwitchReveal = new RevealAnimation(260);
    private final RevealAnimation renderReveal = new RevealAnimation(260);
    private StartupIntro startupIntro;
    private final FadeTransition panelPulseFade = new FadeTransition(Duration.millis(150));
    private final ListChangeListener<Window> popupThemeSyncListener = change -> syncPopupThemes(getResolvedTheme());

    public MainWindow(CalendarService calendarService,
                      CourseManager courseManager,
                      CourseExporter courseExporter) {
        this.calendarService = calendarService;
        this.courseManager = courseManager;
        this.courseExporter = courseExporter;
        this.calendarTabView = new CalendarTabView(calendarService);
        this.activeTheme = UiTheme.fromId(calendarService.loadTheme());
        this.use24HourFormat = calendarService.loadUse24HourFormat();
        this.calendarTabView.setUse24HourFormat(this.use24HourFormat);
        this.themeDetector = new WindowsThemeDetector(this::handleSystemThemeChanged);
        this.systemDarkMode = themeDetector.isDarkMode();

        this.calendarCommandBox = buildCalendarCommandBox();
        this.courseCommandBox = buildCourseCommandBox();
        this.calendarActionsBox = buildCalendarActionsBox();
        this.courseActionsBox = buildCourseActionsBox();

        this.calendarTabView.setOnStatusChanged(this::updateStatus);
        this.calendarTabView.setOnDataChanged(this::refreshFooter);
        this.timerTabView.setOnStatusChanged(this::updateStatus);
        this.timerTabView.setOnStateChanged(this::refreshTimerStatusPill);
        this.timerTabView.setOnSettingsChanged(settings -> saveTimerSettingsAsync());
        this.calendarTabView.setOnInspectorVisibilityChanged(visible -> {
            if (visible && isRenderPaneOpen()) {
                this.calendarTabView.setInspectorVisible(false);
                return;
            }
            syncTopBarControlStates();
        });
        this.titleBarAfterFullScreen.setOnFinished(e -> applyNativeTitleBar());
        this.fullScreenVerify.setOnFinished(e -> verifyStageFullScreen());
        widthProperty().addListener((obs, oldW, newW) -> {
            if (shuttingDown) {
                return;
            }
            if (isRenderPaneOpen() && activeMode == ViewMode.COURSES && courseTabView != null) {
                if (isCourseRailSuppressedByRender() && courseTabView.isRailVisible()) {
                    collapseCourseRailForRender();
                }
                syncTopBarControlStates();
            }
            if (oldW.doubleValue() > 0.0 && newW.doubleValue() < oldW.doubleValue() && isRenderPaneOpen()) {
                rebalanceRenderSplitOnShrink();
                Platform.runLater(this::rebalanceRenderSplitOnShrink);
            }
        });

        this.topBar = buildTopBar();
        this.bottomBar = buildBottomBar();
        this.workspaceSplit.getItems().setAll(mainContentHost);

        setTop(topBar);
        setCenter(workspaceSplit);
        setBottom(bottomBar);

        addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
            if (ev.getCode() == KeyCode.F11) {
                if (isRenderPaneOpen()) {
                    setRenderFullScreen(!renderFullScreen);
                    ev.consume();
                } else {
                    setAppFullScreen(!appFullScreen);
                    ev.consume();
                }
            } else if (ev.getCode() == KeyCode.ESCAPE) {
                if (renderFullScreen) {
                    setRenderFullScreen(false);
                    ev.consume();
                } else if (appFullScreen) {
                    setAppFullScreen(false);
                    ev.consume();
                }
            }
        });

        applyTheme(activeTheme);
        loadTimerSettingsAsync();
        Window.getWindows().addListener(popupThemeSyncListener);
        switchToCalendar();
    }

    private CourseFilePreviewer ensureSharedPreviewer() {
        if (sharedPreviewer == null) {
            if (courseTabView != null) {
                sharedPreviewer = courseTabView.getPreviewer();
            } else {
                sharedPreviewer = new CourseFilePreviewer();
            }
        }
        return sharedPreviewer;
    }

    private CourseTabView ensureCourseTabView() {
        if (courseTabView == null) {
            CourseTabView view = new CourseTabView(courseManager, courseExporter, ensureSharedPreviewer());
            view.setActiveTheme(getResolvedTheme());
            view.setOnStatusChanged(this::updateStatus);
            view.setOnStateChanged(this::refreshCourseFooterUi);
            view.setOnRenderRequested(this::toggleRenderPane);
            view.setOnRailVisibilityChanged(visible -> {
                if (visible && isCourseRailSuppressedByRender()) {
                    collapseCourseRailForRender();
                    syncTopBarControlStates();
                    return;
                }
                if (!suppressingRailSync) {
                    restoreCourseRailOnRenderClose = false;
                }
                syncTopBarControlStates();
            });
            view.setOnActiveCourseDeleted(deletedCourse -> {
                if (isRenderPaneOpen()
                        && lectureRenderPane != null
                        && deletedCourse != null
                        && deletedCourse.equals(lectureRenderPane.getCurrentCourse())) {
                    closeRenderPane();
                }
            });
            view.setOnSortOrderChanged(order -> {
                if (!shuttingDown) {
                    AppExecutors.ioExecutor().execute(() -> {
                        if (!shuttingDown) {
                            calendarService.saveCourseSortOrder(order.getId());
                        }
                    });
                }
            });
            String filter = courseSearchField.getText();
            if (filter != null && !filter.isBlank()) {
                view.setFilterText(filter);
            }
            this.courseTabView = view;
            UiTheme.applyToRoot(view, getResolvedTheme());
            AppExecutors.ioExecutor().execute(() -> {
                if (shuttingDown) {
                    return;
                }
                try {
                    CourseSortOrder savedOrder = CourseSortOrder.fromId(calendarService.loadCourseSortOrder());
                    Platform.runLater(() -> {
                        if (!shuttingDown && courseTabView == view) {
                            view.setSortOrder(savedOrder);
                        }
                    });
                } catch (Exception ignored) {
                }
            });
        }
        return courseTabView;
    }

    private HBox buildTopBar() {
        sidebarToggleBtn.setId("sidebarToggleBtn");
        sidebarToggleBtn.setMinWidth(Region.USE_PREF_SIZE);
        sidebarToggleBtn.setTooltip(sidebarToggleTooltip);
        sidebarToggleBtn.setOnAction(e -> {
            if (activeMode == ViewMode.CALENDAR) {
                if (isRenderPaneOpen()) {
                    calendarTabView.setInspectorVisible(false);
                    updateStatus("Close Render to open the Calendar panel.");
                    syncTopBarControlStates();
                    pulseSuppressedCue();
                    return;
                }
                calendarTabView.toggleInspector();
            } else if (activeMode == ViewMode.COURSES && courseTabView != null) {
                if (isCourseRailSuppressedByRender()) {
                    collapseCourseRailForRender();
                    updateStatus("Close Render to open the Courses panel.");
                    syncTopBarControlStates();
                    pulseSuppressedCue();
                    return;
                }
                courseTabView.toggleRail();
            }
        });

        calendarNavBtn.setId("navCalendarBtn");
        coursesNavBtn.setId("navCoursesBtn");
        timerNavBtn.setId("navTimerBtn");
        calendarNavBtn.setMinWidth(Region.USE_PREF_SIZE);
        coursesNavBtn.setMinWidth(Region.USE_PREF_SIZE);
        timerNavBtn.setMinWidth(Region.USE_PREF_SIZE);
        calendarNavBtn.getStyleClass().add("lc-segment");
        coursesNavBtn.getStyleClass().add("lc-segment");
        timerNavBtn.getStyleClass().add("lc-segment");
        calendarNavBtn.setOnAction(e -> switchToCalendar());
        coursesNavBtn.setOnAction(e -> switchToCourses());
        timerNavBtn.setOnAction(e -> switchToTimer());

        HBox navGroup = new HBox(2, calendarNavBtn, coursesNavBtn, timerNavBtn);
        navGroup.getStyleClass().add("lc-segment-group");

        HBox leftCluster = new HBox(8, sidebarToggleBtn, navGroup);
        leftCluster.setAlignment(Pos.CENTER_LEFT);

        Region leftSpacer = new Region();
        HBox.setHgrow(leftSpacer, Priority.ALWAYS);
        Region rightSpacer = new Region();
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);

        closeRenderBtn.setId("closeRenderBtn");
        closeRenderBtn.getStyleClass().add("lc-render-pill");
        closeRenderBtn.setMinWidth(Region.USE_PREF_SIZE);
        closeRenderBtn.setVisible(false);
        closeRenderBtn.setManaged(false);
        closeRenderBtn.setOnAction(e -> closeRenderPane());

        Button settingsBtn = buildSettingsButton();
        settingsBtn.setOnAction(e -> openSettingsDialog());

        HBox rightCluster = new HBox(8, closeRenderBtn, calendarActionsBox, courseActionsBox, settingsBtn);
        rightCluster.setAlignment(Pos.CENTER_RIGHT);

        HBox topBar = new HBox(8, leftCluster, leftSpacer, calendarCommandBox, courseCommandBox, rightSpacer, rightCluster);
        topBar.getStyleClass().add("lc-topbar");
        topBar.setAlignment(Pos.CENTER_LEFT);
        return topBar;
    }

    private HBox buildCalendarCommandBox() {
        sentenceField.setPromptText("Add or schedule with natural language...");
        sentenceField.getStyleClass().add("lc-command-field");
        sentenceField.setMinWidth(80);
        sentenceField.setPrefWidth(420);
        sentenceField.setMaxWidth(540);
        HBox.setHgrow(sentenceField, Priority.ALWAYS);
        sentenceField.setOnAction(e -> submitSentence());

        parserModeBox.getItems().setAll(ParserMode.values());
        parserModeBox.setValue(ParserMode.AUTO);

        addSentenceBtn.getStyleClass().add("lc-btn-primary");
        addSentenceBtn.setMinWidth(Region.USE_PREF_SIZE);
        addSentenceBtn.setOnAction(e -> submitSentence());

        HBox box = new HBox(6, sentenceField, parserModeBox, addSentenceBtn);
        box.setAlignment(Pos.CENTER);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private HBox buildCourseCommandBox() {
        courseSearchField.setPromptText("Filter courses (e.g. CMPT 201)...");
        courseSearchField.getStyleClass().add("lc-command-field");
        courseSearchField.setMinWidth(80);
        courseSearchField.setPrefWidth(340);
        courseSearchField.setMaxWidth(440);
        courseSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (courseTabView != null) {
                courseTabView.setFilterText(newVal);
            }
        });

        HBox box = new HBox(courseSearchField);
        box.setAlignment(Pos.CENTER);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private HBox buildCalendarActionsBox() {
        Button newEventBtn = new Button("+ Event");
        newEventBtn.setMinWidth(Region.USE_PREF_SIZE);
        newEventBtn.setOnAction(e -> calendarTabView.openNewEventDialogDefault());

        MenuItem importFileItem = new MenuItem("Import .ics File...");
        importFileItem.setOnAction(e -> calendarTabView.importIcsFile());
        MenuItem pasteIcsItem = new MenuItem("Paste .ics Text...");
        pasteIcsItem.setOnAction(e -> calendarTabView.pasteIcsText());
        MenuItem exportIcsItem = new MenuItem("Export .ics...");
        exportIcsItem.setOnAction(e -> calendarTabView.exportIcsFile());
        icsMenuBtn.getItems().setAll(importFileItem, pasteIcsItem, exportIcsItem);
        icsMenuBtn.setMinWidth(Region.USE_PREF_SIZE);

        HBox box = new HBox(6, newEventBtn, icsMenuBtn);
        box.setAlignment(Pos.CENTER_RIGHT);
        return box;
    }

    private HBox buildCourseActionsBox() {
        renderCourseBtn.setId("renderCourseBtn");
        renderCourseBtn.getStyleClass().add("lc-btn-primary");
        renderCourseBtn.setMinWidth(Region.USE_PREF_SIZE);
        renderCourseBtn.setDisable(true);
        renderCourseBtn.setOnAction(e -> toggleRenderPane());

        exportCourseItem.setOnAction(e -> {
            if (courseTabView != null) {
                courseTabView.exportSelectedCourse();
            }
        });
        exportAllItem.setOnAction(e -> {
            if (courseTabView != null) {
                courseTabView.exportAllCourses();
            }
        });
        exportMenuBtn.getItems().setAll(exportCourseItem, exportAllItem);
        exportMenuBtn.setMinWidth(Region.USE_PREF_SIZE);

        HBox box = new HBox(6, renderCourseBtn, exportMenuBtn);
        box.setAlignment(Pos.CENTER_RIGHT);
        return box;
    }

    private HBox buildBottomBar() {
        coursePathBottomLabel.getStyleClass().add("dim-label");
        coursePathBottomLabel.setMinWidth(0);
        statusLabel.getStyleClass().add("status-label");
        statusLabel.setMinWidth(0);
        timerStatusPill.setId("timerStatusPill");
        timerStatusPill.getStyleClass().addAll("stats-pill", "timer-status-pill");
        timerStatusPill.setMinWidth(Region.USE_PREF_SIZE);
        timerStatusPill.setVisible(false);
        timerStatusPill.setManaged(false);
        timerStatusPill.setTooltip(new Tooltip("Open the Timer tab"));
        timerStatusPill.setOnAction(e -> switchToTimer());

        statsPill.getStyleClass().add("stats-pill");
        statsPill.setMinWidth(Region.USE_PREF_SIZE);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox bottomBar = new HBox(10,
                statusLabel,
                spacer,
                coursePathBottomLabel,
                timerStatusPill,
                statsPill);
        bottomBar.getStyleClass().add("lc-bottombar");
        bottomBar.setAlignment(Pos.CENTER_LEFT);
        return bottomBar;
    }

    private void refreshTimerStatusPill() {
        if (shuttingDown) {
            return;
        }
        String summary = timerTabView.getCompactSummary();
        timerStatusPill.setText(summary);
        timerStatusPill.setVisible(!summary.isEmpty());
        timerStatusPill.setManaged(!summary.isEmpty());
        timerStatusPill.getStyleClass().remove("timer-status-pill-alert");
        if (timerTabView.getSession().isNextPhaseReady()) {
            timerStatusPill.getStyleClass().add("timer-status-pill-alert");
        }
    }

    private void switchToCalendar() {
        if (shuttingDown) {
            return;
        }
        exitAnyFullScreen();
        ViewMode previousMode = activeMode;
        activeMode = ViewMode.CALENDAR;
        if (courseTabView != null) {
            courseTabView.flushPendingEdits();
            courseTabView.releaseTransientCaches(!isRenderPaneOpen());
        }
        boolean renderOpen = isRenderPaneOpen();
        calendarTabView.setExternalSidePanelActive(renderOpen);
        if (renderOpen) {
            calendarTabView.setInspectorVisible(false);
        }
        mainContentHost.getChildren().setAll(calendarTabView);
        revealView(calendarTabView, previousMode);
        updateModeVisibility();
        statusLabel.setText(calendarTabView.getLastStatus());
        refreshFooter();
    }

    private void switchToTimer() {
        if (shuttingDown) {
            return;
        }
        exitAnyFullScreen();
        ViewMode previousMode = activeMode;
        activeMode = ViewMode.TIMER;
        if (courseTabView != null) {
            courseTabView.flushPendingEdits();
            courseTabView.releaseTransientCaches(!isRenderPaneOpen());
        }
        mainContentHost.getChildren().setAll(timerTabView);
        revealView(timerTabView, previousMode);
        updateModeVisibility();
        statusLabel.setText(timerTabView.getLastStatus());
        refreshFooter();
    }

    private void loadTimerSettingsAsync() {
        AppExecutors.ioExecutor().execute(() -> {
            if (shuttingDown) {
                return;
            }
            try {
                PomodoroSettings saved = calendarService.loadPomodoroSettings();
                Platform.runLater(() -> timerTabView.applySavedSettings(saved));
            } catch (Exception ignored) {
                // Defaults stay in place if the saved settings cannot be read.
            }
        });
    }

    private void saveTimerSettingsAsync() {
        AppExecutors.ioExecutor().execute(() -> {
            // Reading the latest value under the lock keeps overlapping saves from storing an older one.
            synchronized (timerSettingsSaveLock) {
                calendarService.savePomodoroSettings(timerTabView.getSession().getSettings());
            }
        });
    }

    private void switchToCourses() {
        if (shuttingDown) {
            return;
        }
        exitAnyFullScreen();
        ViewMode previousMode = activeMode;
        activeMode = ViewMode.COURSES;
        CourseTabView view = ensureCourseTabView();
        if (isCourseRailSuppressedByRender() && view.isRailVisible()) {
            collapseCourseRailForRender();
        }
        mainContentHost.getChildren().setAll(view);
        revealView(view, previousMode);
        view.syncWithDiskOnTabActivated();
        view.ensureActivePreviewLoaded();
        updateModeVisibility();
        statusLabel.setText(view.getLastStatus());
        refreshCourseFooterUi();
    }

    private void exitAnyFullScreen() {
        if (renderFullScreen) {
            setRenderFullScreen(false);
        }
        if (appFullScreen) {
            setAppFullScreen(false);
        }
    }

    boolean isRenderPaneOpen() {
        return lectureRenderPane != null
                && (workspaceSplit.getItems().contains(lectureRenderPane) || renderFullScreen);
    }

    private double resolveViewportWidth() {
        double width = getWidth();
        if (width > 0.0) {
            return width;
        }
        if (getScene() != null && getScene().getWidth() > 0.0) {
            return getScene().getWidth();
        }
        return 0.0;
    }

    private boolean isCourseRailSuppressedByRender() {
        double width = resolveViewportWidth();
        return isRenderPaneOpen() && width > 0.0 && width < MIN_WIDTH_FOR_COURSE_RAIL_WITH_RENDER;
    }

    private void collapseCourseRailForRender() {
        if (courseTabView != null && courseTabView.isRailVisible()) {
            restoreCourseRailOnRenderClose = true;
            suppressingRailSync = true;
            try {
                courseTabView.setRailVisible(false);
            } finally {
                suppressingRailSync = false;
            }
        }
    }

    private void rebalanceRenderSplitOnShrink() {
        if (shuttingDown || !isRenderPaneOpen() || renderFullScreen || workspaceSplit.getDividers().size() != 1) {
            return;
        }
        double splitW = workspaceSplit.getWidth() > 0.0 ? workspaceSplit.getWidth() : resolveViewportWidth();
        if (splitW <= 0.0) {
            return;
        }
        double currentDiv = workspaceSplit.getDividers().get(0).getPosition();
        double rpWidth = (1.0 - currentDiv) * splitW;
        double leftMin = Math.max(0.0, mainContentHost.minWidth(-1));
        double targetMinRp = Math.min(440.0, Math.max(220.0, splitW - leftMin - 4.0));
        if (rpWidth < targetMinRp) {
            double maxAllowedDiv = Math.max(0.25, Math.min(0.75, (splitW - targetMinRp) / splitW));
            if (currentDiv > maxAllowedDiv + 0.005) {
                workspaceSplit.setDividerPositions(maxAllowedDiv);
            }
        }
    }

    private void toggleRenderPane() {
        if (isRenderPaneOpen()) {
            closeRenderPane();
        } else {
            openRenderPane();
        }
    }

    private void openRenderPane() {
        CourseTabView view = ensureCourseTabView();
        Course selectedCourse = view.getSelectedCourse();
        if (selectedCourse == null) {
            updateStatus("Select a course first to render its files.");
            return;
        }
        view.flushPendingEdits();

        calendarTabView.setExternalSidePanelActive(true);
        calendarTabView.setInspectorVisible(false);
        if (view.isRailVisible()) {
            restoreCourseRailOnRenderClose = true;
            suppressingRailSync = true;
            try {
                view.setRailVisible(false);
            } finally {
                suppressingRailSync = false;
            }
        }

        if (lectureRenderPane == null) {
            lectureRenderPane = new LectureRenderPane(courseManager, view.getPreviewer());
            lectureRenderPane.setOnFullScreenToggle(this::setRenderFullScreen);
            lectureRenderPane.setOnCloseRequested(this::closeRenderPane);
            lectureRenderPane.setOnStatusChanged(this::updateStatus);
        }
        UiTheme.applyToRoot(lectureRenderPane, getResolvedTheme());

        double clampedDivider = Math.max(0.25, Math.min(0.75, savedSplitDivider));
        savedSplitDivider = clampedDivider;
        if (!renderFullScreen && !workspaceSplit.getItems().contains(lectureRenderPane)) {
            workspaceSplit.getItems().setAll(mainContentHost, lectureRenderPane);
            workspaceSplit.setDividerPositions(clampedDivider);
            renderReveal.play(lectureRenderPane, 0.0, 0.0);
            LectureRenderPane addedPane = lectureRenderPane;
            Platform.runLater(() -> {
                if (!renderFullScreen && lectureRenderPane == addedPane && workspaceSplit.getItems().contains(addedPane)) {
                    workspaceSplit.setDividerPositions(clampedDivider);
                }
            });
        }

        updateRenderButtonStates();
        lectureRenderPane.loadCourseContext(
                selectedCourse,
                view.getSelectedSection(),
                view.getSelectedItem(),
                view.getActiveSortOrder()
        );
    }

    private void closeRenderPane() {
        if (!renderFullScreen && workspaceSplit.getDividers().size() == 1) {
            savedSplitDivider = workspaceSplit.getDividers().get(0).getPosition();
        }
        renderReveal.stop();
        LectureRenderPane paneToClose = this.lectureRenderPane;
        this.lectureRenderPane = null;
        if (paneToClose != null) {
            paneToClose.setOnFullScreenToggle(null);
            paneToClose.setOnCloseRequested(null);
            paneToClose.setOnStatusChanged(null);
            paneToClose.setOnLoadProgress(null);
            paneToClose.releaseResources();
            if (paneToClose.getScene() != null) {
                paneToClose.applyCss();
                paneToClose.layout();
            }
        }
        if (renderFullScreen) {
            setRenderFullScreen(false);
        }
        workspaceSplit.getItems().setAll(mainContentHost);
        calendarTabView.setExternalSidePanelActive(false);
        if (restoreCourseRailOnRenderClose) {
            restoreCourseRailOnRenderClose = false;
            if (courseTabView != null) {
                suppressingRailSync = true;
                try {
                    courseTabView.setRailVisible(true);
                } finally {
                    suppressingRailSync = false;
                }
            }
        }
        updateRenderButtonStates();
    }

    private void updateRenderButtonStates() {
        syncTopBarControlStates();
    }

    private void syncTopBarControlStates() {
        boolean renderOpen = isRenderPaneOpen();
        boolean calendarMode = activeMode == ViewMode.CALENDAR;
        boolean coursesMode = activeMode == ViewMode.COURSES;

        closeRenderBtn.setVisible(renderOpen);
        closeRenderBtn.setManaged(renderOpen);

        renderCourseBtn.setText("Render");
        renderCourseBtn.setVisible(!renderOpen);
        renderCourseBtn.setManaged(!renderOpen);
        boolean hasSelected = courseTabView != null && courseTabView.hasSelectedCourse();
        renderCourseBtn.setDisable(renderOpen || !hasSelected);

        if (courseTabView != null) {
            courseTabView.setRenderOpenState(renderOpen);
        }

        sidebarToggleBtn.setVisible(calendarMode || coursesMode);
        sidebarToggleBtn.setManaged(calendarMode || coursesMode);
        sidebarToggleBtn.getStyleClass().removeAll("lc-segment-active", "lc-panel-suppressed");
        if (calendarMode) {
            sidebarToggleBtn.setDisable(false);
            if (renderOpen) {
                sidebarToggleBtn.getStyleClass().add("lc-panel-suppressed");
                sidebarToggleTooltip.setText("Close Render to open the Calendar panel");
            } else {
                if (calendarTabView.isInspectorVisible()) {
                    sidebarToggleBtn.getStyleClass().add("lc-segment-active");
                }
                sidebarToggleTooltip.setText("Toggle Calendar side panel");
            }
        } else if (coursesMode) {
            sidebarToggleBtn.setDisable(courseTabView == null);
            if (isCourseRailSuppressedByRender()) {
                sidebarToggleBtn.getStyleClass().add("lc-panel-suppressed");
                sidebarToggleTooltip.setText("Close Render to open the Courses panel");
            } else {
                if (courseTabView != null && courseTabView.isRailVisible()) {
                    sidebarToggleBtn.getStyleClass().add("lc-segment-active");
                }
                sidebarToggleTooltip.setText("Toggle Courses list panel");
            }
        }
    }

    private Stage resolveWindowStage() {
        if (getScene() != null && getScene().getWindow() instanceof Stage) {
            return (Stage) getScene().getWindow();
        }
        return null;
    }

    private void attachFullScreenListener(Stage stage) {
        if (stage != null && !fullScreenListenerAttached) {
            fullScreenListenerAttached = true;
            stage.fullScreenProperty().addListener((obs, wasFull, isFull) -> {
                if (!isFull) {
                    if (renderFullScreen) {
                        restoreSideBySideFromFullScreen();
                    }
                    if (appFullScreen) {
                        restoreAppFromFullScreen();
                    }
                }
            });
        }
    }

    private void setRenderFullScreen(boolean enable) {
        Stage stage = resolveWindowStage();
        attachFullScreenListener(stage);

        if (enable) {
            if (lectureRenderPane == null || renderFullScreen || stage == null || !stage.isShowing()) {
                return;
            }
            appFullScreen = false;
            if (workspaceSplit.getItems().contains(lectureRenderPane) && workspaceSplit.getDividers().size() == 1) {
                savedSplitDivider = workspaceSplit.getDividers().get(0).getPosition();
            }
            renderFullScreen = true;
            lectureRenderPane.setFullScreenState(true);
            setTop(null);
            setBottom(null);
            workspaceSplit.getItems().setAll(lectureRenderPane);
            enterStageFullScreen(stage);
        } else {
            fullScreenVerify.stop();
            if (stage != null && stage.isFullScreen()) {
                stage.setFullScreen(false);
            }
            restoreSideBySideFromFullScreen();
        }
    }

    private void restoreSideBySideFromFullScreen() {
        if (!renderFullScreen) {
            return;
        }
        renderFullScreen = false;
        setTop(topBar);
        setBottom(bottomBar);
        if (lectureRenderPane != null) {
            lectureRenderPane.setFullScreenState(false);
            workspaceSplit.getItems().setAll(mainContentHost, lectureRenderPane);
            double restoreDivider = savedSplitDivider;
            Platform.runLater(() -> {
                if (!renderFullScreen && workspaceSplit.getItems().contains(lectureRenderPane)) {
                    workspaceSplit.setDividerPositions(restoreDivider);
                }
            });
        } else {
            workspaceSplit.getItems().setAll(mainContentHost);
        }
        restorePreFullScreenMaximized(resolveWindowStage());
        titleBarAfterFullScreen.playFromStart();
    }

    private void setAppFullScreen(boolean enable) {
        Stage stage = resolveWindowStage();
        attachFullScreenListener(stage);

        if (enable) {
            if (appFullScreen || renderFullScreen || stage == null || !stage.isShowing()) {
                return;
            }
            appFullScreen = true;
            enterStageFullScreen(stage);
        } else {
            fullScreenVerify.stop();
            if (stage != null && stage.isFullScreen()) {
                stage.setFullScreen(false);
            }
            restoreAppFromFullScreen();
        }
    }

    private void restoreAppFromFullScreen() {
        if (!appFullScreen) {
            return;
        }
        appFullScreen = false;
        restorePreFullScreenMaximized(resolveWindowStage());
        titleBarAfterFullScreen.playFromStart();
    }

    private void enterStageFullScreen(Stage stage) {
        if (stage == null) {
            return;
        }
        if (!stage.isFullScreen()) {
            preFullScreenMaximized = stage.isMaximized();
        }
        stage.setFullScreenExitHint("");
        stage.setFullScreen(true);
        fullScreenVerify.playFromStart();
    }

    private void verifyStageFullScreen() {
        Stage stage = resolveWindowStage();
        boolean anyFullScreen = renderFullScreen || appFullScreen;
        if (stage != null && anyFullScreen && !stage.isFullScreen()) {
            stage.setFullScreenExitHint("");
            stage.setFullScreen(true);
            stage.requestFocus();
        }
    }

    private void restorePreFullScreenMaximized(Stage stage) {
        if (stage != null && preFullScreenMaximized) {
            preFullScreenMaximized = false;
            Platform.runLater(() -> {
                if (!stage.isFullScreen() && !stage.isMaximized()) {
                    stage.setMaximized(true);
                }
            });
        } else {
            preFullScreenMaximized = false;
        }
    }

    private void updateModeVisibility() {
        calendarNavBtn.getStyleClass().remove("lc-segment-active");
        coursesNavBtn.getStyleClass().remove("lc-segment-active");
        timerNavBtn.getStyleClass().remove("lc-segment-active");

        boolean calendarMode = activeMode == ViewMode.CALENDAR;
        boolean coursesMode = activeMode == ViewMode.COURSES;

        if (calendarMode) {
            calendarNavBtn.getStyleClass().add("lc-segment-active");
        } else if (coursesMode) {
            coursesNavBtn.getStyleClass().add("lc-segment-active");
        } else {
            timerNavBtn.getStyleClass().add("lc-segment-active");
        }

        calendarCommandBox.setVisible(calendarMode);
        calendarCommandBox.setManaged(calendarMode);
        calendarActionsBox.setVisible(calendarMode);
        calendarActionsBox.setManaged(calendarMode);

        courseCommandBox.setVisible(coursesMode);
        courseCommandBox.setManaged(coursesMode);
        courseActionsBox.setVisible(coursesMode);
        courseActionsBox.setManaged(coursesMode);
        coursePathBottomLabel.setVisible(coursesMode);
        coursePathBottomLabel.setManaged(coursesMode);

        syncTopBarControlStates();
    }

    private void submitSentence() {
        if (shuttingDown || addSentenceBtn.isDisabled()) {
            return;
        }
        String text = sentenceField.getText();
        ParserMode mode = parserModeBox.getValue();
        addSentenceBtn.setDisable(true);
        calendarTabView.submitSentence(text, mode, succeeded -> {
            addSentenceBtn.setDisable(false);
            if (Boolean.TRUE.equals(succeeded)) {
                sentenceField.clear();
            }
        });
    }

    static boolean isModalDialogShowing() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window instanceof Stage stage && stage.getModality() != Modality.NONE) {
                return true;
            }
        }
        return false;
    }

    private void openSettingsDialog() {
        if (shuttingDown || openSettingsDialog != null || isModalDialogShowing()) {
            return;
        }
        SettingsDialog dialog = new SettingsDialog(
                getScene().getWindow(),
                calendarService,
                activeTheme,
                () -> systemDarkMode,
                this::applyTheme,
                use24HourFormat,
                this::applyTimeFormat,
                () -> {
                    calendarTabView.clearSelection();
                    calendarTabView.refreshView();
                    refreshFooter();
                },
                this::updateStatus
        );
        this.openSettingsDialog = dialog;
        try {
            dialog.showAndWait();
        } finally {
            this.openSettingsDialog = null;
        }
    }

    public void flushPendingEdits() {
        flushPendingEditsAsync();
    }

    public CompletableFuture<Void> flushPendingEditsAsync() {
        if (courseTabView != null) {
            return courseTabView.flushPendingEditsAsync();
        }
        return CompletableFuture.completedFuture(null);
    }

    public void shutdown() {
        if (shutdownCompleted) {
            return;
        }
        shuttingDown = true;
        statsRequestSeq.incrementAndGet();
        titleBarAfterFullScreen.stop();
        fullScreenVerify.stop();
        viewSwitchReveal.stop();
        renderReveal.stop();
        if (startupIntro != null) {
            startupIntro.finish();
        }
        stopAndResetFade(panelPulseFade);
        Window.getWindows().removeListener(popupThemeSyncListener);
        CompletableFuture<Void> pendingEdits = flushPendingEditsAsync();
        try {
            pendingEdits.get(2L, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
        }
        timerTabView.shutdown();
        calendarTabView.shutdown();
        if (lectureRenderPane != null) {
            lectureRenderPane.releaseResources();
            lectureRenderPane = null;
        }
        if (courseTabView != null) {
            courseTabView.shutdownPreviewer();
            courseTabView = null;
        }
        if (sharedPreviewer != null) {
            sharedPreviewer.cleanupAllPdfCaches();
        }
        themeDetector.close();
        CalendarService.shutdownHttp();
        AppExecutors.shutdown();
        calendarService.shutdown();
        shutdownCompleted = true;
    }

    public UiTheme getResolvedTheme() {
        return activeTheme.resolve(systemDarkMode);
    }

    public Color getResolvedBackgroundColor() {
        return switch (getResolvedTheme()) {
            case MIDNIGHT -> Color.web("#09090B");
            case PAPER -> Color.web("#FFFFFF");
            case CHARCOAL, SYSTEM -> Color.web("#1C1C1E");
        };
    }

    public void applyNativeTitleBar() {
        WindowsTitleBar.applyToAllProcessWindows(getResolvedTheme());
    }

    private void handleSystemThemeChanged(boolean nextDark) {
        this.systemDarkMode = nextDark;
        Platform.runLater(() -> {
            if (!shuttingDown && activeTheme == UiTheme.SYSTEM) {
                applyTheme(UiTheme.SYSTEM);
                if (openSettingsDialog != null) {
                    openSettingsDialog.refreshResolvedTheme(nextDark);
                }
            }
        });
    }

    public void applyTimeFormat(boolean use24Hour) {
        this.use24HourFormat = use24Hour;
        calendarTabView.setUse24HourFormat(use24Hour);
    }

    public void applyTheme(UiTheme theme) {
        UiTheme nextTheme = theme != null ? theme : UiTheme.SYSTEM;
        this.activeTheme = nextTheme;
        if (nextTheme == UiTheme.SYSTEM) {
            this.systemDarkMode = themeDetector.refreshDarkMode();
            this.themeDetector.start();
        } else {
            this.themeDetector.stop();
        }
        UiTheme resolved = nextTheme.resolve(systemDarkMode);
        for (UiTheme candidate : UiTheme.values()) {
            getStyleClass().remove(candidate.getStyleClass());
        }
        getStyleClass().add(resolved.getStyleClass());
        if (getScene() != null) {
            getScene().setFill(getResolvedBackgroundColor());
        }
        calendarTabView.setActiveTheme(resolved);
        UiTheme.applyToRoot(calendarTabView, resolved);
        UiTheme.applyToRoot(timerTabView, resolved);
        if (courseTabView != null) {
            courseTabView.setActiveTheme(resolved);
            UiTheme.applyToRoot(courseTabView, resolved);
        }
        if (lectureRenderPane != null) {
            UiTheme.applyToRoot(lectureRenderPane, resolved);
        }
        syncPopupThemes(resolved);
        if (getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing()) {
            applyNativeTitleBar();
        }
    }

    private void syncPopupThemes(UiTheme resolved) {
        if (shuttingDown || resolved == null) {
            return;
        }
        for (Window window : java.util.List.copyOf(Window.getWindows())) {
            if (window instanceof PopupWindow && window.getScene() != null && window.getScene().getRoot() != null) {
                UiTheme.applyToRoot(window.getScene().getRoot(), resolved);
            }
        }
    }

    /** Slides the new tab in from the side it sits on in the tab bar. */
    private void revealView(Node view, ViewMode previousMode) {
        if (shuttingDown || getScene() == null || previousMode == activeMode) {
            return;
        }
        viewSwitchReveal.play(view, 0.0, activeMode.ordinal() > previousMode.ordinal() ? VIEW_SLIDE : -VIEW_SLIDE);
    }

    /**
     * Shows the stage without a blank white frame and plays the startup animation.
     */
    public void showWithIntro(Stage stage) {
        startupIntro = new StartupIntro(workspaceSplit, () -> {
            getChildren().remove(startupIntro);
            startupIntro = null;
        });
        getChildren().add(startupIntro);
        WindowReveal.hide(stage);
        stage.show();
        applyNativeTitleBar();
        WindowReveal.fadeInWhenRendered(stage, 240, () -> {
            if (startupIntro != null) {
                startupIntro.play();
            }
        });
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (startupIntro != null) {
            startupIntro.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }

    private static Button buildSettingsButton() {
        SVGPath gear = new SVGPath();
        gear.setContent(GEAR_PATH);
        gear.setFillRule(FillRule.EVEN_ODD);
        gear.getStyleClass().add("settings-gear");

        Button button = new Button();
        button.setId("settingsBtn");
        button.getStyleClass().add("settings-icon-btn");
        button.setGraphic(gear);
        button.setAccessibleText("Settings");
        button.setTooltip(new Tooltip("Settings"));
        button.setMinWidth(Region.USE_PREF_SIZE);

        RotateTransition turn = new RotateTransition(Duration.millis(320), gear);
        turn.setInterpolator(RevealAnimation.EASE);
        button.hoverProperty().addListener((obs, wasHover, isHover) -> {
            turn.stop();
            turn.setToAngle(isHover ? 45.0 : 0.0);
            turn.play();
        });
        return button;
    }

    private void pulseSuppressedCue() {
        if (shuttingDown) {
            return;
        }
        stopAndResetFade(panelPulseFade);
        Node target = closeRenderBtn.isVisible() ? closeRenderBtn : statusLabel;
        target.setOpacity(0.65);
        panelPulseFade.setNode(target);
        panelPulseFade.setFromValue(0.65);
        panelPulseFade.setToValue(1.0);
        panelPulseFade.setInterpolator(Interpolator.EASE_OUT);
        panelPulseFade.setOnFinished(e -> target.setOpacity(1.0));
        panelPulseFade.playFromStart();
    }

    private static void stopAndResetFade(FadeTransition transition) {
        transition.stop();
        Node prev = transition.getNode();
        if (prev != null) {
            prev.setOpacity(1.0);
        }
        transition.setNode(null);
    }

    private void updateStatus(String status) {
        statusLabel.setText(status);
    }

    private void refreshFooter() {
        if (shuttingDown) {
            return;
        }
        refreshCourseFooterUi();
        refreshStatsAsync();
    }

    private void refreshCourseFooterUi() {
        if (courseTabView != null) {
            coursePathBottomLabel.setText(courseTabView.getActiveLocationSummary());
            boolean hasSelected = courseTabView.hasSelectedCourse();
            exportCourseItem.setDisable(!hasSelected);
            exportAllItem.setDisable(!courseTabView.hasCourses());
        } else {
            coursePathBottomLabel.setText("No course file selected");
            exportCourseItem.setDisable(true);
            exportAllItem.setDisable(true);
        }
        updateRenderButtonStates();
    }

    boolean isRenderFullScreen() {
        return renderFullScreen;
    }

    boolean isAppFullScreen() {
        return appFullScreen;
    }

    double getSavedSplitDivider() {
        return savedSplitDivider;
    }

    SplitPane getWorkspaceSplit() {
        return workspaceSplit;
    }

    LectureRenderPane getLectureRenderPane() {
        return lectureRenderPane;
    }

    CalendarTabView getCalendarTabView() {
        return calendarTabView;
    }

    TimerTabView getTimerTabView() {
        return timerTabView;
    }

    CourseTabView getCourseTabView() {
        return courseTabView;
    }

    Label getStatusLabel() {
        return statusLabel;
    }

    private void refreshStatsAsync() {
        if (shuttingDown) {
            return;
        }
        long seq = statsRequestSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (shuttingDown || statsRequestSeq.get() != seq) {
                return;
            }
            try {
                StorageStats stats = calendarService.getStorageStats();
                Platform.runLater(() -> {
                    if (!shuttingDown && statsRequestSeq.get() == seq) {
                        statsPill.setText(stats.getEventCount() + " events · " + stats.formatSize());
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (!shuttingDown && statsRequestSeq.get() == seq) {
                        statsPill.setText("Stats unavailable");
                    }
                });
            }
        });
    }
}
