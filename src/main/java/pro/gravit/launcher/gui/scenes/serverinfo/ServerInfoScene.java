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
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.core.backend.LauncherBackendAPIHolder;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.components.ServerButton;
import pro.gravit.launcher.gui.components.UserBlock;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.gui.scenes.interfaces.SceneSupportUserBlock;
import pro.gravit.launcher.runtime.client.DirBridge;
import pro.gravit.launcher.base.profiles.ClientProfile;
import pro.gravit.utils.helper.IOHelper;
import pro.gravit.utils.helper.JavaHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;

public class ServerInfoScene extends FxScene implements SceneSupportUserBlock {

    private static final Logger logger =
            LoggerFactory.getLogger(ServerInfoScene.class);
    private static final int MAX_NEWS_BYTES = 256 * 1024;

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
        LookupHelper.<Label>lookupIfPossible(layout, "#serverName")
                .ifPresent(label -> label.setText(profile == null ? "" : profile.getName()));
        LookupHelper.<ScrollPane>lookupIfPossible(layout, "#serverDescriptionPane").ifPresent(pane -> {
            var news = (TextArea) pane.getContent();
            if (news != null) news.setText(profile == null
                    ? application.getTranslation("runtime.scenes.serverinfo.news.empty", "No news has been published yet.")
                    : loadServerNews());
        });
        Pane serverButtonContainer = LookupHelper.lookup(layout, "#serverButton");
        serverButtonContainer.getChildren().clear();
        if (profile != null) {
            serverButton = application.serverButtonCacheService.attachServerInfoButton(profile, serverButtonContainer,
                    application.getTranslation("runtime.scenes.serverinfo.serverButton.game"), e -> runClient());
        } else {
            serverButton = null;
        }
        this.userBlock.reset();
    }

    private String loadServerNews() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        String profileId = profile == null ? "default" : profile.getUUID().toString();
        Path newsFile = DirBridge.dir.resolve("server-news").resolve(profileId + ".txt");
        String resourceName = "runtime/server-news/" + profileId + ".txt";
        try {
            if (Files.exists(newsFile)) return presentNews(readNews(Files.newInputStream(newsFile)));
            try (var stream = getClass().getClassLoader().getResourceAsStream(resourceName)) {
                if (stream != null) {
                    String initial = readNews(stream);
                    Files.createDirectories(newsFile.getParent());
                    Files.writeString(newsFile, initial, java.nio.charset.StandardCharsets.UTF_8);
                    return presentNews(initial);
                }
            }
            try (var stream = getClass().getClassLoader().getResourceAsStream("runtime/server-news.txt")) {
                if (stream != null) {
                    String initial = readNews(stream);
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

    private String readNews(java.io.InputStream stream) throws IOException {
        try (stream) {
            byte[] bytes = stream.readNBytes(MAX_NEWS_BYTES + 1);
            if (bytes.length > MAX_NEWS_BYTES) {
                throw new IOException("Server news exceeds the maximum size of " + MAX_NEWS_BYTES + " bytes");
            }
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private String presentNews(String news) {
        if (news == null || news.isBlank()) {
            return application.getTranslation("runtime.scenes.serverinfo.news.empty",
                    "No news has been published yet.");
        }
        return news.replace("\\r", "\r").replace("\\n", "\n");
    }

    private Path resolveClientDirectory(ProfileFeatureAPI.ClientProfile profile) throws IOException {
        if (!(profile instanceof ClientProfile localProfile)
                || localProfile.getDir() == null || localProfile.getDir().isBlank()) {
            throw new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirUnavailable",
                    "Не удалось определить папку клиента выбранного сервера."));
        }
        return resolveUpdatesDirectory(localProfile.getDir());
    }

    private Path resolveUpdatesDirectory(String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank() || DirBridge.dirUpdates == null) {
            throw new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirInvalid",
                    "Путь к папке клиента выходит за пределы каталога игры."));
        }
        Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize();
        Path resolved = updatesRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(updatesRoot) || resolved.equals(updatesRoot)) {
            throw new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirInvalid",
                    "Путь к папке клиента выходит за пределы каталога игры."));
        }
        Files.createDirectories(updatesRoot);
        Path realUpdatesRoot = updatesRoot.toRealPath();
        Path existing = resolved;
        while (existing != null && !Files.exists(existing, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing == null || !existing.toRealPath().startsWith(realUpdatesRoot)) {
            throw new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirInvalid",
                    "Путь к папке клиента выходит за пределы каталога игры."));
        }
        return resolved;
    }

    private void openScreenshotsFolder() {
        ProfileFeatureAPI.ClientProfile profile = application.profileService.getCurrentProfile();
        if (profile == null) return;
        try {
            Path clientDir = resolveClientDirectory(profile);
            if (!Files.isDirectory(clientDir)) {
                throw new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirMissing",
                        "Клиент ещё не установлен. Сначала запустите его один раз."));
            }
            Path realUpdatesRoot = DirBridge.dirUpdates.toRealPath();
            Path realClientDir = clientDir.toRealPath();
            if (realClientDir.equals(realUpdatesRoot) || !realClientDir.startsWith(realUpdatesRoot)) {
                throw new IOException("Refusing to open a client directory outside the updates folder: " + clientDir);
            }
            Path screenshotsDir = realClientDir.resolve("screenshots").normalize();
            if (!screenshotsDir.startsWith(realClientDir) || Files.isSymbolicLink(screenshotsDir)) {
                throw new IOException("Refusing to open a screenshots path outside the client directory");
            }
            Files.createDirectories(screenshotsDir);
            if (!screenshotsDir.toRealPath().startsWith(realClientDir)) {
                throw new IOException("Refusing to open a screenshots path outside the client directory");
            }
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
                            Path clientDir = resolveClientDirectory(profile);
                            if (clientDir.equals(updatesRoot) || !clientDir.startsWith(updatesRoot)) {
                                throw new IOException("Refusing to delete a client directory outside the updates folder: " + clientDir);
                            }
                            if (Files.exists(clientDir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                                Path realUpdatesRoot = updatesRoot.toRealPath();
                                Path realClientDir = clientDir.toRealPath();
                                if (Files.isSymbolicLink(clientDir) || realClientDir.equals(realUpdatesRoot)
                                        || !realClientDir.startsWith(realUpdatesRoot)) {
                                    throw new IOException("Refusing to delete a client directory that resolves outside the updates folder: " + clientDir);
                                }
                                IOHelper.deleteDir(clientDir, true);
                            }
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

    private CompletableFuture<Void> ensureUsableJava(ProfileFeatureAPI.ClientProfile profile,
            LauncherBackendAPI.ClientProfileSettings profileSettings) {
        LauncherBackendAPI.Java selected = profileSettings.getSelectedJava();
        if (selected != null && isUsableJavaPath(selected.getPath()) && profileSettings.isCompatible(selected)) {
            if (!isUpdatesRuntime(selected.getPath())) return CompletableFuture.completedFuture(null);
            return makeRuntimeDirectoryLocal(selected).thenAccept(localJava -> {
                profileSettings.setSelectedJava(localJava);
                LauncherBackendAPIHolder.getApi().saveClientProfileSettings(profileSettings);
                logger.info("Using local Java runtime alias outside updates directory: {} -> {}",
                        selected.getPath(), localJava.getPath());
            });
        }
        return LauncherBackendAPIHolder.getApi().getAvailableJava().thenCompose(available -> {
            if (available == null) {
                return CompletableFuture.failedFuture(new IOException(application.getTranslation(
                        "runtime.scenes.serverinfo.java.listUnavailable",
                        "Не удалось получить список установленных версий Java.")));
            }
            LauncherBackendAPI.Java replacement = available.stream()
                    .filter(java -> java != null)
                    .filter(profileSettings::isCompatible)
                    .filter(java -> java.getMajorVersion() == 27 && java.getPath() != null)
                    .filter(java -> isUsableJavaPath(java.getPath()))
                    .findFirst().orElseGet(() -> available.stream()
                            .filter(java -> java != null)
                            .filter(profileSettings::isCompatible)
                            .filter(java -> isUsableJavaPath(java.getPath()))
                            .findFirst().orElse(null));
            if (replacement == null) {
                String missing = selected == null || selected.getPath() == null
                        ? "unknown" : selected.getPath().toString();
                return CompletableFuture.failedFuture(new IOException(
                        application.getTranslation("runtime.scenes.serverinfo.java.runtimeMissing",
                                "Выбранная Java не найдена (%s), а совместимая установленная Java недоступна.").formatted(missing)));
            }
            CompletableFuture<LauncherBackendAPI.Java> readyJava = isUpdatesRuntime(replacement.getPath())
                    ? makeRuntimeDirectoryLocal(replacement)
                    : CompletableFuture.completedFuture(replacement);
            return readyJava.thenAccept(localJava -> {
                profileSettings.setSelectedJava(localJava);
                LauncherBackendAPIHolder.getApi().saveClientProfileSettings(profileSettings);
                logger.warn("Profile {} referred to missing Java {}; automatically selected compatible Java at {}",
                        profile.getUUID(), selected == null ? "unknown" : selected.getPath(), localJava.getPath());
            });
        });
    }

    private boolean isUsableJavaPath(Path javaHome) {
        if (javaHome == null || !Files.isDirectory(javaHome)) return false;
        try {
            return Files.isRegularFile(IOHelper.resolveJavaBin(javaHome));
        } catch (RuntimeException error) {
            logger.debug("Java path is not a valid runtime: {}", javaHome, error);
            return false;
        }
    }

    private boolean isUpdatesRuntime(Path javaHome) {
        if (javaHome == null || DirBridge.dirUpdates == null) return false;
        Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize();
        Path normalized = javaHome.toAbsolutePath().normalize();
        return normalized.startsWith(updatesRoot) && !normalized.equals(updatesRoot);
    }

    private CompletableFuture<LauncherBackendAPI.Java> makeRuntimeDirectoryLocal(LauncherBackendAPI.Java java) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Path source = java.getPath().toAbsolutePath().normalize();
                Path updatesRoot = DirBridge.dirUpdates.toAbsolutePath().normalize();
                if (!source.startsWith(updatesRoot) || source.equals(updatesRoot)
                        || source.getParent() == null || !source.getParent().equals(updatesRoot)
                        || !Files.isDirectory(source)) {
                    throw new IOException("Invalid Java directory under updates: " + source);
                }
                Path realUpdatesRoot = updatesRoot.toRealPath();
                Path realSource = source.toRealPath();
                if (!realSource.startsWith(realUpdatesRoot) || realSource.equals(realUpdatesRoot)) {
                    throw new IOException("Java directory resolves outside the updates directory: " + source);
                }
                Path aliasRoot = DirBridge.dir.toAbsolutePath().normalize().resolve("local-java");
                if (aliasRoot.startsWith(updatesRoot)) {
                    Path parent = updatesRoot.getParent();
                    if (parent == null) throw new IOException("Cannot create a local Java alias outside the updates folder");
                    aliasRoot = parent.resolve("%s-local-java".formatted(
                            DirBridge.dir.getFileName() == null ? "launcher" : DirBridge.dir.getFileName()));
                }
                if (aliasRoot.startsWith(updatesRoot)) {
                    throw new IOException("Local Java alias would remain inside the server-synced updates directory");
                }
                Path alias = aliasRoot.resolve(source.getFileName().toString());
                Files.createDirectories(aliasRoot);
                if (!Files.isDirectory(alias)) {
                    Files.createDirectories(alias);
                    try (var paths = Files.walk(source)) {
                        for (Path path : paths.toList()) {
                            if (Files.isSymbolicLink(path)) {
                                throw new IOException("Refusing to copy a symbolic link from Java runtime: " + path);
                            }
                            Path target = alias.resolve(source.relativize(path).toString());
                            if (Files.isDirectory(path)) {
                                Files.createDirectories(target);
                            } else {
                                Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                            }
                        }
                    } catch (IOException error) {
                        IOHelper.deleteDir(alias, true);
                        throw error;
                    }
                }
                JavaHelper.JavaVersion localJava = JavaHelper.JavaVersion.getByPath(alias);
                if (localJava == null || localJava.getMajorVersion() != java.getMajorVersion()) {
                    throw new IOException("Local Java runtime alias is invalid: " + alias);
                }
                if (localJava.getPath().toAbsolutePath().normalize().startsWith(updatesRoot)) {
                    throw new IOException("Local Java alias still resolves inside the updates directory: " + localJava.getPath());
                }
                return localJava;
            } catch (IOException error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }, application.workers);
    }

    private void runClient() {
        var profile = application.profileService.getCurrentProfile();
        if (!(profile instanceof ClientProfile localProfile)) {
            errorHandle(new IOException(application.getTranslation("runtime.scenes.serverinfo.clientDirUnavailable",
                    "Не удалось определить папку клиента выбранного сервера.")));
            return;
        }
        try {
            resolveUpdatesDirectory(localProfile.getDir());
            resolveUpdatesDirectory(localProfile.getAssetDir());
        } catch (IOException invalidProfilePath) {
            errorHandle(invalidProfilePath);
            return;
        }
        contextHelper.runInFxThread(() -> {
            switchScene(application.gui.updateScene);
            var api = LauncherBackendAPIHolder.getApi();
            var profileSettings = api.makeClientProfileSettings(profile);
            ensureUsableJava(profile, profileSettings).thenCompose(ignored -> api.downloadProfile(profile,
                    profileSettings, application.gui.updateScene.makeDownloadCallback()))
                    .thenAccept((readyProfile) -> {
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
