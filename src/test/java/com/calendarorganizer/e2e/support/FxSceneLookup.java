package com.calendarorganizer.e2e.support;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Opaque-box JavaFX scene-graph lookup and layout assertions using dual-strategy resolution:
 * contracted FX node IDs ({@code #fxId}) first, falling back to CSS style classes and
 * case-insensitive accessible/button/prompt text. Uses zero reflection on private fields.
 */
public final class FxSceneLookup {

    private static final double OVERLAP_TOLERANCE_PX = 1.0;

    private FxSceneLookup() {
    }

    public static Optional<Node> findByIdOrFallback(Scene scene,
                                                    String fxId,
                                                    Predicate<Node> fallbackPredicate) {
        if (scene == null || scene.getRoot() == null) {
            return Optional.empty();
        }
        return findByIdOrFallback(scene.getRoot(), fxId, fallbackPredicate);
    }

    public static Optional<Node> findByIdOrFallback(Parent root,
                                                    String fxId,
                                                    Predicate<Node> fallbackPredicate) {
        if (root == null) {
            return Optional.empty();
        }
        List<Node> idMatches = List.of();
        if (fxId != null && !fxId.isBlank()) {
            String normalizedId = fxId.startsWith("#") ? fxId.substring(1) : fxId;
            idMatches = findAll(root, n -> normalizedId.equals(n.getId()));
            for (Node match : idMatches) {
                if (isEffectivelyVisible(match)) {
                    return Optional.of(match);
                }
            }
        }
        List<Node> fallbackMatches = fallbackPredicate != null ? findAll(root, fallbackPredicate) : List.of();
        for (Node match : fallbackMatches) {
            if (isEffectivelyVisible(match)) {
                return Optional.of(match);
            }
        }
        if (!idMatches.isEmpty()) {
            return Optional.of(idMatches.get(0));
        }
        if (!fallbackMatches.isEmpty()) {
            return Optional.of(fallbackMatches.get(0));
        }
        return Optional.empty();
    }

    public static List<Node> findAll(Parent root, Predicate<Node> predicate) {
        if (root == null || predicate == null) {
            return List.of();
        }
        List<Node> results = new ArrayList<>();
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Queue<Node> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root);

        while (!queue.isEmpty()) {
            Node current = queue.poll();
            if (predicate.test(current)) {
                results.add(current);
            }
            enqueueChildren(current, visited, queue);
        }
        return results;
    }

    private static void enqueueChildren(Node node, Set<Node> visited, Queue<Node> queue) {
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                enqueueIfNew(child, visited, queue);
            }
        }
        if (node instanceof BorderPane bp) {
            enqueueIfNew(bp.getTop(), visited, queue);
            enqueueIfNew(bp.getLeft(), visited, queue);
            enqueueIfNew(bp.getCenter(), visited, queue);
            enqueueIfNew(bp.getRight(), visited, queue);
            enqueueIfNew(bp.getBottom(), visited, queue);
        }
        if (node instanceof SplitPane sp) {
            for (Node item : sp.getItems()) {
                enqueueIfNew(item, visited, queue);
            }
        }
        if (node instanceof ScrollPane scr) {
            enqueueIfNew(scr.getContent(), visited, queue);
        }
        if (node instanceof TitledPane tp) {
            enqueueIfNew(tp.getContent(), visited, queue);
            enqueueIfNew(tp.getGraphic(), visited, queue);
        }
        if (node instanceof TabPane tabPane) {
            for (Tab tab : tabPane.getTabs()) {
                enqueueIfNew(tab.getContent(), visited, queue);
                enqueueIfNew(tab.getGraphic(), visited, queue);
            }
        }
    }

    private static void enqueueIfNew(Node node, Set<Node> visited, Queue<Node> queue) {
        if (node != null && visited.add(node)) {
            queue.add(node);
        }
    }

    public static Optional<ButtonBase> tryFindButton(Parent root, String fxIdOrNull, String... candidateTexts) {
        if (root == null) {
            return Optional.empty();
        }
        String normalizedId = (fxIdOrNull != null && !fxIdOrNull.isBlank())
                ? (fxIdOrNull.startsWith("#") ? fxIdOrNull.substring(1) : fxIdOrNull)
                : null;
        boolean hasCandidateTexts = candidateTexts != null && candidateTexts.length > 0;
        List<Node> allButtons = findAll(root, ButtonBase.class::isInstance);

        ButtonBase best = null;
        int bestRank = Integer.MAX_VALUE;
        for (Node n : allButtons) {
            ButtonBase btn = (ButtonBase) n;
            boolean visible = isEffectivelyVisible(btn);
            boolean idMatch = normalizedId != null && normalizedId.equals(btn.getId());
            boolean textMatch = !hasCandidateTexts
                    || matchesAnyText(btn.getText(), btn.getAccessibleText(), candidateTexts);

            int rank;
            if (normalizedId != null) {
                if (visible && idMatch && textMatch) {
                    rank = 1;
                } else if (visible && idMatch) {
                    rank = 2;
                } else if (visible && hasCandidateTexts && textMatch) {
                    rank = 3;
                } else if (idMatch && textMatch) {
                    rank = 4;
                } else if (idMatch) {
                    rank = 5;
                } else if (hasCandidateTexts && textMatch) {
                    rank = 6;
                } else {
                    continue;
                }
            } else {
                if (!textMatch) {
                    continue;
                }
                rank = visible ? 3 : 6;
            }
            if (rank < bestRank) {
                bestRank = rank;
                best = btn;
                if (bestRank == 1 || (normalizedId == null && bestRank == 3)) {
                    break;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public static ButtonBase findButton(Parent root, String fxIdOrNull, String... candidateTexts) {
        return tryFindButton(root, fxIdOrNull, candidateTexts)
                .orElseThrow(() -> new AssertionError(
                        "Could not find button [fxId=" + fxIdOrNull + ", texts=" + String.join("/", candidateTexts) + "]"));
    }

    public static void clickButton(ButtonBase button) {
        if (button == null) {
            throw new AssertionError("Cannot click null button");
        }
        FxTestHarness.runOnFxAndWait(() -> {
            if (!isEffectivelyVisible(button)) {
                throw new AssertionError("Button is not visible in scene: '" + button.getText() + "' (id=" + button.getId() + ")");
            }
            if (button.isDisabled()) {
                throw new AssertionError("Button is disabled: '" + button.getText() + "' (id=" + button.getId() + ")");
            }
            button.fire();
        });
    }

    public static void clickButton(Parent root, String fxIdOrNull, String... candidateTexts) {
        ButtonBase button = FxTestHarness.callOnFxAndWait(() -> findButton(root, fxIdOrNull, candidateTexts));
        clickButton(button);
    }

    public static Optional<ButtonBase> tryFindToggleOrCheckBox(Parent root,
                                                                 String fxIdOrNull,
                                                                 String... candidateTexts) {
        Optional<Node> found = findByIdOrFallback(root, fxIdOrNull, node -> {
            if (!(node instanceof CheckBox) && !(node instanceof ToggleButton)) {
                return false;
            }
            ButtonBase btn = (ButtonBase) node;
            return matchesAnyText(btn.getText(), btn.getAccessibleText(), candidateTexts);
        });
        return found
                .filter(n -> n instanceof CheckBox || n instanceof ToggleButton)
                .map(ButtonBase.class::cast);
    }

    public static ButtonBase findToggleOrCheckBox(Parent root, String fxIdOrNull, String... candidateTexts) {
        return tryFindToggleOrCheckBox(root, fxIdOrNull, candidateTexts)
                .orElseThrow(() -> new AssertionError(
                        "Could not find toggle/checkbox [fxId=" + fxIdOrNull + ", texts=" + String.join("/", candidateTexts) + "]"));
    }

    public static boolean isToggleSelected(ButtonBase toggleOrCheck) {
        if (toggleOrCheck instanceof CheckBox cb) {
            return cb.isSelected();
        }
        if (toggleOrCheck instanceof ToggleButton tb) {
            return tb.isSelected();
        }
        throw new IllegalArgumentException("Expected CheckBox or ToggleButton, got: " + toggleOrCheck);
    }

    public static void setToggleSelected(ButtonBase toggleOrCheck, boolean selected) {
        FxTestHarness.runOnFxAndWait(() -> {
            if (isToggleSelected(toggleOrCheck) != selected) {
                toggleOrCheck.fire();
            }
        });
    }

    public static Optional<TextField> tryFindTextField(Parent root,
                                                       String fxIdOrNull,
                                                       String... promptOrAccessibleHints) {
        Optional<Node> found = findByIdOrFallback(root, fxIdOrNull, node -> {
            if (!(node instanceof TextField tf)) {
                return false;
            }
            if (promptOrAccessibleHints == null || promptOrAccessibleHints.length == 0) {
                return true;
            }
            return containsAnyHint(tf.getPromptText(), tf.getAccessibleText(), promptOrAccessibleHints);
        });
        return found.filter(TextField.class::isInstance).map(TextField.class::cast);
    }

    public static TextField findTextField(Parent root, String fxIdOrNull, String... promptOrAccessibleHints) {
        return tryFindTextField(root, fxIdOrNull, promptOrAccessibleHints)
                .orElseThrow(() -> new AssertionError(
                        "Could not find TextField [fxId=" + fxIdOrNull + ", hints=" + String.join("/", promptOrAccessibleHints) + "]"));
    }

    public static Optional<TextArea> tryFindTextArea(Parent root,
                                                     String fxIdOrNull,
                                                     String... promptOrStyleHints) {
        Optional<Node> found = findByIdOrFallback(root, fxIdOrNull, node -> {
            if (!(node instanceof TextArea ta)) {
                return false;
            }
            if (promptOrStyleHints == null || promptOrStyleHints.length == 0) {
                return true;
            }
            if (containsAnyHint(ta.getPromptText(), ta.getAccessibleText(), promptOrStyleHints)) {
                return true;
            }
            for (String hint : promptOrStyleHints) {
                if (hint != null && ta.getStyleClass().contains(hint)) {
                    return true;
                }
            }
            return false;
        });
        return found.filter(TextArea.class::isInstance).map(TextArea.class::cast);
    }

    public static Optional<ComboBox<?>> tryFindComboBox(Parent root,
                                                        String fxIdOrNull,
                                                        String... promptOrStyleHints) {
        Optional<Node> found = findByIdOrFallback(root, fxIdOrNull, node -> {
            if (!(node instanceof ComboBox<?> cb)) {
                return false;
            }
            if (promptOrStyleHints == null || promptOrStyleHints.length == 0) {
                return true;
            }
            if (containsAnyHint(cb.getPromptText(), cb.getAccessibleText(), promptOrStyleHints)) {
                return true;
            }
            for (String hint : promptOrStyleHints) {
                if (hint != null && cb.getStyleClass().contains(hint)) {
                    return true;
                }
            }
            return false;
        });
        return found.filter(ComboBox.class::isInstance).map(n -> (ComboBox<?>) n);
    }

    public static ComboBox<?> findComboBox(Parent root, String fxIdOrNull, String... promptOrStyleHints) {
        return tryFindComboBox(root, fxIdOrNull, promptOrStyleHints)
                .orElseThrow(() -> new AssertionError(
                        "Could not find ComboBox [fxId=" + fxIdOrNull + ", hints=" + String.join("/", promptOrStyleHints) + "]"));
    }

    private static boolean hasWorkspaceAncestor(Node node, Parent root) {
        if (node == null) {
            return false;
        }
        Node cursor = node.getParent();
        while (cursor != null && cursor != root) {
            String simple = cursor.getClass().getSimpleName();
            if ("StudyWorkspaceView".equals(simple)
                    || "LectureWorkspacePane".equals(simple)
                    || cursor.getStyleClass().contains("workspace-pane")) {
                return true;
            }
            cursor = cursor.getParent();
        }
        return false;
    }

    private static Optional<Node> pickFirstVisibleOrAny(List<Node> matches) {
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        for (Node match : matches) {
            if (isEffectivelyVisible(match)) {
                return Optional.of(match);
            }
        }
        return Optional.of(matches.get(0));
    }

    public static Optional<Node> tryFindRenderPane(Parent root) {
        if (root == null) {
            return Optional.empty();
        }
        List<Node> idMatches = findAll(root, node ->
                ("lectureRenderPane".equals(node.getId()) || "renderPane".equals(node.getId()))
                        && !hasWorkspaceAncestor(node, root));
        Optional<Node> visibleId = idMatches.stream().filter(FxSceneLookup::isEffectivelyVisible).findFirst();
        if (visibleId.isPresent()) {
            return visibleId;
        }
        List<Node> fallbackMatches = findAll(root, node ->
                ("LectureRenderPane".equals(node.getClass().getSimpleName())
                        || node.getStyleClass().contains("render-pane"))
                        && !hasWorkspaceAncestor(node, root));
        Optional<Node> visibleFallback = fallbackMatches.stream().filter(FxSceneLookup::isEffectivelyVisible).findFirst();
        if (visibleFallback.isPresent()) {
            return visibleFallback;
        }
        if (!idMatches.isEmpty()) {
            return Optional.of(idMatches.get(0));
        }
        return fallbackMatches.isEmpty() ? Optional.empty() : Optional.of(fallbackMatches.get(0));
    }

    public static Node findRenderPane(Parent root) {
        return tryFindRenderPane(root)
                .orElseThrow(() -> new AssertionError("Could not find Render pane (#lectureRenderPane / .render-pane)"));
    }

    public static Optional<ProgressBar> tryFindRenderProgressBar(Parent root) {
        if (root == null) {
            return Optional.empty();
        }
        Optional<Node> renderPane = tryFindRenderPane(root);
        if (renderPane.isPresent() && renderPane.get() instanceof Parent rp) {
            Optional<Node> byIdInPane = pickFirstVisibleOrAny(findAll(rp,
                    node -> node instanceof ProgressBar && "renderProgressBar".equals(node.getId())));
            if (byIdInPane.isPresent()) {
                return Optional.of((ProgressBar) byIdInPane.get());
            }
            Optional<Node> byStyleInPane = pickFirstVisibleOrAny(findAll(rp,
                    node -> node instanceof ProgressBar && node.getStyleClass().contains("render-progress-bar")));
            if (byStyleInPane.isPresent()) {
                return Optional.of((ProgressBar) byStyleInPane.get());
            }
            Optional<Node> anyInPane = pickFirstVisibleOrAny(findAll(rp, ProgressBar.class::isInstance));
            return anyInPane.map(ProgressBar.class::cast);
        }
        Optional<Node> byIdInRoot = pickFirstVisibleOrAny(findAll(root, node ->
                node instanceof ProgressBar
                        && "renderProgressBar".equals(node.getId())
                        && !hasWorkspaceAncestor(node, root)));
        if (byIdInRoot.isPresent()) {
            return Optional.of((ProgressBar) byIdInRoot.get());
        }
        Optional<Node> byStyleInRoot = pickFirstVisibleOrAny(findAll(root, node ->
                node instanceof ProgressBar
                        && node.getStyleClass().contains("render-progress-bar")
                        && !hasWorkspaceAncestor(node, root)));
        return byStyleInRoot.map(ProgressBar.class::cast);
    }

    public static ProgressBar findRenderProgressBar(Parent root) {
        return tryFindRenderProgressBar(root)
                .orElseThrow(() -> new AssertionError("Could not find render ProgressBar (#renderProgressBar)"));
    }

    public static Optional<Node> tryFindInspectorPane(Parent root) {
        return findByIdOrFallback(root, "inspectorPane",
                node -> node.getStyleClass().contains("lc-sidebar"));
    }

    public static Node findInspectorPane(Parent root) {
        return tryFindInspectorPane(root)
                .orElseThrow(() -> new AssertionError("Could not find Calendar inspector pane (#inspectorPane / .lc-sidebar)"));
    }

    public static Optional<Node> tryFindCoursesRail(Parent root) {
        return findByIdOrFallback(root, "coursesRail",
                node -> node.getStyleClass().contains("lc-left-rail"));
    }

    public static Node findCoursesRail(Parent root) {
        return tryFindCoursesRail(root)
                .orElseThrow(() -> new AssertionError("Could not find Courses rail (#coursesRail / .lc-left-rail)"));
    }

    public static Optional<Node> tryFindWeekGrid(Parent root) {
        return findByIdOrFallback(root, "weekGrid", node ->
                "WeekGridView".equals(node.getClass().getSimpleName())
                        || node.getStyleClass().contains("week-grid")
                        || (node instanceof Parent p && p.getChildrenUnmodifiable().stream()
                        .anyMatch(c -> c.getStyleClass().contains("week-header"))));
    }

    public static Node findWeekGrid(Parent root) {
        return tryFindWeekGrid(root)
                .orElseThrow(() -> new AssertionError("Could not find WeekGridView (#weekGrid / .week-header)"));
    }

    public static Optional<ListView<?>> tryFindListViewWithStyle(Parent root, String styleClass) {
        List<Node> list = findAll(root, node -> node instanceof ListView<?> lv
                && (styleClass == null || lv.getStyleClass().contains(styleClass)));
        if (list.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of((ListView<?>) list.get(0));
    }

    public static Optional<Label> tryFindLabelWithText(Parent root, String expectedSubstring) {
        if (expectedSubstring == null) {
            return Optional.empty();
        }
        String needle = expectedSubstring.trim().toLowerCase(Locale.ROOT);
        List<Node> labels = findAll(root, node -> {
            if (!(node instanceof Label lbl) || lbl.getText() == null) {
                return false;
            }
            return lbl.getText().toLowerCase(Locale.ROOT).contains(needle);
        });
        for (Node n : labels) {
            if (isEffectivelyVisible(n)) {
                return Optional.of((Label) n);
            }
        }
        return labels.isEmpty() ? Optional.empty() : Optional.of((Label) labels.get(0));
    }

    public static boolean isEffectivelyVisible(Node node) {
        if (node == null || node.getScene() == null) {
            return false;
        }
        Node cursor = node;
        while (cursor != null) {
            if (!cursor.isVisible()) {
                return false;
            }
            cursor = cursor.getParent();
        }
        return node.isManaged();
    }

    public static void assertVisibleInScene(Node node) {
        if (node == null) {
            throw new AssertionError("Expected node to be visible in scene, but node was null");
        }
        if (node.getScene() == null) {
            throw new AssertionError("Node is not attached to a Scene: " + describeNode(node));
        }
        if (!isEffectivelyVisible(node)) {
            throw new AssertionError("Node is hidden or unmanaged in scene: " + describeNode(node));
        }
        Bounds b = node.localToScene(node.getBoundsInLocal());
        if (b == null || b.getWidth() <= 0.0 || b.getHeight() <= 0.0) {
            throw new AssertionError("Node has zero layout bounds in scene: " + describeNode(node) + " bounds=" + b);
        }
        Scene scene = node.getScene();
        if (b.getMaxX() <= 0.0 || b.getMaxY() <= 0.0
                || b.getMinX() >= scene.getWidth() || b.getMinY() >= scene.getHeight()) {
            throw new AssertionError("Node bounds lie completely outside Scene ("
                    + scene.getWidth() + "x" + scene.getHeight() + "): " + b + " node=" + describeNode(node));
        }
    }

    public static void assertNoOverlap(Node a, Node b) {
        assertVisibleInScene(a);
        assertVisibleInScene(b);
        if (a.getScene() != b.getScene()) {
            throw new AssertionError("Nodes belong to different scenes: " + describeNode(a) + " vs " + describeNode(b));
        }
        Bounds ba = a.localToScene(a.getBoundsInLocal());
        Bounds bb = b.localToScene(b.getBoundsInLocal());

        double overlapW = Math.min(ba.getMaxX(), bb.getMaxX()) - Math.max(ba.getMinX(), bb.getMinX());
        double overlapH = Math.min(ba.getMaxY(), bb.getMaxY()) - Math.max(ba.getMinY(), bb.getMinY());
        if (overlapW > OVERLAP_TOLERANCE_PX && overlapH > OVERLAP_TOLERANCE_PX) {
            throw new AssertionError("Nodes overlap by "
                    + String.format(Locale.ROOT, "%.1fx%.1f", overlapW, overlapH)
                    + " px: A=" + describeNode(a) + " " + ba
                    + " vs B=" + describeNode(b) + " " + bb);
        }
    }

    private static boolean matchesAnyText(String text, String accessibleText, String... candidates) {
        if (candidates == null || candidates.length == 0) {
            return true;
        }
        String normText = normalizeText(text);
        String normAcc = normalizeText(accessibleText);
        for (String candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            String normCand = normalizeText(candidate);
            if (!normCand.isEmpty() && (normCand.equals(normText) || normCand.equals(normAcc))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAnyHint(String promptText, String accessibleText, String... hints) {
        String normPrompt = normalizeText(promptText);
        String normAcc = normalizeText(accessibleText);
        for (String hint : hints) {
            if (hint == null || hint.isBlank()) {
                continue;
            }
            String normHint = normalizeText(hint);
            if (normPrompt.contains(normHint) || normAcc.contains(normHint)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeText(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String describeNode(Node n) {
        return n.getClass().getSimpleName()
                + "[id=" + n.getId()
                + ", style=" + n.getStyleClass()
                + "]";
    }
}
