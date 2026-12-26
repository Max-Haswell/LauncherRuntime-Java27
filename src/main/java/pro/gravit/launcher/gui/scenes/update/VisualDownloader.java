package pro.gravit.launcher.gui.scenes.update;

import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.impl.ContextHelper;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class VisualDownloader extends LauncherBackendAPI.DownloadCallback {
    private final JavaFXApplication application;
    private final AtomicLong totalDownloaded = new AtomicLong(0);
    private final AtomicLong lastUpdateTime = new AtomicLong(0);
    private final AtomicLong lastDownloaded = new AtomicLong(0);

    private final AtomicLong totalSize = new AtomicLong();

    private final ProgressBar progressBar;
    private final Label speed;
    private final Label volume;
    private final Label remaining;

    private final Consumer<String> addLog;
    private volatile Runnable cancelCallback;

    public VisualDownloader(JavaFXApplication application, ProgressBar progressBar, Label speed, Label volume, Label remaining, Consumer<String> addLog) {
        this.application = application;
        this.progressBar = progressBar;
        this.speed = speed;
        this.volume = volume;
        this.remaining = remaining;
        this.addLog = addLog;
    }
    @Override
    public void onStartPhase(UpdatePhase phase) {
        super.onStartPhase(phase);
        addLog.accept(application.getTranslation("runtime.scenes.update.phase." + phase.name().toLowerCase()));
    }
    @Override
    public void onStage(String stage) {
        super.onStage(stage);
        totalDownloaded.set(0);
        totalSize.set(0);
        lastUpdateTime.set(System.currentTimeMillis());
        lastDownloaded.set(0);
        addLog.accept(application.getTranslation("runtime.scenes.update.stage." + stage));
        ContextHelper.runInFxThreadStatic(this::resetProgressDisplay);
    }

    @Override
    public void onCanCancel(Runnable cancel) {
        super.onCanCancel(cancel);
        cancelCallback = cancel;
    }

    @Override
    public void onTotalDownload(long total) {
        super.onTotalDownload(total);
        totalSize.set(total);
    }

    @Override
    public void onCurrentDownloaded(long current) {
        super.onCurrentDownloaded(current);
        updateProgress(totalDownloaded.addAndGet(current));
    }

    private void resetProgressDisplay() {
        progressBar.progressProperty().setValue(0);
        remaining.setText("");
    }


    private void updateProgress(long newValue) {
        long total = totalSize.get();
        double progress = total <= 0 ? 0.0 : Math.min(1.0, (double) newValue / total);
        long lastTime = lastUpdateTime.get();
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastTime >= 130) {
            double bytesSpeed = (double) (newValue - lastDownloaded.get()) / (double) (currentTime - lastTime) * 1000.0;
            String speedFormat = "%.1f".formatted(bytesSpeed * 8 / (1000.0 * 1000.0));
            long bytesLeft = Math.max(0, total - newValue);
            String eta = bytesSpeed > 1 && bytesLeft > 0
                    ? formatDuration((long) Math.ceil(bytesLeft / bytesSpeed)) : "";
            ContextHelper.runInFxThreadStatic(() -> {
                progressBar.progressProperty().set(progress);
                volume.setText("%.1f/%.1f MB".formatted((double) newValue / (1024.0 * 1024.0),
                                                           (double) totalSize.get() / (1024.0 * 1024.0)));
                speed.setText(speedFormat);
                remaining.setText(eta.isBlank() ? "" : application.getTranslation(
                        "runtime.scenes.update.remaining", "Осталось: %s").formatted(eta));
            });
            lastUpdateTime.set(currentTime);
            lastDownloaded.set(newValue);
        } else {
            ContextHelper.runInFxThreadStatic(() -> progressBar.progressProperty().set(progress));
        }
    }

    private static String formatDuration(long seconds) {
        long minutes = seconds / 60;
        long remainder = seconds % 60;
        return minutes > 0 ? "%d:%02d".formatted(minutes, remainder) : "%d с".formatted(remainder);
    }

    public void cancel() {
        Runnable cancel = cancelCallback;
        if (cancel != null) cancel.run();
    }
}
