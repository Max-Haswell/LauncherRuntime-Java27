package pro.gravit.launcher.gui.core.impl;

import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.util.Duration;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.utils.JavaFxUtils;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public abstract class FxOverlay extends FxComponent {
    private final AtomicInteger useCounter = new AtomicInteger(0);
    private final AtomicReference<FadeTransition> fadeTransition = new AtomicReference<>();

    protected FxOverlay(String fxmlPath, JavaFXApplication application) {
        super(fxmlPath, application);
    }

    public final void init() throws Exception {
        super.init();
    }

    public final void hide(double delay, EventHandler<ActionEvent> onFinished) {
        if(!Platform.isFxApplicationThread()) {
            throw new RuntimeException("hide() called from non FX application thread");
        }
        int previousUses = useCounter.getAndUpdate(current -> Math.max(0, current - 1));
        if (previousUses == 0) {
            if (onFinished != null) onFinished.handle(null);
            return;
        }
        int remaining = previousUses - 1;
        if (remaining != 0) {
            if (onFinished != null) onFinished.handle(null);
            return;
        }
        if (currentStage == null || !currentStage.contains(getFxmlRoot())) {
            if (onFinished != null) onFinished.handle(null);
            return;
        }
        if (!isInit()) throw new IllegalStateException("Using method hide before init");
        FadeTransition transition = JavaFxUtils.fade(getFxmlRoot(), delay, 1.0, 0.0, (f) -> {
            try {
                if (onFinished != null) onFinished.handle(f);
            } finally {
                currentStage.pull(getFxmlRoot());
                currentStage.enable();
                fadeTransition.set(null);
            }
        });
        fadeTransition.set(transition);
    }

    protected abstract void doInit();

    public abstract void reset();

    public void show(FxStage stage, EventHandler<ActionEvent> onFinished) throws Exception {
        if(!Platform.isFxApplicationThread()) {
            throw new RuntimeException("show() called from non FX application thread");
        }
        this.currentStage = stage;
        if (!isInit()) {
            init();
        }
        if (useCounter.incrementAndGet() != 1) {
            contextHelper.runInFxThread(() -> {
                if (onFinished != null) {
                    onFinished.handle(null);
                }
            });
            return;
        }
        if (fadeTransition.get() != null) {
            FadeTransition closing = fadeTransition.getAndSet(null);
            closing.stop();
            getFxmlRoot().setOpacity(1.0);
            contextHelper.runInFxThread(() -> {
                if (onFinished != null) {
                    onFinished.handle(null);
                }
            });
            fadeTransition.set(null);
            return;
        }
        Node root = getFxmlRoot();
        currentStage.enableMouseDrag(layout);
        currentStage.push(root);
        currentStage.disable();
        JavaFxUtils.fade(root, 100, 0.0, 1.0, (f) -> {
            if (onFinished != null) {
                onFinished.handle(f);
            }
        });
    }
}
