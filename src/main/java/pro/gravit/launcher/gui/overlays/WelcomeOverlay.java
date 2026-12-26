package pro.gravit.launcher.gui.overlays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.DesignConstants;
import pro.gravit.launcher.gui.core.impl.FxOverlay;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.utils.JavaFxUtils;

public class WelcomeOverlay extends FxOverlay {

    private static final Logger logger =
            LoggerFactory.getLogger(WelcomeOverlay.class);

    private Image originalImage;
    public WelcomeOverlay(JavaFXApplication application) {
        super("overlay/welcome/welcome.fxml", application);
    }

    @Override
    public String getName() {
        return "welcome";
    }

    @Override
    protected void doInit() {
        reset();
    }

    @Override
    public void reset() {
        LookupHelper.<Label>lookupIfPossible(layout, "#playerName")
                    .ifPresent((e) -> e.textProperty().bind(application.authService.username));
        LookupHelper.<ImageView>lookupIfPossible(layout, "#playerHead").ifPresent((h) -> {
            try {
                JavaFxUtils.setStaticRadius(h, DesignConstants.AVATAR_IMAGE_RADIUS);
                if (originalImage == null) originalImage = h.getImage();
                JavaFxUtils.putAvatarToImageViewAsync(application, application.authService.getUsername(), h,
                        originalImage);
            } catch (Throwable e) {
                logger.warn("Skin head error");
            }
        });
    }
}