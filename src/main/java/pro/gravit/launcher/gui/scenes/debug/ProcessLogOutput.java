package pro.gravit.launcher.gui.scenes.debug;

import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.impl.ContextHelper;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProcessLogOutput extends LauncherBackendAPI.RunCallback {
    static final int MAX_LENGTH = 4 * 1024 * 1024;
    private static final int DISPLAY_LENGTH = 512 * 1024;
    private static final Pattern LEVEL = Pattern.compile("\\b(INFO|ERROR|WARN)\\b");
    private final TextFlow output;
    private final ScrollPane scrollPane;
    private final Object syncObject = new Object();
    private final StringBuilder logHistory = new StringBuilder();
    private String pendingText = "";
    private boolean isOutputRunned;
    private volatile boolean followOutput = true;
    private Runnable terminateProcessCallback;
    private final boolean exitWhenStarted;
    final AtomicBoolean isReadyToExit = new AtomicBoolean();
    private final AtomicBoolean isRunned = new AtomicBoolean();
    private final AtomicBoolean isAttached = new AtomicBoolean(true);

    public ProcessLogOutput(TextFlow output, ScrollPane scrollPane, boolean exitWhenStarted) {
        this.output = output;
        this.scrollPane = scrollPane;
        this.exitWhenStarted = exitWhenStarted;
        scrollPane.setVvalue(1.0);
        scrollPane.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (event.getDeltaY() < 0) followOutput = false;
            else if (event.getDeltaY() > 0 && scrollPane.getVvalue() >= 0.85) followOutput = true;
        });
        scrollPane.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED,
                event -> followOutput = scrollPane.getVvalue() >= 0.98);
    }

    public String getText() {
        synchronized (syncObject) {
            return logHistory.toString();
        }
    }

    public void clear() {
        synchronized (syncObject) {
            logHistory.setLength(0);
            pendingText = "";
        }
        ContextHelper.runInFxThreadStatic(output.getChildren()::clear);
    }

    public void copyToClipboard() {
        ClipboardContent clipboardContent = new ClipboardContent();
        clipboardContent.putString(getText());
        Clipboard.getSystemClipboard().setContent(clipboardContent);
    }

    public void append(String text) {
        if (text == null || text.isEmpty()) return;
        boolean needRun = false;
        synchronized (syncObject) {
            logHistory.append(text);
            if (logHistory.length() > MAX_LENGTH) {
                logHistory.delete(0, logHistory.length() - MAX_LENGTH);
            }
            pendingText += text;
            if (!isOutputRunned) {
                needRun = true;
                isOutputRunned = true;
            }
        }
        if (needRun) {
            ContextHelper.runInFxThreadStatic(() -> {
                String toRender;
                String history;
                synchronized (syncObject) {
                    toRender = pendingText;
                    pendingText = "";
                    isOutputRunned = false;
                    history = logHistory.length() > DISPLAY_LENGTH
                            ? logHistory.substring(logHistory.length() - DISPLAY_LENGTH)
                            : null;
                }
                if (history != null) {
                    output.getChildren().clear();
                    appendStyled(history);
                } else {
                    appendStyled(toRender);
                }
                if (followOutput) javafx.application.Platform.runLater(() -> scrollPane.setVvalue(1.0));
                synchronized (syncObject) {
                    if (!pendingText.isEmpty() && !isOutputRunned) {
                        isOutputRunned = true;
                        ContextHelper.runInFxThreadStatic(this::flushPending);
                    }
                }
            });
        }
    }

    private void flushPending() {
        String toRender;
        String history;
        synchronized (syncObject) {
            toRender = pendingText;
            pendingText = "";
            isOutputRunned = false;
            history = logHistory.length() > DISPLAY_LENGTH
                    ? logHistory.substring(logHistory.length() - DISPLAY_LENGTH)
                    : null;
        }
        if (history != null) {
            output.getChildren().clear();
            appendStyled(history);
        } else {
            appendStyled(toRender);
        }
        if (followOutput) javafx.application.Platform.runLater(() -> scrollPane.setVvalue(1.0));
    }

    private void appendStyled(String value) {
        Matcher matcher = LEVEL.matcher(value);
        int position = 0;
        while (matcher.find()) {
            if (matcher.start() > position) addText(value.substring(position, matcher.start()), "#E3EAF0", false);
            String level = matcher.group();
            String color = switch (level) {
                case "INFO" -> "#48D792";
                case "ERROR" -> "#FF6969";
                case "WARN" -> "#FFD166";
                default -> "#E3EAF0";
            };
            addText(level, color, true);
            position = matcher.end();
        }
        if (position < value.length()) addText(value.substring(position), "#E3EAF0", false);
    }

    private void addText(String value, String color, boolean bold) {
        if (value.isEmpty()) return;
        Text text = new Text(value);
        text.setStyle("-fx-fill: " + color + "; -fx-font-weight: " + (bold ? "bold" : "normal") + ";");
        output.getChildren().add(text);
    }

    @Override
    public void onStarted() {
        super.onStarted();
        isRunned.set(true);
    }

    @Override
    public void onCanTerminate(Runnable terminate) {
        super.onCanTerminate(terminate);
        terminateProcessCallback = terminate;
    }

    @Override
    public void onFinished(int code) {
        super.onFinished(code);
        isRunned.set(false);
        if (!isAttached.get()) return;
        append(String.format("\nProcess finished with exit code %s\n", code));
    }

    @Override
    public void onNormalOutput(byte[] buf, int offset, int size) {
        super.onNormalOutput(buf, offset, size);
        if (!isAttached.get()) return;
        append(new String(buf, offset, size));
    }

    @Override
    public void onErrorOutput(byte[] buf, int offset, int size) {
        super.onErrorOutput(buf, offset, size);
        if (!isAttached.get()) return;
        append(new String(buf, offset, size));
    }

    public void terminate() {
        if (terminateProcessCallback != null) terminateProcessCallback.run();
    }

    public void detach() {
        isAttached.set(false);
    }

    @Override
    public void onReadyToExit() {
        isReadyToExit.set(true);
        if (exitWhenStarted) JavaFXApplication.getInstance().getMainStage().close();
    }
}
