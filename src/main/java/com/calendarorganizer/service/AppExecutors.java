package com.calendarorganizer.service;

import java.util.concurrent.BlockingDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppExecutors {

    private static final Object LOCK = new Object();
    private static ThreadPoolExecutor ioPool;
    private static ThreadPoolExecutor renderPool;

    private AppExecutors() {
    }

    public static Executor ioExecutor() {
        synchronized (LOCK) {
            if (ioPool == null || ioPool.isShutdown()) {
                ioPool = createBoundedPool(3, 30L, "calendar-io-");
            }
            return ioPool;
        }
    }

    public static Executor renderExecutor() {
        synchronized (LOCK) {
            if (renderPool == null || renderPool.isShutdown()) {
                renderPool = createRenderPool();
            }
            return renderPool;
        }
    }

    public static void shutdown() {
        ThreadPoolExecutor ioToStop;
        ThreadPoolExecutor renderToStop;
        synchronized (LOCK) {
            ioToStop = ioPool;
            ioPool = null;
            renderToStop = renderPool;
            renderPool = null;
        }
        shutdownGracefully(ioToStop, 3L, TimeUnit.SECONDS, 2L, TimeUnit.SECONDS);
        shutdownImmediate(renderToStop, 5L, TimeUnit.SECONDS);
    }

    private static void shutdownGracefully(ThreadPoolExecutor pool,
                                           long gracefulTimeout,
                                           TimeUnit gracefulUnit,
                                           long forceTimeout,
                                           TimeUnit forceUnit) {
        if (pool == null) {
            return;
        }
        pool.shutdown();
        try {
            if (!pool.awaitTermination(gracefulTimeout, gracefulUnit)) {
                pool.shutdownNow();
                pool.awaitTermination(forceTimeout, forceUnit);
            }
        } catch (InterruptedException ex) {
            pool.shutdownNow();
            try {
                pool.awaitTermination(forceTimeout, forceUnit);
            } catch (InterruptedException ignored) {
            }
            Thread.currentThread().interrupt();
        }
    }

    private static void shutdownImmediate(ThreadPoolExecutor pool, long timeout, TimeUnit unit) {
        if (pool == null) {
            return;
        }
        pool.shutdownNow();
        try {
            pool.awaitTermination(timeout, unit);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static ThreadPoolExecutor createRenderPool() {
        ThreadFactory factory = createNamedDaemonFactory("calendar-render-");
        BlockingDeque<Runnable> queue = new LinkedBlockingDeque<>() {
            @Override
            public boolean offer(Runnable runnable) {
                return offerFirst(runnable);
            }
        };
        RejectedExecutionHandler rejectedHandler = (runnable, executor) -> {
            if (executor.isShutdown()) {
                throw new RejectedExecutionException("Render executor is shut down");
            }
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                1,
                1,
                20L,
                TimeUnit.SECONDS,
                queue,
                factory,
                rejectedHandler
        );
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static ThreadPoolExecutor createBoundedPool(int maxThreads, long keepAliveSeconds, String prefix) {
        ThreadFactory factory = createNamedDaemonFactory(prefix);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                maxThreads,
                maxThreads,
                keepAliveSeconds,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                factory
        );
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static ThreadFactory createNamedDaemonFactory(String prefix) {
        AtomicInteger seq = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + seq.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}
