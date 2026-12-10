package com.calendarorganizer.ui;

import com.calendarorganizer.course.Course;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface WorkspacePaneContent {

    Region getView();

    void refreshCourses(List<Course> courses, Course preferredCourse);

    void flushPendingEdits();

    default CompletableFuture<Void> flushPendingEditsAsync() {
        flushPendingEdits();
        return CompletableFuture.completedFuture(null);
    }

    void releaseResources();

    default void shutdown() {
        releaseResources();
    }

    void setActiveTheme(UiTheme resolvedTheme);
}
