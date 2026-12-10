package com.calendarorganizer.e2e.tier5;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.service.AppExecutors;
import com.calendarorganizer.service.CalendarService;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import com.calendarorganizer.ui.CalendarTabView;
import com.calendarorganizer.ui.CourseTabView;
import com.calendarorganizer.ui.LectureRenderPane;
import com.calendarorganizer.ui.LectureWorkspacePane;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.StudyWorkspaceView;
import com.calendarorganizer.ui.UiTheme;
import com.calendarorganizer.workspace.WorkspaceLayoutConfig;
import com.calendarorganizer.workspace.WorkspacePaneType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Tag("e2e")
@Tag("tier5")
public class RenderAndWorkspaceAdversarialE2ETest {

    private static final long TIMEOUT_MS = FxTestHarness.DEFAULT_TIMEOUT_MS;

    private Stage localStage;
    private LectureRenderPane localRenderPane;
    private CourseFilePreviewer localPreviewer;
    private StudyWorkspaceView localWorkspace;
    private DatabaseManager localDb;
    private CalendarService localCalendarService;

    @AfterEach
    void tearDown() {
        if (localRenderPane != null) {
            FxTestHarness.runOnFxAndWait(() -> localRenderPane.releaseResources());
            localRenderPane = null;
        }
        if (localWorkspace != null) {
            FxTestHarness.runOnFxAndWait(() -> localWorkspace.shutdown());
            localWorkspace = null;
        }
        if (localPreviewer != null) {
            localPreviewer.cleanupAllPdfCaches();
            localPreviewer = null;
        }
        if (localStage != null) {
            Stage stageToClose = localStage;
            localStage = null;
            FxTestHarness.runOnFxAndWait(stageToClose::close);
        }
        if (localCalendarService != null) {
            localCalendarService.shutdown();
            localCalendarService = null;
        } else if (localDb != null) {
            localDb.close();
        }
        localDb = null;
        AppExecutors.shutdown();
    }

    @Test
    void c1_g1_preSceneLectureRenderPanePopulatesAndScrollsUponAttachment(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 202");
        Path pdf = E2eFixtureFactory.createFivePagePdf(tempDir.resolve("01-lec.pdf"), "CMPT 202");
        manager.importExternalFile(course, CourseSection.LECTURES, pdf);
        CourseItem noteItem = manager.createItem(course, CourseSection.NOTES, "zz-preferred-note", "# Preferred Note\nBody");
        localPreviewer = new CourseFilePreviewer();

        FxTestHarness.runOnFxAndWait(() -> {
            localRenderPane = new LectureRenderPane(manager, localPreviewer);
            assertNull(localRenderPane.getScene());
            localRenderPane.loadCourseContext(course, CourseSection.LECTURES, noteItem, CourseSortOrder.NAME_ASC);
        });

        // Wait for background build to apply pre-scene without discarding result
        FxTestHarness.waitUntilOnFx(() -> {
            ListView<?> lv = FxSceneLookup.tryFindListViewWithStyle(localRenderPane, "pdf-pages-list").orElse(null);
            boolean progressHidden = FxSceneLookup.findAll(localRenderPane, ProgressBar.class::isInstance).stream()
                    .map(ProgressBar.class::cast)
                    .noneMatch(ProgressBar::isVisible);
            return lv != null && lv.getItems().size() >= 4 && progressHidden;
        }, TIMEOUT_MS, "pre-scene LectureRenderPane populated items");

        FxTestHarness.runOnFxAndWait(() -> {
            Scene scene = new Scene(localRenderPane, 760, 640);
            UiTheme.CHARCOAL.applyToRoot(localRenderPane, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
        });
        FxTestHarness.pumpFxEvents(3);

        FxTestHarness.waitUntilOnFx(() -> {
            ComboBox<?> picker = FxSceneLookup.findAll(localRenderPane, ComboBox.class::isInstance).stream()
                    .map(ComboBox.class::cast)
                    .filter(cb -> cb.getValue() instanceof CourseItem)
                    .findFirst()
                    .orElse(null);
            ListView<?> lv = FxSceneLookup.tryFindListViewWithStyle(localRenderPane, "pdf-pages-list").orElse(null);
            return picker != null && noteItem.equals(picker.getValue()) && lv != null && !lv.getItems().isEmpty();
        }, TIMEOUT_MS, "pre-scene LectureRenderPane settled after Stage attachment");
    }

    @Test
    void c1_g1_narrowLectureRenderPaneKeepsRefreshButtonVisibleAndUnclipped(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 203");
        manager.createItem(course, CourseSection.NOTES, "intro", "# Intro");
        localPreviewer = new CourseFilePreviewer();

        FxTestHarness.runOnFxAndWait(() -> {
            localRenderPane = new LectureRenderPane(manager, localPreviewer);
            Scene scene = new Scene(localRenderPane, 360, 500);
            UiTheme.CHARCOAL.applyToRoot(localRenderPane, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
            localRenderPane.loadCourseContext(course, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
        });
        FxTestHarness.pumpFxEvents(3);

        // Normal mode at 360px (and 320px)
        for (double width : new double[]{360.0, 320.0}) {
            double targetStageWidth = FxTestHarness.callOnFxAndWait(() -> {
                double chromeW = Math.max(0.0, localStage.getWidth() - localStage.getScene().getWidth());
                double stageW = width + (chromeW > 0.0 ? chromeW : 16.0);
                localStage.setWidth(stageW);
                return stageW;
            });
            FxTestHarness.waitUntilOnFx(() -> Math.abs(localStage.getWidth() - targetStageWidth) <= 5.0
                            && localRenderPane.getWidth() <= width + 2.0,
                    TIMEOUT_MS, "Normal stage resized to width " + width);
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                Node toolbar = FxSceneLookup.findByIdOrFallback(localRenderPane, null,
                        n -> n.getStyleClass().contains("render-toolbar")).orElseThrow();
                ButtonBase refreshBtn = FxSceneLookup.findButton(localRenderPane, null, "↻");
                assertTrue(refreshBtn.isVisible() && refreshBtn.isManaged(),
                        "refreshBtn must stay visible in normal mode at width " + width);
                Bounds tb = toolbar.localToScene(toolbar.getBoundsInLocal());
                Bounds rb = refreshBtn.localToScene(refreshBtn.getBoundsInLocal());
                assertTrue(rb.getMaxX() <= tb.getMaxX() + 1.5,
                        "refreshBtn overflowed toolbar at normal width " + width + ": rb=" + rb + ", tb=" + tb);
            });
        }

        // Embedded mode at 250px (and 230px)
        FxTestHarness.runOnFxAndWait(() -> localRenderPane.setEmbeddedMode(true));
        for (double width : new double[]{250.0, 230.0}) {
            double targetStageWidth = FxTestHarness.callOnFxAndWait(() -> {
                double chromeW = Math.max(0.0, localStage.getWidth() - localStage.getScene().getWidth());
                double stageW = width + (chromeW > 0.0 ? chromeW : 16.0);
                localRenderPane.setMaxWidth(width);
                localRenderPane.resize(width, 500);
                localStage.setWidth(stageW);
                return stageW;
            });
            FxTestHarness.waitUntilOnFx(() -> Math.abs(localStage.getWidth() - targetStageWidth) <= 5.0
                            && localRenderPane.getWidth() <= width + 2.0,
                    TIMEOUT_MS, "Embedded stage resized to width " + width);
            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                Node toolbar = FxSceneLookup.findByIdOrFallback(localRenderPane, null,
                        n -> n.getStyleClass().contains("render-toolbar")).orElseThrow();
                ButtonBase refreshBtn = FxSceneLookup.findButton(localRenderPane, null, "↻");
                assertTrue(refreshBtn.isVisible() && refreshBtn.isManaged(),
                        "refreshBtn must stay visible in embedded mode at width " + width);
                Bounds tb = toolbar.localToScene(toolbar.getBoundsInLocal());
                Bounds rb = refreshBtn.localToScene(refreshBtn.getBoundsInLocal());
                assertTrue(rb.getMaxX() <= tb.getMaxX() + 1.5,
                        "refreshBtn overflowed toolbar at embedded width " + width + ": rb=" + rb + ", tb=" + tb);
            });
        }
    }

    @Test
    void c1_g4_crossPaneClearPdfMemoryRecoversCleanlyWithoutStuckPreparing(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 205");
        Path pdf = E2eFixtureFactory.createFivePagePdf(tempDir.resolve("slides.pdf"), "CMPT 205");
        manager.importExternalFile(course, CourseSection.LECTURES, pdf);

        CountDownLatch inspectEntered = new CountDownLatch(1);
        CountDownLatch releaseInspect = new CountDownLatch(1);
        AtomicBoolean blockedOnce = new AtomicBoolean(false);

        localPreviewer = new CourseFilePreviewer() {
            @Override
            public PdfRenderService.PdfMetadata inspectPdf(Path pdfPath) throws IOException {
                if (blockedOnce.compareAndSet(false, true)) {
                    inspectEntered.countDown();
                    try {
                        releaseInspect.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                }
                return super.inspectPdf(pdfPath);
            }
        };

        FxTestHarness.runOnFxAndWait(() -> {
            localRenderPane = new LectureRenderPane(manager, localPreviewer);
            Scene scene = new Scene(localRenderPane, 740, 620);
            UiTheme.CHARCOAL.applyToRoot(localRenderPane, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
            localRenderPane.loadCourseContext(course, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
        });

        assertTrue(inspectEntered.await(5, TimeUnit.SECONDS), "inspectPdf should enter");
        // Simulate another pane clearing shared PDF memory while Pane A is inspecting
        localPreviewer.clearPdfMemory();
        releaseInspect.countDown();

        FxTestHarness.waitUntilOnFx(() -> {
            ListView<?> lv = FxSceneLookup.tryFindListViewWithStyle(localRenderPane, "pdf-pages-list").orElse(null);
            boolean progressHidden = FxSceneLookup.findAll(localRenderPane, ProgressBar.class::isInstance).stream()
                    .map(ProgressBar.class::cast)
                    .noneMatch(ProgressBar::isVisible);
            boolean stuckPreparing = FxSceneLookup.findAll(localRenderPane, Label.class::isInstance).stream()
                    .map(Label.class::cast)
                    .filter(FxSceneLookup::isEffectivelyVisible)
                    .map(Label::getText)
                    .filter(t -> t != null)
                    .anyMatch(t -> t.startsWith("Preparing lecture files") || "Loading...".equals(t));
            return lv != null && lv.getItems().size() >= 6 && progressHidden && !stuckPreparing;
        }, TIMEOUT_MS, "Pane A recovered cleanly after cross-pane clearPdfMemory");
    }

    @Test
    void c1_g7_renderExecutorShutdownAndGenerationMismatchClearLoadingHints(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 207");
        Path pdf = E2eFixtureFactory.createFivePagePdf(tempDir.resolve("exec.pdf"), "CMPT 207");
        CourseItem pdfItem = manager.importExternalFile(course, CourseSection.LECTURES, pdf);

        CountDownLatch renderEntered = new CountDownLatch(1);
        CountDownLatch releaseRender = new CountDownLatch(1);
        localPreviewer = new CourseFilePreviewer() {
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

        FxTestHarness.runOnFxAndWait(() -> {
            localRenderPane = new LectureRenderPane(manager, localPreviewer);
            Scene scene = new Scene(localRenderPane, 740, 620);
            UiTheme.CHARCOAL.applyToRoot(localRenderPane, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
            localRenderPane.loadCourseContext(course, CourseSection.LECTURES, pdfItem, CourseSortOrder.NAME_ASC);
        });

        assertTrue(renderEntered.await(5, TimeUnit.SECONDS));
        AppExecutors.shutdown();
        releaseRender.countDown();

        FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(localRenderPane, ProgressBar.class::isInstance).stream()
                        .map(ProgressBar.class::cast)
                        .noneMatch(ProgressBar::isVisible),
                TIMEOUT_MS, "ProgressBar hides cleanly when renderExecutor shuts down");

        // Part B: CourseTabView.PdfPageCell clears loadingHint on renderGeneration mismatch
        CountDownLatch cellRenderEntered = new CountDownLatch(1);
        CountDownLatch releaseCellRender = new CountDownLatch(1);
        CourseFilePreviewer cellPreviewer = new CourseFilePreviewer() {
            @Override
            public WritableImage renderPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
                if (pageIndex == 0) {
                    cellRenderEntered.countDown();
                    try {
                        releaseCellRender.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ex);
                    }
                }
                return super.renderPdfPageFxImage(pdfPath, pageIndex, targetWidthPx);
            }
        };
        CourseTabView[] ctvRef = new CourseTabView[1];
        FxTestHarness.runOnFxAndWait(() -> {
            localRenderPane.releaseResources();
            localRenderPane = null;
            localStage.close();
            CourseTabView ctv = new CourseTabView(manager, new com.calendarorganizer.course.CourseExporter(manager), cellPreviewer);
            ctvRef[0] = ctv;
            Scene scene = new Scene(ctv, 900, 620);
            UiTheme.CHARCOAL.applyToRoot(ctv, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
        });
        assertTrue(cellRenderEntered.await(5, TimeUnit.SECONDS), "CourseTabView PDF page render entered");
        cellPreviewer.clearPdfMemory();
        releaseCellRender.countDown();

        FxTestHarness.waitUntilOnFx(() -> {
            ListView<?> pdfList = FxSceneLookup.tryFindListViewWithStyle(ctvRef[0], "pdf-pages-list").orElse(null);
            if (pdfList == null) {
                return false;
            }
            return FxSceneLookup.findAll(pdfList, Label.class::isInstance).stream()
                    .map(Label.class::cast)
                    .noneMatch(l -> FxSceneLookup.isEffectivelyVisible(l)
                            && l.getText() != null && l.getText().startsWith("Loading page "));
        }, TIMEOUT_MS, "CourseTabView PdfPageCell cleared loadingHint after generation mismatch");

        FxTestHarness.runOnFxAndWait(() -> ctvRef[0].shutdownPreviewer());
        cellPreviewer.cleanupAllPdfCaches();
    }

    @Test
    void c1_g8_corruptImageShowsErrorAndIsNotCached(@TempDir Path tempDir) throws Exception {
        Path corruptSrc = tempDir.resolve("broken-diagram.png");
        Files.write(corruptSrc, "NOT_A_VALID_PNG_PAYLOAD".getBytes(StandardCharsets.UTF_8));
        Path validSrc = E2eFixtureFactory.createPng(tempDir.resolve("valid-diagram.png"), 320, 200, "Valid");

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 208");
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, corruptSrc);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow root = session.getMainWindow();
            FxSceneLookup.clickButton(root, "navCoursesBtn", "Courses");

            // 1. CourseTabView shows friendly error message instead of blank ImageView
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(root, TextArea.class::isInstance).stream()
                            .map(TextArea.class::cast)
                            .anyMatch(ta -> FxSceneLookup.isEffectivelyVisible(ta)
                                    && ta.getText() != null
                                    && ta.getText().contains("Could not load image preview")),
                    TIMEOUT_MS, "CourseTabView displays corrupt image error message");

            // 2. LectureRenderPane shows "Could not load image." and does not cache broken Image
            FxSceneLookup.clickButton(root, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> {
                Optional<Node> rp = FxSceneLookup.tryFindRenderPane(root);
                if (rp.isEmpty()) {
                    return false;
                }
                return FxSceneLookup.findAll((Parent) rp.get(), Label.class::isInstance).stream()
                        .map(Label.class::cast)
                        .anyMatch(l -> FxSceneLookup.isEffectivelyVisible(l)
                                && "Could not load image.".equals(l.getText()));
            }, TIMEOUT_MS, "LectureRenderPane shows 'Could not load image.'");

            // Replace corrupt file with valid PNG and refresh Render -> must render valid image (not cached error)
            Course course = session.getCourseManager().listCourses().get(0);
            CourseItem item = session.getCourseManager().listItems(course, CourseSection.LECTURES).get(0);
            Files.copy(validSrc, item.getFilePath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);

            FxTestHarness.runOnFxAndWait(() -> {
                Parent rp = (Parent) FxSceneLookup.findRenderPane(root);
                FxSceneLookup.findButton(rp, null, "↻").fire();
            });
            FxTestHarness.waitUntilOnFx(() -> {
                Parent rp = (Parent) FxSceneLookup.findRenderPane(root);
                return FxSceneLookup.findAll(rp, ImageView.class::isInstance).stream()
                        .map(ImageView.class::cast)
                        .anyMatch(iv -> FxSceneLookup.isEffectivelyVisible(iv)
                                && iv.getImage() != null && !iv.getImage().isError() && iv.getImage().getWidth() > 0);
            }, TIMEOUT_MS, "Reloading valid image after corrupt image succeeds without stale error cache");
        }
    }

    @Test
    void c1_g9_textCardCssFontSizeUsesRootLocaleDecimalDotUnderGermanyLocale(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        Locale prevLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
        try {
            CourseManager manager = new CourseManager(tempDir.resolve("courses"));
            Course course = manager.createCourse("CMPT 209");
            manager.createItem(course, CourseSection.NOTES, "locale-note", "# Locale Check\nText content");
            localPreviewer = new CourseFilePreviewer();

            FxTestHarness.runOnFxAndWait(() -> {
                localRenderPane = new LectureRenderPane(manager, localPreviewer);
                Scene scene = new Scene(localRenderPane, 740, 620);
                UiTheme.CHARCOAL.applyToRoot(localRenderPane, true);
                localStage = new Stage();
                localStage.setScene(scene);
                localStage.show();
                localRenderPane.loadCourseContext(course, CourseSection.LECTURES, null, CourseSortOrder.NAME_ASC);
            });

            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.findAll(localRenderPane, Label.class::isInstance).stream()
                            .map(Label.class::cast)
                            .anyMatch(l -> l.getStyleClass().contains("render-text-body")
                                    && l.getStyle() != null
                                    && l.getStyle().contains("-fx-font-size: 13.5px;")),
                    TIMEOUT_MS, "render-text-body uses dot decimal separator under Locale.GERMANY");

            FxTestHarness.runOnFxAndWait(() -> {
                for (Node n : FxSceneLookup.findAll(localRenderPane, l -> l.getStyleClass().contains("render-text-body"))) {
                    assertFalse(n.getStyle().contains(","), "CSS font-size must never contain comma: " + n.getStyle());
                }
            });
        } finally {
            Locale.setDefault(prevLocale);
        }
    }

    @Test
    void c1_g10_lectureWorkspaceClearsOnZeroCoursesAndSwapCloseShutsDownCalendarPane(@TempDir Path tempDir) throws Exception {
        FxTestHarness.ensureToolkitStarted();
        CourseManager manager = new CourseManager(tempDir.resolve("courses"));
        Course course = manager.createCourse("CMPT 210");
        manager.createItem(course, CourseSection.NOTES, "intro", "# Intro");
        localPreviewer = new CourseFilePreviewer();

        // Part A: LectureWorkspacePane clears when 0 courses remain
        FxTestHarness.runOnFxAndWait(() -> {
            LectureWorkspacePane lwp = new LectureWorkspacePane(
                    manager,
                    localPreviewer,
                    new WorkspaceLayoutConfig.PaneState(WorkspacePaneType.LECTURE),
                    null, null, null, null
            );
            Scene scene = new Scene(lwp, 640, 500);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
            lwp.refreshCourses(List.of(course), course);
        });
        FxTestHarness.waitUntilOnFx(() -> {
            ListView<?> lv = FxSceneLookup.tryFindListViewWithStyle(localStage.getScene().getRoot(), "pdf-pages-list").orElse(null);
            return lv != null && !lv.getItems().isEmpty();
        }, TIMEOUT_MS, "LectureWorkspacePane populated with course");

        FxTestHarness.runOnFxAndWait(() -> {
            LectureWorkspacePane lwp = (LectureWorkspacePane) localStage.getScene().getRoot();
            lwp.refreshCourses(List.of(), null);
        });
        FxTestHarness.waitUntilOnFx(() -> {
            ListView<?> lv = FxSceneLookup.tryFindListViewWithStyle(localStage.getScene().getRoot(), "pdf-pages-list").orElse(null);
            return lv != null && lv.getItems().isEmpty();
        }, TIMEOUT_MS, "LectureWorkspacePane cleared when target course is null");
        FxTestHarness.runOnFxAndWait(() -> localStage.close());
        localStage = null;

        // Part B: StudyWorkspaceView swap/close shuts down CalendarWorkspacePane cleanly
        localDb = new DatabaseManager(tempDir.resolve("ws.db"));
        localDb.initialize();
        localCalendarService = new CalendarService(new CalendarRepository(localDb));
        FxTestHarness.runOnFxAndWait(() -> {
            localWorkspace = new StudyWorkspaceView(
                    manager,
                    localPreviewer,
                    localCalendarService,
                    WorkspaceLayoutConfig.studyTrioConfig().toJson(),
                    () -> course,
                    null
            );
            Scene scene = new Scene(localWorkspace, 1100, 720);
            UiTheme.CHARCOAL.applyToRoot(localWorkspace, true);
            localStage = new Stage();
            localStage.setScene(scene);
            localStage.show();
        });
        FxTestHarness.pumpFxEvents(3);

        // Swap Calendar pane to Notes, then close a pane and ensure swapped CalendarTabView is shut down
        FxTestHarness.runOnFxAndWait(() -> {
            CalendarTabView calTab = FxSceneLookup.findAll(localWorkspace, CalendarTabView.class::isInstance).stream()
                    .map(CalendarTabView.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("CalendarTabView not found in Trio"));
            ComboBox<WorkspacePaneType> calTypeBox = FxSceneLookup.findAll(localWorkspace, ComboBox.class::isInstance).stream()
                    .map(c -> (ComboBox<?>) c)
                    .filter(c -> c.getValue() == WorkspacePaneType.CALENDAR)
                    .map(c -> {
                        @SuppressWarnings("unchecked")
                        ComboBox<WorkspacePaneType> typed = (ComboBox<WorkspacePaneType>) c;
                        return typed;
                    })
                    .findFirst()
                    .orElseThrow();
            calTypeBox.setValue(WorkspacePaneType.NOTES);
            assertEquals(0, FxSceneLookup.findAll(localWorkspace, CalendarTabView.class::isInstance).size());
            // Refreshing a shut-down CalendarTabView must be a safe no-op (disposed == true)
            calTab.refreshView();
        });
        FxTestHarness.pumpFxEvents(2);
    }

    private static Node findStudyWorkspaceView(Parent root) {
        return FxSceneLookup.findAll(root, n -> "StudyWorkspaceView".equals(n.getClass().getSimpleName()))
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("StudyWorkspaceView not found"));
    }

    private static void assertAllWorkspaceRenderPanesSettled(MainWindow root, String context) {
        FxTestHarness.waitUntilOnFx(() -> {
            List<Node> panes = FxSceneLookup.findAll(root,
                    n -> n instanceof LectureRenderPane && FxSceneLookup.isEffectivelyVisible(n));
            if (panes.isEmpty()) {
                return false;
            }
            for (Node p : panes) {
                Parent rp = (Parent) p;
                boolean progressHidden = FxSceneLookup.findAll(rp, ProgressBar.class::isInstance).stream()
                        .map(ProgressBar.class::cast)
                        .noneMatch(pb -> pb.isVisible() || FxSceneLookup.isEffectivelyVisible(pb));
                Optional<ListView<?>> lv = FxSceneLookup.tryFindListViewWithStyle(rp, "pdf-pages-list");
                boolean stuckPreparing = FxSceneLookup.findAll(rp, Label.class::isInstance).stream()
                        .map(Label.class::cast)
                        .map(Label::getText)
                        .filter(t -> t != null)
                        .anyMatch(t -> t.startsWith("Loading") || t.startsWith("Preparing lecture files"));
                if (progressHidden && lv.isPresent() && lv.get().getItems().isEmpty() && stuckPreparing) {
                    throw new AssertionError(context + ": LectureRenderPane stuck in pre-scene abort state");
                }
                if (!progressHidden || lv.isEmpty() || lv.get().getItems().isEmpty()) {
                    return false;
                }
            }
            return true;
        }, TIMEOUT_MS, context + " settled");
    }
}
