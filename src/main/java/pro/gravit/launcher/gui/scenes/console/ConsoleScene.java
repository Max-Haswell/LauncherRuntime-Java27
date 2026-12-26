package pro.gravit.launcher.gui.scenes.console;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.event.ActionEvent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.Pane;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.runtime.managers.ConsoleManager;
import pro.gravit.utils.helper.LogHelper;

public class ConsoleScene extends FxScene {

    private static final Logger logger =
            LoggerFactory.getLogger(ConsoleScene.class);

    private static final long MAX_LENGTH = 16384;
    private TextField commandLine;
    private TextArea output;

    public ConsoleScene(JavaFXApplication application) {
        super("scenes/console/console.fxml", application);
    }

    @Override
    protected void doInit() {
        output = LookupHelper.<TextArea>lookupIfPossible(layout, "#output").orElseGet(() -> {
            logger.warn("Console FXML is missing #output; creating a fallback text area");
            TextArea fallback = new TextArea();
            fallback.setId("output");
            fallback.setEditable(false);
            Pane container = LookupHelper.<Pane>lookupIfPossible(layout, "#output-detail").orElse(layout);
            container.getChildren().add(fallback);
            return fallback;
        });
        commandLine = LookupHelper.lookup(layout, "#commandInput");
        LogHelper.addOutput(this::append, LogHelper.OutputTypes.PLAIN);
        commandLine.setOnAction(this::send);
        LookupHelper.<ButtonBase>lookup(layout, "#send").setOnAction(this::send);
    }

    @Override
    public void reset() {
        output.clear();
        commandLine.clear();
        commandLine.getStyleClass().removeAll("InputError");
    }

    @Override
    public String getName() {
        return "console";
    }

    private void send(ActionEvent ignored) {
        String command = commandLine.getText();
        commandLine.clear();
        try {
            ConsoleManager.handler.evalNative(command, false);
            commandLine.getStyleClass().removeAll("InputError");
        } catch (Exception ex) {
            logger.error("", ex);
            commandLine.getStyleClass().add("InputError");
        }
    }

    private void append(String text) {
        if (text == null || text.isEmpty()) return;
        String addition = text + "\n";
        if (addition.length() > MAX_LENGTH) addition = addition.substring(addition.length() - (int) MAX_LENGTH);
        final String boundedAddition = addition;
        contextHelper.runInFxThread(() -> {
            int overflow = output.getLength() + boundedAddition.length() - (int) MAX_LENGTH;
            if (overflow > 0) {
                output.deleteText(0, Math.min(output.getLength(), overflow));
            }
            output.appendText(boundedAddition);
        });
    }
}