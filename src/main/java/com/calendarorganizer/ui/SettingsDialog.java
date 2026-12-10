package com.calendarorganizer.ui;

import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.StorageStats;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class SettingsDialog extends Dialog<Void> {

    private final CalendarService service;
    private final BooleanSupplier systemDarkSupplier;
    private final Consumer<UiTheme> onThemeChanged;
    private final boolean use24HourFormat;
    private final Consumer<Boolean> onTimeFormatChanged;
    private final Runnable onDataChanged;
    private final Consumer<String> onStatus;

    private final Label dbStatsLabel = new Label("Loading storage stats...");
    private final Label memoryLabel = new Label("");
    private final Label geminiStatusLabel = new Label("Gemini: Checking...");
    private final Button clearKeyBtn = new Button("Clear Key");
    private final TextField ollamaHostField = new TextField();
    private final TextField ollamaModelField = new TextField();
    private final Button clearPastBtn = new Button("Clear Past Events");
    private final Button optimizeBtn = new Button("Optimize & Compact Database");
    private final Button resetBtn = new Button("Reset All Calendar History & Settings");
    private final Label feedbackLabel = new Label("");
    private final AtomicLong loadSeq = new AtomicLong(0L);
    private UiTheme activeTheme;
    private boolean loadingOllamaFields;
    private boolean ollamaFieldsEdited;
    private volatile boolean closed;

    public SettingsDialog(Window owner,
                          CalendarService service,
                          UiTheme currentTheme,
                          BooleanSupplier systemDarkSupplier,
                          Consumer<UiTheme> onThemeChanged,
                          Runnable onDataChanged,
                          Consumer<String> onStatus) {
        this(owner, service, currentTheme, systemDarkSupplier, onThemeChanged, true, null, onDataChanged, onStatus);
    }

    public SettingsDialog(Window owner,
                          CalendarService service,
                          UiTheme currentTheme,
                          BooleanSupplier systemDarkSupplier,
                          Consumer<UiTheme> onThemeChanged,
                          boolean currentUse24HourFormat,
                          Consumer<Boolean> onTimeFormatChanged,
                          Runnable onDataChanged,
                          Consumer<String> onStatus) {
        this.service = service;
        this.activeTheme = currentTheme;
        if (systemDarkSupplier == null) {
            this.systemDarkSupplier = () -> true;
        } else {
            this.systemDarkSupplier = systemDarkSupplier;
        }
        this.onThemeChanged = onThemeChanged;
        this.use24HourFormat = currentUse24HourFormat;
        this.onTimeFormatChanged = onTimeFormatChanged;
        this.onDataChanged = onDataChanged;
        this.onStatus = onStatus;

        initOwner(owner);
        setTitle("Settings");
        setHeaderText("Appearance, AI Parsing & Cleanup");
        setOnHidden(e -> {
            closed = true;
            loadSeq.incrementAndGet();
            restoreOwnerFocus(owner);
        });

        DialogPane pane = getDialogPane();
        WindowsTitleBar.styleDialog(this, currentTheme.resolve(this.systemDarkSupplier.getAsBoolean()));
        pane.getButtonTypes().add(ButtonType.CLOSE);
        double maxDialogHeight = Screen.getPrimary().getVisualBounds().getHeight() * 0.88;
        double prefDialogHeight = Math.min(685.0, Math.max(580.0, maxDialogHeight));
        pane.setPrefSize(520, prefDialogHeight);

        ScrollPane scroll = new ScrollPane(buildContent());
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("lc-dialog-scroll");
        pane.setContent(scroll);
        loadInitialSettingsAsync();
    }

    private VBox buildContent() {
        Label appearanceHeading = new Label("Appearance");
        appearanceHeading.getStyleClass().add("section-heading");

        Label themeLabel = new Label("Theme");
        ComboBox<UiTheme> themeBox = new ComboBox<>();
        themeBox.getItems().setAll(UiTheme.values());
        themeBox.setValue(activeTheme);
        themeBox.setOnAction(e -> {
            UiTheme chosen = themeBox.getValue();
            if (chosen != null) {
                activeTheme = chosen;
                service.saveThemeAsync(chosen.getId());
                onThemeChanged.accept(chosen);
                chosen.applyToDialog(getDialogPane(), systemDarkSupplier.getAsBoolean());
                setFeedback("Theme set to " + chosen.getLabel() + ".");
            }
        });

        CheckBox timeFormatToggle = new CheckBox("24h clock");
        timeFormatToggle.setId("timeFormatToggle");
        timeFormatToggle.setSelected(use24HourFormat);
        timeFormatToggle.selectedProperty().addListener((obs, oldVal, use24) -> {
            service.saveUse24HourFormatAsync(use24);
            if (onTimeFormatChanged != null) {
                onTimeFormatChanged.accept(use24);
            }
            if (use24) {
                setFeedback("Time format set to 24-hour (14:00).");
            } else {
                setFeedback("Time format set to 12-hour (2:00 PM).");
            }
        });

        HBox themeRow = new HBox(12, themeLabel, themeBox, new Region(), timeFormatToggle);
        HBox.setHgrow(themeRow.getChildren().get(2), Priority.ALWAYS);
        themeRow.setAlignment(Pos.CENTER_LEFT);

        VBox appearanceCard = new VBox(4, appearanceHeading, themeRow);
        appearanceCard.getStyleClass().addAll("lc-dialog-card", "lc-form-card");

        Label aiHeading = new Label("AI Sentence Parsing (Optional)");
        aiHeading.getStyleClass().add("section-heading");

        geminiStatusLabel.getStyleClass().add("dim-label");
        geminiStatusLabel.setWrapText(true);
        clearKeyBtn.setDisable(true);

        PasswordField geminiKeyField = new PasswordField();
        geminiKeyField.setPromptText("Paste Gemini API key (optional)");
        HBox.setHgrow(geminiKeyField, Priority.ALWAYS);

        Button saveKeyBtn = new Button("Save Key");
        saveKeyBtn.getStyleClass().add("lc-btn-primary");
        saveKeyBtn.setOnAction(e -> {
            String raw = geminiKeyField.getText();
            if (raw == null || raw.isBlank()) {
                setFeedback("Enter a Gemini API key first (or click Clear Key).");
                return;
            }
            geminiKeyField.clear();
            saveKeyBtn.setDisable(true);
            service.saveGeminiApiKeyAsync(raw).whenComplete((v, err) -> Platform.runLater(() -> {
                saveKeyBtn.setDisable(false);
                if (closed) {
                    return;
                }
                if (err != null) {
                    setFeedback("Error saving key: " + err.getMessage());
                    return;
                }
                refreshAiStatusAsync();
                setFeedback("Gemini API key saved locally.");
                onStatus.accept("Gemini API key saved.");
            }));
        });

        clearKeyBtn.setOnAction(e -> {
            geminiKeyField.clear();
            clearKeyBtn.setDisable(true);
            service.clearGeminiApiKeyAsync().whenComplete((v, err) -> Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                if (err != null) {
                    setFeedback("Error clearing key: " + err.getMessage());
                    refreshAiStatusAsync();
                    return;
                }
                refreshAiStatusAsync();
                setFeedback("Saved Gemini API key cleared.");
                onStatus.accept("Saved Gemini API key cleared.");
            }));
        });

        HBox geminiRow = new HBox(6, geminiKeyField, saveKeyBtn, clearKeyBtn);
        geminiRow.setAlignment(Pos.CENTER_LEFT);

        ollamaHostField.setPromptText("Ollama host");
        HBox.setHgrow(ollamaHostField, Priority.ALWAYS);
        ollamaHostField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingOllamaFields) {
                ollamaFieldsEdited = true;
            }
        });

        ollamaModelField.setPromptText("Model");
        ollamaModelField.setPrefWidth(115);
        ollamaModelField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingOllamaFields) {
                ollamaFieldsEdited = true;
            }
        });

        Button saveOllamaBtn = new Button("Save Ollama");
        saveOllamaBtn.setOnAction(e -> {
            String host = ollamaHostField.getText();
            String model = ollamaModelField.getText();
            saveOllamaBtn.setDisable(true);
            service.saveOllamaSettingsAsync(host, model)
                    .thenApply(v -> new String[]{service.loadOllamaHost(), service.loadOllamaModel()})
                    .whenComplete((loaded, err) -> Platform.runLater(() -> {
                        saveOllamaBtn.setDisable(false);
                        if (closed) {
                            return;
                        }
                        if (err != null) {
                            setFeedback("Error saving Ollama settings: " + err.getMessage());
                            return;
                        }
                        if (loaded != null) {
                            applyOllamaFields(loaded[0], loaded[1]);
                            ollamaFieldsEdited = false;
                        }
                        setFeedback("Ollama settings updated.");
                        onStatus.accept("Ollama settings updated.");
                    }));
        });

        HBox ollamaRow = new HBox(6, ollamaHostField, ollamaModelField, saveOllamaBtn);
        ollamaRow.setAlignment(Pos.CENTER_LEFT);

        VBox aiCard = new VBox(4, aiHeading, geminiStatusLabel, geminiRow, ollamaRow);
        aiCard.getStyleClass().addAll("lc-dialog-card", "lc-form-card");

        Label storageHeading = new Label("Calendar Storage & Performance");
        storageHeading.getStyleClass().add("section-heading");

        dbStatsLabel.setWrapText(true);
        memoryLabel.setWrapText(true);
        memoryLabel.getStyleClass().add("dim-label");

        clearPastBtn.setMaxWidth(Double.MAX_VALUE);
        clearPastBtn.setOnAction(e -> handleClearPast());

        optimizeBtn.setMaxWidth(Double.MAX_VALUE);
        optimizeBtn.setOnAction(e -> handleOptimize());

        resetBtn.getStyleClass().add("lc-btn-danger");
        resetBtn.setMaxWidth(Double.MAX_VALUE);
        resetBtn.setOnAction(e -> handleResetAll());

        Label noteLabel = new Label("Course folders and markdown files on disk are never deleted by calendar cleanup.");
        noteLabel.getStyleClass().add("dim-label");
        noteLabel.setWrapText(true);

        VBox storageCard = new VBox(4,
                storageHeading,
                dbStatsLabel,
                memoryLabel,
                clearPastBtn,
                optimizeBtn,
                resetBtn,
                noteLabel
        );
        storageCard.getStyleClass().addAll("lc-dialog-card", "lc-form-card");

        feedbackLabel.getStyleClass().add("status-label");
        feedbackLabel.setWrapText(true);
        setFeedback("");

        VBox content = new VBox(6,
                appearanceCard,
                aiCard,
                storageCard,
                feedbackLabel
        );
        content.setPadding(new Insets(6, 16, 4, 16));
        return content;
    }

    private void handleClearPast() {
        runBackground("Clearing past events...", () -> {
            int deleted = service.clearPastEvents(LocalDate.now());
            return "Removed " + deleted + " past events.";
        });
    }

    private void handleOptimize() {
        runBackground("Compacting database...", () -> {
            StorageStats stats = service.optimizeAndCompact();
            System.gc();
            return "Database compacted (" + stats.formatSize() + ").";
        });
    }

    private void handleResetAll() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(getDialogPane().getScene().getWindow());
        confirm.setTitle("Reset Calendar History & Settings");
        confirm.setHeaderText("Delete all calendar events and recurring events?");
        confirm.setContentText("Your markdown course folders will stay intact.");
        WindowsTitleBar.styleDialog(confirm, activeTheme.resolve(systemDarkSupplier.getAsBoolean()));

        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }

        runBackground("Resetting calendar data...", () -> {
            StorageStats stats = service.resetCalendarHistoryAndSettings();
            System.gc();
            return "Calendar history and settings deleted (" + stats.formatSize() + ").";
        });
    }

    private void setFeedback(String message) {
        String text = message != null ? message : "";
        boolean hasText = !text.isBlank();
        feedbackLabel.setText(text);
        feedbackLabel.setVisible(hasText);
        feedbackLabel.setManaged(hasText);
    }

    private void setMaintenanceButtonsDisabled(boolean disabled) {
        clearPastBtn.setDisable(disabled);
        optimizeBtn.setDisable(disabled);
        resetBtn.setDisable(disabled);
    }

    private void runBackground(String startMsg, java.util.concurrent.Callable<String> work) {
        setMaintenanceButtonsDisabled(true);
        setFeedback(startMsg);
        Task<String> task = new Task<>() {
            @Override
            protected String call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(ev -> {
            setMaintenanceButtonsDisabled(false);
            if (closed) {
                return;
            }
            String message = task.getValue();
            setFeedback(message);
            refreshStatsAsync();
            onDataChanged.run();
            onStatus.accept(message);
        });
        task.setOnFailed(ev -> {
            setMaintenanceButtonsDisabled(false);
            if (closed) {
                return;
            }
            Throwable err = task.getException();
            if (err != null) {
                setFeedback("Error: " + safeErrorMessage(err));
            } else {
                setFeedback("Operation failed.");
            }
        });
        try {
            CalendarService.backgroundExecutor().execute(task);
        } catch (Throwable rejected) {
            setMaintenanceButtonsDisabled(false);
            if (!closed) {
                setFeedback("Error: " + safeErrorMessage(rejected));
            }
        }
    }

    public void refreshResolvedTheme(boolean systemDark) {
        activeTheme.applyToDialog(getDialogPane(), systemDark);
    }

    private void loadInitialSettingsAsync() {
        long seq = loadSeq.incrementAndGet();
        try {
            AppExecutors.ioExecutor().execute(() -> {
                if (closed || loadSeq.get() != seq) {
                    return;
                }
                try {
                    boolean hasSaved = service.hasSavedGeminiApiKey();
                    boolean hasEnv = service.hasEnvGeminiApiKey();
                    String ollamaHost = service.loadOllamaHost();
                    String ollamaModel = service.loadOllamaModel();
                    StorageStats stats = service.getStorageStats();
                    Platform.runLater(() -> {
                        if (closed || loadSeq.get() != seq) {
                            return;
                        }
                        applyAiStatusUi(hasSaved, hasEnv);
                        if (!ollamaFieldsEdited && !ollamaHostField.isFocused() && !ollamaModelField.isFocused()) {
                            applyOllamaFields(ollamaHost, ollamaModel);
                        }
                        applyStatsUi(stats);
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        if (closed || loadSeq.get() != seq) {
                            return;
                        }
                        String msg = safeErrorMessage(ex);
                        dbStatsLabel.setText("Could not load storage stats: " + msg);
                        geminiStatusLabel.setText("Gemini: Unavailable");
                        setFeedback("Error loading settings: " + msg);
                    });
                }
            });
        } catch (Throwable rejected) {
            if (!closed) {
                dbStatsLabel.setText("Could not load storage stats.");
                geminiStatusLabel.setText("Gemini: Unavailable");
            }
        }
    }

    private void refreshAiStatusAsync() {
        long seq = loadSeq.incrementAndGet();
        try {
            AppExecutors.ioExecutor().execute(() -> {
                if (closed || loadSeq.get() != seq) {
                    return;
                }
                try {
                    boolean hasSaved = service.hasSavedGeminiApiKey();
                    boolean hasEnv = service.hasEnvGeminiApiKey();
                    Platform.runLater(() -> {
                        if (!closed && loadSeq.get() == seq) {
                            applyAiStatusUi(hasSaved, hasEnv);
                        }
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        if (!closed && loadSeq.get() == seq) {
                            geminiStatusLabel.setText("Gemini: Status unavailable");
                            setFeedback("Error checking AI status: " + safeErrorMessage(ex));
                        }
                    });
                }
            });
        } catch (Throwable rejected) {
            if (!closed) {
                geminiStatusLabel.setText("Gemini: Status unavailable");
            }
        }
    }

    private void refreshStatsAsync() {
        try {
            service.getStorageStatsAsync().whenComplete((stats, err) -> Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                if (err != null) {
                    dbStatsLabel.setText("Could not load storage stats: " + safeErrorMessage(err));
                } else if (stats != null) {
                    applyStatsUi(stats);
                }
            }));
        } catch (Throwable rejected) {
            if (!closed) {
                dbStatsLabel.setText("Could not load storage stats.");
            }
        }
    }

    private static String safeErrorMessage(Throwable err) {
        Throwable cur = err;
        while (cur != null && cur.getCause() != null && (cur.getMessage() == null || cur.getMessage().isBlank())) {
            cur = cur.getCause();
        }
        String msg = cur != null ? cur.getMessage() : null;
        return (msg == null || msg.isBlank()) ? "Operation failed" : msg;
    }

    private void applyOllamaFields(String host, String model) {
        loadingOllamaFields = true;
        try {
            ollamaHostField.setText(host != null ? host : "");
            ollamaModelField.setText(model != null ? model : "");
        } finally {
            loadingOllamaFields = false;
        }
    }

    private void applyAiStatusUi(boolean hasSaved, boolean hasEnv) {
        if (hasSaved) {
            geminiStatusLabel.setText("Gemini: Active (saved in app)");
        } else if (hasEnv) {
            geminiStatusLabel.setText("Gemini: Active (GEMINI_API_KEY env)");
        } else {
            geminiStatusLabel.setText("Gemini: Not set — offline parser active");
        }
        clearKeyBtn.setDisable(!hasSaved);
    }

    private void applyStatsUi(StorageStats stats) {
        dbStatsLabel.setText("Events: " + stats.getEventCount()
                + "   |   Rules: " + stats.getRecurringRuleCount()
                + "   |   Goals: " + stats.getGoalCount()
                + "   |   DB: " + stats.formatSize());

        Runtime rt = Runtime.getRuntime();
        long usedMb = Math.round((rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0));
        long allocMb = Math.round(rt.totalMemory() / (1024.0 * 1024.0));
        memoryLabel.setText("Memory usage: " + usedMb + " MB used / " + allocMb + " MB allocated");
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
}
