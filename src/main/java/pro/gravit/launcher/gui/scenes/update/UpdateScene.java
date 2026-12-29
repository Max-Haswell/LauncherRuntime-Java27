package pro.gravit.launcher.gui.scenes.update;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.*;
import javafx.scene.layout.Pane;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;

import java.util.concurrent.CompletionException;

public class UpdateScene extends FxScene {

    private static final int MAX_UPDATE_LOG_LENGTH = 32 * 1024;
    private static final Logger logger =
            LoggerFactory.getLogger(UpdateScene.class);

    private ProgressBar progressBar;
    private Label speed;
    private Label volume;
    private Label remaining;
    private TextArea logOutput;
    private Button cancel;
    private Label speedtext;
    private Label speederr;
    private Pane speedon;

    private VisualDownloader downloader;

    public UpdateScene(JavaFXApplication application) {
        super("scenes/update/update.fxml", application);
        this.isResetOnShow = true;
    }

    @Override
    protected void doInit() {
        progressBar = LookupHelper.lookup(layout, "#progress");
        speed = LookupHelper.lookup(layout, "#speed");
        speederr = LookupHelper.lookup(layout, "#speedErr");
        speedon = LookupHelper.lookup(layout, "#speedOn");
        speedtext = LookupHelper.lookup(layout, "#speed-text");
        cancel = LookupHelper.lookup(layout, "#cancel");
        volume = LookupHelper.lookup(layout, "#volume");
        remaining = LookupHelper.lookup(layout, "#remaining");
        logOutput = LookupHelper.lookup(layout, "#outputUpdate");
        downloader = new VisualDownloader(application, progressBar, speed, volume, remaining,
                                          (log) -> contextHelper.runInFxThread(() -> addLog(log)));
        LookupHelper.<ButtonBase>lookup(layout, "#cancel").setOnAction((e) -> {
            downloader.cancel();
            try {
                switchToBackScene();
            } catch (Exception exception) {
                errorHandle(exception);
            }
            /*if (downloadStatus == DownloadStatus.DOWNLOAD && downloader.isDownload()) {
                downloader.cancel();
            } else if(downloadStatus == DownloadStatus.ERROR || downloadStatus == DownloadStatus.COMPLETE) {
                try {
                    switchToBackScene();
                } catch (Exception exception) {
                    errorHandle(exception);
                }
            }*/
        });
    }

    public LauncherBackendAPI.DownloadCallback makeDownloadCallback() {
        return downloader;
    }

    public void addLog(String string) {
        if (string == null) return;
        logger.info("Update event {}", string);
        String addition = string + "\n";
        if (addition.length() > MAX_UPDATE_LOG_LENGTH) {
            addition = addition.substring(addition.length() - MAX_UPDATE_LOG_LENGTH);
        }
        int overflow = logOutput.getLength() + addition.length() - MAX_UPDATE_LOG_LENGTH;
        if (overflow > 0) {
            logOutput.deleteText(0, Math.min(logOutput.getLength(), overflow));
        }
        logOutput.appendText(addition);
    }

    @Override
    public void reset() {
        progressBar.progressProperty().setValue(0);
        logOutput.setText("");
        volume.setText("");
        remaining.setText("");
        speed.setText("0");
        progressBar.getStyleClass().removeAll("progress");
        speederr.setVisible(false);
        speedon.setVisible(true);
    }

    @Override
    public void errorHandle(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        if (e == null) e = new IllegalStateException("Update failed without error details");
        addLog("Exception %s: %s".formatted(e.getClass(), e.getMessage() == null ? "" : e.getMessage()));
        progressBar.getStyleClass().add("progressError");
        speederr.setVisible(true);
        speedon.setVisible(false);
        logger.error("", e);
        application.showErrorDialog(application.getTranslation("runtime.scenes.update.error.title", "Client update failed"), e);
    }

    @Override
    public boolean isDisableReturnBack() {
        return true;
    }

    @Override
    public String getName() {
        return "update";
    }

    public enum DownloadStatus {
        ERROR, HASHING, REQUEST, DOWNLOAD, COMPLETE, DELETE
    }
}