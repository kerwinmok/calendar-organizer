package com.calendarorganizer.ui;

import javafx.animation.AnimationTimer;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Keeps a new window invisible until JavaFX has drawn it. Windows otherwise shows it blank white first.
 */
final class WindowReveal {

    private static final int FRAMES_BEFORE_REVEAL = 3;

    private WindowReveal() {
    }

    /** Call before the window is shown. */
    static void hide(Window window) {
        window.setOpacity(0.0);
    }

    /** Call once the window is showing. */
    static void fadeInWhenRendered(Window window, double millis, Runnable onRevealStarted) {
        new AnimationTimer() {
            private int frames;

            @Override
            public void handle(long now) {
                if (++frames < FRAMES_BEFORE_REVEAL) {
                    return;
                }
                stop();
                new Timeline(new KeyFrame(Duration.millis(millis),
                        new KeyValue(window.opacityProperty(), 1.0, RevealAnimation.EASE))).play();
                if (onRevealStarted != null) {
                    onRevealStarted.run();
                }
            }
        }.start();
    }
}
