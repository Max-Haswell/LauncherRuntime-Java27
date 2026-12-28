package pro.gravit.launcher.gui.core.impl;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.concurrent.CompletableFuture;

public class ContextHelper {
    private final FxComponent pane;

    ContextHelper(FxComponent pane) {
        this.pane = pane;
    }

    public static <T> CompletableFuture<T> runInFxThreadStatic(GuiExceptionCallback<T> callback) {
        CompletableFuture<T> result = new CompletableFuture<>();
        if (Platform.isFxApplicationThread()) {
            try {
                result.complete(callback.call());
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        } else {
            try {
                Platform.runLater(() -> {
                    if (result.isCancelled()) return;
                    try {
                        result.complete(callback.call());
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                });
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        }
        return result;
    }

    public static<T> CompletableFuture<T> runAfterTimeoutStatic(Duration duration, GuiExceptionCallback<T> callback) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Runnable schedule = () -> {
            if (result.isCancelled()) return;
            try {
                Timeline timeline = new Timeline(new KeyFrame(duration, event -> {
                    if (result.isCancelled()) return;
                    try {
                        result.complete(callback.call());
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                }));
                timeline.play();
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        };
        if (Platform.isFxApplicationThread()) {
            schedule.run();
        } else {
            try {
                Platform.runLater(schedule);
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        }
        return result;
    }

    public <T> T runCallback(GuiExceptionCallback<T> callback) {
        try {
            return callback.call();
        } catch (Throwable throwable) {
            errorHandling(throwable);
            return null;
        }
    }

    public void runCallback(GuiExceptionRunnable callback) {
        try {
            callback.call();
        } catch (Throwable throwable) {
            errorHandling(throwable);
        }
    }

    public static CompletableFuture<Void> runInFxThreadStatic(GuiExceptionRunnable callback) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        if (Platform.isFxApplicationThread()) {
            try {
                callback.call();
                result.complete(null);
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        } else {
            try {
                Platform.runLater(() -> {
                    if (result.isCancelled()) return;
                    try {
                        callback.call();
                        result.complete(null);
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                });
            } catch (Throwable throwable) {
                result.completeExceptionally(throwable);
            }
        }
        return result;
    }

    public final <T> CompletableFuture<T> runInFxThread(GuiExceptionCallback<T> callback) {
        return runInFxThreadStatic(callback).exceptionally((t) -> {
            errorHandling(t);
            return null;
        });
    }

    public final <T> CompletableFuture<T> runAfterTimeout(Duration duration, GuiExceptionCallback<T> callback) {
        return runAfterTimeoutStatic(duration, callback).exceptionally((t) -> {
            errorHandling(t);
            return null;
        });
    }

    public final CompletableFuture<Void> runInFxThread(GuiExceptionRunnable callback) {
        return runInFxThreadStatic(callback).exceptionally((t) -> {
            errorHandling(t);
            return null;
        });
    }

    final void errorHandling(Throwable e) {
        if (pane != null) {
            pane.errorHandle(e);
        }
    }

    public interface GuiExceptionCallback<T> {
        T call() throws Throwable;
    }

    public interface GuiExceptionRunnable {
        void call() throws Throwable;
    }
}
