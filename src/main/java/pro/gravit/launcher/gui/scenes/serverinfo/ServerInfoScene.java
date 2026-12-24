package pro.gravit.launcher.gui.scenes.serverinfo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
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
import java.nio.file.Files;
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

        LookupHelper.<Button>lookup(layout, "#screenshotsFolder").setOnAction((e) -> openScreenshotsFolder());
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
        LookupHelper.<ScrollPane>lookupIfPossible(layout, "#serverDescriptionPane").ifPresent((pane) -> {
            var news = (TextArea) pane.getContent();
            if (news != null) news.setText(loadServerNews());
        });
        Pane serverButtonContainer = LookupHelper.lookup(layout, "#serverButton");
        serverButtonContainer.getChildren().clear();
        serverButton = application.serverButtonCacheService.attachServerInfoButton(profile, serverButtonContainer,
                application.getTranslation("runtime.scenes.serverinfo.serverButton.game"), e -> runClient());
        this.userBlock.reset();
    }

    private String loadServerNews() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        String profileId = profile == null ? "default" : profile.getUUID().toString();
        Path newsFile = DirBridge.dir.resolve("server-news").resolve(profileId + ".txt");
        String resourceName = "runtime/server-news/" + profileId + ".txt";
        try {
            if (Files.exists(newsFile)) return presentNews(Files.readString(newsFile, java.nio.charset.StandardCharsets.UTF_8));
            try (var stream = getClass().getClassLoader().getResourceAsStream(resourceName)) {
                if (stream != null) {
                    String initial = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    Files.createDirectories(newsFile.getParent());
                    Files.writeString(newsFile, initial, java.nio.charset.StandardCharsets.UTF_8);
                    return presentNews(initial);
                }
            }
            try (var stream = getClass().getClassLoader().getResourceAsStream("runtime/server-news.txt")) {
                if (stream != null) {
                    String initial = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    Files.createDirectories(newsFile.getParent());
                    Files.writeString(newsFile, initial, java.nio.charset.StandardCharsets.UTF_8);
                    return presentNews(initial);
                }
            }
        } catch (IOException error) {
            logger.warn("Unable to read news for profile {} from {}", profileId, newsFile, error);
        }
        return presentNews("");
    }

    private String presentNews(String news) {
        if (news == null || news.isBlank()) {
            return application.getTranslation("runtime.scenes.serverinfo.news.empty",
                    "No news has been published yet.");
        }
        return news;
    }

    private void openScreenshotsFolder() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        if (profile == null) return;
        try {
            var cachedProfile = application.runtimeSettings.profiles == null ? null
                    : application.runtimeSettings.profiles.stream()
                            .filter(candidate -> candidate.getUUID().equals(profile.getUUID()))
                            .findFirst().orElse(null);
            if (cachedProfile == null || cachedProfile.getDir() == null || cachedProfile.getDir().isBlank()) {
                throw new IOException("Не удалось определить папку клиента для выбранного профиля");
            }
            Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize();
            Path clientDir = updatesRoot.resolve(cachedProfile.getDir()).normalize();
            if (!clientDir.startsWith(updatesRoot) || clientDir.equals(updatesRoot)) {
                throw new IOException("Папка клиента находится вне каталога игровых файлов");
            }
            Path screenshotsDir = clientDir.resolve("screenshots").normalize();
            if (!screenshotsDir.startsWith(clientDir)) {
                throw new IOException("Некорректный путь к папке скриншотов");
            }
            Files.createDirectories(screenshotsDir);
            if (!java.awt.Desktop.isDesktopSupported()) {
                throw new IOException("Открытие папок не поддерживается этой системой");
            }
            java.awt.Desktop.getDesktop().open(screenshotsDir.toFile());
        } catch (Exception error) {
            logger.warn("Unable to open client screenshots folder", error);
            errorHandle(error);
        }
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
                            var cachedProfile = application.runtimeSettings.profiles == null ? null
                                    : application.runtimeSettings.profiles.stream()
                                            .filter(candidate -> candidate.getUUID().equals(profile.getUUID()))
                                            .findFirst().orElse(null);
                            if (cachedProfile == null) {
                                throw new IOException("Could not resolve local directory for profile " + profile.getUUID());
                            }
                            Path clientDir = updatesRoot.resolve(cachedProfile.getDir()).normalize();
                            if (clientDir.equals(updatesRoot) || !clientDir.startsWith(updatesRoot)) {
                                throw new IOException("Refusing to delete a client directory outside the updates folder: " + clientDir);
                            }
                            if (java.nio.file.Files.exists(clientDir)) IOHelper.deleteDir(clientDir, true);
                        } catch (IOException e) {
                            throw new java.util.concurrent.CompletionException(e);
                        }
                    }).whenComplete((ignored, error) -> contextHelper.runInFxThread(() -> {
                        if (error != null) {
                            try {
                                switchScene(application.gui.serverInfoScene);
                            } catch (Exception ignoredFailure) {
                            }
                            errorHandle(error);
                            return;
                        }
                        runClient();
                    }));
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
