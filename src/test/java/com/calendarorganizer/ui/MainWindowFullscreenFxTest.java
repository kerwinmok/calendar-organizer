package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.service.AppExecutors;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainWindowFullscreenFxTest {

    private FxTestSupport.TestEnv env;
    private MainWindow mainWindow;
    private Stage stage;

    @AfterEach
    void tearDown() {
        FxTestSupport.closeStageSafely(stage);
        stage = null;
        if (mainWindow != null) {
            FxTestSupport.runOnFx(() -> mainWindow.shutdown());
            mainWindow = null;
        }
        if (env != null) {
            env.close();
            env = null;
        }
        AppExecutors.shutdown();
    }

    private void showMainWindow(Path tempDir) throws Exception {
        env = FxTestSupport.createTestEnv(tempDir);
        FxTestSupport.runOnFx(() -> {
            mainWindow = new MainWindow(env.calendarService, env.courseManager, env.courseExporter);
            Scene scene = new Scene(mainWindow, 1240, 780);
            scene.setFill(mainWindow.getResolvedBackgroundColor());
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
        });
        FxTestSupport.awaitCondition("Stage showing", () -> stage != null && stage.isShowing(), 3000);
    }

    private void fireKey(KeyCode code) {
        KeyEvent event = new KeyEvent(
                KeyEvent.KEY_PRESSED,
                "",
                "",
                code,
                false,
                false,
                false,
                false
        );
        mainWindow.fireEvent(event);
    }

    @Test
    void appFullScreenF11AndEscapeRestoresMaximizedState(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);

        FxTestSupport.runOnFx(() -> stage.setMaximized(true));
        boolean maximized = FxTestSupport.waitUntil(() -> stage.isMaximized(), 1500);

        FxTestSupport.runOnFx(() -> fireKey(KeyCode.F11));
        FxTestSupport.awaitCondition(
                "Stage enters appFullScreen on F11",
                () -> mainWindow.isAppFullScreen() && stage.isFullScreen(),
                3000
        );

        FxTestSupport.runOnFx(() -> fireKey(KeyCode.ESCAPE));
        FxTestSupport.awaitCondition(
                "Stage exits appFullScreen on ESCAPE",
                () -> !mainWindow.isAppFullScreen() && !stage.isFullScreen(),
                3000
        );

        if (maximized) {
            FxTestSupport.awaitCondition(
                    "Pre-fullscreen maximized state restored",
                    () -> stage.isMaximized(),
                    3000
            );
        }
    }

    @Test
    void closingRenderFromRenderFullScreenPreservesSavedSplitDivider(@TempDir Path tempDir) throws Exception {
        showMainWindow(tempDir);
        Course course = env.courseManager.createCourse("STAT 200");
        env.courseManager.createItem(course, CourseSection.NOTES, "n1", "# Stat Notes");

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#navCoursesBtn")).fire());
        FxTestSupport.awaitCondition(
                "Course selected",
                () -> mainWindow.getCourseTabView() != null
                        && course.equals(mainWindow.getCourseTabView().getSelectedCourse())
                        && mainWindow.getScene().lookup("#renderBtn") != null,
                4000
        );

        FxTestSupport.runOnFx(() -> ((Button) mainWindow.getScene().lookup("#renderBtn")).fire());
        FxTestSupport.awaitCondition(
                "Render split open",
                () -> mainWindow.isRenderPaneOpen() && mainWindow.getWorkspaceSplit().getDividers().size() == 1,
                4000
        );

        FxTestSupport.runOnFx(() -> mainWindow.getWorkspaceSplit().setDividerPositions(0.37));
        FxTestSupport.flushFxPulse();

        FxTestSupport.runOnFx(() -> fireKey(KeyCode.F11));
        FxTestSupport.awaitCondition(
                "Entered renderFullScreen on F11",
                () -> mainWindow.isRenderFullScreen() && stage.isFullScreen(),
                3000
        );

        FxTestSupport.runOnFx(() -> {
            assertNull(mainWindow.getTop(), "topBar should be hidden in renderFullScreen");
            assertEquals(1, mainWindow.getWorkspaceSplit().getItems().size());
            assertEquals(0.37, mainWindow.getSavedSplitDivider(), 0.05);

            Button paneCloseBtn = (Button) mainWindow.getScene().lookup("#renderPaneCloseBtn");
            assertNotNull(paneCloseBtn);
            paneCloseBtn.fire();
        });

        FxTestSupport.awaitCondition(
                "Closing Render from renderFullScreen exits fullscreen and restores shell",
                () -> !mainWindow.isRenderPaneOpen()
                        && !mainWindow.isRenderFullScreen()
                        && !stage.isFullScreen()
                        && mainWindow.getTop() != null
                        && mainWindow.getWorkspaceSplit().getItems().size() == 1,
                3000
        );

        FxTestSupport.runOnFx(() -> {
            assertNull(mainWindow.getLectureRenderPane());
            assertEquals(0.37, mainWindow.getSavedSplitDivider(), 0.05,
                    "savedSplitDivider must not be clobbered when closing Render from fullscreen");
            assertFalse(mainWindow.getScene().lookup("#closeRenderBtn").isVisible());

            // Reopen Render and confirm preserved divider ratio is applied.
            ((Button) mainWindow.getScene().lookup("#renderBtn")).fire();
        });
        FxTestSupport.awaitCondition(
                "Reopened Render restores preserved split divider",
                () -> mainWindow.isRenderPaneOpen()
                        && mainWindow.getWorkspaceSplit().getDividers().size() == 1
                        && Math.abs(mainWindow.getWorkspaceSplit().getDividers().get(0).getPosition() - 0.37) < 0.05,
                4000
        );
    }
}
