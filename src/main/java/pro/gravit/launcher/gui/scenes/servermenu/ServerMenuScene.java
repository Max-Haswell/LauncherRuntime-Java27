package pro.gravit.launcher.gui.scenes.servermenu;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.event.EventHandler;
import javafx.util.Duration;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pro.gravit.launcher.core.api.features.ProfileFeatureAPI;
import pro.gravit.launcher.runtime.client.ServerPinger;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.components.UserBlock;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.gui.scenes.interfaces.SceneSupportUserBlock;

import java.util.*;
import java.util.concurrent.CompletableFuture;

public class ServerMenuScene extends FxScene implements SceneSupportUserBlock {
    private static final Logger logger =
            LoggerFactory.getLogger(ServerMenuScene.class);

    private UserBlock userBlock;
    private List<ProfileFeatureAPI.ClientProfile> profiles = List.of();
    private TextField profileSearch;
    private Timeline pingTimeline;
    private final Set<UUID> pingInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public ServerMenuScene(JavaFXApplication application) {
        super("scenes/servermenu/servermenu.fxml", application);
    }

    @Override
    public void doInit() {
        this.userBlock = use(layout, UserBlock::new);
        LookupHelper.<ButtonBase>lookup(header, "#controls", "#settings").setOnAction((e) -> {
            try {
                switchScene(application.gui.globalSettingsScene);
            } catch (Exception exception) {
                errorHandle(exception);
            }
        });
        profileSearch = LookupHelper.lookup(layout, "#profileSearch");
        profileSearch.textProperty().addListener((observable, oldText, newText) -> renderProfiles());
        ScrollPane scrollPane = LookupHelper.lookup(layout, "#servers");
        scrollPane.setOnScroll(e -> {
            double widthContent = scrollPane.getWidth();
            double overflow = scrollPane.getContent().getBoundsInLocal().getWidth() - widthContent;
            if (overflow > 1) {
                double offset = (widthContent * 0.15 / overflow) * Math.signum(e.getDeltaY());
                scrollPane.setHvalue(Math.max(0, Math.min(1, scrollPane.getHvalue() - offset)));
                e.consume();
            }
        });
        isResetOnShow = true;
    }

    @Override
    protected void doPostInit() {
        pingTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
            if (application.getCurrentScene() == this
                    || application.getCurrentScene() == application.gui.serverInfoScene) refreshServerPings();
        }));
        pingTimeline.setCycleCount(Timeline.INDEFINITE);
        pingTimeline.play();
    }

    @Override
    public void reset() {
        profiles = application.profileService.getProfiles() == null
                ? new ArrayList<>() : new ArrayList<>(application.profileService.getProfiles());
        profiles.sort(Comparator.comparing(ProfileFeatureAPI.ClientProfile::getName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        application.serverButtonCacheService.syncProfiles(profiles);
        renderProfiles();
        refreshServerPings();
        logger.debug("ServerMenu reset profileCount={} currentProfile={}", profiles.size(),
                application.profileService.getCurrentProfile() == null
                        ? "null" : application.profileService.getCurrentProfile().getName());
        userBlock.reset();
    }

    private void renderProfiles() {
        ScrollPane scrollPane = LookupHelper.lookup(layout, "#servers");
        HBox serverList = (HBox) scrollPane.getContent();
        serverList.setSpacing(20);
        serverList.getChildren().clear();
        String query = profileSearch == null || profileSearch.getText() == null
                ? "" : profileSearch.getText().strip().toLowerCase(Locale.ROOT);
        List<ProfileFeatureAPI.ClientProfile> matching = profiles.stream()
                .filter(profile -> query.isEmpty() || (profile.getName() != null
                        && profile.getName().toLowerCase(Locale.ROOT).contains(query)))
                .toList();
        for (int index = 0; index < matching.size(); index++) {
            ProfileFeatureAPI.ClientProfile profile = matching.get(index);
            application.serverButtonCacheService.attachMenuButton(profile, serverList, index,
                    createServerButtonClickHandler(profile));
        }
        if (matching.isEmpty()) {
            javafx.scene.control.Label empty = new javafx.scene.control.Label(application.getTranslation(
                    query.isEmpty() ? "runtime.scenes.servermenu.empty" : "runtime.scenes.servermenu.search.empty",
                    query.isEmpty() ? "No profiles available." : "No profiles match your search."));
            empty.getStyleClass().add("profile-empty-state");
            serverList.getChildren().add(empty);
        }
    }

    private EventHandler<MouseEvent> createServerButtonClickHandler(ProfileFeatureAPI.ClientProfile profile) {
        return event -> {
            if (!event.getButton().equals(MouseButton.PRIMARY)) {
                return;
            }
            changeServer(profile);
            try {
                switchScene(application.gui.serverInfoScene);
            } catch (Exception e) {
                errorHandle(e);
            }
        };
    }

    private void refreshServerPings() {
        List<ProfileFeatureAPI.ClientProfile> profiles = application.profileService.getProfiles() == null
                ? List.of() : new ArrayList<>(application.profileService.getProfiles());
        for (ProfileFeatureAPI.ClientProfile profile : profiles) {
            UUID profileId = profile.getUUID();
            if (!pingInFlight.add(profileId)) continue;
            long startedAt = System.nanoTime();
            try {
                // The backend's profile-ping API caches a completed future by profile UUID.
                // Build a fresh pinger for each scheduled refresh so the server is really
                // checked again every three seconds and can recover from offline/restart states.
                CompletableFuture.supplyAsync(() -> {
                    try {
                        return new ServerPinger((pro.gravit.launcher.base.profiles.ClientProfile) profile).ping();
                    } catch (java.io.IOException error) {
                        throw new java.util.concurrent.CompletionException(error);
                    }
                }, application.workers).whenComplete((result, error) -> {
                    pingInFlight.remove(profileId);
                    if (error != null || result == null) {
                        logger.debug("Ping request failed for profile {}", profileId, error);
                        contextHelper.runInFxThread(() -> application.pingService.markUnavailable(profileId));
                        return;
                    }
                    long latencyMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
                    contextHelper.runInFxThread(() -> application.pingService.addReport(profileId, result, latencyMillis));
                });
            } catch (Throwable error) {
                pingInFlight.remove(profileId);
                logger.debug("Could not request ping for profile {}", profileId, error);
                contextHelper.runInFxThread(() -> application.pingService.markUnavailable(profileId));
            }
        }
    }

    @Override
    public UserBlock getUserBlock() {
        return userBlock;
    }

    @Override
    public String getName() {
        return "serverMenu";
    }

    private void changeServer(ProfileFeatureAPI.ClientProfile profile) {
        application.profileService.setCurrentProfile(profile);
        application.runtimeSettings.lastProfile = profile.getUUID();
    }
}
