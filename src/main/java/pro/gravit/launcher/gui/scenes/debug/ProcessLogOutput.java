package pro.gravit.launcher.gui.scenes.debug;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.concurrent.Worker;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.web.WebView;
import javafx.util.Duration;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.gui.core.JavaFXApplication;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.CoderResult;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProcessLogOutput extends LauncherBackendAPI.RunCallback {
    static final int MAX_LENGTH = 4 * 1024 * 1024;
    private static final int DISPLAY_LENGTH = 512 * 1024;
    private static final Pattern LEVEL = Pattern.compile("\\b(INFO|ERROR|WARN)\\b");
    private static final String PAGE = """
            <!doctype html><html><head><meta charset=\"UTF-8\"><style>
            html,body{margin:0;width:100%;height:100%;background:#142231;color:#f7f9fc}
            body{overflow:auto;font:13px 'Cascadia Mono','Consolas',monospace;line-height:1.35}
            pre{box-sizing:border-box;margin:0;padding:4px 8px;white-space:pre-wrap;overflow-wrap:anywhere;user-select:text;-webkit-user-select:text}
            ::selection{background:rgba(72,215,146,.6);color:white}
            </style><script>window.__follow=true;window.addEventListener('scroll',function(){window.__follow=(window.innerHeight+window.scrollY>=document.body.scrollHeight-12)})</script>
            </head><body><pre id=\"log\"></pre></body></html>
            """;

    private final WebView output;
    private final Object syncObject = new Object();
    private final StringBuilder logHistory = new StringBuilder();
    private final StringBuilder pendingText = new StringBuilder();
    private final StreamDecoder stdoutDecoder = new StreamDecoder();
    private final StreamDecoder stderrDecoder = new StreamDecoder();
    private final PauseTransition flushTimer = new PauseTransition(Duration.millis(100));
    private final ChangeListener<Worker.State> loadStateListener;
    private volatile boolean pageReady;
    private Runnable terminateProcessCallback;
    private final boolean exitWhenStarted;
    final AtomicBoolean isReadyToExit = new AtomicBoolean();
    private final AtomicBoolean isRunned = new AtomicBoolean();
    private final AtomicBoolean isAttached = new AtomicBoolean(true);

    private static final class StreamDecoder {
        private CharsetDecoder decoder = newDecoder();
        private byte[] pending = new byte[0];

        private static CharsetDecoder newDecoder() {
            return Charset.defaultCharset().newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE);
        }

        synchronized String decode(byte[] bytes, int offset, int length, boolean endOfInput) {
            ByteBuffer input = ByteBuffer.allocate(pending.length + length);
            input.put(pending);
            if (length > 0) input.put(bytes, offset, length);
            input.flip();
            int capacity = Math.max(16, (int) Math.ceil(input.remaining() * decoder.maxCharsPerByte()) + 4);
            CharBuffer output = CharBuffer.allocate(capacity);
            CoderResult result = decoder.decode(input, output, endOfInput);
            if (result.isError()) {
                try {
                    result.throwException();
                } catch (java.nio.charset.CharacterCodingException impossible) {
                    throw new IllegalStateException("Could not decode process output", impossible);
                }
            }
            if (endOfInput) {
                result = decoder.flush(output);
                if (result.isError()) {
                    try {
                        result.throwException();
                    } catch (java.nio.charset.CharacterCodingException impossible) {
                        throw new IllegalStateException("Could not flush process output decoder", impossible);
                    }
                }
                decoder = newDecoder();
                pending = new byte[0];
            } else {
                pending = new byte[input.remaining()];
                input.get(pending);
            }
            output.flip();
            return output.toString();
        }

        synchronized void reset() {
            decoder = newDecoder();
            pending = new byte[0];
        }
    }

    public ProcessLogOutput(WebView output, boolean exitWhenStarted) {
        this.output = output;
        this.exitWhenStarted = exitWhenStarted;
        flushTimer.setOnFinished(event -> flushPending());
        loadStateListener = (observable, oldState, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                pageReady = true;
                flushPending();
            }
        };
        output.getEngine().getLoadWorker().stateProperty().addListener(loadStateListener);
        output.getEngine().loadContent(PAGE, "text/html");
    }

    public String getText() {
        synchronized (syncObject) {
            return logHistory.toString();
        }
    }

    public void clear() {
        synchronized (syncObject) {
            logHistory.setLength(0);
            pendingText.setLength(0);
        }
        runOnFx(() -> {
            if (pageReady) output.getEngine().executeScript("document.getElementById('log').innerHTML='';window.scrollTo(0,0);window.__follow=true;");
        });
    }

    public void copyToClipboard() {
        ClipboardContent clipboardContent = new ClipboardContent();
        clipboardContent.putString(getText());
        Clipboard.getSystemClipboard().setContent(clipboardContent);
    }

    public void append(String text) {
        if (text == null || text.isEmpty()) return;
        synchronized (syncObject) {
            logHistory.append(text);
            if (logHistory.length() > MAX_LENGTH) logHistory.delete(0, logHistory.length() - MAX_LENGTH);
            pendingText.append(text);
            if (pendingText.length() > DISPLAY_LENGTH) {
                pendingText.delete(0, pendingText.length() - DISPLAY_LENGTH);
            }
        }
        runOnFx(() -> {
            if (pageReady) flushTimer.playFromStart();
        });
    }

    private void flushPending() {
        if (!Platform.isFxApplicationThread()) {
            runOnFx(this::flushPending);
            return;
        }
        if (!pageReady) return;
        final String html;
        final boolean replace;
        synchronized (syncObject) {
            if (pendingText.isEmpty()) return;
            String history = logHistory.length() > DISPLAY_LENGTH
                    ? logHistory.substring(logHistory.length() - DISPLAY_LENGTH) : null;
            replace = history != null;
            html = colorize(replace ? history : pendingText.toString());
            pendingText.setLength(0);
        }
        String safeHtml = escapeJavaScript(html);
        String action = replace
                ? "document.getElementById('log').innerHTML='" + safeHtml + "';"
                : "document.getElementById('log').insertAdjacentHTML('beforeend','" + safeHtml + "');";
        action += "if(window.__follow){window.scrollTo(0,document.body.scrollHeight);}";
        output.getEngine().executeScript(action);
        synchronized (syncObject) {
            if (!pendingText.isEmpty()) runOnFx(() -> flushTimer.playFromStart());
        }
    }

    private String colorize(String text) {
        Matcher matcher = LEVEL.matcher(text);
        StringBuilder html = new StringBuilder(text.length() + 128);
        int position = 0;
        while (matcher.find()) {
            html.append(escapeHtml(text.substring(position, matcher.start())));
            String color = switch (matcher.group()) {
                case "INFO" -> "#48e08f";
                case "ERROR" -> "#ff5d62";
                case "WARN" -> "#ffd166";
                default -> "#f1f5f9";
            };
            html.append("<span style=\"color:").append(color).append(";font-weight:700\">")
                    .append(matcher.group()).append("</span>");
            position = matcher.end();
        }
        html.append(escapeHtml(text.substring(position)));
        return html.toString();
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String escapeJavaScript(String text) {
        return text.replace("\\", "\\\\").replace("'", "\\'")
                .replace("\r", "\\r").replace("\n", "\\n")
                .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private static void runOnFx(Runnable runnable) {
        if (Platform.isFxApplicationThread()) runnable.run();
        else Platform.runLater(runnable);
    }

    @Override
    public void onStarted() {
        super.onStarted();
        stdoutDecoder.reset();
        stderrDecoder.reset();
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
        if (isAttached.get()) {
            append(stdoutDecoder.decode(new byte[0], 0, 0, true));
            append(stderrDecoder.decode(new byte[0], 0, 0, true));
            append(String.format("\nProcess finished with exit code %s\n", code));
        }
    }

    @Override
    public void onNormalOutput(byte[] buf, int offset, int size) {
        super.onNormalOutput(buf, offset, size);
        if (isAttached.get()) append(stdoutDecoder.decode(buf, offset, size, false));
    }

    @Override
    public void onErrorOutput(byte[] buf, int offset, int size) {
        super.onErrorOutput(buf, offset, size);
        if (isAttached.get()) append(stderrDecoder.decode(buf, offset, size, false));
    }

    public void terminate() {
        if (terminateProcessCallback != null) terminateProcessCallback.run();
    }

    public void detach() {
        if (!isAttached.getAndSet(false)) return;
        pageReady = false;
        runOnFx(() -> {
            flushTimer.stop();
            output.getEngine().getLoadWorker().stateProperty().removeListener(loadStateListener);
        });
    }

    @Override
    public void onReadyToExit() {
        isReadyToExit.set(true);
        if (exitWhenStarted) JavaFXApplication.getInstance().getMainStage().close();
    }
}
