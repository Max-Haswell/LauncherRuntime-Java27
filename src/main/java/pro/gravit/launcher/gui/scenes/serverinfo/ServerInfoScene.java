package pro.gravit.launcher.gui.scenes.serverinfo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Pane;
import pro.gravit.launcher.core.api.features.ProfileFeatureAPI;
import pro.gravit.launcher.core.backend.LauncherBackendAPIHolder;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.components.ServerButton;
import pro.gravit.launcher.gui.components.UserBlock;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.gui.scenes.interfaces.SceneSupportUserBlock;
import pro.gravit.launcher.runtime.client.DirBridge;
import pro.gravit.utils.helper.IOHelper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public class ServerInfoScene extends FxScene implements SceneSupportUserBlock {

    private static final Logger logger =
            LoggerFactory.getLogger(ServerInfoScene.class);

    private ServerButton serverButton;
    private UserBlock userBlock;

    public ServerInfoScene(JavaFXApplication application) {
        super("scenes/serverinfo/serverinfo.fxml", application);
    }

    @Override
    protected void doInit() {
        this.userBlock = use(layout, UserBlock::new);
        LookupHelper.<Button>lookup(layout, "#back").setOnAction((e) -> {
            try {
                switchToBackScene();
            } catch (Exception exception) {
                errorHandle(exception);
            }
        });

        LookupHelper.<ButtonBase>lookup(header, "#controls", "#redownloadClient").setOnAction((e) -> confirmClientRedownload());
        LookupHelper.<ButtonBase>lookup(header, "#controls", "#clientSettings").setOnAction((e) -> {
            try {
                if (application.profileService.getCurrentProfile() == null) return;
                switchScene(application.gui.optionsScene);
            } catch (Exception ex) {
                errorHandle(ex);
            }
        });
        LookupHelper.<ButtonBase>lookup(header, "#controls", "#settings").setOnAction((e) -> {
            try {
                switchScene(application.gui.settingsScene);
            } catch (Exception exception) {
                errorHandle(exception);
            }
        });
        isResetOnShow = true;
    }

    @Override
    public void reset() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        LookupHelper.<Label>lookupIfPossible(layout, "#serverName").ifPresent((e) -> e.setText(profile.getName()));
        LookupHelper.<ScrollPane>lookupIfPossible(layout, "#serverDescriptionPane").ifPresent((e) -> {
            var label = (Label) e.getContent();
            label.setText(profile.getDescription());
        });
        Pane serverButtonContainer = LookupHelper.lookup(layout, "#serverButton");
        serverButtonContainer.getChildren().clear();
        serverButton = application.serverButtonCacheService.attachServerInfoButton(profile, serverButtonContainer,
                application.getTranslation("runtime.scenes.serverinfo.serverButton.game"), e -> runClient());
        this.userBlock.reset();
    }

    private void confirmClientRedownload() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        if (profile == null) return;
        application.messageManager.showApplyDialog(
                application.getTranslation("runtime.scenes.serverinfo.redownload.title"),
                String.format(application.getTranslation("runtime.scenes.serverinfo.redownload.confirm"), profile.getName()),
                () -> {
                    try {
                        switchScene(application.gui.updateScene);
                    } catch (Exception e) {
                        errorHandle(e);
                        return;
                    }
                    CompletableFuture.runAsync(() -> {
                        try {
                            Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize();
                            Path clientDir = updatesRoot.resolve(profile.getDir()).normalize();
                            if (clientDir.equals(updatesRoot) || !clientDir.startsWith(updatesRoot)) {
                                throw new IOException("Refusing to delete a client directory outside the updates folder: " + clientDir);
                            }
                            if (java.nio.file.Files.exists(clientDir)) IOHelper.deleteDir(clientDir, true);
                        } catch (IOException e) {
                            throw new java.util.concurrent.CompletionException(e);
                        }
                    }).thenCompose(ignored -> LauncherBackendAPIHolder.getApi().downloadProfile(
                            profile,
                            LauncherBackendAPIHolder.getApi().makeClientProfileSettings(profile),
                            application.gui.updateScene.makeDownloadCallback()))
                            .thenAccept(readyProfile -> contextHelper.runInFxThread(() -> {
                                try {
                                    switchScene(application.gui.debugScene);
                                    application.gui.debugScene.run(readyProfile);
                                } catch (Exception e) {
                                    errorHandle(e);
                                }
                            }))
                            .exceptionally(error -> {
                                contextHelper.runInFxThread(() -> {
                                    try {
                                        switchScene(application.gui.serverInfoScene);
                                    } catch (Exception ignored) {
                                    }
                                    errorHandle(error);
                                });
                                return null;
                            });
                }, () -> {}, true);
    }

    private void runClient() {
        var profile = application.profileService.getCurrentProfile();
        contextHelper.runInFxThread(() -> {
            switchScene(application.gui.updateScene);
            var downloadProfile = LauncherBackendAPIHolder.getApi().downloadProfile(profile,
                                                                                   LauncherBackendAPIHolder.getApi().makeClientProfileSettings(profile),
                                                                                   application.gui.updateScene.makeDownloadCallback());
            downloadProfile.thenAccept((readyProfile) -> {
                contextHelper.runInFxThread(() -> {
                    switchScene(application.gui.debugScene);
                    application.gui.debugScene.run(readyProfile);
                }).handle((success, error) -> {
                    if(error != null) {
                        errorHandle(error);
                    }
                    return null;
                });
        }).exceptionally(e -> {
                contextHelper.runInFxThread(() -> {
                    errorHandle(e);
                });
                return null;
            });

        });
        /*application.launchService.launchClient().thenAccept((clientInstance -> {
            if (application.runtimeSettings.globalSettings.debugAllClients || clientInstance.getSettings().debug) {
                contextHelper.runInFxThread(() -> {
                    try {
                        switchScene(application.gui.debugScene);
                        application.gui.debugScene.onClientInstance(clientInstance);
                    } catch (Exception ex) {
                        errorHandle(ex);
                    }
                });
            } else {
                clientInstance.start();
                clientInstance.getOnWriteParamsFuture().thenAccept((ok) -> {
                    logger.info("Params write successful. Exit...");
                    Platform.exit();
                }).exceptionally((ex) -> {
                    contextHelper.runInFxThread(() -> errorHandle(ex));
                    return null;
                });
            }
        })).exceptionally((ex) -> {
            contextHelper.runInFxThread(() -> errorHandle(ex));
            return null;
        });*/
    }

    @Override
    public String getName() {
        return "serverinfo";
    }

    @Override
    public UserBlock getUserBlock() {
        return userBlock;
    }
}
