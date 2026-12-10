package com.calendarorganizer.ui;

import com.calendarorganizer.course.CourseExporter;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.fail;

final class FxTestSupport {

    private static final Object START_LOCK = new Object();
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    private FxTestSupport() {
    }

    static void ensureStarted() {
        if (STARTED.get()) {
            return;
        }
        synchronized (START_LOCK) {
            if (STARTED.get()) {
                return;
            }
            CountDownLatch latch = new CountDownLatch(1);
            try {
                Platform.startup(() -> {
                    Platform.setImplicitExit(false);
                    latch.countDown();
                });
                if (!latch.await(15, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out starting JavaFX Platform");
                }
            } catch (IllegalStateException alreadyStarted) {
                CountDownLatch setLatch = new CountDownLatch(1);
                Platform.runLater(() -> {
                    Platform.setImplicitExit(false);
                    setLatch.countDown();
                });
                try {
                    setLatch.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted waiting for JavaFX Platform", ex);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted starting JavaFX Platform", ex);
            }
            STARTED.set(true);
        }
    }

    static void runOnFx(Runnable action) {
        callOnFx(() -> {
            action.run();
            return null;
        });
    }

    static <T> T callOnFx(Callable<T> callable) {
        ensureStarted();
        if (Platform.isFxApplicationThread()) {
            try {
                return callable.call();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(callable.call());
            } catch (Throwable ex) {
                error.set(ex);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for FX thread task");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting for FX thread task", ex);
        }
        Throwable thrown = error.get();
        if (thrown != null) {
            if (thrown instanceof RuntimeException) {
                throw (RuntimeException) thrown;
            }
            if (thrown instanceof Error) {
                throw (Error) thrown;
            }
            throw new RuntimeException(thrown);
        }
        return result.get();
    }

    static boolean waitUntil(BooleanSupplier fxCondition, long timeoutMs) {
        long deadline = System.currentTimeMillis() + Math.max(50L, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            boolean met = callOnFx(fxCondition::getAsBoolean);
            if (met) {
                return true;
            }
            try {
                Thread.sleep(20L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return callOnFx(fxCondition::getAsBoolean);
    }

    static void awaitCondition(String message, BooleanSupplier fxCondition, long timeoutMs) {
        if (!waitUntil(fxCondition, timeoutMs)) {
            fail("Condition timed out after " + timeoutMs + "ms: " + message);
        }
    }

    static void flushFxPulse() {
        runOnFx(() -> {});
        runOnFx(() -> {});
    }

    static void closeStageSafely(Stage stage) {
        if (stage == null) {
            return;
        }
        runOnFx(() -> {
            stage.setFullScreen(false);
            stage.setMaximized(false);
            stage.close();
        });
    }

    static void attachStylesheet(Scene scene) {
        var cssUrl = MainWindow.class.getResource("/styles.css");
        if (cssUrl != null && !scene.getStylesheets().contains(cssUrl.toExternalForm())) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }

    static Path createSamplePdf(Path target, int pageCount) throws IOException {
        List<String> objs = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(3 + i).append(" 0 R");
        }
        int contentId = 3 + pageCount;
        int fontId = contentId + 1;
        objs.add("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n");
        objs.add("2 0 obj << /Type /Pages /Kids [" + kids + "] /Count " + pageCount + " >> endobj\n");
        for (int i = 0; i < pageCount; i++) {
            objs.add((3 + i) + " 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                    + "/Contents " + contentId + " 0 R /Resources << /Font << /F1 " + fontId + " 0 R >> >> >> endobj\n");
        }
        objs.add(contentId + " 0 obj << /Length 49 >> stream\nBT /F1 24 Tf 72 700 Td (FX Toolkit Test) Tj ET\nendstream endobj\n");
        objs.add(fontId + " 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n");

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (String obj : objs) {
            offsets.add(pdf.length());
            pdf.append(obj);
        }
        int xrefPos = pdf.length();
        pdf.append("xref\n0 ").append(objs.size() + 1).append("\n0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer << /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                .append(xrefPos).append("\n%%EOF\n");
        Files.createDirectories(target.getParent());
        Files.writeString(target, pdf.toString(), StandardCharsets.US_ASCII);
        return target;
    }

    static TestEnv createTestEnv(Path tempDir) throws IOException {
        Path dbPath = tempDir.resolve("calendar.db");
        Path coursesDir = tempDir.resolve("courses");
        Files.createDirectories(coursesDir);
        DatabaseManager db = new DatabaseManager(dbPath);
        db.initialize();
        CalendarRepository repo = new CalendarRepository(db);
        CalendarService calendarService = new CalendarService(repo);
        CourseManager courseManager = new CourseManager(coursesDir);
        CourseExporter courseExporter = new CourseExporter(courseManager);
        return new TestEnv(db, repo, calendarService, courseManager, courseExporter);
    }

    static final class TestEnv implements AutoCloseable {
        final DatabaseManager db;
        final CalendarRepository repo;
        final CalendarService calendarService;
        final CourseManager courseManager;
        final CourseExporter courseExporter;

        TestEnv(DatabaseManager db,
                CalendarRepository repo,
                CalendarService calendarService,
                CourseManager courseManager,
                CourseExporter courseExporter) {
            this.db = db;
            this.repo = repo;
            this.calendarService = calendarService;
            this.courseManager = courseManager;
            this.courseExporter = courseExporter;
        }

        @Override
        public void close() {
            calendarService.shutdown();
            repo.close();
        }
    }
}
