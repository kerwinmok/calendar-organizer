package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseExporter;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.CalendarService;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.util.Duration;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class CourseTabView extends BorderPane {

    public static final int MAX_PREVIEW_PAGES = 3;

    private static final String RENDER_PAUSED_NOTICE =
            "Viewing in the Render pane on the right.\n\n"
                    + "Select a Markdown note to edit alongside it, or click Close Render to preview this PDF here.";

    private final CourseManager courseManager;
    private final CourseExporter courseExporter;
    private final CourseFilePreviewer previewer;
    private final AtomicLong coursesRequestSeq = new AtomicLong(0L);
    private final AtomicLong itemsRequestSeq = new AtomicLong(0L);
    private final AtomicLong previewRequestSeq = new AtomicLong(0L);
    private final Map<PdfPageCell, Boolean> activePdfCells = new WeakHashMap<>();
    private final Set<CompletableFuture<Void>> pendingSaveFutures = ConcurrentHashMap.newKeySet();

    private final SplitPane splitPane;
    private final VBox coursesRail;
    private final ListView<Course> courseListView = new ListView<>();
    private final List<Button> sectionButtons = new ArrayList<>();
    private final ComboBox<CourseSortOrder> sortBox = new ComboBox<>();
    private final ListView<CourseItem> itemListView = new ListView<>();
    private final Label courseHeading = new Label("Select a course");
    private final Label pathHeader = new Label("No file selected");
    private final Label dirtyIndicator = new Label("");
    private final TextArea editor = new TextArea();
    private final FlowPane previewNavBar = new FlowPane(6, 4);
    private final Button prevPageButton = new Button("< Prev");
    private final Button nextPageButton = new Button("Next >");
    private final Label pageIndicatorLabel = new Label("");
    private final Button zoomOutButton = new Button("-");
    private final Label zoomReadoutLabel = new Label("Fit");
    private final Button zoomInButton = new Button("+");
    private final Button zoomFitButton = new Button("Fit");
    private final Label previewLimitLabel = new Label("");
    private final Button previewRenderAllButton = new Button("Render All");
    private final HBox previewLimitBanner = new HBox(8);
    private final TextArea previewTextArea = new TextArea();
    private final ImageView pptxThumbView = new ImageView();
    private final VBox previewBox = new VBox(8);
    private final ImageView previewImageView = new ImageView();
    private final ScrollPane imageScrollPane = new ScrollPane();
    private final ListView<PdfPageSlot> pdfPagesListView = new ListView<>();
    private final Button saveButton = new Button("Save");
    private final Button openFileButton = new Button("Open File");
    private final Button openFolderButton = new Button("Open Folder");
    private final Button newItemButton = new Button("+ New Note");
    private final Button importFileButton = new Button("Import File");
    private final Button deleteItemButton = new Button("Delete");
    private final Button deleteCourseButton = new Button("Delete Course");
    private final Button renderCourseButton = new Button("Render");

    private List<Course> allCourses = List.of();
    private String filterText = "";
    private Course selectedCourse;
    private CourseSection selectedSection = CourseSection.LECTURES;
    private CourseSortOrder activeSortOrder = CourseSortOrder.NAME_ASC;
    private CourseItem selectedItem;
    private static final int MAX_PPTX_SLIDE_CACHE_ENTRIES = 12;

    private CourseFilePreviewer.PreviewKind activePreviewKind = CourseFilePreviewer.PreviewKind.UNSUPPORTED;
    private Path activePptxPath;
    private final Map<Integer, String> activePptxSlideCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, String> eldest) {
                    return size() > MAX_PPTX_SLIDE_CACHE_ENTRIES;
                }
            }
    );
    private final PauseTransition slowLoadHint = new PauseTransition(Duration.millis(120));
    private final FadeTransition railRevealFade = new FadeTransition(Duration.millis(130));
    private PauseTransition pdfResizeDebounce;
    private int activePageIndex;
    private int activeTotalPages;
    private int activeFullPageCount;
    private boolean pdfZoomFit = true;
    private double pdfZoomFactor = 1.0;
    private boolean dirty;
    private boolean loadingEditor;
    private boolean suppressItemSelectionReload;
    private boolean suppressCourseSelectionReload;
    private boolean railVisible = true;
    private boolean renderOpen;
    private volatile boolean disposed;
    private UiTheme activeTheme = UiTheme.CHARCOAL;
    private String lastStatus = "Ready.";
    private Consumer<String> onStatusChanged;
    private Runnable onStateChanged;
    private Consumer<CourseSortOrder> onSortOrderChanged;
    private Runnable onRenderRequested;
    private Consumer<Boolean> onRailVisibilityChanged;
    private Consumer<Course> onActiveCourseDeleted;

    public CourseTabView(CourseManager courseManager, CourseExporter courseExporter) {
        this(courseManager, courseExporter, new CourseFilePreviewer());
    }

    public CourseTabView(CourseManager courseManager,
                         CourseExporter courseExporter,
                         CourseFilePreviewer sharedPreviewer) {
        this.courseManager = courseManager;
        this.courseExporter = courseExporter;
        if (sharedPreviewer != null) {
            this.previewer = sharedPreviewer;
        } else {
            this.previewer = new CourseFilePreviewer();
        }

        this.coursesRail = buildCoursesPane();
        VBox filesPane = buildSectionFilesPane();
        VBox editorPane = buildEditorPane();

        this.splitPane = new SplitPane(coursesRail, filesPane, editorPane);
        this.splitPane.setDividerPositions(0.22, 0.45);
        setCenter(splitPane);

        refreshCourses();
    }

    private VBox buildCoursesPane() {
        Label heading = new Label("Courses");
        heading.getStyleClass().add("section-heading");

        VBox.setVgrow(courseListView, Priority.ALWAYS);
        courseListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (suppressCourseSelectionReload) {
                return;
            }
            flushPendingEdits();
            if (newVal != null) {
                selectedCourse = newVal;
                courseHeading.setText(newVal.getDisplayName());
                deleteCourseButton.setDisable(false);
                newItemButton.setDisable(false);
                importFileButton.setDisable(false);
                openFolderButton.setDisable(false);
                renderCourseButton.setDisable(false);
                refreshItems();
            } else {
                selectedCourse = null;
                courseHeading.setText("Select a course");
                deleteCourseButton.setDisable(true);
                newItemButton.setDisable(true);
                importFileButton.setDisable(true);
                openFolderButton.setDisable(true);
                renderCourseButton.setDisable(!renderOpen);
                itemListView.getItems().clear();
                clearEditor();
            }
            notifyStateChanged();
        });

        Button newCourseBtn = new Button("+ New Course");
        newCourseBtn.getStyleClass().add("lc-btn-primary");
        newCourseBtn.setMaxWidth(Double.MAX_VALUE);
        newCourseBtn.setOnAction(e -> handleCreateCourse());

        deleteCourseButton.setMaxWidth(Double.MAX_VALUE);
        deleteCourseButton.setDisable(true);
        deleteCourseButton.setOnAction(e -> handleDeleteCourse());

        VBox pane = new VBox(8, heading, courseListView, newCourseBtn, deleteCourseButton);
        pane.getStyleClass().add("lc-left-rail");
        pane.setPadding(new Insets(10));
        pane.setMinWidth(150);
        return pane;
    }

    private VBox buildSectionFilesPane() {
        courseHeading.getStyleClass().add("section-heading");
        courseHeading.setMinWidth(0);
        courseHeading.setTextOverrun(OverrunStyle.ELLIPSIS);
        renderCourseButton.setId("renderBtn");
        renderCourseButton.getStyleClass().add("lc-btn-primary");
        renderCourseButton.setMinWidth(Region.USE_PREF_SIZE);
        renderCourseButton.setDisable(true);
        renderCourseButton.setOnAction(e -> {
            if (onRenderRequested != null) {
                onRenderRequested.run();
            }
        });
        Region headingSpacer = new Region();
        HBox.setHgrow(headingSpacer, Priority.ALWAYS);
        HBox headingRow = new HBox(8, courseHeading, headingSpacer, renderCourseButton);
        headingRow.setAlignment(Pos.CENTER_LEFT);

        HBox segmentGroup = new HBox(2);
        segmentGroup.getStyleClass().add("lc-segment-group");
        for (CourseSection section : CourseSection.values()) {
            Button btn = new Button(section.getLabel());
            btn.getStyleClass().add("lc-segment");
            btn.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(btn, Priority.ALWAYS);
            btn.setOnAction(e -> selectSection(section));
            sectionButtons.add(btn);
            segmentGroup.getChildren().add(btn);
        }
        updateSectionButtons();

        sortBox.getItems().setAll(CourseSortOrder.values());
        sortBox.setValue(activeSortOrder);
        sortBox.setMinWidth(75);
        sortBox.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(sortBox, Priority.ALWAYS);
        sortBox.setOnAction(e -> {
            CourseSortOrder chosen = sortBox.getValue();
            if (chosen != null && chosen != activeSortOrder) {
                activeSortOrder = chosen;
                if (onSortOrderChanged != null) {
                    onSortOrderChanged.accept(chosen);
                }
                refreshItems();
            }
        });
        Label sortLabel = new Label("Sort");
        sortLabel.getStyleClass().add("dim-label");
        sortLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox sortRow = new HBox(8, sortLabel, sortBox);
        sortRow.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(itemListView, Priority.ALWAYS);
        itemListView.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (suppressItemSelectionReload) {
                return;
            }
            if (newItem != null) {
                loadItemIntoEditor(newItem);
            } else {
                clearEditor();
            }
        });
        itemListView.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2 && selectedItem != null && !selectedItem.isMarkdown()) {
                handleOpenExternalFile();
            }
        });

        Label dropHint = new Label("Drag & drop PDF, PPTX, or MD files here");
        dropHint.getStyleClass().add("dim-label");
        dropHint.setMinWidth(0);
        dropHint.setWrapText(true);

        newItemButton.setDisable(true);
        newItemButton.setMinWidth(Region.USE_PREF_SIZE);
        newItemButton.setOnAction(e -> handleCreateItem());
        importFileButton.setDisable(true);
        importFileButton.setMinWidth(Region.USE_PREF_SIZE);
        importFileButton.setOnAction(e -> handleImportFilesDialog());
        deleteItemButton.setDisable(true);
        deleteItemButton.setMinWidth(Region.USE_PREF_SIZE);
        deleteItemButton.setOnAction(e -> handleDeleteItem());

        FlowPane buttons = new FlowPane(4, 4, newItemButton, importFileButton, deleteItemButton);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox pane = new VBox(8, headingRow, segmentGroup, sortRow, itemListView, dropHint, buttons);
        pane.getStyleClass().add("lc-inset-pane");
        pane.setPadding(new Insets(10));
        pane.setMinWidth(185);
        installFileDragAndDrop(pane);
        return pane;
    }

    private void installFileDragAndDrop(VBox targetPane) {
        targetPane.setOnDragOver(event -> {
            Dragboard db = event.getDragboard();
            if (selectedCourse != null && db.hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            event.consume();
        });
        targetPane.setOnDragDropped(event -> {
            Dragboard db = event.getDragboard();
            boolean success = false;
            if (selectedCourse != null && db.hasFiles()) {
                importFilesList(db.getFiles());
                success = true;
            }
            event.setDropCompleted(success);
            event.consume();
        });
    }

    private VBox buildEditorPane() {
        pathHeader.getStyleClass().add("dim-label");
        pathHeader.setMinWidth(24);
        pathHeader.setTextOverrun(OverrunStyle.ELLIPSIS);
        dirtyIndicator.getStyleClass().add("caution-label");
        dirtyIndicator.setMinWidth(Region.USE_PREF_SIZE);

        openFileButton.setMinWidth(Region.USE_PREF_SIZE);
        openFileButton.setDisable(true);
        openFileButton.setOnAction(e -> handleOpenExternalFile());
        openFolderButton.setMinWidth(Region.USE_PREF_SIZE);
        openFolderButton.setDisable(true);
        openFolderButton.setOnAction(e -> handleOpenSectionFolder());
        saveButton.setMinWidth(Region.USE_PREF_SIZE);
        saveButton.setDisable(true);
        saveButton.setOnAction(e -> handleSaveItem());

        HBox pathRow = new HBox(6, pathHeader, dirtyIndicator);
        pathRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(pathHeader, Priority.ALWAYS);

        FlowPane actionsFlow = new FlowPane(6, 4, openFileButton, openFolderButton, saveButton);
        actionsFlow.setAlignment(Pos.CENTER_LEFT);

        VBox topBar = new VBox(5, pathRow, actionsFlow);

        pageIndicatorLabel.getStyleClass().add("dim-label");
        pageIndicatorLabel.setMinWidth(Region.USE_PREF_SIZE);
        prevPageButton.setMinWidth(Region.USE_PREF_SIZE);
        prevPageButton.setOnAction(e -> stepPreviewPage(-1));
        nextPageButton.setMinWidth(Region.USE_PREF_SIZE);
        nextPageButton.setOnAction(e -> stepPreviewPage(1));
        zoomOutButton.setMinWidth(Region.USE_PREF_SIZE);
        zoomOutButton.setOnAction(e -> adjustPdfZoom(-0.15));
        zoomInButton.setMinWidth(Region.USE_PREF_SIZE);
        zoomInButton.setOnAction(e -> adjustPdfZoom(0.15));
        zoomFitButton.setMinWidth(Region.USE_PREF_SIZE);
        zoomFitButton.setOnAction(e -> resetPdfZoomToFit());
        zoomReadoutLabel.getStyleClass().add("dim-label");
        zoomReadoutLabel.setMinWidth(Region.USE_PREF_SIZE);
        previewNavBar.setAlignment(Pos.CENTER_LEFT);
        previewNavBar.getChildren().setAll(
                prevPageButton, nextPageButton, pageIndicatorLabel,
                zoomOutButton, zoomReadoutLabel, zoomInButton, zoomFitButton
        );
        hidePreviewNavBar();

        previewLimitLabel.getStyleClass().add("dim-label");
        previewLimitLabel.setMinWidth(0);
        previewLimitLabel.setWrapText(true);
        HBox.setHgrow(previewLimitLabel, Priority.ALWAYS);
        previewRenderAllButton.setId("previewRenderAllBtn");
        previewRenderAllButton.getStyleClass().add("lc-btn-primary");
        previewRenderAllButton.setMinWidth(Region.USE_PREF_SIZE);
        previewRenderAllButton.setOnAction(e -> {
            if (onRenderRequested != null) {
                onRenderRequested.run();
            }
        });
        previewLimitBanner.setId("previewLimitBanner");
        previewLimitBanner.getStyleClass().add("lc-subbar");
        previewLimitBanner.setAlignment(Pos.CENTER_LEFT);
        previewLimitBanner.setPadding(new Insets(6, 10, 6, 10));
        previewLimitBanner.getChildren().setAll(previewLimitLabel, previewRenderAllButton);
        hidePreviewLimitBanner();

        editor.getStyleClass().add("markdown-editor");
        editor.setWrapText(true);
        editor.setDisable(true);
        editor.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingEditor && selectedItem != null && selectedItem.isMarkdown()) {
                setDirty(true);
            }
        });

        KeyCombination saveCombo = new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN);
        editor.addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
            if (saveCombo.match(ev)) {
                handleSaveItem();
                ev.consume();
            }
        });

        previewTextArea.getStyleClass().add("markdown-editor");
        previewTextArea.setEditable(false);
        previewTextArea.setWrapText(true);
        VBox.setVgrow(previewTextArea, Priority.ALWAYS);

        pptxThumbView.setPreserveRatio(true);
        pptxThumbView.setFitHeight(150);
        pptxThumbView.setVisible(false);
        pptxThumbView.setManaged(false);

        previewBox.getChildren().setAll(pptxThumbView, previewTextArea);
        previewBox.setVisible(false);
        previewBox.setManaged(false);

        previewImageView.setPreserveRatio(true);
        previewImageView.setSmooth(true);
        StackPane imageHolder = new StackPane(previewImageView);
        imageHolder.setPadding(new Insets(6));
        imageScrollPane.setContent(imageHolder);
        imageScrollPane.setFitToWidth(true);
        imageScrollPane.widthProperty().addListener((obs, oldW, newW) -> updateImageFitWidth(newW.doubleValue()));
        imageScrollPane.setVisible(false);
        imageScrollPane.setManaged(false);

        configurePdfPagesListView();

        StackPane contentHost = new StackPane(editor, previewBox, imageScrollPane, pdfPagesListView);
        VBox.setVgrow(contentHost, Priority.ALWAYS);

        VBox pane = new VBox(8, topBar, previewNavBar, previewLimitBanner, contentHost);
        pane.getStyleClass().add("lc-canvas-pane");
        pane.setPadding(new Insets(10));
        pane.setMinWidth(180);
        return pane;
    }

    private void configurePdfPagesListView() {
        pdfPagesListView.getStyleClass().add("pdf-pages-list");
        pdfPagesListView.setCellFactory(list -> new PdfPageCell());
        pdfPagesListView.addEventFilter(ScrollEvent.SCROLL, ev -> {
            if (ev.isControlDown() && ev.getDeltaY() != 0.0 && activePreviewKind == CourseFilePreviewer.PreviewKind.PDF) {
                double delta = -0.15;
                if (ev.getDeltaY() > 0) {
                    delta = 0.15;
                }
                adjustPdfZoom(delta);
                ev.consume();
            }
        });
        final double[] lastMeasuredWidth = new double[]{-1.0};
        pdfResizeDebounce = new PauseTransition(Duration.millis(180));
        pdfResizeDebounce.setOnFinished(e -> {
            double currentW = pdfPagesListView.getWidth();
            if (pdfZoomFit
                    && pdfPagesListView.isVisible()
                    && !pdfPagesListView.getItems().isEmpty()
                    && (lastMeasuredWidth[0] < 0.0 || Math.abs(currentW - lastMeasuredWidth[0]) >= 8.0)) {
                lastMeasuredWidth[0] = currentW;
                pdfPagesListView.refresh();
            }
        });
        pdfPagesListView.widthProperty().addListener((obs, oldW, newW) -> {
            double next = newW.doubleValue();
            if (pdfZoomFit
                    && pdfPagesListView.isVisible()
                    && !pdfPagesListView.getItems().isEmpty()
                    && (lastMeasuredWidth[0] < 0.0 || Math.abs(next - lastMeasuredWidth[0]) >= 8.0)) {
                pdfResizeDebounce.playFromStart();
            }
        });
        pdfPagesListView.setVisible(false);
        pdfPagesListView.setManaged(false);
    }

    private final class PdfPageCell extends ListCell<PdfPageSlot> {
        private final Label pageLabel = new Label();
        private final Label loadingHint = new Label();
        private final ImageView pageImage = new ImageView();
        private final StackPane imageFrame = new StackPane(loadingHint, pageImage);
        private final VBox cellBox = new VBox(4, pageLabel, imageFrame);
        private final AtomicLong cellTicket = new AtomicLong(0L);
        private volatile boolean cellVisible;
        private PdfPageSlot boundSlot;
        private int boundRenderWidth;
        private int boundWidthBucket;

        PdfPageCell() {
            pageLabel.getStyleClass().add("dim-label");
            loadingHint.getStyleClass().add("dim-label");
            pageImage.setPreserveRatio(true);
            pageImage.setSmooth(true);
            imageFrame.getStyleClass().add("pdf-page-frame");
            imageFrame.setAlignment(Pos.CENTER);
            cellBox.setAlignment(Pos.TOP_CENTER);

            visibleProperty().addListener((obs, wasVisible, isNowVisible) -> {
                cellVisible = isNowVisible;
                if (!isNowVisible) {
                    cellTicket.incrementAndGet();
                    pageImage.setImage(null);
                } else if (boundSlot != null && !isEmpty()) {
                    startVisibleRenderIfNeeded();
                }
            });
            parentProperty().addListener((obs, oldParent, newParent) -> {
                if (newParent == null) {
                    cellTicket.incrementAndGet();
                    cellVisible = false;
                    pageImage.setImage(null);
                } else {
                    cellVisible = isVisible();
                }
            });
        }

        void clearVisualState() {
            cellTicket.incrementAndGet();
            cellVisible = false;
            boundSlot = null;
            boundRenderWidth = 0;
            boundWidthBucket = 0;
            pageImage.setImage(null);
            pageLabel.setText(null);
            loadingHint.setText(null);
            loadingHint.setVisible(false);
            loadingHint.setManaged(false);
            setGraphic(null);
        }

        @Override
        protected void updateItem(PdfPageSlot slot, boolean empty) {
            super.updateItem(slot, empty);
            if (empty || slot == null) {
                activePdfCells.remove(this);
                cellTicket.incrementAndGet();
                cellVisible = false;
                boundSlot = null;
                boundRenderWidth = 0;
                boundWidthBucket = 0;
                pageImage.setImage(null);
                loadingHint.setText(null);
                loadingHint.setVisible(false);
                loadingHint.setManaged(false);
                setGraphic(null);
                return;
            }
            activePdfCells.put(this, Boolean.TRUE);

            double targetWidth = computePdfSlotTargetWidth();
            double targetHeight = Math.max(120.0, targetWidth * slot.aspectRatio);
            int nextRenderWidth = (int) Math.round(targetWidth);
            int nextBucket = PdfRenderService.toWidthBucket(nextRenderWidth);
            cellVisible = isVisible();

            if (slot == boundSlot
                    && nextBucket == boundWidthBucket
                    && pageImage.getImage() != null
                    && !loadingHint.isVisible()) {
                boundRenderWidth = nextRenderWidth;
                applySlotGeometry(targetWidth, targetHeight, slot);
                setGraphic(cellBox);
                return;
            }

            cellTicket.incrementAndGet();
            boundSlot = slot;
            boundRenderWidth = nextRenderWidth;
            boundWidthBucket = nextBucket;
            applySlotGeometry(targetWidth, targetHeight, slot);
            setGraphic(cellBox);

            WritableImage cached = previewer.getCachedPdfPageFxImage(
                    slot.pdfPath,
                    slot.lastModifiedMillis,
                    slot.pageIndex,
                    boundRenderWidth
            );
            if (cached != null) {
                loadingHint.setVisible(false);
                loadingHint.setManaged(false);
                pageImage.setImage(cached);
            } else {
                WritableImage fallback = previewer.getClosestCachedPdfPageFxImage(
                        slot.pdfPath,
                        slot.lastModifiedMillis,
                        slot.pageIndex,
                        boundRenderWidth
                );
                if (fallback != null) {
                    loadingHint.setVisible(false);
                    loadingHint.setManaged(false);
                    pageImage.setImage(fallback);
                } else {
                    pageImage.setImage(null);
                    loadingHint.setText("Loading page " + (slot.pageIndex + 1) + "...");
                    loadingHint.setManaged(true);
                    loadingHint.setVisible(true);
                }
                if (cellVisible) {
                    startVisibleRenderIfNeeded();
                }
            }
        }

        private void applySlotGeometry(double targetWidth, double targetHeight, PdfPageSlot slot) {
            imageFrame.setMinSize(targetWidth, targetHeight);
            imageFrame.setPrefSize(targetWidth, targetHeight);
            imageFrame.setMaxSize(targetWidth, targetHeight);
            pageImage.setFitWidth(targetWidth);
            pageImage.setFitHeight(targetHeight);
            pageLabel.setText("Page " + (slot.pageIndex + 1) + " / " + slot.totalPages);
        }

        private void startVisibleRenderIfNeeded() {
            PdfPageSlot slot = boundSlot;
            int renderWidth = boundRenderWidth;
            if (disposed || slot == null || renderWidth <= 0 || previewRequestSeq.get() != slot.requestId) {
                return;
            }
            WritableImage cached = previewer.getCachedPdfPageFxImage(
                    slot.pdfPath,
                    slot.lastModifiedMillis,
                    slot.pageIndex,
                    renderWidth
            );
            if (cached != null) {
                loadingHint.setVisible(false);
                loadingHint.setManaged(false);
                if (pageImage.getImage() != cached) {
                    pageImage.setImage(cached);
                }
                return;
            }
            if (pageImage.getImage() == null) {
                WritableImage fallback = previewer.getClosestCachedPdfPageFxImage(
                        slot.pdfPath,
                        slot.lastModifiedMillis,
                        slot.pageIndex,
                        renderWidth
                );
                if (fallback != null) {
                    loadingHint.setVisible(false);
                    loadingHint.setManaged(false);
                    pageImage.setImage(fallback);
                }
            }
            long ticket = cellTicket.incrementAndGet();
            long expectedGen = previewer.getPdfRenderService().getRenderGeneration();
            try {
                AppExecutors.renderExecutor().execute(() -> {
                    if (disposed
                            || previewRequestSeq.get() != slot.requestId
                            || cellTicket.get() != ticket
                            || !cellVisible
                            || previewer.getPdfRenderService().getRenderGeneration() != expectedGen) {
                        Platform.runLater(() -> {
                            if (!disposed
                                    && cellTicket.get() == ticket
                                    && previewRequestSeq.get() == slot.requestId
                                    && !isEmpty()
                                    && getItem() == slot) {
                                loadingHint.setText(null);
                                loadingHint.setVisible(false);
                                loadingHint.setManaged(false);
                            }
                        });
                        return;
                    }
                    try {
                        WritableImage rendered = previewer.renderPdfPageFxImage(
                                slot.pdfPath,
                                slot.pageIndex,
                                renderWidth,
                                expectedGen,
                                () -> disposed
                                        || previewRequestSeq.get() != slot.requestId
                                        || cellTicket.get() != ticket
                                        || !cellVisible
                        );
                        Platform.runLater(() -> {
                            if (disposed) {
                                return;
                            }
                            if (cellTicket.get() == ticket
                                    && previewRequestSeq.get() == slot.requestId
                                    && !isEmpty()
                                    && isVisible()
                                    && getItem() == slot) {
                                if (rendered == null) {
                                    loadingHint.setText(null);
                                    loadingHint.setVisible(false);
                                    loadingHint.setManaged(false);
                                    return;
                                }
                                loadingHint.setVisible(false);
                                loadingHint.setManaged(false);
                                pageImage.setImage(rendered);
                            }
                        });
                    } catch (Throwable ex) {
                        Platform.runLater(() -> {
                            if (!disposed
                                    && cellTicket.get() == ticket
                                    && previewRequestSeq.get() == slot.requestId
                                    && !isEmpty()
                                    && getItem() == slot) {
                                loadingHint.setText("Failed to render page " + (slot.pageIndex + 1));
                                loadingHint.setManaged(true);
                                loadingHint.setVisible(true);
                            }
                        });
                    }
                });
            } catch (Throwable rejected) {
                loadingHint.setText(null);
                loadingHint.setVisible(false);
                loadingHint.setManaged(false);
            }
        }
    }

    private void selectSection(CourseSection section) {
        if (section == this.selectedSection) {
            return;
        }
        flushPendingEdits();
        this.selectedSection = section;
        updateSectionButtons();
        refreshItems();
    }

    public void flushPendingEdits() {
        flushPendingEditsAsync();
    }

    public CompletableFuture<Void> flushPendingEditsAsync() {
        if (dirty && selectedItem != null && selectedItem.isMarkdown()) {
            CourseItem target = selectedItem;
            String content = editor.getText();
            setDirty(false);
            CompletableFuture<Void> writeFuture = courseManager.saveItemAsync(target, content);
            trackPendingSave(writeFuture);
            writeFuture.whenComplete((v, err) -> Platform.runLater(() -> {
                if (disposed) {
                    return;
                }
                if (err != null) {
                    Throwable cause = unwrapCompletionError(err);
                    if (target.equals(selectedItem)) {
                        setDirty(true);
                    }
                    publishStatus("Save failed: " + cause.getMessage());
                } else {
                    publishStatus("Saved " + target.getRelativeDisplayPath());
                }
            }));
        }
        if (pendingSaveFutures.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.allOf(pendingSaveFutures.toArray(new CompletableFuture[0]));
    }

    private void trackPendingSave(CompletableFuture<Void> future) {
        if (future == null) {
            return;
        }
        pendingSaveFutures.add(future);
        future.whenComplete((v, err) -> pendingSaveFutures.remove(future));
    }

    private void updateSectionButtons() {
        CourseSection[] values = CourseSection.values();
        for (int i = 0; i < values.length; i++) {
            Button btn = sectionButtons.get(i);
            btn.getStyleClass().remove("lc-segment-active");
            if (values[i] == selectedSection) {
                btn.getStyleClass().add("lc-segment-active");
            }
        }
    }

    public void setActiveTheme(UiTheme theme) {
        this.activeTheme = theme;
    }

    public void setOnStatusChanged(Consumer<String> listener) {
        this.onStatusChanged = listener;
    }

    public void setOnStateChanged(Runnable listener) {
        this.onStateChanged = listener;
    }

    public void setOnSortOrderChanged(Consumer<CourseSortOrder> listener) {
        this.onSortOrderChanged = listener;
    }

    public void setOnRenderRequested(Runnable listener) {
        this.onRenderRequested = listener;
    }

    public void setOnRailVisibilityChanged(Consumer<Boolean> listener) {
        this.onRailVisibilityChanged = listener;
    }

    public void setOnActiveCourseDeleted(Consumer<Course> listener) {
        this.onActiveCourseDeleted = listener;
    }

    public void setRenderOpenState(boolean open) {
        boolean changed = this.renderOpen != open;
        this.renderOpen = open;
        renderCourseButton.setText("Render");
        setButtonVisible(renderCourseButton, !open);
        renderCourseButton.setDisable(open || selectedCourse == null);
        if (!changed) {
            return;
        }
        if (open) {
            if (selectedItem != null
                    && !selectedItem.isMarkdown()
                    && activePreviewKind == CourseFilePreviewer.PreviewKind.PDF) {
                previewRequestSeq.incrementAndGet();
                releasePreviewResources(false);
                showTextPreviewMode(RENDER_PAUSED_NOTICE);
            }
        } else {
            if (isVisible()
                    && getParent() != null
                    && selectedItem != null
                    && !selectedItem.isMarkdown()
                    && activePreviewKind == CourseFilePreviewer.PreviewKind.PDF) {
                long requestId = previewRequestSeq.incrementAndGet();
                startSlowLoadHint(requestId, "Loading PDF pages...");
                requestPdfLazyPreview(selectedItem, requestId);
            }
        }
    }

    public void setSortOrder(CourseSortOrder order) {
        if (order == null || order == activeSortOrder) {
            return;
        }
        this.activeSortOrder = order;
        sortBox.setValue(order);
        refreshItems();
    }

    public boolean isRailVisible() {
        return railVisible;
    }

    public void setRailVisible(boolean visible) {
        if (this.railVisible == visible) {
            return;
        }
        this.railVisible = visible;
        railRevealFade.stop();
        coursesRail.setOpacity(1.0);
        if (visible) {
            if (!splitPane.getItems().contains(coursesRail)) {
                splitPane.getItems().add(0, coursesRail);
            }
            splitPane.setDividerPositions(0.22, 0.45);
            if (!disposed) {
                coursesRail.setOpacity(0.0);
                railRevealFade.setNode(coursesRail);
                railRevealFade.setFromValue(0.0);
                railRevealFade.setToValue(1.0);
                railRevealFade.setInterpolator(Interpolator.EASE_OUT);
                railRevealFade.setOnFinished(e -> coursesRail.setOpacity(1.0));
                railRevealFade.playFromStart();
            }
            Platform.runLater(() -> {
                if (railVisible && splitPane.getDividers().size() == 2) {
                    splitPane.setDividerPositions(0.22, 0.45);
                }
            });
        } else {
            splitPane.getItems().remove(coursesRail);
            splitPane.setDividerPositions(0.42);
            Platform.runLater(() -> {
                if (!railVisible && splitPane.getDividers().size() == 1) {
                    splitPane.setDividerPositions(0.42);
                }
            });
        }
        if (onRailVisibilityChanged != null) {
            onRailVisibilityChanged.accept(visible);
        }
    }

    public void toggleRail() {
        setRailVisible(!railVisible);
    }

    public void setFilterText(String query) {
        if (query == null) {
            this.filterText = "";
        } else {
            this.filterText = query.trim().toLowerCase(Locale.ROOT);
        }
        applyCourseFilter();
    }

    public boolean hasSelectedCourse() {
        return selectedCourse != null;
    }

    public boolean hasCourses() {
        return !allCourses.isEmpty();
    }

    public CourseFilePreviewer getPreviewer() {
        return previewer;
    }

    public Course getSelectedCourse() {
        return selectedCourse;
    }

    public CourseSection getSelectedSection() {
        return selectedSection;
    }

    public CourseItem getSelectedItem() {
        return selectedItem;
    }

    public CourseSortOrder getActiveSortOrder() {
        return activeSortOrder;
    }

    public String getActiveLocationSummary() {
        if (selectedItem == null) {
            if (selectedCourse != null) {
                return selectedCourse.getDisplayName() + " / " + selectedSection.getLabel();
            }
            return "No course file selected";
        }
        if (dirty) {
            return selectedItem.getRelativeDisplayPath() + "  (Unsaved)";
        }
        return selectedItem.getRelativeDisplayPath();
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public void refreshCourses() {
        refreshCourses(null);
    }

    private void refreshCourses(Course preferredSelection) {
        if (disposed) {
            return;
        }
        long seq = coursesRequestSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || coursesRequestSeq.get() != seq) {
                return;
            }
            try {
                List<Course> loaded = courseManager.listCourses();
                Platform.runLater(() -> {
                    if (disposed || coursesRequestSeq.get() != seq) {
                        return;
                    }
                    allCourses = loaded;
                    applyCourseFilter(preferredSelection);
                });
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (!disposed && coursesRequestSeq.get() == seq) {
                        publishStatus("Failed to load courses: " + ex.getMessage());
                    }
                });
            }
        });
    }

    private void applyCourseFilter() {
        applyCourseFilter(null);
    }

    private void applyCourseFilter(Course preferredSelection) {
        flushPendingEdits();
        List<Course> filtered = new ArrayList<>();
        for (Course course : allCourses) {
            if (filterText.isEmpty() || course.getDisplayName().toLowerCase(Locale.ROOT).contains(filterText)) {
                filtered.add(course);
            }
        }
        Course target = preferredSelection != null ? preferredSelection : selectedCourse;
        courseListView.getItems().setAll(filtered);
        if (target != null && filtered.contains(target)) {
            courseListView.getSelectionModel().select(target);
        } else if (!filtered.isEmpty()) {
            courseListView.getSelectionModel().selectFirst();
        } else {
            courseListView.getSelectionModel().clearSelection();
        }
        notifyStateChanged();
    }

    private void refreshItems() {
        refreshItems(null);
    }

    private void refreshItems(CourseItem preferredSelection) {
        if (disposed) {
            return;
        }
        if (selectedCourse == null) {
            itemsRequestSeq.incrementAndGet();
            itemListView.getItems().clear();
            clearEditor();
            return;
        }
        Course targetCourse = selectedCourse;
        CourseSection targetSection = selectedSection;
        CourseSortOrder targetOrder = activeSortOrder;
        long seq = itemsRequestSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || itemsRequestSeq.get() != seq) {
                return;
            }
            try {
                List<CourseItem> items = courseManager.listItems(targetCourse, targetSection, targetOrder);
                Platform.runLater(() -> {
                    if (disposed
                            || itemsRequestSeq.get() != seq
                            || !targetCourse.equals(selectedCourse)
                            || targetSection != selectedSection) {
                        return;
                    }
                    CourseItem target = preferredSelection != null ? preferredSelection : selectedItem;
                    itemListView.getItems().setAll(items);
                    if (target != null && items.contains(target)) {
                        itemListView.getSelectionModel().select(target);
                    } else if (!items.isEmpty()) {
                        itemListView.getSelectionModel().selectFirst();
                    } else {
                        clearEditor();
                    }
                });
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (!disposed && itemsRequestSeq.get() == seq) {
                        publishStatus("Failed to list course files: " + ex.getMessage());
                    }
                });
            }
        });
    }

    private void handleCreateCourse() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.initOwner(getScene().getWindow());
        dialog.setTitle("New Course");
        dialog.setHeaderText("Create a new course folder");
        dialog.setContentText("Course code/name (e.g. CMPT 201):");
        WindowsTitleBar.styleDialog(dialog, activeTheme);

        Optional<String> entered = dialog.showAndWait();
        if (entered.isEmpty()) {
            return;
        }
        String rawName = entered.get();
        courseManager.createCourseAsync(rawName).whenComplete((created, err) -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            if (err != null) {
                publishStatus("Could not create course: " + unwrapCompletionError(err).getMessage());
            } else if (created != null) {
                refreshCourses(created);
                publishStatus("Created course: " + created.getDisplayName());
            }
        }));
    }

    private void handleDeleteCourse() {
        if (selectedCourse == null) {
            return;
        }
        Course target = selectedCourse;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(getScene().getWindow());
        confirm.setTitle("Delete Course");
        confirm.setHeaderText("Delete " + target.getDisplayName() + " and all its files?");
        WindowsTitleBar.styleDialog(confirm, activeTheme);

        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }
        performDeleteCourse(target);
    }

    void performDeleteCourse(Course target) {
        if (target == null) {
            return;
        }
        String name = target.getDisplayName();
        previewRequestSeq.incrementAndGet();
        releasePreviewResources(false);
        if (target.equals(selectedCourse)) {
            selectedCourse = null;
            selectedItem = null;
            setDirty(false);
        }
        if (onActiveCourseDeleted != null) {
            onActiveCourseDeleted.accept(target);
        }
        previewer.clearPdfMemoryAsync()
                .exceptionally(ex -> null)
                .thenCompose(v -> courseManager.deleteCourseAsync(target))
                .whenComplete((v, err) -> Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    refreshCourses();
                    if (err != null) {
                        publishStatus("Delete failed: " + unwrapCompletionError(err).getMessage());
                    } else {
                        publishStatus("Deleted course: " + name);
                    }
                }));
    }

    private void handleCreateItem() {
        if (selectedCourse == null) {
            return;
        }
        Course targetCourse = selectedCourse;
        CourseSection targetSection = selectedSection;
        TextInputDialog dialog = new TextInputDialog();
        dialog.initOwner(getScene().getWindow());
        dialog.setTitle("New Markdown File");
        dialog.setHeaderText("New file in " + targetCourse.getDisplayName() + " / " + targetSection.getLabel());
        dialog.setContentText("File title (leave blank to auto-number):");
        WindowsTitleBar.styleDialog(dialog, activeTheme);

        Optional<String> entered = dialog.showAndWait();
        if (entered.isEmpty()) {
            return;
        }
        String rawTitle = entered.get();
        courseManager.createItemAsync(targetCourse, targetSection, rawTitle, null)
                .whenComplete((created, err) -> Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    if (err != null) {
                        publishStatus("Could not create file: " + unwrapCompletionError(err).getMessage());
                    } else if (created != null) {
                        if (targetCourse.equals(selectedCourse) && targetSection == selectedSection) {
                            refreshItems(created);
                        }
                        publishStatus("Created " + created.getRelativeDisplayPath());
                    }
                }));
    }

    private void handleDeleteItem() {
        if (selectedItem == null) {
            return;
        }
        CourseItem target = selectedItem;
        String path = target.getRelativeDisplayPath();
        selectedItem = null;
        setDirty(false);
        courseManager.deleteItemAsync(target).whenComplete((v, err) -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            refreshItems();
            if (err != null) {
                publishStatus("Delete failed: " + unwrapCompletionError(err).getMessage());
            } else {
                publishStatus("Deleted " + path);
            }
        }));
    }

    private void handleSaveItem() {
        if (selectedItem == null || !selectedItem.isMarkdown()) {
            return;
        }
        CourseItem target = selectedItem;
        String content = editor.getText();
        setDirty(false);
        CompletableFuture<Void> writeFuture = courseManager.saveItemAsync(target, content);
        trackPendingSave(writeFuture);
        writeFuture.whenComplete((v, err) -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            if (err != null) {
                if (target.equals(selectedItem)) {
                    setDirty(true);
                }
                publishStatus("Save failed: " + unwrapCompletionError(err).getMessage());
            } else {
                publishStatus("Saved " + target.getRelativeDisplayPath());
            }
        }));
    }

    private void handleImportFilesDialog() {
        if (selectedCourse == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import Slides, PDF, or Notes into " + selectedCourse.getDisplayName());
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Class Files (*.pdf, *.pptx, *.ppt, *.docx, *.md, *.txt, *.png, *.jpg)",
                        "*.pdf", "*.pptx", "*.ppt", "*.docx", "*.md", "*.txt", "*.png", "*.jpg"),
                new FileChooser.ExtensionFilter("All Files (*.*)", "*.*")
        );
        List<File> chosen = chooser.showOpenMultipleDialog(getScene().getWindow());
        if (chosen != null && !chosen.isEmpty()) {
            importFilesList(chosen);
        }
    }

    private void importFilesList(List<File> files) {
        if (selectedCourse == null || files == null || files.isEmpty()) {
            return;
        }
        Course targetCourse = selectedCourse;
        CourseSection targetSection = selectedSection;
        List<Path> sourcePaths = new ArrayList<>();
        for (File file : files) {
            sourcePaths.add(file.toPath());
        }
        publishStatus("Importing " + sourcePaths.size() + " file(s)...");

        Task<ImportBatchResult> task = new Task<>() {
            @Override
            protected ImportBatchResult call() {
                CourseItem lastImported = null;
                int importedCount = 0;
                List<String> errors = new ArrayList<>();
                for (Path source : sourcePaths) {
                    try {
                        lastImported = courseManager.importExternalFile(targetCourse, targetSection, source);
                        importedCount++;
                    } catch (IllegalArgumentException | IOException ex) {
                        errors.add(source.getFileName() + " (" + ex.getMessage() + ")");
                    }
                }
                return new ImportBatchResult(importedCount, lastImported, errors);
            }
        };

        task.setOnSucceeded(ev -> {
            if (disposed) {
                return;
            }
            ImportBatchResult result = task.getValue();
            if (result.importedCount > 0 && targetCourse.equals(selectedCourse) && targetSection == selectedSection) {
                refreshItems(result.lastImported);
            }
            if (result.errors.isEmpty()) {
                publishStatus("Stored " + result.importedCount + " file(s) in "
                        + targetCourse.getDisplayName() + " / " + targetSection.getLabel());
            } else if (result.importedCount > 0) {
                publishStatus("Stored " + result.importedCount + " file(s); skipped "
                        + result.errors.size() + ": " + String.join(", ", result.errors));
            } else {
                publishStatus("Could not import: " + String.join(", ", result.errors));
            }
        });
        task.setOnFailed(ev -> {
            if (!disposed) {
                publishStatus("Import failed.");
            }
        });
        CalendarService.backgroundExecutor().execute(task);
    }

    private void handleOpenExternalFile() {
        if (selectedItem == null) {
            return;
        }
        openPathInDesktop(selectedItem.getFilePath());
    }

    private void handleOpenSectionFolder() {
        if (selectedCourse == null) {
            return;
        }
        Path folder = selectedCourse.getDirectory().resolve(selectedSection.getFolderName());
        openPathInDesktop(folder);
    }

    private void openPathInDesktop(Path target) {
        if (target == null || !Files.exists(target)) {
            publishStatus("Path does not exist.");
            return;
        }
        CalendarService.backgroundExecutor().execute(() -> {
            try {
                String absPath = target.toAbsolutePath().toString();
                if (Files.isDirectory(target)) {
                    new ProcessBuilder("explorer.exe", absPath).start();
                } else {
                    new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler", absPath).start();
                }
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (!disposed) {
                        publishStatus("Could not open " + target.getFileName() + ": " + ex.getMessage());
                    }
                });
            }
        });
    }

    private void loadItemIntoEditor(CourseItem item) {
        if (disposed) {
            return;
        }
        if (selectedItem != null && !selectedItem.equals(item)) {
            flushPendingEdits();
        }
        long requestId = previewRequestSeq.incrementAndGet();
        loadingEditor = true;
        try {
            selectedItem = item;
            pathHeader.setText(item.getRelativeDisplayPath());
            deleteItemButton.setDisable(false);
            openFileButton.setDisable(false);
            releasePreviewResources(!renderOpen);

            if (item.isMarkdown()) {
                showEditorMode();
                editor.setDisable(true);
                saveButton.setDisable(true);
                editor.clear();
                startSlowLoadHint(requestId, "Loading " + item.getFileName() + "...");
                courseManager.readItemAsync(item).whenComplete((text, err) -> Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId || !item.equals(selectedItem)) {
                        return;
                    }
                    stopSlowLoadHint();
                    if (err != null) {
                        publishStatus("Could not read file: " + unwrapCompletionError(err).getMessage());
                        return;
                    }
                    loadingEditor = true;
                    try {
                        editor.setText(text);
                        editor.setDisable(false);
                        saveButton.setDisable(false);
                        setDirty(false);
                    } finally {
                        loadingEditor = false;
                    }
                }));
            } else {
                saveButton.setDisable(true);
                editor.setDisable(true);
                loadNonMarkdownPreview(item, requestId);
            }
            setDirty(false);
        } finally {
            loadingEditor = false;
        }
    }

    private void loadNonMarkdownPreview(CourseItem item, long requestId) {
        Path filePath = item.getFilePath();
        CourseFilePreviewer.PreviewKind kind = previewer.detectKind(filePath);
        this.activePreviewKind = kind;

        switch (kind) {
            case PDF:
                if (renderOpen) {
                    hidePreviewNavBar();
                    showTextPreviewMode(RENDER_PAUSED_NOTICE);
                } else {
                    previewTextArea.clear();
                    showContentNode(null);
                    startSlowLoadHint(requestId, "Loading PDF pages...");
                    requestPdfLazyPreview(item, requestId);
                }
                break;
            case PPTX:
                previewTextArea.clear();
                showContentNode(null);
                startSlowLoadHint(requestId, "Loading PowerPoint slides...");
                requestPptxLoad(item, requestId);
                break;
            case IMAGE:
                previewTextArea.clear();
                showContentNode(null);
                startSlowLoadHint(requestId, "Loading image preview...");
                requestImagePreview(item, requestId);
                break;
            case TEXT:
                previewTextArea.clear();
                showContentNode(null);
                startSlowLoadHint(requestId, "Loading text preview...");
                requestTextPreview(item, requestId);
                break;
            default:
                previewTextArea.clear();
                showContentNode(null);
                AppExecutors.ioExecutor().execute(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    String sizeLine;
                    try {
                        long bytes = Files.size(filePath);
                        long kb = Math.max(1L, Math.round(bytes / 1024.0));
                        sizeLine = "Size: " + kb + " KB\n\n";
                    } catch (IOException ex) {
                        sizeLine = "";
                    }
                    String notice = "Stored locally at:\n"
                            + filePath.toAbsolutePath() + "\n"
                            + sizeLine
                            + "No built-in preview for this file type.\n"
                            + "Click 'Open File' above (or double-click in the list) to open it externally.";
                    Platform.runLater(() -> {
                        if (disposed || previewRequestSeq.get() != requestId) {
                            return;
                        }
                        showTextPreviewMode(notice);
                    });
                });
                break;
        }
    }

    private void requestPdfLazyPreview(CourseItem item, long requestId) {
        if (disposed) {
            return;
        }
        long expectedGen = previewer.getPdfRenderService().getRenderGeneration();
        AppExecutors.renderExecutor().execute(() -> {
            if (disposed
                    || previewRequestSeq.get() != requestId
                    || previewer.getPdfRenderService().getRenderGeneration() != expectedGen) {
                return;
            }
            try {
                PdfRenderService.PdfMetadata meta = previewer.inspectPdf(
                        item.getFilePath(),
                        expectedGen,
                        () -> disposed || previewRequestSeq.get() != requestId
                );
                if (meta == null || disposed || previewRequestSeq.get() != requestId) {
                    return;
                }
                int total = meta.getPageCount();
                int previewCount = Math.min(total, MAX_PREVIEW_PAGES);
                List<PdfPageSlot> slots = new ArrayList<>(previewCount);
                for (int i = 0; i < previewCount; i++) {
                    slots.add(new PdfPageSlot(
                            item.getFilePath(),
                            i,
                            previewCount,
                            meta.getAspectRatio(i),
                            meta.getLastModifiedMillis(),
                            requestId
                    ));
                }
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    this.activePageIndex = 0;
                    this.activeTotalPages = previewCount;
                    this.activeFullPageCount = total;
                    pdfPagesListView.getItems().setAll(slots);
                    showAllPdfPagesMode();
                    pdfPagesListView.scrollTo(0);
                    updatePreviewNavBar(formatPreviewNavLabel(0, previewCount, total), 0, previewCount);
                    updatePreviewLimitBanner(previewCount, total, "pages", "document");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    String msg = ex.getMessage();
                    if (msg == null || msg.isBlank()) {
                        msg = "Could not preview PDF.";
                    }
                    hidePreviewNavBar();
                    showTextPreviewMode(msg + "\n\nClick 'Open File' above to open this PDF externally.");
                });
            }
        });
    }

    private void requestPptxLoad(CourseItem item, long requestId) {
        Path pptxPath = item.getFilePath();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || previewRequestSeq.get() != requestId) {
                return;
            }
            try {
                int total = previewer.countPptxSlides(pptxPath);
                int previewCount = Math.min(total, MAX_PREVIEW_PAGES);
                String firstSlide = previewer.extractPptxSlide(pptxPath, 0);
                byte[] thumbBytes = previewer.readPptxThumbnail(pptxPath);
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    this.activePptxPath = pptxPath;
                    this.activePptxSlideCache.clear();
                    this.activePptxSlideCache.put(0, firstSlide);
                    this.activePageIndex = 0;
                    this.activeTotalPages = previewCount;
                    this.activeFullPageCount = total;

                    if (thumbBytes != null) {
                        Image thumb = new Image(new ByteArrayInputStream(thumbBytes), 320, 150, true, true);
                        pptxThumbView.setImage(thumb);
                        pptxThumbView.setVisible(true);
                        pptxThumbView.setManaged(true);
                    }
                    showActivePptxSlide(firstSlide);
                    updatePreviewLimitBanner(previewCount, total, "slides", "presentation");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    String msg = "Could not extract slides from presentation.";
                    if (ex.getMessage() != null) {
                        msg = msg + "\n" + ex.getMessage();
                    }
                    hidePreviewNavBar();
                    showTextPreviewMode(msg + "\n\nClick 'Open File' above to view this presentation in PowerPoint.");
                });
            }
        });
    }

    private void showActivePptxSlide(String text) {
        showTextPreviewMode(text);
        String navText;
        if (activeFullPageCount > MAX_PREVIEW_PAGES) {
            navText = formatPreviewNavLabel(activePageIndex, activeTotalPages, activeFullPageCount);
        } else {
            navText = "Slide " + (activePageIndex + 1) + " / " + activeTotalPages;
        }
        updatePreviewNavBar(navText, activePageIndex, activeTotalPages);
    }

    private void requestImagePreview(CourseItem item, long requestId) {
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || previewRequestSeq.get() != requestId) {
                return;
            }
            try {
                Image img = loadBoundedImage(item.getFilePath(), 1200);
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    previewImageView.setImage(img);
                    showImagePreviewMode();
                    updateImageFitWidth(imageScrollPane.getWidth());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    showTextPreviewMode("Could not load image preview.\n\nClick 'Open File' above to open it externally.");
                });
            }
        });
    }

    private void requestTextPreview(CourseItem item, long requestId) {
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || previewRequestSeq.get() != requestId) {
                return;
            }
            try {
                String text = previewer.extractTextPreview(item.getFilePath());
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    showTextPreviewMode(text);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (disposed || previewRequestSeq.get() != requestId) {
                        return;
                    }
                    stopSlowLoadHint();
                    showTextPreviewMode("Could not load text preview.\n\nClick 'Open File' above to open it externally.");
                });
            }
        });
    }

    private void stepPreviewPage(int delta) {
        if (selectedItem == null) {
            return;
        }
        if (activePreviewKind == CourseFilePreviewer.PreviewKind.PPTX && activeTotalPages > 0 && activePptxPath != null) {
            int next = Math.max(0, Math.min(activeTotalPages - 1, activePageIndex + delta));
            if (next != activePageIndex) {
                activePageIndex = next;
                String cached = activePptxSlideCache.get(next);
                if (cached != null) {
                    showActivePptxSlide(cached);
                    return;
                }
                Path path = activePptxPath;
                long reqId = previewRequestSeq.incrementAndGet();
                AppExecutors.ioExecutor().execute(() -> {
                    if (disposed || previewRequestSeq.get() != reqId) {
                        return;
                    }
                    try {
                        String slideText = previewer.extractPptxSlide(path, next);
                        Platform.runLater(() -> {
                            if (disposed || previewRequestSeq.get() != reqId || !path.equals(activePptxPath)) {
                                return;
                            }
                            activePptxSlideCache.put(next, slideText);
                            showActivePptxSlide(slideText);
                        });
                    } catch (Exception ex) {
                        Platform.runLater(() -> {
                            if (disposed || previewRequestSeq.get() != reqId) {
                                return;
                            }
                            showTextPreviewMode("Could not read slide " + (next + 1) + ": " + ex.getMessage());
                        });
                    }
                });
            }
        } else if (activePreviewKind == CourseFilePreviewer.PreviewKind.PDF && activeTotalPages > 0) {
            int next = Math.max(0, Math.min(activeTotalPages - 1, activePageIndex + delta));
            if (next != activePageIndex) {
                activePageIndex = next;
                pdfPagesListView.scrollTo(next);
                updatePreviewNavBar(formatPreviewNavLabel(next, activeTotalPages, activeFullPageCount), next, activeTotalPages);
            }
        }
    }

    private double computePdfSlotTargetWidth() {
        double viewportW = Math.max(180.0, pdfPagesListView.getWidth() - 40.0);
        if (pdfZoomFit) {
            return Math.min(760.0, viewportW);
        }
        return Math.max(180.0, Math.min(1800.0, 740.0 * pdfZoomFactor));
    }

    private void adjustPdfZoom(double delta) {
        if (activePreviewKind != CourseFilePreviewer.PreviewKind.PDF) {
            return;
        }
        if (pdfZoomFit) {
            pdfZoomFactor = Math.max(0.5, Math.min(2.5, computePdfSlotTargetWidth() / 740.0));
            pdfZoomFit = false;
        }
        pdfZoomFactor = Math.max(0.5, Math.min(2.5, pdfZoomFactor + delta));
        updateZoomReadout();
        pdfPagesListView.refresh();
    }

    private void resetPdfZoomToFit() {
        if (activePreviewKind != CourseFilePreviewer.PreviewKind.PDF) {
            return;
        }
        pdfZoomFit = true;
        pdfZoomFactor = 1.0;
        updateZoomReadout();
        pdfPagesListView.refresh();
    }

    private void updateZoomReadout() {
        if (pdfZoomFit) {
            zoomReadoutLabel.setText("Fit");
        } else {
            zoomReadoutLabel.setText(Math.round(pdfZoomFactor * 100.0) + "%");
        }
    }

    private Image loadBoundedImage(Path imagePath, int maxWidth) throws IOException {
        try (InputStream is = Files.newInputStream(imagePath)) {
            Image loaded = new Image(is, maxWidth, 0, true, true);
            if (loaded.isError()) {
                throw new IOException("Corrupt or unreadable image", loaded.getException());
            }
            return loaded;
        }
    }

    private void updateImageFitWidth(double viewportWidth) {
        Image img = previewImageView.getImage();
        if (img == null || viewportWidth <= 40.0) {
            previewImageView.setFitWidth(0.0);
            return;
        }
        double avail = viewportWidth - 28.0;
        if (activePreviewKind == CourseFilePreviewer.PreviewKind.PDF || img.getWidth() > avail) {
            previewImageView.setFitWidth(Math.max(200.0, avail));
        } else {
            previewImageView.setFitWidth(0.0);
        }
    }

    private void showContentNode(Region active) {
        Region[] nodes = new Region[]{editor, previewBox, imageScrollPane, pdfPagesListView};
        for (Region node : nodes) {
            boolean match = node == active;
            node.setVisible(match);
            node.setManaged(match);
        }
    }

    private void showEditorMode() {
        hidePreviewLimitBanner();
        showContentNode(editor);
    }

    private void showTextPreviewMode(String text) {
        previewTextArea.setText(text);
        previewTextArea.positionCaret(0);
        showContentNode(previewBox);
    }

    private void showImagePreviewMode() {
        hidePreviewLimitBanner();
        imageScrollPane.setVvalue(0.0);
        showContentNode(imageScrollPane);
    }

    private void showAllPdfPagesMode() {
        showContentNode(pdfPagesListView);
    }

    private void updatePreviewNavBar(String label, int index, int total) {
        pageIndicatorLabel.setText(label);
        setButtonVisible(prevPageButton, true);
        setButtonVisible(nextPageButton, true);
        prevPageButton.setDisable(index <= 0);
        nextPageButton.setDisable(index >= total - 1);

        boolean isPdf = activePreviewKind == CourseFilePreviewer.PreviewKind.PDF;
        setButtonVisible(zoomOutButton, isPdf);
        setButtonVisible(zoomInButton, isPdf);
        setButtonVisible(zoomFitButton, isPdf);
        zoomReadoutLabel.setVisible(isPdf);
        zoomReadoutLabel.setManaged(isPdf);
        if (isPdf) {
            updateZoomReadout();
        }

        previewNavBar.setVisible(true);
        previewNavBar.setManaged(true);
    }

    private String formatPreviewNavLabel(int index, int previewCount, int fullCount) {
        if (fullCount > MAX_PREVIEW_PAGES) {
            return "Preview " + (index + 1) + " / " + previewCount + " (" + fullCount + " total)";
        }
        return "Page " + (index + 1) + " / " + previewCount;
    }

    private void updatePreviewLimitBanner(int previewCount, int fullCount, String unitPlural, String containerNoun) {
        if (fullCount > MAX_PREVIEW_PAGES) {
            previewLimitLabel.setText(
                    "Previewing first " + previewCount + " of " + fullCount + " " + unitPlural
                            + " — click Render All to view the full " + containerNoun + "."
            );
            previewLimitBanner.setVisible(true);
            previewLimitBanner.setManaged(true);
        } else {
            hidePreviewLimitBanner();
        }
    }

    private void hidePreviewLimitBanner() {
        previewLimitLabel.setText("");
        previewLimitBanner.setVisible(false);
        previewLimitBanner.setManaged(false);
    }

    private void hidePreviewNavBar() {
        previewNavBar.setVisible(false);
        previewNavBar.setManaged(false);
        setButtonVisible(zoomOutButton, false);
        setButtonVisible(zoomInButton, false);
        setButtonVisible(zoomFitButton, false);
        zoomReadoutLabel.setVisible(false);
        zoomReadoutLabel.setManaged(false);
        hidePreviewLimitBanner();
    }

    private void setButtonVisible(Button button, boolean visible) {
        button.setVisible(visible);
        button.setManaged(visible);
    }

    private void releasePreviewResources() {
        releasePreviewResources(true);
    }

    private void releasePreviewResources(boolean clearSharedPdfCache) {
        stopSlowLoadHint();
        for (PdfPageCell cell : activePdfCells.keySet()) {
            if (cell != null) {
                cell.clearVisualState();
            }
        }
        pdfPagesListView.getItems().clear();
        previewImageView.setImage(null);
        pptxThumbView.setImage(null);
        pptxThumbView.setVisible(false);
        pptxThumbView.setManaged(false);
        activePptxPath = null;
        activePptxSlideCache.clear();
        activePageIndex = 0;
        activeTotalPages = 0;
        activeFullPageCount = 0;
        if (clearSharedPdfCache) {
            previewer.clearPdfMemory();
        }
        hidePreviewNavBar();
    }

    public void releaseTransientCaches() {
        releaseTransientCaches(true);
    }

    public void releaseTransientCaches(boolean clearSharedPdfCache) {
        previewRequestSeq.incrementAndGet();
        releasePreviewResources(clearSharedPdfCache);
        if (selectedItem != null && !selectedItem.isMarkdown()) {
            previewTextArea.clear();
            showContentNode(null);
        }
    }

    public void syncWithDiskOnTabActivated() {
        if (disposed || selectedCourse == null) {
            return;
        }
        CourseItem targetItem = selectedItem;
        if (targetItem != null && targetItem.isMarkdown() && !dirty) {
            courseManager.readItemAsync(targetItem).whenComplete((diskText, err) -> Platform.runLater(() -> {
                if (disposed || err != null || dirty || !targetItem.equals(selectedItem)) {
                    return;
                }
                if (!Objects.equals(diskText, editor.getText())) {
                    loadingEditor = true;
                    try {
                        editor.setText(diskText);
                        editor.setDisable(false);
                        saveButton.setDisable(false);
                        setDirty(false);
                    } finally {
                        loadingEditor = false;
                    }
                }
            }));
        }
        Course targetCourse = selectedCourse;
        CourseSection targetSection = selectedSection;
        CourseSortOrder targetOrder = activeSortOrder;
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed) {
                return;
            }
            try {
                List<Course> courses = courseManager.listCourses();
                List<CourseItem> items = courseManager.listItems(targetCourse, targetSection, targetOrder);
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    if (!courses.equals(allCourses)) {
                        allCourses = courses;
                        if (dirty && selectedCourse != null && courses.contains(selectedCourse)) {
                            List<Course> filtered = new ArrayList<>();
                            for (Course course : allCourses) {
                                if (filterText.isEmpty() || course.getDisplayName().toLowerCase(Locale.ROOT).contains(filterText)) {
                                    filtered.add(course);
                                }
                            }
                            if (filtered.contains(selectedCourse)) {
                                suppressCourseSelectionReload = true;
                                try {
                                    courseListView.getItems().setAll(filtered);
                                    courseListView.getSelectionModel().select(selectedCourse);
                                } finally {
                                    suppressCourseSelectionReload = false;
                                }
                            } else {
                                applyCourseFilter(selectedCourse);
                            }
                        } else {
                            applyCourseFilter(selectedCourse);
                        }
                    }
                    if (targetCourse.equals(selectedCourse)
                            && targetSection == selectedSection
                            && !items.equals(new ArrayList<>(itemListView.getItems()))) {
                        CourseItem prevSel = selectedItem;
                        boolean preserveDirtyEditor = dirty && prevSel != null && items.contains(prevSel);
                        if (preserveDirtyEditor) {
                            suppressItemSelectionReload = true;
                            try {
                                itemListView.getItems().setAll(items);
                                itemListView.getSelectionModel().select(prevSel);
                            } finally {
                                suppressItemSelectionReload = false;
                            }
                        } else {
                            itemListView.getItems().setAll(items);
                            if (prevSel != null && items.contains(prevSel)) {
                                itemListView.getSelectionModel().select(prevSel);
                            }
                        }
                    }
                });
            } catch (IOException ignored) {
            }
        });
    }

    public void ensureActivePreviewLoaded() {
        if (disposed || selectedItem == null || selectedItem.isMarkdown()) {
            return;
        }
        CourseFilePreviewer.PreviewKind kind = previewer.detectKind(selectedItem.getFilePath());
        if (renderOpen && kind == CourseFilePreviewer.PreviewKind.PDF) {
            activePreviewKind = CourseFilePreviewer.PreviewKind.PDF;
            hidePreviewNavBar();
            showTextPreviewMode(RENDER_PAUSED_NOTICE);
            return;
        }
        boolean emptyPreview = (!pdfPagesListView.isVisible() && !imageScrollPane.isVisible() && !previewBox.isVisible())
                || (pdfPagesListView.isVisible() && pdfPagesListView.getItems().isEmpty())
                || (imageScrollPane.isVisible() && previewImageView.getImage() == null)
                || (previewBox.isVisible() && (previewTextArea.getText().isEmpty()
                || (!renderOpen && RENDER_PAUSED_NOTICE.equals(previewTextArea.getText()))));
        if (emptyPreview) {
            long requestId = previewRequestSeq.incrementAndGet();
            loadNonMarkdownPreview(selectedItem, requestId);
        }
    }

    public void shutdownPreviewer() {
        disposed = true;
        coursesRequestSeq.incrementAndGet();
        itemsRequestSeq.incrementAndGet();
        previewRequestSeq.incrementAndGet();
        stopSlowLoadHint();
        if (pdfResizeDebounce != null) {
            pdfResizeDebounce.stop();
        }
        railRevealFade.stop();
        coursesRail.setOpacity(1.0);
        releasePreviewResources();
        previewer.cleanupAllPdfCaches();
    }

    private void startSlowLoadHint(long requestId, String message) {
        slowLoadHint.stop();
        slowLoadHint.setOnFinished(e -> {
            if (!disposed && previewRequestSeq.get() == requestId) {
                publishStatus(message);
            }
        });
        slowLoadHint.playFromStart();
    }

    private void stopSlowLoadHint() {
        slowLoadHint.stop();
    }

    private static Throwable unwrapCompletionError(Throwable err) {
        Throwable cur = err;
        while (cur instanceof CompletionException && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }

    private void clearEditor() {
        previewRequestSeq.incrementAndGet();
        loadingEditor = true;
        selectedItem = null;
        pathHeader.setText("No file selected");
        releasePreviewResources(!renderOpen);
        showEditorMode();
        editor.clear();
        editor.setDisable(true);
        deleteItemButton.setDisable(true);
        openFileButton.setDisable(true);
        saveButton.setDisable(true);
        setDirty(false);
        loadingEditor = false;
    }

    private void setDirty(boolean isDirty) {
        this.dirty = isDirty;
        if (isDirty) {
            dirtyIndicator.setText("Unsaved");
        } else {
            dirtyIndicator.setText("");
        }
        notifyStateChanged();
    }

    public void exportSelectedCourse() {
        if (selectedCourse == null) {
            return;
        }
        CompletableFuture<Void> pendingSave = flushPendingEditsAsync();
        Course targetCourse = selectedCourse;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Course Study Zip");
        chooser.setInitialFileName(targetCourse.getFolderName() + "-study.zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP archive (*.zip)", "*.zip"));
        File file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        publishStatus("Exporting " + targetCourse.getDisplayName() + "...");
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                pendingSave.join();
                courseExporter.exportCourse(targetCourse, file.toPath());
                return null;
            }
        };
        task.setOnSucceeded(ev -> {
            if (!disposed) {
                publishStatus("Exported " + targetCourse.getDisplayName() + " to " + file.getAbsolutePath());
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

    public void exportAllCourses() {
        CompletableFuture<Void> pendingSave = flushPendingEditsAsync();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export All Courses Study Zip");
        chooser.setInitialFileName("all-courses-study.zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP archive (*.zip)", "*.zip"));
        File file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        publishStatus("Exporting all courses...");
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                pendingSave.join();
                courseExporter.exportAllCourses(file.toPath());
                return null;
            }
        };
        task.setOnSucceeded(ev -> {
            if (!disposed) {
                publishStatus("Exported all courses to " + file.getAbsolutePath());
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

    private void publishStatus(String message) {
        this.lastStatus = message;
        if (onStatusChanged != null) {
            onStatusChanged.accept(message);
        }
    }

    private void notifyStateChanged() {
        if (onStateChanged != null) {
            onStateChanged.run();
        }
    }

    private static class ImportBatchResult {
        final int importedCount;
        final CourseItem lastImported;
        final List<String> errors;

        ImportBatchResult(int importedCount, CourseItem lastImported, List<String> errors) {
            this.importedCount = importedCount;
            this.lastImported = lastImported;
            this.errors = errors;
        }
    }

    private static class PdfPageSlot {
        final Path pdfPath;
        final int pageIndex;
        final int totalPages;
        final double aspectRatio;
        final long lastModifiedMillis;
        final long requestId;

        PdfPageSlot(Path pdfPath,
                    int pageIndex,
                    int totalPages,
                    double aspectRatio,
                    long lastModifiedMillis,
                    long requestId) {
            this.pdfPath = pdfPath;
            this.pageIndex = pageIndex;
            this.totalPages = totalPages;
            this.aspectRatio = aspectRatio;
            this.lastModifiedMillis = lastModifiedMillis;
            this.requestId = requestId;
        }
    }
}
