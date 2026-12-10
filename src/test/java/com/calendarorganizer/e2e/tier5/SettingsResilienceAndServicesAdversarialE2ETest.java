package com.calendarorganizer.e2e.tier5;

import com.calendarorganizer.course.CourseExporter;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.ics.IcsExporter;
import com.calendarorganizer.ics.IcsParser;
import com.calendarorganizer.llm.GeminiProvider;
import com.calendarorganizer.llm.OllamaProvider;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.llm.ScheduleParserService;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.GoalType;
import com.calendarorganizer.model.ScheduleGoal;
import com.calendarorganizer.parser.ParseResultMapper;
import com.calendarorganizer.parser.RuleParser;
import com.calendarorganizer.scheduler.ScheduleResult;
import com.calendarorganizer.scheduler.Scheduler;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.ApplySentenceResult;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.AppPaths;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import com.calendarorganizer.storage.StorageStats;
import com.calendarorganizer.ui.CalendarTabView;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.SettingsDialog;
import com.calendarorganizer.ui.UiTheme;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@Tag("e2e")
@Tag("tier5")
public class SettingsResilienceAndServicesAdversarialE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;

    private Stage localStage;
    private MainWindow localMainWindow;
    private CalendarService localService;
    private DatabaseManager localDb;

    @AfterEach
    void tearDown() {
        if (localStage != null) {
            Stage s = localStage;
            localStage = null;
            FxTestHarness.runOnFxAndWait(s::close);
        }
        if (localMainWindow != null) {
            MainWindow mw = localMainWindow;
            localMainWindow = null;
            FxTestHarness.runOnFxAndWait(mw::shutdown);
        }
        if (localService != null) {
            localService.shutdown();
            localService = null;
        } else if (localDb != null) {
            localDb.close();
        }
        localDb = null;
        AppExecutors.shutdown();
    }

    @Test
    void c2_g5_settingsDialogAndCalendarRefreshHandleStorageFailureWithoutHangingOrUncaughtExceptions(@TempDir Path tempDir)
            throws Exception {
        FxTestHarness.ensureToolkitStarted();
        AtomicBoolean failDb = new AtomicBoolean(false);
        List<Throwable> uncaught = Collections.synchronizedList(new ArrayList<>());
        Thread.UncaughtExceptionHandler prevHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> uncaught.add(e));

        try {
            localDb = new DatabaseManager(tempDir.resolve("fail.db"));
            localDb.initialize();
            CalendarRepository failingRepo = new CalendarRepository(localDb) {
                @Override
                public StorageStats getStorageStats() {
                    if (failDb.get()) {
                        throw new IllegalStateException("Simulated SQLITE_BUSY");
                    }
                    return super.getStorageStats();
                }

                @Override
                public List<CalendarLayer> findAllCalendars() {
                    if (failDb.get()) {
                        throw new IllegalStateException("Simulated SQLITE_BUSY");
                    }
                    return super.findAllCalendars();
                }

                @Override
                public String loadPreference(String key, String defaultValue) {
                    if (failDb.get() && "gemini_api_key".equals(key)) {
                        throw new IllegalStateException("Simulated SQLITE_BUSY");
                    }
                    return super.loadPreference(key, defaultValue);
                }
            };
            localService = new CalendarService(failingRepo);
            AppPaths paths = new AppPaths(tempDir);
            CourseManager cm = new CourseManager(paths.getCoursesDir());
            CourseExporter ce = new CourseExporter(cm);

            FxTestHarness.runOnFxAndWait(() -> {
                localMainWindow = new MainWindow(localService, cm, ce);
                Scene scene = new Scene(localMainWindow, 1100, 720);
                localStage = new Stage();
                localStage.setScene(scene);
                localStage.show();
            });
            FxTestHarness.pumpFxEvents(3);

            // Enable DB failure and verify CalendarTabView.refreshView() handles it gracefully
            failDb.set(true);
            FxTestHarness.runOnFxAndWait(() -> {
                CalendarTabView cal = FxSceneLookup.findAll(localMainWindow, CalendarTabView.class::isInstance)
                        .stream().map(CalendarTabView.class::cast).findFirst().orElseThrow();
                cal.refreshView();
            });
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(localMainWindow, Label.class::isInstance).stream()
                            .map(Label.class::cast)
                            .anyMatch(l -> l.getText() != null && l.getText().contains("Could not load calendar")),
                    TIMEOUT_MS, "CalendarTabView status reports DB error");

            // Open SettingsDialog while DB fails -> must exit "Loading storage stats..." cleanly
            withShowingModal(
                    () -> FxSceneLookup.findButton(localMainWindow, "settingsBtn", "Settings").fire(),
                    modal -> {
                        Parent dp = modal.getScene().getRoot();
                        FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(dp, Label.class::isInstance).stream()
                                        .map(Label.class::cast)
                                        .anyMatch(l -> l.getText() != null && l.getText().contains("Could not load storage stats")),
                                TIMEOUT_MS, "SettingsDialog exited Loading storage stats state");
                        FxTestHarness.runOnFxAndWait(() -> {
                            assertTrue(FxSceneLookup.tryFindLabelWithText(dp, "Loading storage stats...").isEmpty());
                            FxSceneLookup.findButton(dp, null, "Close").fire();
                        });
                    }
            );

            assertTrue(uncaught.isEmpty(), "Expected 0 uncaught background exceptions, got: " + uncaught);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(prevHandler);
        }
    }

    @Test
    void c2_g10_settingsDialogGeminiOllamaResetAndConcurrentButtonDisablement(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CountDownLatch optimizeEntered = new CountDownLatch(1);
        CountDownLatch releaseOptimize = new CountDownLatch(1);

        localDb = new DatabaseManager(tempDir.resolve("settings.db"));
        localDb.initialize();
        CalendarRepository repo = new CalendarRepository(localDb) {
            @Override
            public StorageStats optimizeDatabase() {
                optimizeEntered.countDown();
                try {
                    releaseOptimize.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return super.optimizeDatabase();
            }
        };
        localService = new CalendarService(repo);
        localService.saveManualEvent(CalendarEvent.create(
                "Reset Target Event",
                LocalDateTime.now().withHour(10).withMinute(0),
                LocalDateTime.now().withHour(11).withMinute(0),
                EventCategory.GENERAL,
                EventSource.MANUAL
        ));
        AppPaths paths = new AppPaths(tempDir);
        CourseManager cm = new CourseManager(paths.getCoursesDir());
        CourseExporter ce = new CourseExporter(cm);

        FxTestHarness.runOnFxAndWait(() -> {
            localMainWindow = new MainWindow(localService, cm, ce);
            Scene scene = new Scene(localMainWindow, 1100, 720);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
        });
        FxTestHarness.pumpFxEvents(3);

        withShowingModal(
                () -> FxSceneLookup.findButton(localMainWindow, "settingsBtn", "Settings").fire(),
                modal -> {
                    Parent dp = modal.getScene().getRoot();
                    // 1. Save Gemini key & Clear Key
                    FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(dp, Label.class::isInstance).stream()
                                    .map(Label.class::cast)
                                    .anyMatch(l -> l.getText() != null
                                            && l.getText().startsWith("Gemini:")
                                            && !l.getText().contains("Checking")),
                            TIMEOUT_MS, "Initial Gemini status loaded");

                    FxTestHarness.runOnFxAndWait(() -> {
                        PasswordField pf = FxSceneLookup.findAll(dp, PasswordField.class::isInstance).stream()
                                .map(PasswordField.class::cast).findFirst().orElseThrow();
                        pf.setText("test-gemini-key-123");
                        FxSceneLookup.findButton(dp, null, "Save Key").fire();
                    });
                    FxTestHarness.waitUntil(() -> localService.hasSavedGeminiApiKey()
                                    && FxTestHarness.callOnFxAndWait(() ->
                                    !FxSceneLookup.findButton(dp, null, "Clear Key").isDisabled()),
                            TIMEOUT_MS, "Gemini key saved and Clear Key enabled");

                    FxTestHarness.runOnFxAndWait(() -> FxSceneLookup.findButton(dp, null, "Clear Key").fire());
                    FxTestHarness.waitUntil(() -> !localService.hasSavedGeminiApiKey(),
                            TIMEOUT_MS, "Gemini key cleared");

                    // 2. Save Ollama host/model
                    FxTestHarness.runOnFxAndWait(() -> {
                        TextField hostField = FxSceneLookup.findTextField(dp, null, "Ollama host");
                        TextField modelField = FxSceneLookup.findTextField(dp, null, "Model");
                        hostField.setText("http://127.0.0.1:11439");
                        modelField.setText("qwen2.5:7b");
                        FxSceneLookup.findButton(dp, null, "Save Ollama").fire();
                    });
                    FxTestHarness.waitUntil(() -> "http://127.0.0.1:11439".equals(localService.loadOllamaHost())
                                    && "qwen2.5:7b".equals(localService.loadOllamaModel()),
                            TIMEOUT_MS, "Ollama settings saved");

                    // 3. Optimize disables maintenance buttons concurrently, then re-enables
                    FxTestHarness.runOnFxAndWait(() ->
                            FxSceneLookup.findButton(dp, null, "Optimize & Compact Database").fire());
                    try {
                        assertTrue(optimizeEntered.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException ex) {
                        throw new AssertionError(ex);
                    }
                    FxTestHarness.runOnFxAndWait(() -> {
                        assertTrue(FxSceneLookup.findButton(dp, null, "Clear Past Events").isDisabled());
                        assertTrue(FxSceneLookup.findButton(dp, null, "Optimize & Compact Database").isDisabled());
                        assertTrue(FxSceneLookup.findButton(dp, null, "Reset All Calendar History & Settings").isDisabled());
                    });
                    releaseOptimize.countDown();
                    FxTestHarness.waitUntilOnFx(() ->
                                    !FxSceneLookup.findButton(dp, null, "Clear Past Events").isDisabled()
                                            && !FxSceneLookup.findButton(dp, null, "Optimize & Compact Database").isDisabled()
                                            && !FxSceneLookup.findButton(dp, null, "Reset All Calendar History & Settings").isDisabled(),
                            TIMEOUT_MS, "Maintenance buttons re-enabled after Optimize");

                    // 4. Reset All -> Cancel preserves data; Reset All -> OK wipes calendar data
                    FxTestHarness.openModalAndAct(
                            () -> FxSceneLookup.findButton(dp, null, "Reset All Calendar History & Settings").fire(),
                            confirm -> FxSceneLookup.findButton(confirm.getScene().getRoot(), null, "Cancel").fire(),
                            TIMEOUT_MS
                    );
                    assertEquals(1L, localService.getStorageStats().getEventCount(), "Cancel reset must preserve events");

                    FxTestHarness.openModalAndAct(
                            () -> FxSceneLookup.findButton(dp, null, "Reset All Calendar History & Settings").fire(),
                            confirm -> FxSceneLookup.findButton(confirm.getScene().getRoot(), null, "OK").fire(),
                            TIMEOUT_MS
                    );
                    FxTestHarness.waitUntil(() -> localService.getStorageStats().getEventCount() == 0L,
                            TIMEOUT_MS, "Confirm reset deleted calendar events");

                    FxTestHarness.runOnFxAndWait(() -> FxSceneLookup.findButton(dp, null, "Close").fire());
                }
        );
    }

    @Test
    void c2_g10_openSettingsDialogUpdatesThemeWhenThemeChanges(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir,
                s -> s.getCalendarService().saveTheme(UiTheme.CHARCOAL.getId()))) {
            MainWindow root = session.getMainWindow();

            withShowingModal(
                    () -> FxSceneLookup.findButton(root, "settingsBtn", "Settings").fire(),
                    modal -> {
                        Parent dp = modal.getScene().getRoot();
                        FxTestHarness.runOnFxAndWait(() -> {
                            assertTrue(dp.getStyleClass().contains("theme-charcoal"));
                            @SuppressWarnings("unchecked")
                            ComboBox<UiTheme> themeBox = (ComboBox<UiTheme>) FxSceneLookup.findAll(dp,
                                    n -> n instanceof ComboBox<?> cb && cb.getItems().contains(UiTheme.PAPER)).get(0);
                            themeBox.setValue(UiTheme.PAPER);
                        });
                        FxTestHarness.pumpFxEvents(2);
                        FxTestHarness.runOnFxAndWait(() -> {
                            assertTrue(dp.getStyleClass().contains("theme-paper"));
                            assertEquals(UiTheme.PAPER, root.getResolvedTheme());
                            FxSceneLookup.findButton(dp, null, "Close").fire();
                        });
                    }
            );

            // Also verify SettingsDialog.refreshResolvedTheme updates an open SYSTEM-theme dialog
            FxTestHarness.runOnFxAndWait(() -> root.applyTheme(UiTheme.SYSTEM));
            SettingsDialog[] dlgHolder = new SettingsDialog[1];
            withShowingModal(
                    () -> {
                        SettingsDialog dlg = new SettingsDialog(
                                session.getStage(),
                                session.getCalendarService(),
                                UiTheme.SYSTEM,
                                () -> true,
                                root::applyTheme,
                                () -> {},
                                msg -> {}
                        );
                        dlgHolder[0] = dlg;
                        dlg.showAndWait();
                    },
                    modal -> {
                        Parent dp = modal.getScene().getRoot();
                        FxTestHarness.runOnFxAndWait(() -> {
                            assertTrue(dp.getStyleClass().contains("theme-charcoal"));
                            dlgHolder[0].refreshResolvedTheme(false);
                            assertTrue(dp.getStyleClass().contains("theme-paper"));
                            dlgHolder[0].refreshResolvedTheme(true);
                            assertTrue(dp.getStyleClass().contains("theme-charcoal"));
                            FxSceneLookup.findButton(dp, null, "Close").fire();
                        });
                    }
            );
        }
    }

    @Test
    void c2_g11_sentenceFieldDoubleEnterGuardedUnshownFullscreenGuardedAndServiceLayoutReschedule(@TempDir Path tempDir)
            throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CountDownLatch applyEntered = new CountDownLatch(1);
        CountDownLatch releaseApply = new CountDownLatch(1);
        AtomicInteger applyCalls = new AtomicInteger(0);

        localDb = new DatabaseManager(tempDir.resolve("g11.db"));
        localDb.initialize();
        CalendarRepository repo = new CalendarRepository(localDb);
        localService = new CalendarService(
                repo,
                new ScheduleParserService(
                        new RuleParser(),
                        new OllamaProvider("http://127.0.0.1:1", "none", HttpClient.newHttpClient()),
                        new GeminiProvider("", "gemini-flash-lite-latest", "http://127.0.0.1:1", HttpClient.newHttpClient())
                ),
                new ParseResultMapper(),
                new Scheduler(),
                new IcsParser(),
                new IcsExporter()
        ) {
            @Override
            public ApplySentenceResult applySentence(String sentence, LocalDate refDate, ParserMode mode, long calId) {
                if (applyCalls.incrementAndGet() == 1) {
                    applyEntered.countDown();
                    try {
                        releaseApply.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                return super.applySentence(sentence, refDate, mode, calId);
            }
        };

        // 1. Test CalendarService.saveWorkspaceLayout / loadWorkspaceLayout (including blank/null deletion) & rescheduleWeek
        localService.saveWorkspaceLayout("{\"layoutMode\":\"GRID\"}");
        assertEquals("{\"layoutMode\":\"GRID\"}", localService.loadWorkspaceLayout());
        localService.saveWorkspaceLayout("   ");
        assertEquals("", localService.loadWorkspaceLayout());
        localService.saveWorkspaceLayout("{\"layoutMode\":\"HORIZONTAL\"}");
        localService.saveWorkspaceLayout(null);
        assertEquals("", localService.loadWorkspaceLayout());

        LocalDate monday = localService.weekStartOf(LocalDate.now());
        repo.saveGoal(new ScheduleGoal(
                0L, GoalType.STUDY, "Deep Work", 2, 60, 120, LocalTime.of(9, 0), LocalTime.of(17, 0)));
        ScheduleResult sched = localService.rescheduleWeek(monday);
        assertNotNull(sched);
        assertFalse(sched.getScheduledEvents().isEmpty(), "rescheduleWeek should schedule goal time");

        // 2. Unshown stage F11 guard (stage == null must not strip top/bottom bar)
        AppPaths paths = new AppPaths(tempDir);
        CourseManager cm = new CourseManager(paths.getCoursesDir());
        CourseExporter ce = new CourseExporter(cm);

        FxTestHarness.runOnFxAndWait(() -> {
            MainWindow offStageWindow = new MainWindow(localService, cm, ce);
            assertNotNull(offStageWindow.getTop());
            assertNotNull(offStageWindow.getBottom());
            offStageWindow.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F11, false, false, false, false));
            assertNotNull(offStageWindow.getTop(), "F11 with null/unshown stage must not strip topBar");
            assertNotNull(offStageWindow.getBottom(), "F11 with null/unshown stage must not strip bottomBar");
            offStageWindow.shutdown();
        });

        // 3. Double-Enter on sentenceField does not fire duplicate concurrent applySentence
        FxTestHarness.runOnFxAndWait(() -> {
            localMainWindow = new MainWindow(localService, cm, ce);
            Scene scene = new Scene(localMainWindow, 1100, 720);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
        });
        FxTestHarness.pumpFxEvents(2);

        FxTestHarness.runOnFxAndWait(() -> {
            TextField sentenceField = FxSceneLookup.findTextField(localMainWindow, null, "Add or schedule");
            sentenceField.setText("study math tomorrow 10-11am");
            sentenceField.fireEvent(new javafx.event.ActionEvent());
            sentenceField.fireEvent(new javafx.event.ActionEvent());
        });
        assertTrue(applyEntered.await(5, TimeUnit.SECONDS));
        releaseApply.countDown();
        FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findButton(localMainWindow, null, "Add").isDisabled(),
                TIMEOUT_MS, "Add button re-enabled after sentence apply");
        assertEquals(1, applyCalls.get(), "Double-Enter while disabled must only invoke applySentence once");
    }

    private static void withShowingModal(Runnable fxTrigger, Consumer<Window> testThreadActions) {
        Set<Window> existing = FxTestHarness.callOnFxAndWait(() -> new HashSet<>(Window.getWindows()));
        CompletableFuture<Void> triggerDone = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                fxTrigger.run();
                triggerDone.complete(null);
            } catch (Throwable t) {
                triggerDone.completeExceptionally(t);
            }
        });

        FxTestHarness.waitUntilOnFx(() -> Window.getWindows().stream()
                .anyMatch(w -> w.isShowing() && !existing.contains(w)), TIMEOUT_MS, "modal window to appear");
        Window modal = FxTestHarness.callOnFxAndWait(() -> Window.getWindows().stream()
                .filter(w -> w.isShowing() && !existing.contains(w))
                .findFirst()
                .orElseThrow());

        try {
            testThreadActions.accept(modal);
            try {
                triggerDone.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (Exception ex) {
                throw new AssertionError("Modal trigger did not complete cleanly", ex);
            }
            FxTestHarness.waitUntilOnFx(() -> !modal.isShowing(), TIMEOUT_MS, "modal window to close");
            FxTestHarness.pumpFxEvents(2);
        } finally {
            if (FxTestHarness.callOnFxAndWait(modal::isShowing)) {
                FxTestHarness.runOnFxAndWait(() -> {
                    if (modal instanceof Stage s) {
                        s.close();
                    } else {
                        modal.hide();
                    }
                });
            }
        }
    }
}
