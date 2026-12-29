package pro.gravit.launcher.gui.scenes.debug;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.web.WebView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.AnchorPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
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
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.concurrent.CompletableFuture;

public class DebugScene extends FxScene {
    private static final String PASTE_ENDPOINT = "https://paste.rs/";
    private static final int MAX_PASTE_RESPONSE_BYTES = 16 * 1024;
    private static final DateTimeFormatter DIAGNOSTIC_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private volatile ProcessLogOutput processLogOutput;
    private WebView output;
    private ButtonBase uploadButton;

    public DebugScene(JavaFXApplication application) {
        super("scenes/debug/debug.fxml", application);
        this.isResetOnShow = true;
        this._basicUserControlConstructor = DebugBasicUserControls::new;
    }

    @Override
    protected void doInit() {
        // FXML is loaded on a worker thread; WebView/WebEngine must only be constructed
        // on the JavaFX application thread, so create it here rather than in the FXML file.
        output = new WebView();
        output.setId("output");
        output.setStyle("-fx-background-color: #142231;");
        output.setContextMenuEnabled(false);
        output.setOnContextMenuRequested(event -> {
            Object selected = output.getEngine().executeScript("window.getSelection().toString()");
            if (!(selected instanceof String text) || text.isBlank()) return;
            MenuItem copy = new MenuItem(application.getTranslation(
                    "runtime.scenes.debug.context.copy", "Copy"));
            copy.setOnAction(action -> {
                ClipboardContent content = new ClipboardContent();
                content.putString(text);
                Clipboard.getSystemClipboard().setContent(content);
            });
            ContextMenu contextMenu = new ContextMenu(copy);
            contextMenu.show(output, event.getScreenX(), event.getScreenY());
            event.consume();
        });

        // Rebuild this scene with explicit top and bottom anchors. Keep the toolbar at
        // the top and reserve the remaining area for the scrollable output.
        StackPane outputPanel = LookupHelper.<StackPane>lookupIfPossible(layout, "#output-detail")
                .orElseGet(StackPane::new);
        outputPanel.setId("output-detail");
        if (output.getParent() instanceof Pane parent) parent.getChildren().remove(output);
        outputPanel.getChildren().setAll(output);
        outputPanel.setMinHeight(0);
        header.setMinHeight(86);
        header.setPrefHeight(86);
        layout.getChildren().setAll(outputPanel, header);
        AnchorPane.setTopAnchor(header, 0.0);
        AnchorPane.setLeftAnchor(header, 0.0);
        AnchorPane.setRightAnchor(header, 0.0);
        AnchorPane.setTopAnchor(outputPanel, 86.0);
        AnchorPane.setLeftAnchor(outputPanel, 6.0);
        AnchorPane.setRightAnchor(outputPanel, 6.0);
        AnchorPane.setBottomAnchor(outputPanel, 18.0);
        header.toFront();
        processLogOutput = new ProcessLogOutput(output, false);
        LookupHelper.<ButtonBase>lookupIfPossible(header, "#controls", "#kill").ifPresent((x) -> x.setOnAction((e) -> {
            processLogOutput.terminate();
        }));

        uploadButton = LookupHelper.lookup(header, "#controls", "#uploadLog");
        uploadButton.setOnAction(event -> uploadLog());
        ButtonBase projectSupport = LookupHelper.lookup(header, "#projectSupport");
        projectSupport.setVisible(application.guiModuleConfig.supportURL != null
                && !application.guiModuleConfig.supportURL.isBlank());
        projectSupport.setOnAction(event -> application.openURL(application.guiModuleConfig.supportURL));
        LookupHelper.<ButtonBase>lookupIfPossible(header, "#controls", "#copy").ifPresent((x) -> x.setOnAction((e) -> processLogOutput.copyToClipboard()));
        LookupHelper.<ButtonBase>lookup(header, "#back").setOnAction((e) -> {
            processLogOutput.detach();
            processLogOutput = new ProcessLogOutput(output, false);
            try {
                switchToBackScene();
            } catch (Exception ex) {
                errorHandle(ex);
            }
        });
    }


    private void uploadLog() {
        if (processLogOutput.getText().isBlank()) {
            application.messageManager.createNotification("Debug",
                    application.getTranslation("runtime.scenes.debug.upload.empty", "No log output to upload yet."));
            return;
        }
        String sanitized = sanitizeLogForSharing(processLogOutput.getText());
        ButtonType uploadType = new ButtonType(
                application.getTranslation("runtime.scenes.debug.upload.send", "Upload sanitized log"),
                ButtonBar.ButtonData.OK_DONE);
        Alert preview = new Alert(Alert.AlertType.CONFIRMATION, "", uploadType, ButtonType.CANCEL);
        preview.setTitle(application.getTranslation("runtime.scenes.debug.upload.confirm.title", "Upload debug log?"));
        preview.setHeaderText(application.getTranslation("runtime.scenes.debug.upload.preview.title",
                "Review the report before sending it"));
        preview.setContentText(application.getTranslation("runtime.scenes.debug.upload.confirm.text",
                "The report is sanitized, but review it for private information before upload."));
        TextArea previewText = new TextArea(sanitized);
        previewText.setEditable(false);
        previewText.setWrapText(true);
        previewText.setPrefColumnCount(72);
        previewText.setPrefRowCount(18);
        preview.getDialogPane().setExpandableContent(previewText);
        preview.getDialogPane().setExpanded(true);
        preview.showAndWait().filter(uploadType::equals).ifPresent(button -> performLogUpload(sanitized));
    }

    private String sanitizeLogForSharing(String original) {
        String sanitized = original
                .replaceAll("(?im)(authorization\\s*[:=]\\s*(?:bearer\\s+)?)[^\\s,;]+", "$1[REDACTED]")
                .replaceAll("(?im)((?:access[_-]?token|refresh[_-]?token|password|passwd|secret|client[_-]?secret)\\s*[:=]\\s*)[^\\s,;]+", "$1[REDACTED]")
                .replaceAll("(?i)(C:\\\\Users\\\\)[^\\\\\\r\\n]+", "$1[REDACTED]")
                .replaceAll("(?i)(/Users/|/home/)[^/\\s]+", "$1[REDACTED]");
        return sanitized;
    }

    private void performLogUpload(String log) {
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
                Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null
                        ? error.getCause() : error;
                showUploadFailure(cause, log);
                return;
            }
            showUploadedLink(link);
        }));
    }

    private String publishLog(String log) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(PASTE_ENDPOINT).openConnection();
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
            byte[] responseBytes = stream == null ? new byte[0] : stream.readNBytes(MAX_PASTE_RESPONSE_BYTES + 1);
            if (responseBytes.length > MAX_PASTE_RESPONSE_BYTES) {
                throw new IOException("paste.rs response exceeds the size limit");
            }
            String response = new String(responseBytes, StandardCharsets.UTF_8).trim();
            if (status < 200 || status >= 300) {
                throw new IOException("paste.rs returned HTTP " + status + (response.isBlank() ? "" : ": " + response));
            }
            if (!response.matches("https://paste\\.rs/[A-Za-z0-9_-]+")) {
                throw new IOException("paste.rs returned an invalid link");
            }
            return response;
        } finally {
            connection.disconnect();
        }
    }

    private void showUploadFailure(Throwable error, String log) {
        try {
            ClipboardContent content = new ClipboardContent();
            content.putString(log);
            Clipboard.getSystemClipboard().setContent(content);
        } catch (Exception clipboardError) {
            error.addSuppressed(clipboardError);
        }
        String description = application.getTranslation("runtime.scenes.debug.upload.failed",
                "The upload failed. The full log was copied to the clipboard; paste it into a support message.");
        String detail = error.getMessage();
        if (detail != null && !detail.isBlank()) {
            detail = detail.replaceAll("(?is)<html.*", "[remote service returned an HTML error page]");
            if (detail.length() > 280) detail = detail.substring(0, 280) + "…";
            description += "\n\n" + detail;
        }
        Alert alert = new Alert(Alert.AlertType.WARNING, description, ButtonType.OK);
        alert.setTitle(application.getTranslation("runtime.scenes.debug.upload.title", "Debug log upload"));
        alert.setHeaderText(application.getTranslation("runtime.scenes.debug.upload.failed.title", "Could not upload log"));
        alert.showAndWait();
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
            append(buildDiagnosticHeader());
            readyProfile.run(processLogOutput);
        } catch (Throwable e) {
            errorHandle(e);
        }
    }

    private String buildDiagnosticHeader() {
        var profile = application.profileService.getCurrentProfile();
        String profileName = profile == null || profile.getName() == null ? "unknown" : profile.getName();
        String localTime = DIAGNOSTIC_TIME.format(Instant.now().atZone(ZoneId.systemDefault()));
        return "\n=== %s | %s ===\nProject: %s\nProfile: %s\nLauncher Java: %s (%s)\nOS: %s %s\n"
                .formatted(localTime, application.config.projectName, application.config.projectName, profileName,
                        System.getProperty("java.version", "unknown"), System.getProperty("java.vendor", "unknown"),
                        System.getProperty("os.name", "unknown"), System.getProperty("os.arch", "unknown"));
    }

    public void append(String text) {
        processLogOutput.append(text);
    }

    private String classifyFailure(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OutOfMemoryError) {
                return application.getTranslation("runtime.scenes.debug.diagnosis.memory",
                        "Memory allocation failed. Close other applications and review the client's memory settings.");
            }
            if (cause instanceof UnsupportedClassVersionError) {
                return application.getTranslation("runtime.scenes.debug.diagnosis.java",
                        "The selected Java runtime cannot run a required class. Check the bundled Java runtime selection.");
            }
            if (cause instanceof UnknownHostException || cause instanceof ConnectException) {
                return application.getTranslation("runtime.scenes.debug.diagnosis.network",
                        "A network host could not be reached. Check your connection, DNS, firewall, and the project's service status.");
            }
        }
        return application.getTranslation("runtime.scenes.debug.diagnosis.generic",
                "No known cause could be identified. Share the reviewed diagnostic log with project support.");
    }

    @Override
    public void errorHandle(Throwable e) {
        if (!(e instanceof EOFException)) {
            processLogOutput.append("\n[Launcher diagnosis] " + classifyFailure(e) + "\n" + e + "\n");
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
