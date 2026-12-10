package com.calendarorganizer.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppExecutorsTest {

    @AfterEach
    void tearDown() {
        AppExecutors.shutdown();
    }

    @Test
    void runsTasksOnNamedDaemonPools() throws Exception {
        CompletableFuture<String> ioThreadName = new CompletableFuture<>();
        CompletableFuture<Boolean> ioDaemon = new CompletableFuture<>();
        AppExecutors.ioExecutor().execute(() -> {
            Thread current = Thread.currentThread();
            ioThreadName.complete(current.getName());
            ioDaemon.complete(current.isDaemon());
        });

        CompletableFuture<String> renderThreadName = new CompletableFuture<>();
        CompletableFuture<Boolean> renderDaemon = new CompletableFuture<>();
        AppExecutors.renderExecutor().execute(() -> {
            Thread current = Thread.currentThread();
            renderThreadName.complete(current.getName());
            renderDaemon.complete(current.isDaemon());
        });

        assertTrue(ioThreadName.get(5, TimeUnit.SECONDS).startsWith("calendar-io-"));
        assertTrue(ioDaemon.get(5, TimeUnit.SECONDS));
        assertTrue(renderThreadName.get(5, TimeUnit.SECONDS).startsWith("calendar-render-"));
        assertTrue(renderDaemon.get(5, TimeUnit.SECONDS));
    }

    @Test
    void runsRenderTasksLifoAndTerminatesThreadsOnShutdown() throws Exception {
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);
        CountDownLatch allQueuedDone = new CountDownLatch(2);
        List<String> executionOrder = Collections.synchronizedList(new ArrayList<>());

        CompletableFuture<Void> ioDone = CompletableFuture.runAsync(() -> {}, AppExecutors.ioExecutor());
        ioDone.get(5, TimeUnit.SECONDS);

        AppExecutors.renderExecutor().execute(() -> {
            blockerStarted.countDown();
            try {
                releaseBlocker.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });

        assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));

        AppExecutors.renderExecutor().execute(() -> {
            executionOrder.add("visible-older");
            allQueuedDone.countDown();
        });
        AppExecutors.renderExecutor().execute(() -> {
            executionOrder.add("visible-newer");
            allQueuedDone.countDown();
        });

        releaseBlocker.countDown();
        assertTrue(allQueuedDone.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("visible-newer", "visible-older"), executionOrder);

        AppExecutors.shutdown();

        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadlineNanos && hasLivePoolThreads()) {
            Thread.sleep(20);
        }
        assertTrue(!hasLivePoolThreads(), "Expected executor pool threads to terminate after shutdown");

        CompletableFuture<String> recreatedIo = CompletableFuture.supplyAsync(
                () -> Thread.currentThread().getName(),
                AppExecutors.ioExecutor()
        );
        CompletableFuture<String> recreatedRender = CompletableFuture.supplyAsync(
                () -> Thread.currentThread().getName(),
                AppExecutors.renderExecutor()
        );
        assertTrue(recreatedIo.get(5, TimeUnit.SECONDS).startsWith("calendar-io-"));
        assertTrue(recreatedRender.get(5, TimeUnit.SECONDS).startsWith("calendar-render-"));
    }

    @Test
    void shutdownAwaitsActiveIoTaskCompletionBeforeReturning() throws Exception {
        CountDownLatch taskStarted = new CountDownLatch(1);
        AtomicBoolean taskCompleted = new AtomicBoolean(false);

        AppExecutors.ioExecutor().execute(() -> {
            taskStarted.countDown();
            long endNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(120);
            boolean interrupted = false;
            while (System.nanoTime() < endNanos) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
            taskCompleted.set(true);
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        });

        assertTrue(taskStarted.await(5, TimeUnit.SECONDS));
        AppExecutors.shutdown();

        assertTrue(taskCompleted.get(), "AppExecutors.shutdown() must await in-flight ioExecutor task completion");
        assertFalse(hasLivePoolThreads(), "Expected executor pool threads to have terminated before shutdown() returns");
    }

    private static boolean hasLivePoolThreads() {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (!thread.isAlive()) {
                continue;
            }
            String name = thread.getName();
            if (name.startsWith("calendar-io-") || name.startsWith("calendar-render-")) {
                return true;
            }
        }
        return false;
    }
}
