package com.calendarorganizer.ui;

import javafx.scene.Parent;
import javafx.scene.control.DialogPane;

import java.net.URL;

public enum UiTheme {
    SYSTEM("system", "System (Auto)", "theme-charcoal", true),
    CHARCOAL("charcoal", "Charcoal (Dark)", "theme-charcoal", true),
    MIDNIGHT("midnight", "Midnight (OLED Dark)", "theme-midnight", true),
    PAPER("paper", "Paper (Light)", "theme-paper", false);

    private final String id;
    private final String label;
    private final String styleClass;
    private final boolean dark;

    UiTheme(String id, String label, String styleClass, boolean dark) {
        this.id = id;
        this.label = label;
        this.styleClass = styleClass;
        this.dark = dark;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    public String getStyleClass() {
        return styleClass;
    }

    public String getStyleClass(boolean systemDark) {
        return resolve(systemDark).styleClass;
    }

    public boolean isSystem() {
        return this == SYSTEM;
    }

    public boolean isDark() {
        return dark;
    }

    public UiTheme resolve(boolean systemDark) {
        return this == SYSTEM ? (systemDark ? CHARCOAL : PAPER) : this;
    }

    public boolean isEffectiveDark(boolean systemDark) {
        return resolve(systemDark).isDark();
    }

    public void applyToDialog(DialogPane pane) {
        applyToDialog(pane, true);
    }

    public void applyToDialog(DialogPane pane, boolean systemDark) {
        if (pane == null) {
            return;
        }
        UiTheme resolved = resolve(systemDark);
        applyToRoot(pane, resolved);
        if (pane.getScene() != null && pane.getScene().getRoot() != null && pane.getScene().getRoot() != pane) {
            applyToRoot(pane.getScene().getRoot(), resolved);
        }
    }

    public void applyToRoot(Parent root, boolean systemDark) {
        applyToRoot(root, resolve(systemDark));
    }

    public static void applyToRoot(Parent root, UiTheme resolvedTheme) {
        if (root == null) {
            return;
        }
        URL cssUrl = UiTheme.class.getResource("/styles.css");
        if (cssUrl != null) {
            String urlStr = cssUrl.toExternalForm();
            if (!root.getStylesheets().contains(urlStr)) {
                root.getStylesheets().add(urlStr);
            }
        }
        for (UiTheme candidate : values()) {
            root.getStyleClass().remove(candidate.getStyleClass());
        }
        if (resolvedTheme != null) {
            root.getStyleClass().add(resolvedTheme.getStyleClass());
        }
    }

    public static UiTheme fromId(String rawId) {
        if (rawId != null) {
            for (UiTheme theme : values()) {
                if (theme.id.equalsIgnoreCase(rawId.trim())) {
                    return theme;
                }
            }
        }
        return SYSTEM;
    }

    @Override
    public String toString() {
        return label;
    }
}
