package com.calendarorganizer.ui;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * Fades a node in while it slides into place. Starting or stopping it always leaves the previous node at rest.
 */
final class RevealAnimation {

    static final Interpolator EASE = Interpolator.SPLINE(0.16, 1.0, 0.3, 1.0);

    private final Duration duration;
    private final Timeline timeline = new Timeline();
    private Node target;

    RevealAnimation(double millis) {
        this.duration = Duration.millis(millis);
    }

    void play(Node node, double fromOpacity, double fromX) {
        stop();
        target = node;
        node.setOpacity(fromOpacity);
        node.setTranslateX(fromX);
        timeline.getKeyFrames().setAll(new KeyFrame(duration, e -> stop(),
                new KeyValue(node.opacityProperty(), 1.0, EASE),
                new KeyValue(node.translateXProperty(), 0.0, EASE)));
        timeline.playFromStart();
    }

    void stop() {
        timeline.stop();
        if (target != null) {
            target.setOpacity(1.0);
            target.setTranslateX(0.0);
            target = null;
        }
    }
}
