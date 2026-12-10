package com.calendarorganizer.e2e.support;

import com.calendarorganizer.course.CourseExporter;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.AppPaths;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import com.calendarorganizer.ui.MainWindow;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.net.URL;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Shared JavaFX toolkit bootstrap and isolated session lifecycle helper for E2E tests.
 * <p>
 * Initializes the JavaFX toolkit at most once per JVM via {@link Platform#startup(Runnable)}
 * with {@link Platform#setImplicitExit(boolean)} set to {@code false}. Never calls
 * {@code Application.launch} or {@code Platform.exit()}.
 */
public final class FxTestHarness {

    public static final long DEFAULT_TIMEOUT_MS = 15_000L;
    private static final long POLL_INTERVAL_MS = 25L;

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);
    private static final Object STARTUP_LOCK = new Object();

    private FxTestHarness() {
    }

    /**
     * Ensures the JavaFX Application Thread is running and {@code implicitExit} is disabled.
     * Safe to invoke multiple times from any thread.
     */
    public static void ensureToolkitStarted() {
        if (TOOLKIT_STARTED.get()) {
            return;
        }
        synchronized (STARTUP_LOCK) {
            if (TOOLKIT_STARTED.get()) {
                return;
            }
            Platform.setImplicitExit(false);
            CountDownLatch latch = new CountDownLatch(1);
            try {
                Platform.startup(() -> {
                    Platform.setImplicitExit(false);
                    latch.countDown();
                });
            } catch (IllegalStateException alreadyRunning) {
                Platform.setImplicitExit(false);
                Platform.runLater(latch::countDown);
            }
            try {
                if (!latch.await(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new AssertionError("Timed out starting JavaFX toolkit");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while starting JavaFX toolkit", ex);
            }
            TOOLKIT_STARTED.set(true);
        }
    }

    public static void runOnFxAndWait(Runnable action) {
        runOnFxAndWait(action, DEFAULT_TIMEOUT_MS);
    }

    public static void runOnFxAndWait(Runnable action, long timeoutMs) {
        if (action == null) {
            return;
        }
        ensureToolkitStarted();
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                action.run();
                future.complete(null);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        awaitFuture(future, timeoutMs, "FX action");
    }

    public static <T> T callOnFxAndWait(Callable<T> callable) {
        return callOnFxAndWait(callable, DEFAULT_TIMEOUT_MS);
    }

    public static <T> T callOnFxAndWait(Callable<T> callable, long timeoutMs) {
        if (callable == null) {
            throw new IllegalArgumentException("callable cannot be null");
        }
        ensureToolkitStarted();
        if (Platform.isFxApplicationThread()) {
            try {
                return callable.call();
            } catch (RuntimeException | Error rethrow) {
                throw rethrow;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                future.complete(callable.call());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return awaitFuture(future, timeoutMs, "FX callable");
    }

    /**
     * Flushes queued JavaFX runnables and layout/CSS pulses across multiple runLater cycles.
     */
    public static void pumpFxEvents() {
        pumpFxEvents(3);
    }

    public static void pumpFxEvents(int cycles) {
        ensureToolkitStarted();
        if (Platform.isFxApplicationThread()) {
            return;
        }
        int count = Math.max(1, cycles);
        for (int i = 0; i < count; i++) {
            runOnFxAndWait(() -> {
                for (Window window : Window.getWindows()) {
                    if (window.isShowing() && window.getScene() != null && window.getScene().getRoot() != null) {
                        window.getScene().getRoot().applyCss();
                        window.getScene().getRoot().layout();
                    }
                }
            });
        }
    }

    /**
     * Polls {@code condition} on the calling thread until true or {@code timeoutMs} elapses.
     */
    public static void waitUntil(BooleanSupplier condition, long timeoutMs, String description) {
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(1L, timeoutMs));
        Throwable lastError = null;
        while (true) {
            try {
                if (condition.getAsBoolean()) {
                    return;
                }
                lastError = null;
            } catch (Throwable t) {
                lastError = t;
            }
            if (System.nanoTime() >= deadlineNanos) {
                String msg = "Timed out after " + timeoutMs + " ms waiting for: " + description;
                if (lastError != null) {
                    throw new AssertionError(msg + " (last error: " + lastError.getMessage() + ")", lastError);
                }
                throw new AssertionError(msg);
            }
            sleepQuietly(POLL_INTERVAL_MS);
        }
    }

    /**
     * Polls {@code conditionOnFx} by executing it on the FX Application Thread until true or timeout.
     */
    public static void waitUntilOnFx(BooleanSupplier conditionOnFx, long timeoutMs, String description) {
        ensureToolkitStarted();
        if (Platform.isFxApplicationThread()) {
            if (!conditionOnFx.getAsBoolean()) {
                throw new AssertionError("Condition false on FX thread (cannot block FX thread): " + description);
            }
            return;
        }
        waitUntil(() -> callOnFxAndWait(conditionOnFx::getAsBoolean, Math.max(2_000L, timeoutMs)), timeoutMs, description);
    }

    /**
     * Opens a blocking modal dialog (such as {@code Dialog.showAndWait()} or {@code Alert.showAndWait()}),
     * detects the newly shown {@link Window}, executes {@code modalHandler} on the FX thread,
     * and waits until the modal closes and {@code fxTrigger} completes without deadlocking.
     */
    public static void openModalAndAct(Runnable fxTrigger, Consumer<Window> modalHandler, long timeoutMs) {
        if (fxTrigger == null) {
            throw new IllegalArgumentException("fxTrigger cannot be null");
        }
        if (modalHandler == null) {
            throw new IllegalArgumentException("modalHandler cannot be null");
        }
        ensureToolkitStarted();
        if (Platform.isFxApplicationThread()) {
            throw new IllegalStateException("openModalAndAct must be called from the test thread, not the FX thread");
        }

        long effectiveTimeout = Math.max(1_000L, timeoutMs);
        Set<Window> existingWindows = callOnFxAndWait(() -> new HashSet<>(Window.getWindows()));

        CompletableFuture<Void> triggerFuture = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                fxTrigger.run();
                triggerFuture.complete(null);
            } catch (Throwable t) {
                triggerFuture.completeExceptionally(t);
            }
        });

        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(effectiveTimeout);
        Window detectedModal = null;
        while (System.nanoTime() < deadlineNanos) {
            if (triggerFuture.isDone()) {
                if (triggerFuture.isCompletedExceptionally()) {
                    awaitFuture(triggerFuture, effectiveTimeout, "modal trigger");
                }
                // Trigger returned without leaving a modal open; check once more for a newly opened window
                detectedModal = findNewShowingModal(existingWindows);
                if (detectedModal == null) {
                    throw new AssertionError("Modal trigger completed without opening a modal window");
                }
                break;
            }
            detectedModal = findNewShowingModal(existingWindows);
            if (detectedModal != null) {
                break;
            }
            sleepQuietly(POLL_INTERVAL_MS);
        }

        if (detectedModal == null) {
            throw new AssertionError("Timed out after " + effectiveTimeout + " ms waiting for modal window to appear");
        }

        final Window modal = detectedModal;
        try {
            runOnFxAndWait(() -> modalHandler.accept(modal), effectiveTimeout);
            awaitFuture(triggerFuture, effectiveTimeout, "modal trigger completion after handler");
            waitUntilOnFx(() -> !modal.isShowing(), effectiveTimeout, "modal window to close");
            pumpFxEvents(2);
        } finally {
            if (callOnFxAndWait(modal::isShowing)) {
                runOnFxAndWait(() -> {
                    if (modal instanceof Stage stage) {
                        stage.close();
                    } else {
                        modal.hide();
                    }
                });
            }
        }
    }

    private static Window findNewShowingModal(Set<Window> existingWindows) {
        return callOnFxAndWait(() -> {
            for (Window w : Window.getWindows()) {
                if (!w.isShowing()) {
                    continue;
                }
                if (!existingWindows.contains(w)) {
                    return w;
                }
            }
            return null;
        });
    }

    private static <T> T awaitFuture(CompletableFuture<T> future, long timeoutMs, String label) {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            throw new AssertionError("Timed out after " + timeoutMs + " ms waiting for " + label, ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting for " + label, ex);
        } catch (java.util.concurrent.ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof AssertionError ae) {
                throw ae;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new RuntimeException("FX execution failed in " + label, cause);
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting", ex);
        }
    }

    /**
     * Launches an isolated {@link AppSession} backed by {@code tempDir} without pre-seeded data.
     */
    public static AppSession launchIsolated(Path tempDir) {
        return launchIsolatedSeeded(tempDir, null);
    }

    /**
     * Launches an isolated {@link AppSession} backed by {@code tempDir}, invoking {@code seeder}
     * after storage/services initialization and before {@link MainWindow} is constructed and shown.
     */
    public static AppSession launchIsolatedSeeded(Path tempDir, Consumer<AppSession> seeder) {
        if (tempDir == null) {
            throw new IllegalArgumentException("tempDir cannot be null");
        }
        ensureToolkitStarted();

        String prevProp = System.getProperty(AppPaths.HOME_PROPERTY);
        boolean hadPrev = prevProp != null;
        System.setProperty(AppPaths.HOME_PROPERTY, tempDir.toAbsolutePath().normalize().toString());

        AppSession session = null;
        try {
            AppPaths paths = new AppPaths(tempDir.toAbsolutePath().normalize());
            DatabaseManager dbManager = new DatabaseManager(paths.getDatabasePath());
            dbManager.initialize();
            CalendarRepository repository = new CalendarRepository(dbManager);
            CalendarService calendarService = new CalendarService(repository);
            CourseManager courseManager = new CourseManager(paths.getCoursesDir());
            CourseExporter courseExporter = new CourseExporter(courseManager);

            session = new AppSession(
                    tempDir.toAbsolutePath().normalize(),
                    prevProp,
                    hadPrev,
                    paths,
                    dbManager,
                    repository,
                    calendarService,
                    courseManager,
                    courseExporter
            );

            if (seeder != null) {
                seeder.accept(session);
            }

            final AppSession created = session;
            runOnFxAndWait(() -> {
                MainWindow root = new MainWindow(calendarService, courseManager, courseExporter);
                Scene scene = new Scene(root, 1240, 780);
                URL cssUrl = MainWindow.class.getResource("/styles.css");
                if (cssUrl != null) {
                    scene.getStylesheets().add(cssUrl.toExternalForm());
                }
                Stage stage = new Stage();
                stage.setTitle("Calendar Organizer");
                stage.setScene(scene);
                stage.setOnCloseRequest(e -> root.shutdown());
                created.attachUi(root, scene, stage);
                stage.show();
                stage.toFront();
            });
            pumpFxEvents(3);
            return session;
        } catch (Throwable t) {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable suppressed) {
                    t.addSuppressed(suppressed);
                }
            } else {
                restoreHomeProperty(prevProp, hadPrev);
            }
            if (t instanceof RuntimeException re) {
                throw re;
            }
            if (t instanceof Error err) {
                throw err;
            }
            throw new RuntimeException("Failed to launch isolated AppSession", t);
        }
    }

    private static void restoreHomeProperty(String prevProp, boolean hadPrev) {
        if (hadPrev) {
            System.setProperty(AppPaths.HOME_PROPERTY, prevProp);
        } else {
            System.clearProperty(AppPaths.HOME_PROPERTY);
        }
    }

    /**
     * Represents an isolated running instance of Calendar Organizer rooted in a temp directory.
     */
    public static final class AppSession implements AutoCloseable {

        private final Path homeDir;
        private final String previousHomeProp;
        private final boolean hadPreviousHomeProp;
        private final AppPaths paths;
        private final DatabaseManager databaseManager;
        private final CalendarRepository repository;
        private final CalendarService calendarService;
        private final CourseManager courseManager;
        private final CourseExporter courseExporter;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private MainWindow mainWindow;
        private Scene scene;
        private Stage stage;

        private AppSession(Path homeDir,
                           String previousHomeProp,
                           boolean hadPreviousHomeProp,
                           AppPaths paths,
                           DatabaseManager databaseManager,
                           CalendarRepository repository,
                           CalendarService calendarService,
                           CourseManager courseManager,
                           CourseExporter courseExporter) {
            this.homeDir = homeDir;
            this.previousHomeProp = previousHomeProp;
            this.hadPreviousHomeProp = hadPreviousHomeProp;
            this.paths = paths;
            this.databaseManager = databaseManager;
            this.repository = repository;
            this.calendarService = calendarService;
            this.courseManager = courseManager;
            this.courseExporter = courseExporter;
        }

        private void attachUi(MainWindow mainWindow, Scene scene, Stage stage) {
            this.mainWindow = mainWindow;
            this.scene = scene;
            this.stage = stage;
        }

        public Path getHomeDir() {
            return homeDir;
        }

        public AppPaths getPaths() {
            return paths;
        }

        public DatabaseManager getDatabaseManager() {
            return databaseManager;
        }

        public CalendarRepository getRepository() {
            return repository;
        }

        public CalendarService getCalendarService() {
            return calendarService;
        }

        public CourseManager getCourseManager() {
            return courseManager;
        }

        public CourseExporter getCourseExporter() {
            return courseExporter;
        }

        public MainWindow getMainWindow() {
            return mainWindow;
        }

        public Scene getScene() {
            return scene;
        }

        public Stage getStage() {
            return stage;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                if (mainWindow != null || stage != null) {
                    runOnFxAndWait(() -> {
                        if (stage != null) {
                            if (stage.isFullScreen()) {
                                stage.setFullScreen(false);
                            }
                            stage.hide();
                            stage.close();
                        }
                        if (mainWindow != null) {
                            mainWindow.shutdown();
                        }
                    });
                    pumpFxEvents(2);
                }
                AppExecutors.shutdown();
                calendarService.shutdown();
                waitForAppBackgroundThreadsStopped(DEFAULT_TIMEOUT_MS);
                pumpFxEvents(1);
                AppExecutors.shutdown();
                calendarService.shutdown();
                waitForAppBackgroundThreadsStopped(DEFAULT_TIMEOUT_MS);
            } finally {
                try {
                    try {
                        AppExecutors.shutdown();
                    } finally {
                        calendarService.shutdown();
                    }
                    waitForAppBackgroundThreadsStopped(5_000L);
                } finally {
                    try {
                        databaseManager.close();
                    } finally {
                        restoreHomeProperty(previousHomeProp, hadPreviousHomeProp);
                    }
                }
            }
        }
    }

    private static void waitForAppBackgroundThreadsStopped(long timeoutMs) {
        waitUntil(() -> {
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (!t.isAlive()) {
                    continue;
                }
                String name = t.getName();
                if (name != null && (name.startsWith("calendar-io-")
                        || name.startsWith("calendar-render-")
                        || name.startsWith("calendar-http-"))) {
                    return false;
                }
            }
            return true;
        }, timeoutMs, "application background threads to stop");
    }
}
