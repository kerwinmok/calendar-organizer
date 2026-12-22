package com.calendarorganizer.ui;

import com.calendarorganizer.service.AppExecutors;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StartupAndTransitionsFxTest {

    private FxTestSupport.TestEnv env;
    private MainWindow mainWindow;
    private Stage stage;

    @AfterEach
    void tearDown() {
        FxTestSupport.closeStageSafely(stage);
        if (mainWindow != null) {
            FxTestSupport.runOnFx(() -> mainWindow.shutdown());
        }
        if (env != null) {
            env.close();
        }
        AppExecutors.shutdown();
    }

    private void launch(Path tempDir) throws Exception {
        env = FxTestSupport.createTestEnv(tempDir);
        FxTestSupport.runOnFx(() -> {
            mainWindow = new MainWindow(env.calendarService, env.courseManager, env.courseExporter);
            Scene scene = new Scene(mainWindow, 1240, 780);
            FxTestSupport.attachStylesheet(scene);
            stage = new Stage();
            stage.setScene(scene);
            mainWindow.showWithIntro(stage);
            assertEquals(0.0, stage.getOpacity(), "Window must stay invisible until it has been drawn");
            assertNotNull(find("startupIntro"));
        });
    }

    private Node find(String id) {
        return mainWindow.getScene().lookup("#" + id);
    }

    private void awaitIntroDone() {
        FxTestSupport.awaitCondition("Intro clears", () -> find("startupIntro") == null && stage.getOpacity() == 1.0, 6000);
    }

    @Test
    void introCoversWindowThenClearsCompletely(@TempDir Path tempDir) throws Exception {
        launch(tempDir);
        FxTestSupport.flushFxPulse();
        FxTestSupport.runOnFx(() -> {
            mainWindow.applyCss();
            mainWindow.layout();
            Node intro = find("startupIntro");
            assertNotNull(intro);
            assertEquals(mainWindow.getWidth(), intro.getLayoutBounds().getWidth(), 0.5);
            assertEquals(mainWindow.getHeight(), intro.getLayoutBounds().getHeight(), 0.5);
        });
        awaitIntroDone();
        FxTestSupport.runOnFx(() -> assertEquals(0.0, mainWindow.getWorkspaceSplit().getTranslateY()));
    }

    @Test
    void closingDuringIntroIsSafe(@TempDir Path tempDir) throws Exception {
        launch(tempDir);
        FxTestSupport.runOnFx(() -> {
            mainWindow.shutdown();
            assertNull(find("startupIntro"));
        });
    }

    @Test
    void rapidTabSwitchesLeaveEveryViewAtRest(@TempDir Path tempDir) throws Exception {
        launch(tempDir);
        awaitIntroDone();
        String[] tabs = {"navCoursesBtn", "navTimerBtn", "navCalendarBtn", "navTimerBtn", "navCoursesBtn", "navCalendarBtn"};
        for (String tab : tabs) {
            FxTestSupport.runOnFx(() -> ((Button) find(tab)).fire());
        }
        FxTestSupport.awaitCondition("Views settle", () -> atRest(mainWindow.getCalendarTabView())
                && atRest(mainWindow.getTimerTabView()) && atRest(mainWindow.getCourseTabView()), 3000);
    }

    private static boolean atRest(Node node) {
        return node.getOpacity() == 1.0 && node.getTranslateX() == 0.0;
    }

    @Test
    void settingsIsAnIconAndItsDialogFadesInFully(@TempDir Path tempDir) throws Exception {
        launch(tempDir);
        awaitIntroDone();
        FxTestSupport.runOnFx(() -> {
            Button settings = (Button) find("settingsBtn");
            assertTrue(settings.getText().isEmpty());
            assertInstanceOf(SVGPath.class, settings.getGraphic());
            assertEquals("Settings", settings.getAccessibleText());
            assertEquals("Settings", settings.getTooltip().getText());
            javafx.application.Platform.runLater(settings::fire);
        });
        FxTestSupport.awaitCondition("Settings dialog is fully visible",
                () -> settingsWindow() != null && settingsWindow().getOpacity() == 1.0, 5000);
        FxTestSupport.runOnFx(() -> settingsWindow().hide());
    }

    private static Stage settingsWindow() {
        for (Window window : Window.getWindows()) {
            if (window instanceof Stage candidate && "Settings".equals(candidate.getTitle())) {
                return candidate;
            }
        }
        return null;
    }
}
