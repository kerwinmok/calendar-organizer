package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.service.AppExecutors;
import javafx.animation.Animation;
import javafx.scene.Scene;
import javafx.scene.control.ProgressBar;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LectureRenderPaneFxTest {

    private Stage stage;
    private LectureRenderPane pane;
    private CourseFilePreviewer previewer;

    @AfterEach
    void tearDown() {
        if (pane != null) {
            FxTestSupport.runOnFx(() -> pane.releaseResources());
            pane = null;
        }
        if (previewer != null) {
            previewer.cleanupAllPdfCaches();
            previewer = null;
        }
        FxTestSupport.closeStageSafely(stage);
        stage = null;
        AppExecutors.shutdown();
    }

    @Test
    void progressBarShowsDuringLoadAndHidesDeterminatelyAfterCompletion(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 201");
        Path pdf = FxTestSupport.createSamplePdf(tempDir.resolve("lec1.pdf"), 2);
        manager.importExternalFile(course, CourseSection.LECTURES, pdf);
        manager.createItem(course, CourseSection.NOTES, "summary", "# Summary\nHello");

        CountDownLatch renderEntered = new CountDownLatch(1);
        CountDownLatch releaseRender = new CountDownLatch(1);
        AtomicBoolean sawIndeterminate = new AtomicBoolean(false);

        previewer = new CourseFilePreviewer() {
            @Override
            public WritableImage renderPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
                if (pageIndex == 0) {
                    renderEntered.countDown();
                    try {
                        releaseRender.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                }
                return super.renderPdfPageFxImage(pdfPath, pageIndex, targetWidthPx);
            }
        };

        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            Scene scene = new Scene(pane, 760, 680);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            pane.loadCourseContext(course, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
        });

        assertTrue(renderEntered.await(5, TimeUnit.SECONDS));

        FxTestSupport.runOnFx(() -> {
            ProgressBar bar = pane.getRenderProgressBar();
            if (bar.getProgress() < 0.0) {
                sawIndeterminate.set(true);
            }
            assertTrue(bar.isVisible(), "ProgressBar should be visible while rendering page");
            assertTrue(bar.isManaged(), "ProgressBar should be managed while visible");
            assertTrue(bar.getProgress() >= 0.0 && bar.getProgress() <= 1.0);
        });
        assertFalse(sawIndeterminate.get(), "ProgressBar must never enter INDETERMINATE_PROGRESS");

        releaseRender.countDown();

        FxTestSupport.awaitCondition(
                "ProgressBar hides and resets after build and page render settle",
                () -> !pane.getRenderProgressBar().isVisible()
                        && !pane.getRenderProgressBar().isManaged()
                        && pane.getRenderProgressBar().getProgress() == 0.0
                        && !pane.getEntriesListView().getItems().isEmpty(),
                5000
        );
    }

    @Test
    void emptyCourseHidesAndResetsProgressBar(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course emptyCourse = manager.createCourse("EMPTY 101");
        previewer = new CourseFilePreviewer();

        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            Scene scene = new Scene(pane, 700, 600);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            pane.loadCourseContext(emptyCourse, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
        });

        FxTestSupport.awaitCondition(
                "Empty course resets and hides #renderProgressBar",
                () -> !pane.getRenderProgressBar().isVisible()
                        && !pane.getRenderProgressBar().isManaged()
                        && pane.getRenderProgressBar().getProgress() == 0.0
                        && pane.getEntriesListView().getItems().isEmpty(),
                3000
        );
    }

    @Test
    void cancellingViaLoadSeqDiscardsStaleBuildAndHidesProgressBar(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course slowCourse = manager.createCourse("SLOW 301");
        Course emptyCourse = manager.createCourse("FAST 101");
        Path pdf = FxTestSupport.createSamplePdf(tempDir.resolve("slow.pdf"), 1);
        manager.importExternalFile(slowCourse, CourseSection.LECTURES, pdf);

        CountDownLatch inspectEntered = new CountDownLatch(1);
        CountDownLatch releaseInspect = new CountDownLatch(1);

        previewer = new CourseFilePreviewer() {
            @Override
            public PdfRenderService.PdfMetadata inspectPdf(Path pdfPath) throws IOException {
                inspectEntered.countDown();
                try {
                    releaseInspect.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", ex);
                }
                return super.inspectPdf(pdfPath);
            }
        };

        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            Scene scene = new Scene(pane, 700, 600);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            pane.loadCourseContext(slowCourse, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
        });

        assertTrue(inspectEntered.await(5, TimeUnit.SECONDS));
        FxTestSupport.runOnFx(() -> assertTrue(pane.getRenderProgressBar().isVisible()));

        // Cancel slowCourse by switching to emptyCourse before inspectPdf finishes.
        FxTestSupport.runOnFx(() ->
                pane.loadCourseContext(emptyCourse, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC));

        releaseInspect.countDown();

        FxTestSupport.awaitCondition(
                "Cancelled build never populates stale entries and hides ProgressBar",
                () -> !pane.getRenderProgressBar().isVisible()
                        && pane.getRenderProgressBar().getProgress() == 0.0
                        && pane.getEntriesListView().getItems().isEmpty(),
                4000
        );
    }

    @Test
    void unifiedToolbarEmbeddedModeAndReleaseResources(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("PHYS 200");
        Path pdf = FxTestSupport.createSamplePdf(tempDir.resolve("waves.pdf"), 2);
        CourseItem pdfItem = manager.importExternalFile(course, CourseSection.LECTURES, pdf);
        previewer = new CourseFilePreviewer();

        AtomicBoolean closeFired = new AtomicBoolean(false);
        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            pane.setOnCloseRequested(() -> {
                closeFired.set(true);
                pane.releaseResources();
            });
            Scene scene = new Scene(pane, 760, 660);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();

            assertTrue(pane.getTop() instanceof HBox, "Toolbar should be a unified single-row HBox");
            assertNotNull(scene.lookup("#renderProgressBar"));
            assertNotNull(scene.lookup("#renderPaneCloseBtn"));
            assertEquals("Fit", pane.getZoomFitBtn().getText());

            pane.setEmbeddedMode(true);
            assertFalse(pane.getTitleLabel().isVisible());
            assertFalse(pane.getTitleLabel().isManaged());
            assertFalse(pane.getFullScreenBtn().isVisible());
            assertFalse(pane.getCloseBtn().isVisible());

            pane.setEmbeddedMode(false);
            assertTrue(pane.getTitleLabel().isVisible());
            assertTrue(pane.getFullScreenBtn().isVisible());
            assertTrue(pane.getCloseBtn().isVisible());

            pane.loadCourseContext(course, CourseSection.LECTURES, pdfItem, CourseSortOrder.NAME_ASC);
        });

        FxTestSupport.awaitCondition(
                "PDF pages render and cache populates",
                () -> !pane.getEntriesListView().getItems().isEmpty()
                        && previewer.getPdfRenderService().getPageCache().size() > 0,
                5000
        );

        FxTestSupport.runOnFx(() -> {
            assertEquals(course, pane.getCurrentCourse());
            pane.getCloseBtn().fire();
        });

        assertTrue(closeFired.get());
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            assertNull(pane.getCurrentCourse());
            assertTrue(pane.getEntriesListView().getItems().isEmpty());
            assertNull(pane.getFilePickerBox().getValue());
            assertEquals(0, previewer.getPdfRenderService().getPageCache().size());
            assertEquals(Animation.Status.STOPPED, pane.getResizeDebounceStatus());
            assertEquals(Animation.Status.STOPPED, pane.getPickerSyncDebounceStatus());
            assertEquals(0, pane.getActiveCellsCount());
            assertFalse(pane.getRenderProgressBar().isVisible());
            assertFalse(pane.getRenderProgressBar().isManaged());
            assertEquals(0.0, pane.getRenderProgressBar().getProgress());
        });
    }

    @Test
    void activeCellsRemainsZeroAfterDelayedLayoutPulseOnShowingStage(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("BIO 220");
        Path pdf = FxTestSupport.createSamplePdf(tempDir.resolve("cells.pdf"), 3);
        CourseItem pdfItem = manager.importExternalFile(course, CourseSection.LECTURES, pdf);
        previewer = new CourseFilePreviewer();

        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            Scene scene = new Scene(pane, 760, 660);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            pane.loadCourseContext(course, CourseSection.LECTURES, pdfItem, CourseSortOrder.NAME_ASC);
        });

        FxTestSupport.awaitCondition(
                "Cells populate on showing stage",
                () -> !pane.getEntriesListView().getItems().isEmpty() && pane.getActiveCellsCount() > 0,
                5000
        );

        FxTestSupport.runOnFx(() -> pane.releaseResources());
        Thread.sleep(200);
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> assertEquals(0, pane.getActiveCellsCount(),
                "activeCells must remain 0 after 200ms layout pulse on showing stage"));
    }

    @Test
    void preGenerationReleaseResourcesLeavesZeroCachedPagesOpenDocsAndMetadata(@TempDir Path tempDir) throws Exception {
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CHEM 310");
        Path pdf = FxTestSupport.createSamplePdf(tempDir.resolve("race.pdf"), 2);
        CourseItem pdfItem = manager.importExternalFile(course, CourseSection.LECTURES, pdf);

        CountDownLatch inspectEntered = new CountDownLatch(1);
        CountDownLatch releaseInspect = new CountDownLatch(1);
        CountDownLatch inspectExited = new CountDownLatch(1);

        previewer = new CourseFilePreviewer() {
            @Override
            public PdfRenderService.PdfMetadata inspectPdf(Path pdfPath) throws IOException {
                inspectEntered.countDown();
                try {
                    try {
                        releaseInspect.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                    return super.inspectPdf(pdfPath);
                } finally {
                    inspectExited.countDown();
                }
            }
        };

        FxTestSupport.runOnFx(() -> {
            pane = new LectureRenderPane(manager, previewer);
            Scene scene = new Scene(pane, 760, 660);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            pane.loadCourseContext(course, CourseSection.LECTURES, pdfItem, CourseSortOrder.NAME_ASC);
        });

        assertTrue(inspectEntered.await(5, TimeUnit.SECONDS));
        FxTestSupport.runOnFx(() -> pane.releaseResources());
        releaseInspect.countDown();
        assertTrue(inspectExited.await(5, TimeUnit.SECONDS));
        FxTestSupport.flushFxPulse();

        assertEquals(0, previewer.getPdfRenderService().getPageCache().size());
        assertEquals(0, previewer.getPdfRenderService().getOpenDocsCount());
        assertEquals(0, previewer.getPdfRenderService().getMetadataCacheCount());

        // Now verify the same pre-generation release race inside renderPdfPageFxImage.
        CountDownLatch renderEntered = new CountDownLatch(1);
        CountDownLatch releaseRender = new CountDownLatch(1);
        CountDownLatch renderExited = new CountDownLatch(1);
        CourseFilePreviewer renderPreviewer = new CourseFilePreviewer() {
            @Override
            public WritableImage renderPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
                renderEntered.countDown();
                try {
                    try {
                        releaseRender.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                    return super.renderPdfPageFxImage(pdfPath, pageIndex, targetWidthPx);
                } finally {
                    renderExited.countDown();
                }
            }
        };

        FxTestSupport.runOnFx(() -> {
            pane.releaseResources();
            previewer.cleanupAllPdfCaches();
            previewer = renderPreviewer;
            pane = new LectureRenderPane(manager, previewer);
            stage.getScene().setRoot(pane);
            pane.loadCourseContext(course, CourseSection.LECTURES, pdfItem, CourseSortOrder.NAME_ASC);
        });

        assertTrue(renderEntered.await(5, TimeUnit.SECONDS));
        FxTestSupport.runOnFx(() -> pane.releaseResources());
        releaseRender.countDown();
        assertTrue(renderExited.await(5, TimeUnit.SECONDS));
        FxTestSupport.flushFxPulse();

        assertEquals(0, previewer.getPdfRenderService().getPageCache().size());
        assertEquals(0, previewer.getPdfRenderService().getOpenDocsCount());
        assertEquals(0, previewer.getPdfRenderService().getMetadataCacheCount());
    }
}
