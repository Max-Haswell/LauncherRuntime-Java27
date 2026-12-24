package pro.gravit.launcher.gui.scenes.debug;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.text.TextFlow;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.gui.components.BasicUserControls;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;

import java.io.EOFException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DebugScene extends FxScene {
    private static final String HASTEBIN_ENDPOINT = "https://www.toptal.com/developers/hastebin/documents";
    private static final Pattern HASTEBIN_KEY = Pattern.compile("\"key\"\\s*:\\s*\"([A-Za-z0-9_-]+)\"");
    private volatile ProcessLogOutput processLogOutput;
    private TextFlow output;
    private ScrollPane outputScroll;
    private ButtonBase uploadButton;

    public DebugScene(JavaFXApplication application) {
        super("scenes/debug/debug.fxml", application);
        this.isResetOnShow = true;
        this._basicUserControlConstructor = DebugBasicUserControls::new;
    }

    @Override
    protected void doInit() {
        outputScroll = LookupHelper.<ScrollPane>lookupIfPossible(layout, "#outputScroll").orElse(null);
        output = LookupHelper.<TextFlow>lookupIfPossible(layout, "#output").orElseGet(() -> {
            TextFlow fallback = new TextFlow();
            fallback.setId("output");
            return fallback;
        });
        if (outputScroll == null) {
            outputScroll = new ScrollPane(output);
            outputScroll.setId("outputScroll");
        } else if (output.getParent() == null) {
            outputScroll.setContent(output);
        }
        outputScroll.setFitToWidth(true);
        outputScroll.setPannable(true);
        outputScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        outputScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);

        // Rebuild this scene's content in a simple vertical layout. AnchorPane constraints
        // from the old FXML allowed the log panel to expand over the toolbar on some clients.
        StackPane outputPanel = LookupHelper.<StackPane>lookupIfPossible(layout, "#output-detail")
                .orElseGet(StackPane::new);
        outputPanel.setId("output-detail");
        if (outputScroll.getParent() instanceof Pane parent) parent.getChildren().remove(outputScroll);
        outputPanel.getChildren().setAll(outputScroll);
        outputPanel.setMinHeight(0);
        VBox.setVgrow(outputPanel, Priority.ALWAYS);
        header.setMinHeight(86);
        header.setPrefHeight(86);
        VBox content = new VBox(header, outputPanel);
        content.setFillWidth(true);
        AnchorPane.setTopAnchor(content, 0.0);
        AnchorPane.setRightAnchor(content, 0.0);
        AnchorPane.setBottomAnchor(content, 0.0);
        AnchorPane.setLeftAnchor(content, 0.0);
        layout.getChildren().setAll(content);
        processLogOutput = new ProcessLogOutput(output, outputScroll, false);
        LookupHelper.<ButtonBase>lookupIfPossible(header, "#controls", "#kill").ifPresent((x) -> x.setOnAction((e) -> {
            processLogOutput.terminate();
        }));

        uploadButton = LookupHelper.lookup(header, "#controls", "#uploadLog");
        uploadButton.setOnAction(event -> uploadLog());
        LookupHelper.<ButtonBase>lookupIfPossible(header, "#controls", "#copy").ifPresent((x) -> x.setOnAction((e) -> processLogOutput.copyToClipboard()));
        LookupHelper.<ButtonBase>lookup(header, "#back").setOnAction((e) -> {
            processLogOutput.detach();
            processLogOutput = new ProcessLogOutput(output, outputScroll, false);
            try {
                switchToBackScene();
            } catch (Exception ex) {
                errorHandle(ex);
            }
        });
        // Keep the toolbar above the log panel even when JavaFX resizes the scene.
        if (header != null) header.toFront();

    }


    private void uploadLog() {
        if (processLogOutput.getText().isBlank()) {
            application.messageManager.createNotification("Debug",
                    application.getTranslation("runtime.scenes.debug.upload.empty", "No log output to upload yet."));
            return;
        }
        application.messageManager.showApplyDialog(
                application.getTranslation("runtime.scenes.debug.upload.confirm.title", "Upload debug log?"),
                application.getTranslation("runtime.scenes.debug.upload.confirm.text",
                        "The log will be sent to Toptal Hastebin. It may contain your Windows username or file paths."),
                this::performLogUpload, () -> { }, true);
    }

    private void performLogUpload() {
        String log = processLogOutput.getText();
        uploadButton.setDisable(true);
        CompletableFuture.supplyAsync(() -> {
            try {
                return publishLog(log);
            } catch (IOException error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }, application.workers).whenComplete((link, error) -> contextHelper.runInFxThread(() -> {
            uploadButton.setDisable(false);
            if (error != null) {
                errorHandle(error instanceof java.util.concurrent.CompletionException && error.getCause() != null
                        ? error.getCause() : error);
                return;
            }
            showUploadedLink(link);
        }));
    }

    private String publishLog(String log) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(HASTEBIN_ENDPOINT).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        byte[] data = log.getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(data.length);
        try {
            try (var output = connection.getOutputStream()) {
                output.write(data);
            }
            int status = connection.getResponseCode();
            var stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            String response = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            if (status < 200 || status >= 300) throw new IOException("Hastebin returned HTTP " + status + ": " + response);
            Matcher matcher = HASTEBIN_KEY.matcher(response);
            if (!matcher.find()) throw new IOException("Hastebin response did not contain a document key");
            return "https://www.toptal.com/developers/hastebin/" + matcher.group(1);
        } finally {
            connection.disconnect();
        }
    }

    private void showUploadedLink(String link) {
        ButtonType copyButton = new ButtonType(
                application.getTranslation("runtime.scenes.debug.upload.copy", "Copy link"), ButtonBar.ButtonData.OTHER);
        Alert alert = new Alert(Alert.AlertType.INFORMATION,
                application.getTranslation("runtime.scenes.debug.upload.body", "Send this link to support."),
                copyButton, ButtonType.CLOSE);
        alert.setTitle(application.getTranslation("runtime.scenes.debug.upload.title", "Debug log uploaded"));
        alert.setHeaderText(application.getTranslation("runtime.scenes.debug.upload.header", "Upload complete"));
        TextField linkField = new TextField(link);
        linkField.setEditable(false);
        linkField.selectAll();
        alert.getDialogPane().setContent(linkField);
        alert.getDialogPane().lookupButton(copyButton).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(link);
            Clipboard.getSystemClipboard().setContent(content);
        });
        alert.showAndWait();
    }

    @Override
    public void reset() {
        processLogOutput.clear();
    }

    public void run(LauncherBackendAPI.ReadyProfile readyProfile) {
        try {
            readyProfile.run(processLogOutput);
        } catch (Throwable e) {
            errorHandle(e);
        }
    }

    public void append(String text) {
        processLogOutput.append(text);
    }

    @Override
    public void errorHandle(Throwable e) {
        if (!(e instanceof EOFException)) {
            processLogOutput.append(e.toString());
        }
    }

    @Override
    public String getName() {
        return "debug";
    }

    private class DebugBasicUserControls extends BasicUserControls {

        public DebugBasicUserControls(Pane layout, JavaFXApplication application) {
            super(layout, application);
        }

        @Override
        protected void onExit() {
            if(processLogOutput == null || processLogOutput.isReadyToExit.get()) {
                super.onExit();
            }
            else {
                application.messageManager.showApplyDialog(
                        application.getTranslation("runtime.scenes.debug.forceExitDialog.header"),
                        application.getTranslation("runtime.scenes.debug.forceExitDialog.description"),
                        () -> {
                            processLogOutput.terminate();
                            super.onExit();
                        }, () -> {}, true);
            }
        }
    }
}
