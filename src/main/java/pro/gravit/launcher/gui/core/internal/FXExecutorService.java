package pro.gravit.launcher.gui.core.internal;

import pro.gravit.launcher.gui.core.impl.ContextHelper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class FXExecutorService implements ExecutorService {
    private final ContextHelper contextHelper;

    public FXExecutorService(ContextHelper contextHelper) {
        this.contextHelper = contextHelper;
    }

    @Override
    public void shutdown() {
        // None
    }

    @Override
    public List<Runnable> shutdownNow() {
        return new ArrayList<>(0);
    }

    @Override
    public boolean isShutdown() {
        return false;
    }

    @Override
    public boolean isTerminated() {
        return false;
    }

    @Override
    public boolean awaitTermination(long l, TimeUnit timeUnit) {
        return false;
    }

    @Override
    public <T> Future<T> submit(Callable<T> callable) {
        return ContextHelper.runInFxThreadStatic(callable::call);
    }

    @Override
    public <T> Future<T> submit(Runnable runnable, T t) {
        return ContextHelper.runInFxThreadStatic(() -> {
            runnable.run();
            return t;
        });
    }

    @Override
    public Future<?> submit(Runnable runnable) {
        return ContextHelper.runInFxThreadStatic(() -> {
            runnable.run();
            return null;
        });
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> collection)
            throws InterruptedException {
        List<Future<T>> futures = new ArrayList<>(collection.size());
        for (Callable<T> task : collection) futures.add(submit(task));
        try {
            for (Future<T> future : futures) {
                try {
                    future.get();
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // invokeAll returns failed futures; task failures are observed by callers.
                }
            }
            return futures;
        } catch (InterruptedException interrupted) {
            futures.forEach(future -> future.cancel(true));
            throw interrupted;
        }
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> collection, long timeout,
            TimeUnit unit) throws InterruptedException {
        long timeoutNanos = Math.max(0, unit.toNanos(timeout));
        long startedAt = System.nanoTime();
        List<Future<T>> futures = new ArrayList<>(collection.size());
        for (Callable<T> task : collection) futures.add(submit(task));
        try {
            for (Future<T> future : futures) {
                long elapsed = System.nanoTime() - startedAt;
                long remaining = timeoutNanos - elapsed;
                if (remaining <= 0) break;
                try {
                    future.get(remaining, TimeUnit.NANOSECONDS);
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // invokeAll returns failed futures; task failures are observed by callers.
                } catch (java.util.concurrent.TimeoutException ignored) {
                    break;
                }
            }
            return futures;
        } catch (InterruptedException interrupted) {
            futures.forEach(future -> future.cancel(true));
            throw interrupted;
        } finally {
            futures.stream().filter(future -> !future.isDone()).forEach(future -> future.cancel(true));
        }
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> collection)
            throws InterruptedException, java.util.concurrent.ExecutionException {
        try {
            return invokeAny(collection, Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        } catch (java.util.concurrent.TimeoutException impossible) {
            throw new java.util.concurrent.ExecutionException(impossible);
        }
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> collection, long timeout,
            TimeUnit unit) throws InterruptedException, java.util.concurrent.ExecutionException,
            java.util.concurrent.TimeoutException {
        if (collection.isEmpty()) throw new IllegalArgumentException("No tasks provided");
        List<Future<T>> futures = new ArrayList<>(collection.size());
        for (Callable<T> task : collection) futures.add(submit(task));
        long timeoutNanos = Math.max(0, unit.toNanos(timeout));
        long startedAt = System.nanoTime();
        java.util.concurrent.ExecutionException lastFailure = null;
        try {
            for (Future<T> future : futures) {
                long elapsed = System.nanoTime() - startedAt;
                long remaining = timeoutNanos - elapsed;
                if (remaining <= 0) throw new java.util.concurrent.TimeoutException();
                try {
                    return future.get(remaining, TimeUnit.NANOSECONDS);
                } catch (java.util.concurrent.ExecutionException e) {
                    lastFailure = e;
                }
            }
            if (lastFailure != null) throw lastFailure;
            throw new java.util.concurrent.TimeoutException();
        } finally {
            futures.forEach(task -> task.cancel(true));
        }
    }

    @Override
    public void execute(Runnable runnable) {
        contextHelper.runInFxThread(runnable::run);
    }
}
