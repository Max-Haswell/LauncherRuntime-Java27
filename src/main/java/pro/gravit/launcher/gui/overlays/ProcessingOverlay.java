package pro.gravit.launcher.gui.overlays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Labeled;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.impl.FxOverlay;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxStage;
import pro.gravit.launcher.gui.core.impl.ContextHelper;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class ProcessingOverlay extends FxOverlay {

    private static final Logger logger =
            LoggerFactory.getLogger(ProcessingOverlay.class);

    private Labeled description;

    public ProcessingOverlay(JavaFXApplication application) {
        super("overlay/processing/processing.fxml", application);
    }

    @Override
    public String getName() {
        return "processing";
    }

    @Override
    protected void doInit() {
        // spinner = LookupHelper.lookup(pane, "#spinner"); //TODO: DrLeonardo?
        description = LookupHelper.lookup(layout, "#description");
    }

    @Override
    public void reset() {
        description.textProperty().unbind();
        description.getStyleClass().remove("error");
        description.setText("...");
    }

    public void errorHandle(Throwable e) {
        if (e == null) e = new IllegalStateException("Request failed without error details");
        super.errorHandle(e);
        description.textProperty().unbind();
        description.getStyleClass().add("error");
        description.setText(e.toString());
    }

    public final <T> void processRequest(FxStage stage, String message, CompletableFuture<T> request,
            Consumer<T> onSuccess, EventHandler<ActionEvent> onError) {
        processRequest(stage, message, request, onSuccess, null, onError);
    }

    public final <T> void processRequest(FxStage stage, String message, CompletableFuture<T> request,
            Consumer<T> onSuccess, Consumer<Throwable> onException, EventHandler<ActionEvent> onError) {
        try {
            ContextHelper.runInFxThreadStatic(() -> show(stage, (e) -> {
                description.setText(message);
                request.whenComplete((result, error) -> ContextHelper.runInFxThreadStatic(() -> {
                    if (error == null) {
                        try {
                            logger.trace("RequestFuture complete normally");
                            onSuccess.accept(result);
                            hide(0, null);
                        } catch (Throwable callbackError) {
                            errorHandle(callbackError);
                            hide(1500, onError);
                        }
                    } else {
                        try {
                            if (onException != null) onException.accept(error);
                            else errorHandle(error);
                        } catch (Throwable callbackError) {
                            errorHandle(callbackError);
                        }
                        hide(1500, onError);
                    }
                }));
            }));
        } catch (Exception e) {
            ContextHelper.runInFxThreadStatic(() -> errorHandle(e));
        }
    }
}