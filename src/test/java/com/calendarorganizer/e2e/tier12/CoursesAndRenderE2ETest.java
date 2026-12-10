package com.calendarorganizer.e2e.tier12;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseFilePreviewer;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.course.CourseSortOrder;
import com.calendarorganizer.course.LectureRenderModel;
import com.calendarorganizer.course.PdfPageCache;
import com.calendarorganizer.course.PdfRenderService;
import com.calendarorganizer.e2e.support.E2eFixtureFactory;
import com.calendarorganizer.e2e.support.FxSceneLookup;
import com.calendarorganizer.e2e.support.FxTestHarness;
import com.calendarorganizer.e2e.support.ProbeHelpers;
import com.calendarorganizer.ui.CourseTabView;
import com.calendarorganizer.ui.LectureRenderPane;
import com.calendarorganizer.ui.MainWindow;
import com.calendarorganizer.ui.UiTheme;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 (Category-Partition) and Tier 2 (Boundary/Corner Case) opaque-box E2E tests
 * for EF4 (Courses View, Notes & Multi-Format Preview), EF5 (Non-Prerendering & Minimal Background Processes),
 * and EF6 (Render Lifecycle, Smooth Loading Bar & Explicit Unrender Cleanup).
 */
@Tag("e2e")
@Tag("tier12")
public class CoursesAndRenderE2ETest {

    private static final long TIMEOUT_MS = 15_000L;

    // =========================================================================
    // EF4: Courses View, Notes & Multi-Format Preview (5 Tier 1 + 5 Tier 2 = 10)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef4")
    void ef4_tier1_createNewCourseDisplaysInRailAndCreatesDirectories(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ New Course").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null).setText("CS 310 Algorithms");
                        FxSceneLookup.findButton(root, null, "OK", "Save", "Create").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> findCourseListView(mainWindow).getItems().stream()
                    .anyMatch(c -> c.getDisplayName().contains("CS 310 Algorithms")),
                    TIMEOUT_MS, "new course listed in rail");

            List<Course> courses = session.getCourseManager().listCourses();
            assertEquals(1, courses.size());
            assertEquals("CS 310 Algorithms", courses.get(0).getDisplayName());
            assertTrue(Files.isDirectory(courses.get(0).getDirectory().resolve(CourseSection.LECTURES.getFolderName())));
            assertTrue(Files.isDirectory(courses.get(0).getDirectory().resolve(CourseSection.NOTES.getFolderName())));
            assertTrue(Files.isDirectory(courses.get(0).getDirectory().resolve(CourseSection.COURSEWORK.getFolderName())));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef4")
    void ef4_tier1_createMarkdownNoteEditAndSavePersistsToDisk(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("CMPT 201");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !findCourseListView(mainWindow).getItems().isEmpty(),
                    TIMEOUT_MS, "course selected");

            FxSceneLookup.clickButton(mainWindow, null, "Notes");

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "+ New Note").fire(),
                    modal -> {
                        Parent root = modal.getScene().getRoot();
                        FxSceneLookup.findTextField(root, null).setText("lecture-summary");
                        FxSceneLookup.findButton(root, null, "OK", "Save", "Create").fire();
                    },
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> {
                TextArea editor = findMarkdownEditor(mainWindow);
                return editor != null && !editor.isDisabled() && editor.getText().contains("lecture summary");
            }, TIMEOUT_MS, "new markdown note opened in editor");

            String updatedMarkdown = "# Graph Traversal\n\n- BFS\n- DFS\n";
            FxTestHarness.runOnFxAndWait(() -> {
                TextArea editor = findMarkdownEditor(mainWindow);
                editor.setText(updatedMarkdown);
                assertTrue(FxSceneLookup.tryFindLabelWithText(mainWindow, "Unsaved").isPresent(),
                        "Editing note should show Unsaved indicator");
                FxSceneLookup.findButton(mainWindow, null, "Save").fire();
            });

            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindLabelWithText(mainWindow, "Unsaved").isEmpty(),
                    TIMEOUT_MS, "Unsaved indicator cleared after Save");

            Course course = session.getCourseManager().listCourses().get(0);
            List<CourseItem> notes = session.getCourseManager().listItems(course, CourseSection.NOTES);
            assertEquals(1, notes.size());
            assertEquals(updatedMarkdown, Files.readString(notes.get(0).getFilePath()));
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef4")
    void ef4_tier1_switchingLecturesNotesCourseworkSegmentsUpdatesItemList(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "CMPT 201");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);

            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().endsWith(".pdf")),
                    TIMEOUT_MS, "Lectures segment items loaded");

            FxSceneLookup.clickButton(mainWindow, null, "Notes");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().equals("exam-review.md")),
                    TIMEOUT_MS, "Notes segment items loaded");

            FxSceneLookup.clickButton(mainWindow, null, "Coursework");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().equals("syllabus.docx")),
                    TIMEOUT_MS, "Coursework segment items loaded");

            FxSceneLookup.clickButton(mainWindow, null, "Lectures");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().endsWith(".pptx")),
                    TIMEOUT_MS, "Lectures segment restored");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef4")
    void ef4_tier1_previewPdfPptxDocxPngTxtSettlesOnContentWithoutLoadingFlash(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.SeededCourseAssets assets = E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "CMPT 225");
                s.getCourseManager().createItem(assets.getCourse(), CourseSection.NOTES,
                        "zzz-second-note", "# Second Note\n\nRed-Black trees\n");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);

            // 1. PDF preview in Lectures (capped to first 3 pages with Render All banner)
            selectItemByName(mainWindow, "lecture-01-trees.pdf");
            FxTestHarness.waitUntilOnFx(() -> {
                ListView<?> pdfList = FxSceneLookup.tryFindListViewWithStyle(mainWindow, "pdf-pages-list").orElse(null);
                Node banner = mainWindow.lookup("#previewLimitBanner");
                return pdfList != null && FxSceneLookup.isEffectivelyVisible(pdfList)
                        && pdfList.getItems().size() == CourseTabView.MAX_PREVIEW_PAGES
                        && banner != null && FxSceneLookup.isEffectivelyVisible(banner);
            }, TIMEOUT_MS, "3-page PDF preview rendered with limit banner");

            // 2. PPTX preview in Lectures
            selectItemByName(mainWindow, "slides-02-heaps.pptx");
            FxTestHarness.waitUntilOnFx(() -> {
                TextArea preview = findPreviewTextArea(mainWindow);
                return preview != null && FxSceneLookup.isEffectivelyVisible(preview)
                        && preview.getText().contains("Binary Heap Invariants")
                        && !preview.getText().contains("Loading...");
            }, TIMEOUT_MS, "PPTX slide preview rendered without Loading...");

            // 3. PNG preview in Lectures
            selectItemByName(mainWindow, "avl-diagram.png");
            FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findAll(mainWindow,
                    n -> n instanceof ImageView iv && FxSceneLookup.isEffectivelyVisible(iv)
                            && iv.getImage() != null && iv.getImage().getWidth() > 0).isEmpty(),
                    TIMEOUT_MS, "PNG image preview rendered");

            // 4. Markdown note in Notes — verify no "Loading..." flash when clicking an unselected note
            FxSceneLookup.clickButton(mainWindow, null, "Notes");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().equals("zzz-second-note.md")), TIMEOUT_MS, "Notes list loaded");
            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CourseItem> items = findItemListView(mainWindow);
                items.getItems().stream().filter(i -> i.getFileName().equals("zzz-second-note.md")).findFirst()
                        .ifPresent(item -> items.getSelectionModel().select(item));
                TextArea editor = findMarkdownEditor(mainWindow);
                assertFalse(editor.getText().startsWith("Loading"),
                        "Markdown click must not flash 'Loading...' text");
            });
            FxTestHarness.waitUntilOnFx(() -> findMarkdownEditor(mainWindow).getText().contains("Red-Black trees"),
                    TIMEOUT_MS, "Markdown content settled");

            // 5. DOCX & TXT in Coursework
            FxSceneLookup.clickButton(mainWindow, null, "Coursework");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().equals("syllabus.docx")), TIMEOUT_MS, "Coursework loaded");

            selectItemByName(mainWindow, "syllabus.docx");
            FxTestHarness.waitUntilOnFx(() -> {
                TextArea preview = findPreviewTextArea(mainWindow);
                return preview != null && preview.getText().contains("Course Syllabus")
                        && !preview.getText().contains("Loading...");
            }, TIMEOUT_MS, "DOCX text preview rendered");

            selectItemByName(mainWindow, "reading-list.txt");
            FxTestHarness.waitUntilOnFx(() -> {
                TextArea preview = findPreviewTextArea(mainWindow);
                return preview != null && preview.getText().contains("Chapter 1: Asymptotics")
                        && !preview.getText().contains("Loading...");
            }, TIMEOUT_MS, "TXT preview rendered");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef4")
    void ef4_tier1_deleteCourseRemovesFromListAndDisk(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("Keep Course");
                s.getCourseManager().createCourse("Temp Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> findCourseListView(mainWindow).getItems().size() == 2,
                    TIMEOUT_MS, "2 courses loaded");

            FxTestHarness.runOnFxAndWait(() -> {
                ListView<Course> list = findCourseListView(mainWindow);
                list.getItems().stream().filter(c -> c.getDisplayName().equals("Temp Course")).findFirst()
                        .ifPresent(c -> list.getSelectionModel().select(c));
            });

            FxTestHarness.openModalAndAct(
                    () -> FxSceneLookup.findButton(mainWindow, null, "Delete Course").fire(),
                    modal -> FxSceneLookup.findButton(modal.getScene().getRoot(), null, "OK", "Delete", "Yes").fire(),
                    TIMEOUT_MS
            );

            FxTestHarness.waitUntilOnFx(() -> {
                ListView<Course> list = findCourseListView(mainWindow);
                return list.getItems().size() == 1 && list.getItems().get(0).getDisplayName().equals("Keep Course");
            }, TIMEOUT_MS, "Temp Course deleted from UI");

            List<Course> remaining = session.getCourseManager().listCourses();
            assertEquals(1, remaining.size());
            assertEquals("Keep Course", remaining.get(0).getDisplayName());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef4")
    void ef4_tier2_unsupportedBinaryFileShowsFallbackMetadataPreview(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "CMPT 300");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxSceneLookup.clickButton(mainWindow, null, "Coursework");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                    .anyMatch(i -> i.getFileName().equals("dataset.bin")), TIMEOUT_MS, "Coursework items loaded");

            selectItemByName(mainWindow, "dataset.bin");

            FxTestHarness.waitUntilOnFx(() -> {
                TextArea preview = findPreviewTextArea(mainWindow);
                return preview != null && FxSceneLookup.isEffectivelyVisible(preview)
                        && preview.getText().contains("No built-in preview");
            }, TIMEOUT_MS, "unsupported binary fallback message shown");

            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(FxSceneLookup.findButton(mainWindow, null, "Save").isDisabled());
                assertFalse(FxSceneLookup.findButton(mainWindow, null, "Open File").isDisabled());
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef4")
    void ef4_tier2_emptyCourseStateShowsEmptyItemsAndDisablesFileButtons(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("Empty Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !findCourseListView(mainWindow).getItems().isEmpty(),
                    TIMEOUT_MS, "Empty Course selected");

            FxTestHarness.pumpFxEvents(2);
            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(findItemListView(mainWindow).getItems().isEmpty());
                assertTrue(findMarkdownEditor(mainWindow).isDisabled());
                assertTrue(FxSceneLookup.findButton(mainWindow, null, "Save").isDisabled());
                assertTrue(FxSceneLookup.findButton(mainWindow, null, "Open File").isDisabled());
                assertTrue(FxSceneLookup.findButton(mainWindow, null, "Delete").isDisabled());
                assertFalse(FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").isDisabled());
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef4")
    void ef4_tier2_blankNoteTitleAutoNumbersMarkdownFilesWithoutCollision(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("Auto Number Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !findCourseListView(mainWindow).getItems().isEmpty(),
                    TIMEOUT_MS, "course loaded");

            for (int i = 0; i < 2; i++) {
                FxTestHarness.openModalAndAct(
                        () -> FxSceneLookup.findButton(mainWindow, null, "+ New Note").fire(),
                        modal -> {
                            Parent root = modal.getScene().getRoot();
                            FxSceneLookup.findTextField(root, null).setText("   ");
                            FxSceneLookup.findButton(root, null, "OK", "Save", "Create").fire();
                        },
                        TIMEOUT_MS
                );
            }

            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().size() == 2,
                    TIMEOUT_MS, "2 auto-numbered notes created");

            Course course = session.getCourseManager().listCourses().get(0);
            List<CourseItem> items = session.getCourseManager().listItems(course, CourseSection.LECTURES);
            assertEquals(2, items.size());
            assertEquals("lecture-01.md", items.get(0).getFileName());
            assertEquals("lecture-02.md", items.get(1).getFileName());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef4")
    @SuppressWarnings("unchecked")
    void ef4_tier2_sortOrderChangesReorderItemsInList(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("Sorting Course");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "alpha", "# Alpha");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "zeta", "# Zeta");
                s.getCourseManager().createItem(c, CourseSection.NOTES, "beta", "# Beta");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxSceneLookup.clickButton(mainWindow, null, "Notes");
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().size() == 3,
                    TIMEOUT_MS, "3 notes loaded");

            FxTestHarness.runOnFxAndWait(() -> {
                List<CourseItem> items = findItemListView(mainWindow).getItems();
                assertEquals("alpha.md", items.get(0).getFileName());
                assertEquals("zeta.md", items.get(2).getFileName());

                ComboBox<CourseSortOrder> sortBox = (ComboBox<CourseSortOrder>) FxSceneLookup.findAll(mainWindow,
                        n -> n instanceof ComboBox<?> cb && !cb.getItems().isEmpty()
                                && cb.getItems().get(0) instanceof CourseSortOrder).get(0);
                sortBox.setValue(CourseSortOrder.NAME_DESC);
                sortBox.fireEvent(new javafx.event.ActionEvent());
            });

            FxTestHarness.waitUntilOnFx(() -> {
                List<CourseItem> items = findItemListView(mainWindow).getItems();
                return items.size() == 3 && "zeta.md".equals(items.get(0).getFileName())
                        && "alpha.md".equals(items.get(2).getFileName());
            }, TIMEOUT_MS, "items reordered to NAME_DESC");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef4")
    void ef4_tier2_courseSearchFilterWithZeroMatchesClearsSelectionGracefully(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("CMPT 201");
                s.getCourseManager().createCourse("MATH 150");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> findCourseListView(mainWindow).getItems().size() == 2,
                    TIMEOUT_MS, "2 courses loaded");

            FxTestHarness.runOnFxAndWait(() -> {
                TextField filterField = FxSceneLookup.findTextField(mainWindow, null, "Filter courses");
                filterField.setText("ZZZ_NO_MATCH");
            });

            FxTestHarness.waitUntilOnFx(() -> findCourseListView(mainWindow).getItems().isEmpty()
                            && FxSceneLookup.findButton(mainWindow, null, "Delete Course").isDisabled(),
                    TIMEOUT_MS, "zero matches cleared course list and disabled Delete Course");

            FxTestHarness.runOnFxAndWait(() ->
                    FxSceneLookup.findTextField(mainWindow, null, "Filter courses").setText(""));

            FxTestHarness.waitUntilOnFx(() -> findCourseListView(mainWindow).getItems().size() == 2,
                    TIMEOUT_MS, "clearing filter restored both courses");
        }
    }

    // =========================================================================
    // EF5: Non-Prerendering & Minimal Background Processes (10 tests)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef5")
    void ef5_tier1_openingCoursesWithTwentyPagePdfDoesNotPrerenderUnviewedPages(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path sourcePdf = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("big-lecture.pdf"), "CMPT 401");

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 401");
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, sourcePdf);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);

            FxTestHarness.waitUntilOnFx(() -> {
                ListView<?> pdfList = FxSceneLookup.tryFindListViewWithStyle(mainWindow, "pdf-pages-list").orElse(null);
                Node banner = mainWindow.lookup("#previewLimitBanner");
                return pdfList != null && FxSceneLookup.isEffectivelyVisible(pdfList)
                        && pdfList.getItems().size() == CourseTabView.MAX_PREVIEW_PAGES
                        && banner != null && FxSceneLookup.isEffectivelyVisible(banner);
            }, TIMEOUT_MS, "3-page capped PDF slots loaded");

            CourseTabView courseTab = findCourseTab(mainWindow);
            CourseFilePreviewer previewer = courseTab.getPreviewer();
            PdfPageCache cache = previewer.getPdfRenderService().getPageCache();
            Path coursePdfPath = courseTab.getSelectedItem().getFilePath();

            // Wait briefly for visible page 0 to render
            FxTestHarness.waitUntil(() -> cache.size() >= 1, TIMEOUT_MS, "page 1 rendered on demand");
            Thread.sleep(250L);

            assertTrue(cache.size() <= 6,
                    "Expected only visible pages cached (<=6), but cache had " + cache.size());
            for (int pageIdx = 12; pageIdx < 20; pageIdx++) {
                assertNull(previewer.getCachedPdfPageFxImage(coursePdfPath, pageIdx, 700),
                        "Unviewed page " + pageIdx + " must NOT be pre-rendered");
            }

            // Clicking Render All opens the full 20-page document in LectureRenderPane
            FxSceneLookup.clickButton(mainWindow, "previewRenderAllBtn", "Render All");
            waitForRenderSettled(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(mainWindow)
                            .filter(Parent.class::isInstance)
                            .map(Parent.class::cast)
                            .map(rp -> !FxSceneLookup.findAll(rp,
                                    n -> n instanceof ListView<?> lv && lv.getItems().size() >= 20).isEmpty())
                            .orElse(false),
                    TIMEOUT_MS, "Render All opened 20-page document in LectureRenderPane");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef5")
    void ef5_tier1_openingRenderOnTwentyPagePdfDoesNotSpeculativelyRenderAllPages(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path pdf20 = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("01-twenty.pdf"), "Twenty");
        Path pdf5 = E2eFixtureFactory.createFivePagePdf(staging.resolve("02-five.pdf"), "Five");

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("CMPT 402");
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdf20);
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdf5);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "01-twenty.pdf");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            CourseTabView courseTab = findCourseTab(mainWindow);
            CourseFilePreviewer previewer = courseTab.getPreviewer();
            PdfPageCache cache = previewer.getPdfRenderService().getPageCache();
            List<CourseItem> items = session.getCourseManager().listItems(
                    courseTab.getSelectedCourse(), CourseSection.LECTURES);
            Path twentyPath = items.get(0).getFilePath();
            Path fivePath = items.get(1).getFilePath();

            FxTestHarness.waitUntil(() -> cache.size() >= 1, TIMEOUT_MS, "visible Render page rendered");
            Thread.sleep(250L);

            assertTrue(cache.size() <= 6,
                    "Render must not speculatively cache all 25 pages; cache size=" + cache.size());
            for (int pageIdx = 12; pageIdx < 20; pageIdx++) {
                assertNull(previewer.getCachedPdfPageFxImage(twentyPath, pageIdx, 700),
                        "Trailing page " + pageIdx + " must not be pre-rendered");
            }
            for (int pageIdx = 0; pageIdx < 5; pageIdx++) {
                assertNull(previewer.getCachedPdfPageFxImage(fivePath, pageIdx, 700),
                        "Deferred second PDF page " + pageIdx + " must not be pre-rendered");
            }
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef5")
    void ef5_tier1_idleMainWindowMaintainsMinimalBackgroundThreads(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir,
                s -> s.getCalendarService().saveTheme(UiTheme.CHARCOAL.getId()))) {
            FxTestHarness.pumpFxEvents(4);

            FxTestHarness.waitUntil(() -> ProbeHelpers.countAppThreads() <= 6,
                    TIMEOUT_MS, "idle app background threads stay minimal");

            List<String> threadNames = ProbeHelpers.listAppThreadNames();
            assertFalse(threadNames.contains("windows-theme-watcher"),
                    "windows-theme-watcher must not run when theme is CHARCOAL, threads=" + threadNames);
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef5")
    void ef5_tier1_shutdownCleanlyTerminatesBackgroundThreads(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir,
                s -> s.getCalendarService().saveTheme(UiTheme.SYSTEM.getId()))) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            session.close();

            FxTestHarness.waitUntil(() -> ProbeHelpers.listAppThreadNames().stream()
                            .noneMatch(name -> name.equals("windows-theme-watcher")
                                    || name.startsWith("calendar-io-")
                                    || name.startsWith("calendar-render-")),
                    TIMEOUT_MS, "app background threads terminated after shutdown");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef5")
    void ef5_tier1_lazyCourseTabAndWorkspaceConstructionOnStartup(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolated(tempDir)) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(3);

            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(FxSceneLookup.findAll(mainWindow, CourseTabView.class::isInstance).isEmpty(),
                        "CourseTabView must be constructed lazily when Courses tab is clicked");
                assertTrue(FxSceneLookup.findAll(mainWindow,
                                n -> "StudyWorkspaceView".equals(n.getClass().getSimpleName())).isEmpty(),
                        "StudyWorkspaceView must be constructed lazily when Workspace tab is clicked");
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef5")
    void ef5_tier2_multipleLargePdfsAndPptxStayWithinBoundedPdfCache(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path pdfA = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("01-lec.pdf"), "Lec 1");
        Path pdfB = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("02-lec.pdf"), "Lec 2");
        Path pdfC = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("03-lec.pdf"), "Lec 3");
        Path pptx = E2eFixtureFactory.createPptx(staging.resolve("04-deck.pptx"),
                List.of("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8", "S9", "S10"), null, true);

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("Heavy Course");
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdfA);
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdfB);
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdfC);
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pptx);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "01-lec.pdf");
            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            PdfPageCache cache = findCourseTab(mainWindow).getPreviewer().getPdfRenderService().getPageCache();
            FxTestHarness.waitUntil(() -> cache.size() >= 1, TIMEOUT_MS, "first page cached");
            Thread.sleep(250L);

            assertTrue(cache.currentBytes() <= PdfPageCache.DEFAULT_MAX_BYTES,
                    "PdfPageCache exceeded max bytes: " + cache.currentBytes());
            assertTrue(cache.size() <= 8,
                    "60 PDF pages + 10 slides must not be eagerly cached; size=" + cache.size());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef5")
    void ef5_tier2_rapidItemSelectionDoesNotSpikeBackgroundThreads(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Rapid Clicks");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().size() >= 3,
                    TIMEOUT_MS, "Lectures items loaded");

            FxTestHarness.runOnFxAndWait(() -> {
                ListView<CourseItem> list = findItemListView(mainWindow);
                for (int i = 0; i < list.getItems().size(); i++) {
                    list.getSelectionModel().select(i);
                }
            });

            FxTestHarness.pumpFxEvents(4);
            int appThreads = ProbeHelpers.countAppThreads();
            assertTrue(appThreads <= 8,
                    "Rapid item selection should not spike background threads, found=" + appThreads
                            + " names=" + ProbeHelpers.listAppThreadNames());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef5")
    void ef5_tier2_nonSystemThemeStopsThemeWatcherThread(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir,
                s -> s.getCalendarService().saveTheme(UiTheme.SYSTEM.getId()))) {
            MainWindow mainWindow = session.getMainWindow();
            FxTestHarness.pumpFxEvents(2);

            FxTestHarness.runOnFxAndWait(() -> mainWindow.applyTheme(UiTheme.PAPER));
            FxTestHarness.waitUntil(() -> !ProbeHelpers.listAppThreadNames().contains("windows-theme-watcher"),
                    TIMEOUT_MS, "windows-theme-watcher stopped after switching off SYSTEM theme");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef5")
    void ef5_tier2_pdfPageCacheEvictsOldestEntriesAtByteCapacityAndGenerationGuardsClear(@TempDir Path tempDir) {
        PdfPageCache smallCache = new PdfPageCache(1024L);
        WritableImage img = new WritableImage(16, 16);
        Path fakePdf = tempDir.resolve("doc.pdf");

        PdfPageCache.PageCacheKey k1 = new PdfPageCache.PageCacheKey(fakePdf, 100L, 0, 512);
        PdfPageCache.PageCacheKey k2 = new PdfPageCache.PageCacheKey(fakePdf, 100L, 1, 512);
        PdfPageCache.PageCacheKey k3 = new PdfPageCache.PageCacheKey(fakePdf, 100L, 2, 512);

        smallCache.put(k1, img, 400L);
        smallCache.put(k2, img, 400L);
        smallCache.put(k3, img, 400L);

        assertTrue(smallCache.currentBytes() <= 1024L);
        assertNull(smallCache.get(k1), "Oldest entry must be evicted when exceeding byte budget");
        assertNotNull(smallCache.get(k2));
        assertNotNull(smallCache.get(k3));

        try (PdfRenderService renderService = new PdfRenderService(smallCache)) {
            long genBefore = renderService.getRenderGeneration();
            renderService.invalidateAndClearAsync().join();
            assertTrue(renderService.getRenderGeneration() > genBefore);
            assertEquals(0, smallCache.size());
            assertEquals(0L, smallCache.currentBytes());
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef5")
    void ef5_tier2_closingRenderDuringActivePdfLoadCancelsStaleWrites(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path pdf20 = E2eFixtureFactory.createTwentyPagePdf(staging.resolve("cancel-test.pdf"), "Cancel Test");

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("Cancel Course");
                s.getCourseManager().importExternalFile(c, CourseSection.LECTURES, pdf20);
                s.getCourseManager().createItem(c, CourseSection.NOTES, "notes", "# Notes");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxSceneLookup.clickButton(mainWindow, null, "Notes");
            selectItemByName(mainWindow, "notes.md");

            // Open Render (loads 20-page PDF in ALL_IN_COURSE) and immediately close it in the same FX burst
            FxTestHarness.runOnFxAndWait(() -> {
                FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").fire();
                FxSceneLookup.findButton(mainWindow, "closeRenderBtn", "Close Render", "✕ Close").fire();
            });

            FxTestHarness.pumpFxEvents(4);
            Thread.sleep(250L);

            FxTestHarness.runOnFxAndWait(() -> assertTrue(FxSceneLookup.tryFindRenderPane(mainWindow)
                            .map(n -> !FxSceneLookup.isEffectivelyVisible(n)).orElse(true),
                    "Render pane must remain closed after immediate close"));

            PdfPageCache cache = findCourseTab(mainWindow).getPreviewer().getPdfRenderService().getPageCache();
            assertEquals(0, cache.size(), "Cancelled render must not leave stale pages in PdfPageCache");
        }
    }

    // =========================================================================
    // EF6: Render Lifecycle, Smooth Loading Bar & Explicit Unrender Cleanup (10)
    // =========================================================================

    @Test
    @Tag("tier1")
    @Tag("ef6")
    void ef6_tier1_clickRenderOpensPaneDrivesProgressBarAndSettles(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Render Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").isDisabled(),
                    TIMEOUT_MS, "Render button enabled");

            FxTestHarness.runOnFxAndWait(() -> {
                ButtonBase renderBtn = FxSceneLookup.findButton(mainWindow, "renderBtn", "Render");
                assertTrue(FxSceneLookup.isEffectivelyVisible(renderBtn), "Render button must be visible");
                assertFalse(renderBtn.isDisabled(), "Render button must be enabled");
                renderBtn.fire();
                ProgressBar bar = FxSceneLookup.findRenderProgressBar(mainWindow);
                assertNotNull(bar, "Render pane must expose loading ProgressBar");
                assertTrue(FxSceneLookup.isEffectivelyVisible(bar),
                        "Clicking Render must immediately show loading ProgressBar (#renderProgressBar)");
                assertTrue(bar.getProgress() >= 0.0 && bar.getProgress() <= 1.0,
                        "Render ProgressBar must start determinate in [0.0, 1.0], got: " + bar.getProgress());
            });

            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(mainWindow)
                            .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                    TIMEOUT_MS, "Render pane visible");

            waitForRenderSettled(mainWindow);

            FxTestHarness.runOnFxAndWait(() -> {
                ProgressBar bar = FxSceneLookup.findRenderProgressBar(mainWindow);
                assertTrue(!FxSceneLookup.isEffectivelyVisible(bar) || bar.getProgress() >= 0.99,
                        "ProgressBar must settle cleanly when Render load finishes");
                Parent renderPane = (Parent) FxSceneLookup.findRenderPane(mainWindow);
                ListView<?> entries = FxSceneLookup.tryFindListViewWithStyle(renderPane, "pdf-pages-list")
                        .orElseThrow(() -> new AssertionError("Render entries list (.pdf-pages-list) not found"));
                assertFalse(entries.getItems().isEmpty(), "Render entries list must be populated");
                assertFalse(findRenderFilePicker(renderPane).getItems().isEmpty(),
                        "Render file picker must be populated");
                assertTrue(hasVisibleLabelMatching(renderPane, t -> t.matches("\\d+\\s*\u00b7\\s*\\d+u")),
                        "Render summary label must show '<N> · <M>u'");
            });
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef6")
    @SuppressWarnings("unchecked")
    void ef6_tier1_switchingRenderScopeUpdatesDisplayedItems(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Scope Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "lecture-01-trees.pdf");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            int allCount = FxTestHarness.callOnFxAndWait(() -> findRenderFilePicker(renderPane).getItems().size());
            assertTrue(allCount >= 8, "ALL_IN_COURSE should include files across all 3 sections");

            // Switch to CURRENT_SECTION (Lectures has 3 files)
            FxTestHarness.runOnFxAndWait(() -> {
                ComboBox<LectureRenderModel.Scope> scopeBox = findRenderScopeBox(renderPane);
                scopeBox.setValue(LectureRenderModel.Scope.CURRENT_SECTION);
                scopeBox.fireEvent(new javafx.event.ActionEvent());
            });
            FxTestHarness.waitUntilOnFx(() -> findRenderFilePicker(renderPane).getItems().size() == 3,
                    TIMEOUT_MS, "CURRENT_SECTION shows 3 Lectures items");

            // Switch to SELECTED_FILE (1 file)
            FxTestHarness.runOnFxAndWait(() -> {
                ComboBox<LectureRenderModel.Scope> scopeBox = findRenderScopeBox(renderPane);
                scopeBox.setValue(LectureRenderModel.Scope.SELECTED_FILE);
                scopeBox.fireEvent(new javafx.event.ActionEvent());
            });
            FxTestHarness.waitUntilOnFx(() -> findRenderFilePicker(renderPane).getItems().size() == 1,
                    TIMEOUT_MS, "SELECTED_FILE shows 1 selected item");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef6")
    void ef6_tier1_filePickerNextPrevNavigatesBetweenCourseFiles(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Picker Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "avl-diagram.png");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            CourseItem first = FxTestHarness.callOnFxAndWait(() -> findRenderFilePicker(renderPane).getValue());
            assertNotNull(first);

            FxSceneLookup.clickButton(renderPane, null, ">");
            FxTestHarness.waitUntilOnFx(() -> {
                CourseItem current = findRenderFilePicker(renderPane).getValue();
                return current != null && !current.equals(first);
            }, TIMEOUT_MS, "next file selected via > button");

            FxSceneLookup.clickButton(renderPane, null, "<");
            FxTestHarness.waitUntilOnFx(() -> first.equals(findRenderFilePicker(renderPane).getValue()),
                    TIMEOUT_MS, "previous file restored via < button");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef6")
    void ef6_tier1_renderZoomInOutAndFitUpdatesReadout(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Zoom Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "lecture-01-trees.pdf");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            ButtonBase zoomFitBtn = FxTestHarness.callOnFxAndWait(() -> findZoomReadoutButton(renderPane));
            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(FxSceneLookup.isEffectivelyVisible(zoomFitBtn),
                        "Zoom readout/fit button must be visible");
                assertEquals("Fit", zoomFitBtn.getText() == null ? "" : zoomFitBtn.getText().trim(),
                        "Zoom readout must start at 'Fit'");
            });

            FxSceneLookup.clickButton(renderPane, null, "+");
            FxTestHarness.waitUntilOnFx(() -> {
                String text = zoomFitBtn.getText();
                return text != null && text.trim().matches("\\d+%");
            }, TIMEOUT_MS, "zoom readout changed to percentage after first +");
            int firstZoomPct = FxTestHarness.callOnFxAndWait(() -> parsePercent(zoomFitBtn.getText()));
            assertTrue(firstZoomPct >= 50,
                    "Expected valid zoom percentage (>=50%) after first +, got: " + firstZoomPct + "%");

            FxSceneLookup.clickButton(renderPane, null, "+");
            FxTestHarness.waitUntilOnFx(() -> {
                String text = zoomFitBtn.getText();
                return text != null && text.trim().matches("\\d+%") && parsePercent(text) > firstZoomPct;
            }, TIMEOUT_MS, "zoom percentage increased after second +");
            int zoomedInPct = FxTestHarness.callOnFxAndWait(() -> parsePercent(zoomFitBtn.getText()));
            assertTrue(zoomedInPct > 100,
                    "Expected zoom percentage > 100% after zooming in twice, got: " + zoomedInPct + "%");

            FxSceneLookup.clickButton(renderPane, null, "-");
            FxTestHarness.waitUntilOnFx(() -> {
                String text = zoomFitBtn.getText();
                return text != null && text.trim().matches("\\d+%") && parsePercent(text) < zoomedInPct;
            }, TIMEOUT_MS, "zoom percentage decreased after -");

            FxSceneLookup.clickButton(zoomFitBtn);
            FxTestHarness.waitUntilOnFx(() -> {
                String text = zoomFitBtn.getText();
                return text != null && "Fit".equals(text.trim());
            }, TIMEOUT_MS, "zoom readout returned to Fit");
        }
    }

    @Test
    @Tag("tier1")
    @Tag("ef6")
    void ef6_tier1_explicitCloseRenderClosesPaneAndClearsPdfCache(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Unrender Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "lecture-01-trees.pdf");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            PdfRenderService pdfService = findCourseTab(mainWindow).getPreviewer().getPdfRenderService();
            PdfPageCache cache = pdfService.getPageCache();
            FxTestHarness.waitUntil(() -> cache.size() >= 1 && cache.currentBytes() > 0L,
                    TIMEOUT_MS, "Render populated PdfPageCache");

            long genBeforeClose = pdfService.getRenderGeneration();
            FxSceneLookup.clickButton(mainWindow, "closeRenderBtn", "Close Render", "✕ Close");

            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(mainWindow)
                            .map(n -> !FxSceneLookup.isEffectivelyVisible(n)).orElse(true)
                            && FxSceneLookup.tryFindButton(mainWindow, "renderBtn", "Render")
                                    .filter(b -> FxSceneLookup.isEffectivelyVisible(b)
                                            && "Render".equalsIgnoreCase(
                                                    b.getText() == null ? "" : b.getText().trim()))
                                    .isPresent(),
                    TIMEOUT_MS, "Render pane closed and Render button reset");

            assertEquals(0, cache.size(), "Close Render must empty PdfPageCache");
            assertEquals(0L, cache.currentBytes(), "Close Render must release PdfPageCache byte accounting");
            assertTrue(pdfService.getRenderGeneration() > genBeforeClose, "Close Render must advance renderGeneration");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef6")
    void ef6_tier2_renderEmptyCourseShowsCleanPlaceholderWithoutError(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                s.getCourseManager().createCourse("Empty Render Course");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !findCourseListView(mainWindow).getItems().isEmpty(),
                    TIMEOUT_MS, "empty course selected");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            FxTestHarness.waitUntilOnFx(() -> {
                Node rp = FxSceneLookup.tryFindRenderPane(mainWindow).orElse(null);
                return rp instanceof Parent p && FxSceneLookup.isEffectivelyVisible(p)
                        && FxSceneLookup.tryFindLabelWithText(p, "0 files").isPresent();
            }, TIMEOUT_MS, "empty course Render settled on 0 files");

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            FxTestHarness.runOnFxAndWait(() -> {
                assertTrue(FxSceneLookup.findButton(renderPane, null, "<").isDisabled());
                assertTrue(FxSceneLookup.findButton(renderPane, null, ">").isDisabled());
                assertTrue(findRenderFilePicker(renderPane).isDisabled());
            });

            FxSceneLookup.clickButton(renderPane, "closeRenderBtn", "✕ Close", "Close Render");
            FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(mainWindow)
                            .map(n -> !FxSceneLookup.isEffectivelyVisible(n)).orElse(true),
                    TIMEOUT_MS, "empty Render pane closed cleanly");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef6")
    void ef6_tier2_renderUnsupportedFileShowsFallbackCardWithoutCrash(@TempDir Path tempDir) throws Exception {
        Path staging = tempDir.resolve("staging");
        Path binFile = E2eFixtureFactory.createUnsupportedBinary(staging.resolve("raw-blob.bin"), 256);

        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("Binary Only");
                s.getCourseManager().importExternalFile(c, CourseSection.COURSEWORK, binFile);
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxSceneLookup.clickButton(mainWindow, null, "Coursework");
            selectItemByName(mainWindow, "raw-blob.bin");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            FxTestHarness.waitUntilOnFx(() ->
                            FxSceneLookup.tryFindButton(renderPane, null, "Open Externally").isPresent(),
                    TIMEOUT_MS, "unsupported file entry shows Open Externally button");
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef6")
    void ef6_tier2_rapidRenderCloseRenderCycleMaintainsConsistentState(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Rapid Render");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").isDisabled(),
                    TIMEOUT_MS, "Render button ready");

            FxTestHarness.runOnFxAndWait(() -> {
                FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").fire();
                FxSceneLookup.findButton(mainWindow, "closeRenderBtn", "Close Render", "✕ Close").fire();
                FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").fire();
                FxSceneLookup.findButton(mainWindow, "closeRenderBtn", "Close Render", "✕ Close").fire();
                FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").fire();
            });

            waitForRenderSettled(mainWindow);
            FxTestHarness.runOnFxAndWait(() -> {
                List<Node> panes = FxSceneLookup.findAll(mainWindow, LectureRenderPane.class::isInstance);
                assertEquals(1, panes.size(), "Must never attach duplicate LectureRenderPane instances");
                assertTrue(FxSceneLookup.isEffectivelyVisible(panes.get(0)));
                ButtonBase closeBtn = FxSceneLookup.tryFindButton(
                                mainWindow, "closeRenderBtn", "Close Render", "✕ Close")
                        .orElseThrow(() -> new AssertionError("Close Render button must exist while Render is open"));
                assertTrue(FxSceneLookup.isEffectivelyVisible(closeBtn),
                        "Close Render button must be visible while Render is open");
                assertTrue(closeBtn.getText() != null
                                && closeBtn.getText().toLowerCase(Locale.ROOT).contains("close"),
                        "Close Render button text must contain 'close', was: " + closeBtn.getText());
            });
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef6")
    void ef6_tier2_repeatedOpenCloseRenderCyclesKeepHeapAndCacheBounded(@TempDir Path tempDir) {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                E2eFixtureFactory.seedCourseWithMultiFormatAssets(
                        s.getCourseManager(), s.getHomeDir().resolve("seed-tmp"), "Memory Cycle");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            selectItemByName(mainWindow, "lecture-01-trees.pdf");
            PdfPageCache cache = findCourseTab(mainWindow).getPreviewer().getPdfRenderService().getPageCache();

            long baselineHeap = 0L;
            for (int cycle = 0; cycle < 5; cycle++) {
                FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
                waitForRenderSettled(mainWindow);
                FxTestHarness.waitUntil(() -> cache.size() >= 1, TIMEOUT_MS, "PDF rendered in cycle");

                FxSceneLookup.clickButton(mainWindow, "closeRenderBtn", "Close Render", "✕ Close");
                FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindRenderPane(mainWindow)
                                .map(n -> !FxSceneLookup.isEffectivelyVisible(n)).orElse(true),
                        TIMEOUT_MS, "Render closed in cycle");
                assertEquals(0, cache.size(), "Cache must clear after every Close Render cycle");

                if (cycle == 0) {
                    baselineHeap = ProbeHelpers.usedHeapBytesAfterGc();
                }
            }

            long finalHeap = ProbeHelpers.usedHeapBytesAfterGc();
            assertTrue(finalHeap - baselineHeap < 64L * 1024L * 1024L,
                    "Heap growth across 5 Render open/close cycles exceeded 64MB: delta="
                            + (finalHeap - baselineHeap));
        }
    }

    @Test
    @Tag("tier2")
    @Tag("ef6")
    void ef6_tier2_refreshButtonReloadsNewlyAddedCourseFiles(@TempDir Path tempDir) throws Exception {
        try (FxTestHarness.AppSession session = FxTestHarness.launchIsolatedSeeded(tempDir, s -> {
            try {
                Course c = s.getCourseManager().createCourse("Refresh Course");
                s.getCourseManager().createItem(c, CourseSection.LECTURES, "initial-note", "# Initial");
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        })) {
            MainWindow mainWindow = session.getMainWindow();
            switchToCourses(mainWindow);
            FxTestHarness.waitUntilOnFx(() -> !FxSceneLookup.findButton(mainWindow, "renderBtn", "Render").isDisabled(),
                    TIMEOUT_MS, "Render button ready");

            FxSceneLookup.clickButton(mainWindow, "renderBtn", "Render");
            waitForRenderSettled(mainWindow);

            Parent renderPane = (Parent) FxTestHarness.callOnFxAndWait(() -> FxSceneLookup.findRenderPane(mainWindow));
            assertEquals(1, FxTestHarness.callOnFxAndWait(() -> findRenderFilePicker(renderPane).getItems().size()));

            Course course = session.getCourseManager().listCourses().get(0);
            session.getCourseManager().createItem(course, CourseSection.LECTURES, "added-later", "# Added Later");

            FxSceneLookup.clickButton(renderPane, null, "↻");
            FxTestHarness.waitUntilOnFx(() -> findRenderFilePicker(renderPane).getItems().size() == 2
                            && findRenderFilePicker(renderPane).getItems().stream()
                            .anyMatch(i -> "added-later.md".equals(i.getFileName())),
                    TIMEOUT_MS, "refresh button loaded newly added file");
        }
    }

    // =========================================================================
    // Opaque-box Helpers (zero reflection)
    // =========================================================================

    private static void switchToCourses(MainWindow mainWindow) {
        FxSceneLookup.clickButton(mainWindow, "navCoursesBtn", "Courses");
        FxTestHarness.waitUntilOnFx(() -> FxSceneLookup.tryFindCoursesRail(mainWindow)
                        .map(FxSceneLookup::isEffectivelyVisible).orElse(false),
                TIMEOUT_MS, "Courses view active");
    }

    private static CourseTabView findCourseTab(MainWindow mainWindow) {
        return FxTestHarness.callOnFxAndWait(() ->
                FxSceneLookup.findAll(mainWindow, CourseTabView.class::isInstance)
                        .stream().map(CourseTabView.class::cast).findFirst()
                        .orElseThrow(() -> new AssertionError("CourseTabView not found")));
    }

    @SuppressWarnings("unchecked")
    private static ListView<Course> findCourseListView(MainWindow mainWindow) {
        Parent rail = (Parent) FxSceneLookup.findCoursesRail(mainWindow);
        return (ListView<Course>) FxSceneLookup.findAll(rail, ListView.class::isInstance).get(0);
    }

    @SuppressWarnings("unchecked")
    private static ListView<CourseItem> findItemListView(MainWindow mainWindow) {
        Parent filesPane = (Parent) FxSceneLookup.findAll(mainWindow,
                n -> n.getStyleClass().contains("lc-inset-pane")).get(0);
        return (ListView<CourseItem>) FxSceneLookup.findAll(filesPane, ListView.class::isInstance).get(0);
    }

    private static void selectItemByName(MainWindow mainWindow, String fileName) {
        FxTestHarness.waitUntilOnFx(() -> findItemListView(mainWindow).getItems().stream()
                .anyMatch(i -> fileName.equals(i.getFileName())), TIMEOUT_MS, "item present: " + fileName);
        FxTestHarness.runOnFxAndWait(() -> {
            ListView<CourseItem> list = findItemListView(mainWindow);
            list.getItems().stream().filter(i -> fileName.equals(i.getFileName())).findFirst()
                    .ifPresent(i -> list.getSelectionModel().select(i));
        });
    }

    private static TextArea findMarkdownEditor(MainWindow mainWindow) {
        Parent canvas = (Parent) FxSceneLookup.findAll(mainWindow,
                n -> n.getStyleClass().contains("lc-canvas-pane")).get(0);
        for (Node n : FxSceneLookup.findAll(canvas, TextArea.class::isInstance)) {
            TextArea ta = (TextArea) n;
            if (ta.isEditable()) {
                return ta;
            }
        }
        return null;
    }

    private static TextArea findPreviewTextArea(MainWindow mainWindow) {
        Parent canvas = (Parent) FxSceneLookup.findAll(mainWindow,
                n -> n.getStyleClass().contains("lc-canvas-pane")).get(0);
        for (Node n : FxSceneLookup.findAll(canvas, TextArea.class::isInstance)) {
            TextArea ta = (TextArea) n;
            if (!ta.isEditable()) {
                return ta;
            }
        }
        return null;
    }

    private static void waitForRenderSettled(MainWindow mainWindow) {
        FxTestHarness.waitUntilOnFx(() -> {
            Node rp = FxSceneLookup.tryFindRenderPane(mainWindow).orElse(null);
            if (!(rp instanceof Parent p) || !FxSceneLookup.isEffectivelyVisible(p)) {
                return false;
            }
            ProgressBar bar = FxSceneLookup.tryFindRenderProgressBar(p).orElse(null);
            if (bar == null) {
                return false;
            }
            boolean barSettled = !FxSceneLookup.isEffectivelyVisible(bar) || bar.getProgress() >= 0.99;
            if (!barSettled) {
                return false;
            }
            if (hasVisibleLabelMatching(p, text -> text.toLowerCase(Locale.ROOT).startsWith("loading"))) {
                return false;
            }
            ListView<?> entries = FxSceneLookup.tryFindListViewWithStyle(p, "pdf-pages-list").orElse(null);
            if (entries == null) {
                return false;
            }
            if (!entries.getItems().isEmpty()) {
                ComboBox<CourseItem> picker = findRenderFilePicker(p);
                return !picker.getItems().isEmpty()
                        && hasVisibleLabelMatching(p, text -> text.matches("\\d+\\s*\u00b7\\s*\\d+u"));
            }
            boolean emptyPlaceholderSettled =
                    FxSceneLookup.tryFindLabelWithText(p, "No lecture files")
                            .filter(FxSceneLookup::isEffectivelyVisible).isPresent()
                            || FxSceneLookup.tryFindLabelWithText(p, "Select a course")
                            .filter(FxSceneLookup::isEffectivelyVisible).isPresent();
            return emptyPlaceholderSettled
                    && FxSceneLookup.tryFindLabelWithText(p, "0 files")
                    .filter(FxSceneLookup::isEffectivelyVisible).isPresent();
        }, TIMEOUT_MS, "Render pane load settled");
    }

    private static boolean hasVisibleLabelMatching(Parent root, Predicate<String> textPredicate) {
        for (Node n : FxSceneLookup.findAll(root, Label.class::isInstance)) {
            Label lbl = (Label) n;
            if (FxSceneLookup.isEffectivelyVisible(lbl) && lbl.getText() != null
                    && textPredicate.test(lbl.getText().trim())) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<LectureRenderModel.Scope> findRenderScopeBox(Parent renderPane) {
        return (ComboBox<LectureRenderModel.Scope>) FxSceneLookup.findAll(renderPane,
                n -> n instanceof ComboBox<?> cb && !cb.getItems().isEmpty()
                        && cb.getItems().get(0) instanceof LectureRenderModel.Scope).get(0);
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<CourseItem> findRenderFilePicker(Parent renderPane) {
        return (ComboBox<CourseItem>) FxSceneLookup.findAll(renderPane,
                n -> n instanceof ComboBox<?> cb && (cb.getItems().isEmpty()
                        || cb.getItems().get(0) instanceof CourseItem)).get(0);
    }

    private static ButtonBase findZoomReadoutButton(Parent renderPane) {
        for (Node groupNode : FxSceneLookup.findAll(renderPane,
                n -> n instanceof Parent p && p.getStyleClass().contains("lc-segment-group"))) {
            Parent group = (Parent) groupNode;
            List<ButtonBase> buttons = FxSceneLookup.findAll(group, ButtonBase.class::isInstance)
                    .stream()
                    .map(ButtonBase.class::cast)
                    .toList();
            boolean hasZoomOut = buttons.stream()
                    .anyMatch(b -> "-".equals(b.getText() == null ? "" : b.getText().trim()));
            boolean hasZoomIn = buttons.stream()
                    .anyMatch(b -> "+".equals(b.getText() == null ? "" : b.getText().trim()));
            if (!hasZoomOut || !hasZoomIn) {
                continue;
            }
            for (ButtonBase btn : buttons) {
                String text = btn.getText() == null ? "" : btn.getText().trim();
                if ("-".equals(text) || "+".equals(text)) {
                    continue;
                }
                String tooltipText = btn.getTooltip() != null && btn.getTooltip().getText() != null
                        ? btn.getTooltip().getText().trim()
                        : "";
                if ("Reset zoom to Fit width".equals(tooltipText)
                        || "Fit".equals(text)
                        || text.matches("\\d+%")) {
                    return btn;
                }
            }
        }
        throw new AssertionError("Could not find unified zoom readout/fit button in .lc-segment-group");
    }

    private static int parsePercent(String text) {
        String digits = text.replace("%", "").trim();
        return Integer.parseInt(digits);
    }
}
