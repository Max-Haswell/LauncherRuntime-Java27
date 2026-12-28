package pro.gravit.launcher.gui.core.utils;

import javafx.animation.FadeTransition;
import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import pro.gravit.launcher.gui.DesignConstants;
import pro.gravit.launcher.gui.core.JavaFXApplication;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URL;
import java.nio.file.NoSuchFileException;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

public class JavaFxUtils {
    private static final Logger logger = LoggerFactory.getLogger(JavaFxUtils.class);
    private static final Map<ImageView, AtomicLong> avatarRequestVersions = new WeakHashMap<>();

    private JavaFxUtils() {

    }

    public static boolean putAvatarToImageView(JavaFXApplication application, String username, ImageView imageView) {
        int width = (int) imageView.getFitWidth();
        int height = (int) imageView.getFitHeight();
        Image head = application.skinManager.getScaledFxSkinHead(username, width, height);
        if (head == null) return false;
        imageView.setImage(head);
        return true;
    }

    public static void putAvatarToImageViewAsync(JavaFXApplication application, String username,
            ImageView imageView, Image fallback) {
        if (username == null || username.isBlank() || imageView == null) return;
        final AtomicLong requestVersion;
        final long currentRequest;
        synchronized (avatarRequestVersions) {
            requestVersion = avatarRequestVersions.computeIfAbsent(imageView, ignored -> new AtomicLong());
            currentRequest = requestVersion.incrementAndGet();
        }
        int width = (int) imageView.getFitWidth();
        int height = (int) imageView.getFitHeight();
        if (width <= 0 || height <= 0) return;
        CompletableFuture.supplyAsync(() -> application.skinManager.getScaledSkinHead(username, width, height),
                application.workers).whenComplete((head, error) -> {
            if (error != null) {
                logger.debug("Could not load avatar ({}).", error.getClass().getSimpleName());
                return;
            }
            Platform.runLater(() -> {
                synchronized (avatarRequestVersions) {
                    AtomicLong latestRequest = avatarRequestVersions.get(imageView);
                    if (latestRequest != requestVersion || latestRequest.get() != currentRequest) return;
                }
                if (!username.equals(application.authService.getUsername())) return;
                if (head == null) {
                    if (fallback != null) imageView.setImage(fallback);
                    return;
                }
                imageView.setImage(SkinUtils.convertToFxImage(head));
            });
        });
    }

    public static void setRadius(Region node, double radius) {
        setRadius(node, radius, radius);
    }

    public static void setRadius(Region node, double width, double height) {
        Rectangle r = new Rectangle(30, 30);
        r.setArcWidth(width);
        r.setArcHeight(height);
        node.setClip(r); // Or setShape (?)
        node.widthProperty().addListener(p -> r.setWidth(node.getWidth()));
        node.heightProperty().addListener(p -> r.setHeight(node.getHeight()));
    }

    public static void setStaticRadius(ImageView node, double radius) {
        setStaticRadius(node, radius, radius);
    }

    public static void setStaticRadius(ImageView node, double width, double height) {
        Rectangle r = new Rectangle(node.getFitWidth(), node.getFitHeight());
        r.setArcWidth(width);
        r.setArcHeight(height);
        node.setClip(r);
    }

    public static URL getStyleUrl(String url) throws IOException {
        URL globalCss;
        try {
            globalCss = JavaFXApplication.getResourceURL(url+".bss");
        } catch (FileNotFoundException | NoSuchFileException e) {
            globalCss = JavaFXApplication.getResourceURL(url+".css");
        }
        return globalCss;
    }

    public static FadeTransition fade(Node region, double delay, double from, double to,
            EventHandler<ActionEvent> onFinished) {
        FadeTransition fadeTransition = new FadeTransition(Duration.millis(DesignConstants.FADE_TRANSITION_MS), region);
        if (onFinished != null) fadeTransition.setOnFinished(onFinished);
        fadeTransition.setDelay(Duration.millis(delay));
        fadeTransition.setFromValue(from);
        fadeTransition.setToValue(to);
        fadeTransition.play();
        return fadeTransition;
    }
}
