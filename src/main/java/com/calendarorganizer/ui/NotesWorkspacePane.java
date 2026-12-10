package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.workspace.WorkspaceLayoutConfig;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class NotesWorkspacePane extends BorderPane implements WorkspacePaneContent {

    private final CourseManager courseManager;
    private final WorkspaceLayoutConfig.PaneState paneState;
    private final Consumer<String> onStatusChanged;
    private final Runnable onLayoutStateChanged;

    private final ComboBox<Course> courseBox = new ComboBox<>();
    private final ComboBox<CourseSection> sectionBox = new ComboBox<>();
    private final ComboBox<CourseItem> noteBox = new ComboBox<>();
    private final Button newNoteBtn = new Button("+ New");
    private final Button saveNowBtn = new Button("Save");
    private final Label saveStateLabel = new Label("No note");
    private final TextArea editor = new TextArea();

    private final PauseTransition autosaveTimer = new PauseTransition(Duration.millis(1200));
    private final AtomicLong itemLoadSeq = new AtomicLong(0L);
    private final Set<CompletableFuture<Void>> pendingSaveFutures = ConcurrentHashMap.newKeySet();

    private UiTheme resolvedTheme = UiTheme.CHARCOAL;
    private CourseItem activeItem;
    private boolean updatingSelectors;
    private boolean loadingNote;
    private boolean dirty;
    private volatile boolean disposed;

    public NotesWorkspacePane(
            CourseManager courseManager,
            WorkspaceLayoutConfig.PaneState paneState,
            Consumer<String> onStatusChanged,
            Runnable onLayoutStateChanged
    ) {
        this.courseManager = courseManager;
        this.paneState = paneState;
        this.onStatusChanged = onStatusChanged;
        this.onLayoutStateChanged = onLayoutStateChanged;

        configureSelectors();
        configureEditor();

        saveStateLabel.getStyleClass().add("dim-label");
        saveStateLabel.setMinWidth(0);
        newNoteBtn.setMinWidth(Region.USE_PREF_SIZE);
        saveNowBtn.setMinWidth(Region.USE_PREF_SIZE);
        newNoteBtn.setOnAction(e -> handleCreateNewNote());
        saveNowBtn.setOnAction(e -> saveActiveNoteAsync());
        saveNowBtn.setDisable(true);
        newNoteBtn.setDisable(true);

        FlowPane subBar = new FlowPane(4, 4, courseBox, sectionBox, noteBox, newNoteBtn, saveNowBtn, saveStateLabel);
        subBar.getStyleClass().add("workspace-subbar");
        subBar.setAlignment(Pos.CENTER_LEFT);
        subBar.setPadding(new Insets(5, 8, 5, 8));
        subBar.setMinWidth(0);
        setMinSize(0, 0);

        setTop(subBar);
        setCenter(editor);
    }

    private void configureSelectors() {
        WorkspaceUiHelpers.configureCourseBox(courseBox, "Course...", 135);
        courseBox.setMinWidth(45);
        courseBox.setOnAction(e -> {
            if (updatingSelectors) {
                return;
            }
            flushPendingEdits();
            Course selected = courseBox.getValue();
            if (selected != null) {
                paneState.setTargetCourse(selected.getFolderName());
                if (onLayoutStateChanged != null) {
                    onLayoutStateChanged.run();
                }
                newNoteBtn.setDisable(false);
                reloadMarkdownListAsync(null);
            } else {
                newNoteBtn.setDisable(true);
                clearNoteEditor();
            }
        });

        sectionBox.getItems().setAll(CourseSection.values());
        sectionBox.setValue(CourseSection.NOTES);
        sectionBox.setMinWidth(45);
        sectionBox.setPrefWidth(105);
        sectionBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CourseSection item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("");
                } else {
                    setText(item.getLabel());
                }
            }
        });
        sectionBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CourseSection item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("Section");
                } else {
                    setText(item.getLabel());
                }
            }
        });
        sectionBox.setOnAction(e -> {
            if (updatingSelectors) {
                return;
            }
            flushPendingEdits();
            reloadMarkdownListAsync(null);
        });

        noteBox.setMinWidth(55);
        noteBox.setPrefWidth(160);
        noteBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CourseItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("");
                } else {
                    setText(item.getFileName());
                }
            }
        });
        noteBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CourseItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("No .md note");
                } else {
                    setText(item.getFileName());
                }
            }
        });
        noteBox.setOnAction(e -> {
            if (updatingSelectors) {
                return;
            }
            flushPendingEdits();
            loadNoteIntoEditorAsync(noteBox.getValue());
        });
    }

    private void configureEditor() {
        editor.getStyleClass().add("workspace-editor");
        editor.setWrapText(true);
        editor.setDisable(true);
        editor.setPromptText("Select a course markdown note or click + New to start writing...");

        autosaveTimer.setOnFinished(e -> saveActiveNoteAsync());
        editor.textProperty().addListener((obs, oldVal, newVal) -> {
            if (loadingNote || activeItem == null) {
                return;
            }
            dirty = true;
            saveNowBtn.setDisable(false);
            saveStateLabel.setText("Unsaved");
            autosaveTimer.playFromStart();
        });
    }

    private void reloadMarkdownListAsync(String selectFileName) {
        if (disposed) {
            return;
        }
        Course course = courseBox.getValue();
        CourseSection section = sectionBox.getValue();
        if (course == null || section == null) {
            clearNoteEditor();
            return;
        }
        long seq = itemLoadSeq.incrementAndGet();
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed || itemLoadSeq.get() != seq) {
                return;
            }
            try {
                List<CourseItem> items = courseManager.listItems(course, section, CourseSortOrder.NAME_ASC);
                List<CourseItem> markdownOnly = new ArrayList<>();
                for (CourseItem item : items) {
                    if (item.isMarkdown()) {
                        markdownOnly.add(item);
                    }
                }
                Platform.runLater(() -> {
                    if (disposed || itemLoadSeq.get() != seq) {
                        return;
                    }
                    updatingSelectors = true;
                    try {
                        noteBox.getItems().setAll(markdownOnly);
                        CourseItem target = pickTargetNote(markdownOnly, selectFileName);
                        noteBox.setValue(target);
                    } finally {
                        updatingSelectors = false;
                    }
                    loadNoteIntoEditorAsync(noteBox.getValue());
                });
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (disposed || itemLoadSeq.get() != seq) {
                        return;
                    }
                    saveStateLabel.setText("Error");
                    publishStatus("Could not list course notes: " + ex.getMessage());
                });
            }
        });
    }

    private CourseItem pickTargetNote(List<CourseItem> items, String preferredFileName) {
        if (items.isEmpty()) {
            return null;
        }
        if (preferredFileName != null && !preferredFileName.isBlank()) {
            for (CourseItem item : items) {
                if (preferredFileName.equalsIgnoreCase(item.getFileName())) {
                    return item;
                }
            }
        }
        if (activeItem != null) {
            for (CourseItem item : items) {
                if (activeItem.getFilePath().equals(item.getFilePath())) {
                    return item;
                }
            }
        }
        return items.get(0);
    }

    public void reloadActiveNoteIfChanged() {
        if (!disposed && activeItem != null && !dirty) {
            loadNoteIntoEditorAsync(activeItem);
        }
    }

    private void loadNoteIntoEditorAsync(CourseItem item) {
        if (disposed) {
            return;
        }
        if (item == null) {
            clearNoteEditor();
            return;
        }
        if (!item.equals(activeItem)) {
            loadingNote = true;
            try {
                editor.setDisable(true);
                saveNowBtn.setDisable(true);
            } finally {
                loadingNote = false;
            }
        }
        long seq = itemLoadSeq.incrementAndGet();
        courseManager.readItemAsync(item).whenComplete((content, err) -> Platform.runLater(() -> {
            if (disposed || itemLoadSeq.get() != seq) {
                return;
            }
            if (err != null) {
                saveStateLabel.setText("Load failed");
                publishStatus("Failed to read note: " + unwrapCompletionError(err).getMessage());
                return;
            }
            if (item.equals(activeItem) && dirty) {
                editor.setDisable(false);
                saveNowBtn.setDisable(false);
                saveStateLabel.setText("Unsaved");
                return;
            }
            if (item.equals(activeItem) && !dirty && Objects.equals(content, editor.getText())) {
                editor.setDisable(false);
                saveNowBtn.setDisable(true);
                saveStateLabel.setText("Saved");
                return;
            }
            loadingNote = true;
            try {
                activeItem = item;
                editor.setDisable(false);
                editor.setText(content);
                dirty = false;
                saveNowBtn.setDisable(true);
                saveStateLabel.setText("Saved");
            } finally {
                loadingNote = false;
            }
        }));
    }

    private void clearNoteEditor() {
        autosaveTimer.stop();
        loadingNote = true;
        try {
            activeItem = null;
            dirty = false;
            saveNowBtn.setDisable(true);
            editor.clear();
            editor.setDisable(true);
            saveStateLabel.setText("No note");
        } finally {
            loadingNote = false;
        }
    }

    private void handleCreateNewNote() {
        Course course = courseBox.getValue();
        CourseSection section = sectionBox.getValue();
        if (course == null || section == null) {
            return;
        }
        flushPendingEdits();

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("New Study Note");
        dialog.setHeaderText("Create Markdown Note in " + course.getDisplayName() + " / " + section.getLabel());
        dialog.setContentText("Title:");
        if (getScene() != null && getScene().getWindow() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        WindowsTitleBar.styleDialog(dialog, resolvedTheme);
        Optional<String> input = dialog.showAndWait();
        if (input.isEmpty() || input.get().isBlank()) {
            return;
        }
        String rawTitle = input.get().trim();
        if (disposed) {
            return;
        }
        AppExecutors.ioExecutor().execute(() -> {
            if (disposed) {
                return;
            }
            try {
                CourseItem created = courseManager.createItem(
                        course,
                        section,
                        rawTitle,
                        "# " + rawTitle + "\n\n"
                );
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    reloadMarkdownListAsync(created.getFileName());
                    publishStatus("Created note " + created.getRelativeDisplayPath());
                });
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    if (!disposed) {
                        publishStatus("Could not create note: " + ex.getMessage());
                    }
                });
            }
        });
    }

    private void saveActiveNoteAsync() {
        autosaveTimer.stop();
        if (disposed || !dirty || activeItem == null) {
            return;
        }
        CourseItem itemToSave = activeItem;
        String textToSave = editor.getText();
        dirty = false;
        saveNowBtn.setDisable(true);
        saveStateLabel.setText("Saving...");

        CompletableFuture<Void> writeFuture = courseManager.saveItemAsync(itemToSave, textToSave);
        trackPendingSave(writeFuture);
        writeFuture.whenComplete((v, err) -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            if (err != null) {
                if (itemToSave.equals(activeItem)) {
                    dirty = true;
                    saveNowBtn.setDisable(false);
                }
                saveStateLabel.setText("Save failed");
                publishStatus("Failed saving note: " + unwrapCompletionError(err).getMessage());
                return;
            }
            if (!dirty && itemToSave.equals(activeItem)) {
                saveStateLabel.setText("Saved");
            }
            publishStatus("Saved " + itemToSave.getRelativeDisplayPath());
        }));
    }

    @Override
    public Region getView() {
        return this;
    }

    @Override
    public void refreshCourses(List<Course> courses, Course preferredCourse) {
        flushPendingEdits();
        updatingSelectors = true;
        try {
            courseBox.getItems().setAll(courses);
            Course target = WorkspaceUiHelpers.resolveTargetCourse(courses, paneState.getTargetCourse(), preferredCourse);
            courseBox.setValue(target);
            newNoteBtn.setDisable(target == null);
        } finally {
            updatingSelectors = false;
        }
        if (courseBox.getValue() != null) {
            reloadMarkdownListAsync(null);
        } else {
            clearNoteEditor();
        }
    }

    @Override
    public void flushPendingEdits() {
        flushPendingEditsAsync();
    }

    @Override
    public CompletableFuture<Void> flushPendingEditsAsync() {
        autosaveTimer.stop();
        if (dirty && activeItem != null) {
            CourseItem target = activeItem;
            String content = editor.getText();
            dirty = false;
            saveNowBtn.setDisable(true);
            saveStateLabel.setText("Saving...");
            CompletableFuture<Void> writeFuture = courseManager.saveItemAsync(target, content);
            trackPendingSave(writeFuture);
            writeFuture.whenComplete((v, err) -> Platform.runLater(() -> {
                if (disposed) {
                    return;
                }
                if (err != null) {
                    if (target.equals(activeItem)) {
                        dirty = true;
                        saveNowBtn.setDisable(false);
                    }
                    saveStateLabel.setText("Save failed");
                    publishStatus("Failed saving note: " + unwrapCompletionError(err).getMessage());
                } else if (!dirty && target.equals(activeItem)) {
                    saveStateLabel.setText("Saved");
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

    private static Throwable unwrapCompletionError(Throwable err) {
        Throwable cur = err;
        while (cur instanceof CompletionException && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }

    @Override
    public void releaseResources() {
        flushPendingEdits();
        itemLoadSeq.incrementAndGet();
        clearNoteEditor();
    }

    @Override
    public void shutdown() {
        disposed = true;
        releaseResources();
    }

    @Override
    public void setActiveTheme(UiTheme resolvedTheme) {
        if (resolvedTheme != null) {
            this.resolvedTheme = resolvedTheme;
        }
    }

    private void publishStatus(String message) {
        if (onStatusChanged != null && message != null && !message.isBlank()) {
            onStatusChanged.accept(message);
        }
    }
}
