package com.calendarorganizer.ui;

import javafx.application.Platform;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiThemeTest {

    @Test
    void resolvesSystemThemeAndDefaultsToSystem() {
        assertTrue(UiTheme.SYSTEM.isSystem());
        assertFalse(UiTheme.CHARCOAL.isSystem());
        assertFalse(UiTheme.PAPER.isDark());
        assertTrue(UiTheme.CHARCOAL.isDark());
        assertTrue(UiTheme.MIDNIGHT.isDark());

        assertEquals(UiTheme.CHARCOAL, UiTheme.SYSTEM.resolve(true));
        assertEquals(UiTheme.PAPER, UiTheme.SYSTEM.resolve(false));
        assertEquals(UiTheme.MIDNIGHT, UiTheme.MIDNIGHT.resolve(false));
        assertEquals(UiTheme.PAPER, UiTheme.PAPER.resolve(true));

        assertTrue(UiTheme.SYSTEM.isEffectiveDark(true));
        assertFalse(UiTheme.SYSTEM.isEffectiveDark(false));
        assertFalse(UiTheme.PAPER.isEffectiveDark(true));

        assertEquals(UiTheme.SYSTEM, UiTheme.fromId(null));
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId("unknown-theme"));
        assertEquals(UiTheme.SYSTEM, UiTheme.fromId("system"));
        assertEquals(UiTheme.PAPER, UiTheme.fromId("paper"));
        assertEquals(UiTheme.MIDNIGHT, UiTheme.fromId("midnight"));

        assertEquals(0x002d2d2d, WindowsTitleBar.rgbToColorRef(0x2d, 0x2d, 0x2d));
        assertEquals(0x00dd6501, WindowsTitleBar.rgbToColorRef(0x01, 0x65, 0xdd));
        assertEquals(0x00fafafa, WindowsTitleBar.rgbToColorRef(0xfa, 0xfa, 0xfa));
    }

    @Test
    void applyToRootSwapsThemeClassesAndAttachesStylesheet() {
        FxTestSupport.runOnFx(() -> {
            StackPane root = new StackPane();
            UiTheme.SYSTEM.applyToRoot(root, false);
            assertTrue(root.getStyleClass().contains("theme-paper"));
            assertFalse(root.getStyleClass().contains("theme-charcoal"));
            assertTrue(root.getStylesheets().stream().anyMatch(s -> s.endsWith("/styles.css")));

            UiTheme.applyToRoot(root, UiTheme.MIDNIGHT);
            assertTrue(root.getStyleClass().contains("theme-midnight"));
            assertFalse(root.getStyleClass().contains("theme-paper"));

            UiTheme.SYSTEM.applyToRoot(root, true);
            assertTrue(root.getStyleClass().contains("theme-charcoal"));
            assertFalse(root.getStyleClass().contains("theme-midnight"));
        });
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void detectsAndWatchesLiveRegistryThemeChanges() throws Exception {
        WindowsThemeDetector.isSystemDarkMode();

        String subkey = "Software\\CalendarOrganizerTestThemeWatch_" + UUID.randomUUID();
        String regPath = "HKCU\\" + subkey;
        runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                "/t", "REG_DWORD", "/d", "0", "/f");

        BlockingQueue<Boolean> events = new LinkedBlockingQueue<>();
        try (WindowsThemeDetector detector = new WindowsThemeDetector(
                subkey,
                WindowsThemeDetector.DEFAULT_VALUE_NAME,
                events::add
        )) {
            assertTrue(detector.isDarkMode());
            detector.start();

            runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                    "/t", "REG_DWORD", "/d", "1", "/f");
            Boolean lightUpdate = events.poll(3, TimeUnit.SECONDS);
            assertNotNull(lightUpdate);
            assertFalse(lightUpdate);
            assertFalse(detector.isDarkMode());

            runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                    "/t", "REG_DWORD", "/d", "0", "/f");
            Boolean darkUpdate = events.poll(3, TimeUnit.SECONDS);
            assertNotNull(darkUpdate);
            assertTrue(darkUpdate);
            assertTrue(detector.isDarkMode());
        } finally {
            runRegIgnoreError("delete", regPath, "/f");
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void watcherDoesNotStartUntilStartedAndCanStopAndRestart() throws Exception {
        String subkey = "Software\\CalendarOrganizerTestThemeStop_" + UUID.randomUUID();
        String regPath = "HKCU\\" + subkey;
        runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                "/t", "REG_DWORD", "/d", "0", "/f");

        BlockingQueue<Boolean> events = new LinkedBlockingQueue<>();
        try (WindowsThemeDetector detector = new WindowsThemeDetector(
                subkey,
                WindowsThemeDetector.DEFAULT_VALUE_NAME,
                events::add
        )) {
            assertTrue(detector.isDarkMode());
            assertFalse(detector.isRunning());

            detector.start();
            assertTrue(detector.isRunning());

            detector.stop();
            assertFalse(detector.isRunning());

            runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                    "/t", "REG_DWORD", "/d", "1", "/f");
            Thread.sleep(150);
            assertTrue(events.isEmpty());

            assertFalse(detector.refreshDarkMode());
            assertFalse(detector.isDarkMode());
            assertFalse(detector.isRunning());

            detector.start();
            assertTrue(detector.isRunning());

            runReg("add", regPath, "/v", WindowsThemeDetector.DEFAULT_VALUE_NAME,
                    "/t", "REG_DWORD", "/d", "0", "/f");
            Boolean restartedUpdate = events.poll(3, TimeUnit.SECONDS);
            assertNotNull(restartedUpdate);
            assertTrue(restartedUpdate);
            assertTrue(detector.isDarkMode());

            detector.close();
            assertFalse(detector.isRunning());
        } finally {
            runRegIgnoreError("delete", regPath, "/f");
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void styleDialogAppliesNativeDarkModeAttributeOnWindows() {
        for (UiTheme theme : new UiTheme[]{UiTheme.CHARCOAL, UiTheme.PAPER}) {
            String title = "TitleBarProbe-" + theme.getId() + "-" + UUID.randomUUID();
            AtomicReference<Integer> attrRef = new AtomicReference<>();
            FxTestSupport.runOnFx(() -> {
                Dialog<Void> dialog = new Dialog<>();
                dialog.setTitle(title);
                dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                WindowsTitleBar.styleDialog(dialog, theme);
                var styleShown = dialog.getOnShown();
                dialog.setOnShown(ev -> {
                    if (styleShown != null) {
                        styleShown.handle(ev);
                    }
                    Platform.runLater(() -> Platform.runLater(() -> {
                        attrRef.set(WindowsTitleBar.readDarkModeAttribute(title));
                        dialog.close();
                    }));
                });
                dialog.showAndWait();
            });
            Integer actual = attrRef.get();
            assertNotNull(actual, "DwmGetWindowAttribute returned null for " + title);
            assertEquals(theme.isDark() ? 1 : 0, actual.intValue(),
                    "DWM dark mode attribute mismatch for " + theme);
        }
    }

    private static void runReg(String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "reg.exe";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        byte[] output = p.getInputStream().readAllBytes();
        int code = p.waitFor();
        if (code != 0) {
            throw new IllegalStateException("reg.exe exited with " + code + ": " + new String(output));
        }
    }

    private static void runRegIgnoreError(String... args) {
        try {
            runReg(args);
        } catch (Exception ignored) {
        }
    }
}
