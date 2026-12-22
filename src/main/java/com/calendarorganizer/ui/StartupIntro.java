package com.calendarorganizer.ui;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.net.URL;

/**
 * Themed cover with the app icon that eases in, then clears to show the calendar behind it.
 */
final class StartupIntro extends StackPane {

    private static final Duration LOGO_IN = Duration.millis(380);
    private static final Duration HOLD_UNTIL = Duration.millis(620);
    private static final Duration LOGO_OUT = Duration.millis(780);
    private static final Duration DONE = Duration.millis(1000);
    private static final double CONTENT_RISE = 14.0;

    private final VBox logo = new VBox(14);
    private final Timeline timeline = new Timeline();
    private final Node content;
    private final Runnable onFinished;

    StartupIntro(Node content, Runnable onFinished) {
        this.content = content;
        this.onFinished = onFinished;
        setId("startupIntro");
        getStyleClass().add("startup-intro");
        setManaged(false);

        URL iconUrl = StartupIntro.class.getResource("/app-icon.png");
        if (iconUrl != null) {
            ImageView icon = new ImageView(new Image(iconUrl.toExternalForm()));
            icon.setFitWidth(88);
            icon.setFitHeight(88);
            icon.setSmooth(true);
            logo.getChildren().add(icon);
        }
        Label name = new Label("Calendar Organizer");
        name.getStyleClass().add("startup-intro-title");
        logo.getChildren().add(name);
        logo.setAlignment(Pos.CENTER);
        logo.setOpacity(0.0);
        logo.setScaleX(0.92);
        logo.setScaleY(0.92);
        getChildren().add(logo);
    }

    void play() {
        timeline.getKeyFrames().setAll(
                new KeyFrame(LOGO_IN,
                        new KeyValue(logo.opacityProperty(), 1.0, RevealAnimation.EASE),
                        new KeyValue(logo.scaleXProperty(), 1.0, RevealAnimation.EASE),
                        new KeyValue(logo.scaleYProperty(), 1.0, RevealAnimation.EASE)),
                new KeyFrame(HOLD_UNTIL,
                        e -> setMouseTransparent(true),
                        new KeyValue(logo.opacityProperty(), 1.0),
                        new KeyValue(opacityProperty(), 1.0),
                        new KeyValue(content.translateYProperty(), CONTENT_RISE)),
                new KeyFrame(LOGO_OUT,
                        new KeyValue(logo.opacityProperty(), 0.0, Interpolator.EASE_BOTH)),
                new KeyFrame(DONE,
                        e -> finish(),
                        new KeyValue(opacityProperty(), 0.0, Interpolator.EASE_BOTH),
                        new KeyValue(content.translateYProperty(), 0.0, RevealAnimation.EASE)));
        timeline.playFromStart();
    }

    void finish() {
        timeline.stop();
        content.setTranslateY(0.0);
        onFinished.run();
    }
}
