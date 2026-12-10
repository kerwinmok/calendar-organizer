package com.calendarorganizer.e2e.support;

import javafx.scene.Scene;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Runtime probes for screenshot capture, pixel validation, click-to-display latency,
 * background thread auditing, and post-GC heap measurement.
 */
public final class ProbeHelpers {

    private static final Set<String> JVM_EXACT_NAMES = Set.of(
            "main",
            "Reference Handler",
            "Finalizer",
            "Signal Dispatcher",
            "Attach Listener",
            "Notification Thread",
            "Common-Cleaner",
            "DestroyJavaVM",
            "Monitor Ctrl-Break",
            "JavaFX Application Thread",
            "InvokeLaterDispatcher",
            "Prism Font Disposer",
            "JavaFX-Launcher",
            "Java2D Disposer",
            "D3D Screen Updater",
            "JNA Cleaner"
    );

    private static final List<String> JVM_PREFIXES = List.of(
            "Cleaner-",
            "QuantumRenderer-",
            "Win32 Thread",
            "AWT-",
            "ForkJoinPool.commonPool-",
            "surefire-",
            "junit-",
            "GC Thread#",
            "G1 ",
            "C1 CompilerThread",
            "C2 CompilerThread",
            "VM Thread",
            "VM Periodic Task Thread"
    );

    private ProbeHelpers() {
    }

    /**
     * Captures a JavaFX {@link Scene} snapshot into an ARGB {@link BufferedImage} and writes it
     * to {@code outPng} (when non-null) without requiring {@code javafx-swing}.
     */
    public static BufferedImage captureScenePng(Scene scene, Path outPng) throws IOException {
        if (scene == null) {
            throw new IllegalArgumentException("scene cannot be null");
        }
        WritableImage fxImage = FxTestHarness.callOnFxAndWait(() -> {
            if (scene.getRoot() != null) {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
            return scene.snapshot(null);
        });

        int width = Math.max(1, (int) Math.round(fxImage.getWidth()));
        int height = Math.max(1, (int) Math.round(fxImage.getHeight()));
        int[] argbPixels = new int[width * height];
        PixelReader reader = fxImage.getPixelReader();
        reader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argbPixels, 0, width);

        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, argbPixels, 0, width);

        if (outPng != null) {
            Path abs = outPng.toAbsolutePath().normalize();
            if (abs.getParent() != null) {
                Files.createDirectories(abs.getParent());
            }
            ImageIO.write(buffered, "png", abs.toFile());
        }
        return buffered;
    }

    /**
     * Asserts that {@code image} has positive dimensions, is not solid/blank, and contains
     * non-trivial color and luminance variation across its surface.
     */
    public static void assertImageNonBlankAndVaried(BufferedImage image) {
        if (image == null) {
            throw new AssertionError("Captured image is null");
        }
        int w = image.getWidth();
        int h = image.getHeight();
        if (w < 16 || h < 16) {
            throw new AssertionError("Captured image is unexpectedly small: " + w + "x" + h);
        }

        int stepX = Math.max(1, w / 96);
        int stepY = Math.max(1, h / 96);
        Set<Integer> distinctColors = new HashSet<>();
        int minLum = 255;
        int maxLum = 0;
        int nonBlackCount = 0;
        int sampleCount = 0;

        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int argb = image.getRGB(x, y);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int rgb = argb & 0x00FFFFFF;
                distinctColors.add(rgb);
                if (rgb != 0) {
                    nonBlackCount++;
                }
                int lum = (r * 299 + g * 587 + b * 114) / 1000;
                if (lum < minLum) {
                    minLum = lum;
                }
                if (lum > maxLum) {
                    maxLum = lum;
                }
                sampleCount++;
            }
        }

        if (nonBlackCount == 0) {
            throw new AssertionError("Captured image is completely black (" + w + "x" + h + ")");
        }
        if (distinctColors.size() < 8) {
            throw new AssertionError("Captured image lacks color variety: only "
                    + distinctColors.size() + " distinct colors across " + sampleCount + " samples");
        }
        if ((maxLum - minLum) < 12) {
            throw new AssertionError("Captured image appears flat/monochrome (luminance range "
                    + minLum + ".." + maxLum + ")");
        }
    }

    /**
     * Returns {@code true} if {@code a} and {@code b} differ in size or have visible pixel differences.
     */
    public static boolean imagesDiffer(BufferedImage a, BufferedImage b) {
        if (a == null || b == null) {
            return a != b;
        }
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return true;
        }
        int w = a.getWidth();
        int h = a.getHeight();
        int stepX = Math.max(1, w / 160);
        int stepY = Math.max(1, h / 160);
        long samples = 0;
        long diffPixels = 0;

        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                samples++;
                if ((a.getRGB(x, y) & 0x00FFFFFF) != (b.getRGB(x, y) & 0x00FFFFFF)) {
                    diffPixels++;
                }
            }
        }
        return samples > 0 && (diffPixels * 1000L) >= samples; // >= 0.1% pixel difference
    }

    /**
     * Measures elapsed milliseconds from executing {@code fxAction} on the FX thread until
     * {@code readyOnFx} returns {@code true} (also evaluated on the FX thread).
     */
    public static long measureFxActionMs(Runnable fxAction, BooleanSupplier readyOnFx, long timeoutMs) {
        if (fxAction == null) {
            throw new IllegalArgumentException("fxAction cannot be null");
        }
        long startNs = System.nanoTime();
        FxTestHarness.runOnFxAndWait(fxAction, Math.max(2_000L, timeoutMs));
        if (readyOnFx != null) {
            FxTestHarness.waitUntilOnFx(readyOnFx, timeoutMs, "measured FX action readiness");
        } else {
            FxTestHarness.pumpFxEvents(2);
        }
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
    }

    /**
     * Lists alive application background threads, excluding standard JVM, JavaFX, AWT/Java2D,
     * and Surefire/JUnit runner threads.
     */
    public static List<Thread> listAppBackgroundThreads() {
        Thread current = Thread.currentThread();
        List<Thread> appThreads = new ArrayList<>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (!t.isAlive() || t == current) {
                continue;
            }
            if (!isSystemOrJvmThread(t)) {
                appThreads.add(t);
            }
        }
        appThreads.sort(Comparator.comparing(Thread::getName));
        return appThreads;
    }

    public static int countAppThreads() {
        return listAppBackgroundThreads().size();
    }

    public static List<String> listAppThreadNames() {
        return listAppBackgroundThreads().stream().map(Thread::getName).toList();
    }

    private static boolean isSystemOrJvmThread(Thread t) {
        String name = t.getName();
        if (name == null) {
            return false;
        }
        if (JVM_EXACT_NAMES.contains(name)) {
            return true;
        }
        for (String prefix : JVM_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        ThreadGroup group = t.getThreadGroup();
        if (group != null) {
            String groupName = group.getName();
            if ("system".equals(groupName) && !name.toLowerCase(Locale.ROOT).contains("calendar")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Requests garbage collection and returns current used heap bytes.
     */
    public static long usedHeapBytesAfterGc() {
        for (int i = 0; i < 2; i++) {
            System.gc();
            try {
                Thread.sleep(50L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }
}
