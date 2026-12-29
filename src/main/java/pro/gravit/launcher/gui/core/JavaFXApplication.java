package pro.gravit.launcher.gui.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Screen;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import pro.gravit.launcher.base.Launcher;
import pro.gravit.launcher.base.LauncherConfig;
import pro.gravit.launcher.base.request.auth.AuthRequest;
import pro.gravit.launcher.client.events.ClientExitPhase;
import pro.gravit.launcher.core.backend.LauncherBackendAPI;
import pro.gravit.launcher.core.backend.LauncherBackendAPIHolder;
import pro.gravit.launcher.core.backend.UserSettings;
import pro.gravit.launcher.gui.JavaRuntimeModule;
import pro.gravit.launcher.gui.core.commands.RuntimeCommand;
import pro.gravit.launcher.gui.core.commands.VersionCommand;
import pro.gravit.launcher.gui.core.config.GuiModuleConfig;
import pro.gravit.launcher.gui.core.config.RuntimeSettings;
import pro.gravit.launcher.gui.core.internal.FXMLFactory;
import pro.gravit.launcher.gui.core.impl.GuiObjectsContainer;
import pro.gravit.launcher.gui.core.impl.MessageManager;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.gui.core.service.*;
import pro.gravit.launcher.gui.core.utils.SystemTheme;
import pro.gravit.launcher.gui.stage.PrimaryStage;
import pro.gravit.launcher.runtime.LauncherEngine;
import pro.gravit.launcher.runtime.client.DirBridge;
import pro.gravit.launcher.runtime.client.events.ClientGuiPhase;
import pro.gravit.launcher.runtime.managers.ConsoleManager;
import pro.gravit.utils.command.BaseCommandCategory;
import pro.gravit.utils.command.CommandCategory;
import pro.gravit.utils.command.CommandHandler;
import pro.gravit.utils.helper.IOHelper;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.PropertyResourceBundle;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class JavaFXApplication extends Application {

    private static final Logger logger =
            LoggerFactory.getLogger(JavaFXApplication.class);

    private static final AtomicReference<JavaFXApplication> INSTANCE = new AtomicReference<>();
    private static final int MAX_LOCAL_UI_SETTINGS_BYTES = 64 * 1024;
    public final LauncherConfig config = Launcher.getConfig();
    public final ExecutorService workers = Executors.newWorkStealingPool(4);
    public RuntimeSettings runtimeSettings;
    public GuiObjectsContainer gui;
    public AuthService authService;
    public ProfileService profileService;
    public GuiModuleConfig guiModuleConfig;
    public MessageManager messageManager;
    public SkinManager skinManager;
    public FXMLFactory fxmlFactory;
    public PingService pingService;
    public ServerButtonStateService serverButtonStateService;
    public ServerButtonCacheService serverButtonCacheService;
    public BackendCallbackService backendCallbackService;
    private PrimaryStage mainStage;
    private boolean debugMode;
    private ResourceBundle resources;
    public pro.gravit.launcher.gui.core.service.CredentialVault.Credentials savedCredentials;
    private static volatile LauncherBackendAPI.ResourceLayer resourceLayer;
    private AtomicBoolean isFirstStart = new AtomicBoolean();
    private final AtomicReference<UiActionTrace> pendingUiAction = new AtomicReference<>();
    private double savedWindowWidth = 930;
    private double savedWindowHeight = 560;
    private PauseTransition windowSaveDebounce;

    public JavaFXApplication() {
        INSTANCE.set(this);
    }

    public static JavaFXApplication getInstance() {
        return INSTANCE.get();
    }

    public FxScene getCurrentScene() {
        return mainStage == null ? null : (FxScene) mainStage.getVisualComponent();
    }

    public PrimaryStage getMainStage() {
        return mainStage;
    }

    @Override
    public void init() throws Exception {
        UserSettings.providers.register(JavaRuntimeModule.RUNTIME_NAME, RuntimeSettings.class);
        backendCallbackService = new BackendCallbackService(this);
        backendCallbackService.initDataCallback = LauncherBackendAPIHolder.getApi().init();
        guiModuleConfig = new GuiModuleConfig();
        runtimeSettings = (RuntimeSettings) LauncherBackendAPIHolder.getApi().getUserSettings("stdruntime", (a) -> {
            isFirstStart.set(true);
            return RuntimeSettings.getDefault(guiModuleConfig);
        });
        if (runtimeSettings.globalSettings == null) {
            runtimeSettings.globalSettings = new RuntimeSettings.GlobalSettings();
            logger.warn("Restored missing global launcher settings to defaults");
        }
        try {
            runtimeSettings.apply();
        } catch (java.nio.file.InvalidPathException invalidUpdatesPath) {
            logger.warn("Ignoring invalid saved updates directory path: {}", runtimeSettings.updatesDirPath,
                    invalidUpdatesPath);
            runtimeSettings.updatesDirPath = null;
            runtimeSettings.updatesDir = DirBridge.defaultUpdatesDir;
        }
        loadLocalUiSettings();
        try {
            savedCredentials = pro.gravit.launcher.gui.core.service.CredentialVault.load();
        } catch (IOException credentialError) {
            logger.warn("Could not access saved credentials", credentialError);
        }
        System.setProperty("prism.vsync", String.valueOf(runtimeSettings.globalSettings.prismVSync));
        DirBridge.dirUpdates = runtimeSettings.updatesDir == null
                ? DirBridge.defaultUpdatesDir
                : runtimeSettings.updatesDir;
        authService = new AuthService(this);
        profileService = new ProfileService(this);
        messageManager = new MessageManager(this);
        skinManager = new SkinManager(this);
        pingService = new PingService();
        serverButtonStateService = new ServerButtonStateService(this, pingService);
        serverButtonCacheService = new ServerButtonCacheService(this);
        LauncherBackendAPIHolder.getApi().setCallback(backendCallbackService);
        registerCommands();
    }

    @Override
    public void start(Stage stage) {
        Thread.currentThread().setUncaughtExceptionHandler(this::showUncaughtUiError);
        debugMode = LauncherBackendAPIHolder.getApi().isTestMode();
        if(isFirstStart.get() || runtimeSettings.theme == null) {
            try {
                runtimeSettings.theme = SystemTheme.getSystemTheme();
            } catch (Throwable e) {
                logger.error("Error when getting system theme", e);
            }
        }
        resetDirectory();
        // System loading
        if (runtimeSettings.locale == null) runtimeSettings.locale = RuntimeSettings.DEFAULT_LOCALE;
        loadPrestarterLocale();
        try {
            updateLocaleResources(runtimeSettings.locale.name);
        } catch (Throwable e) {
            JavaRuntimeModule.noLocaleAlert(runtimeSettings.locale.name);
            if (!(e instanceof FileNotFoundException)) {
                logger.error("", e);
            }
            Platform.exit();
            return;
        }
        /*if (offlineService.isOfflineMode()) {
            if (!offlineService.isAvailableOfflineMode() && !debugMode) {
                messageManager.showDialog(getTranslation("runtime.offline.dialog.header"),
                                          getTranslation("runtime.offline.dialog.text"),
                                          Platform::exit, Platform::exit, false);
                return;
            }
        }*/
        try {
            mainStage = new PrimaryStage(this, stage, "%s Launcher".formatted(config.projectName));
            // Overlay loading
            gui = new GuiObjectsContainer(this);
            gui.init();
            //
            mainStage.setScene(gui.loginScene, true);
            var screenBounds = Screen.getPrimary().getVisualBounds();
            stage.setWidth(Math.min(savedWindowWidth, screenBounds.getWidth()));
            stage.setHeight(Math.min(savedWindowHeight, screenBounds.getHeight()));
            windowSaveDebounce = new PauseTransition(Duration.millis(500));
            windowSaveDebounce.setOnFinished(event -> persistWindowSize());
            stage.widthProperty().addListener((observable, oldValue, newValue) -> windowSaveDebounce.playFromStart());
            stage.heightProperty().addListener((observable, oldValue, newValue) -> windowSaveDebounce.playFromStart());
            stage.maximizedProperty().addListener((observable, oldValue, maximized) -> {
                if (!maximized) windowSaveDebounce.playFromStart();
            });
            gui.background.init();
            mainStage.pushBackground(gui.background);
            mainStage.show();
            /*if (offlineService.isOfflineMode()) {
                messageManager.createNotification(getTranslation("runtime.offline.notification.header"),
                                                  getTranslation("runtime.offline.notification.text"));
            }*/
            //
            LauncherEngine.modulesManager.invokeEvent(new ClientGuiPhase(StdJavaRuntimeProvider.getInstance()));
            AuthRequest.registerProviders();
        } catch (Throwable e) {
            logger.error("", e);
            JavaRuntimeModule.errorHandleAlert(e);
            Platform.exit();
        }
    }

    private void loadPrestarterLocale() {
        Path languageFile = DirBridge.dir.resolve("language.txt");
        try {
            if (!Files.isRegularFile(languageFile)) return;
            byte[] languageBytes;
            try (InputStream input = Files.newInputStream(languageFile)) {
                languageBytes = input.readNBytes(65);
            }
            if (languageBytes.length > 64) {
                logger.warn("Ignoring oversized language override in {}", languageFile);
                return;
            }
            String code = new String(languageBytes, StandardCharsets.UTF_8)
                    .replace("\uFEFF", "").trim();
            for (RuntimeSettings.LAUNCHER_LOCALE locale : RuntimeSettings.LAUNCHER_LOCALE.values()) {
                if (locale.name.equalsIgnoreCase(code)) {
                    runtimeSettings.locale = locale;
                    logger.info("Using language '{}' from {}", locale.name, languageFile);
                    return;
                }
            }
            logger.warn("Ignoring unknown language code in {}: '{}'", languageFile, code);
        } catch (IOException | SecurityException e) {
            logger.warn("Could not read language override from {}", languageFile, e);
        }
    }

    public void changeLanguage(RuntimeSettings.LAUNCHER_LOCALE locale) {
        if (locale == null || locale == runtimeSettings.locale) return;
        RuntimeSettings.LAUNCHER_LOCALE previousLocale = runtimeSettings.locale;
        try {
            updateLocaleResources(locale.name);
            runtimeSettings.locale = locale;
            // Language changes only replace localized resources; rebuilding the backend
            // theme/resource layer here can fail in the obfuscated backend on a second init.
            gui.reload(false);
            if (serverButtonStateService != null) serverButtonStateService.refreshTranslations();
            writePrestarterLocale(locale);
        } catch (Throwable error) {
            logger.error("Failed to switch launcher language to {}", locale.name, error);
            runtimeSettings.locale = previousLocale;
            try {
                updateLocaleResources(previousLocale.name);
                gui.reload(false);
                if (serverButtonStateService != null) serverButtonStateService.refreshTranslations();
            } catch (Throwable rollbackError) {
                error.addSuppressed(rollbackError);
                logger.error("Could not restore launcher UI after language switch failure", rollbackError);
            }
            showErrorDialog("Language switch failed", error);
        }
    }

    private void showUncaughtUiError(Thread thread, Throwable error) {
        logger.error("Uncaught UI error on thread {}", thread.getName(), error);
        Runnable show = () -> showErrorDialog("Unexpected launcher error", error);
        if (Platform.isFxApplicationThread()) show.run();
        else Platform.runLater(show);
    }

    public void showErrorDialog(String title, Throwable error) {
        Throwable actualError = error == null
                ? new IllegalStateException("No error details were provided") : error;
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> showErrorDialog(title, actualError));
            return;
        }
        try {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(title);
            alert.setContentText(getTranslation("runtime.errors.dialog.message",
                    "The launcher encountered an error. Expand Details to inspect the stack trace, then close this dialog."));
            StringWriter trace = new StringWriter();
            actualError.printStackTrace(new PrintWriter(trace));
            TextArea details = new TextArea(trace.toString());
            details.setEditable(false);
            details.setWrapText(false);
            details.setPrefWidth(760);
            details.setPrefHeight(320);
            alert.getDialogPane().setExpandableContent(details);
            alert.showAndWait();
        } catch (Throwable dialogError) {
            logger.error("Could not display the launcher error dialog", dialogError);
        }
    }

    private void loadLocalUiSettings() {
        Path file = DirBridge.dir.resolve("launcher-ui.properties");
        if (!Files.isRegularFile(file)) return;
        Properties local = new Properties();
        try {
            byte[] settingsBytes;
            try (InputStream input = Files.newInputStream(file)) {
                settingsBytes = input.readNBytes(MAX_LOCAL_UI_SETTINGS_BYTES + 1);
            }
            if (settingsBytes.length > MAX_LOCAL_UI_SETTINGS_BYTES) {
                logger.warn("Ignoring oversized launcher UI preferences file {}", file);
                return;
            }
            try (InputStream input = new java.io.ByteArrayInputStream(settingsBytes)) {
                local.load(input);
            }
            String updatesPath = local.getProperty("updatesDirPath");
            if (updatesPath != null && !updatesPath.isBlank()) {
                try {
                    Path normalizedUpdatesPath = Path.of(updatesPath).toAbsolutePath().normalize();
                    runtimeSettings.updatesDirPath = normalizedUpdatesPath.toString();
                    runtimeSettings.updatesDir = normalizedUpdatesPath;
                } catch (java.nio.file.InvalidPathException invalidPath) {
                    logger.warn("Ignoring invalid local updates directory path: {}", updatesPath, invalidPath);
                    runtimeSettings.updatesDirPath = null;
                }
            }
            if (local.containsKey("autoAuth")) runtimeSettings.autoAuth = Boolean.parseBoolean(local.getProperty("autoAuth"));
            if (runtimeSettings.globalSettings == null) runtimeSettings.globalSettings = new RuntimeSettings.GlobalSettings();
            if (local.containsKey("prismVSync")) runtimeSettings.globalSettings.prismVSync = Boolean.parseBoolean(local.getProperty("prismVSync"));
            if (local.containsKey("debugAllClients")) runtimeSettings.globalSettings.debugAllClients = Boolean.parseBoolean(local.getProperty("debugAllClients"));
            savedWindowWidth = Math.max(860, parseDimension(local.getProperty("windowWidth"), 930));
            savedWindowHeight = Math.max(520, parseDimension(local.getProperty("windowHeight"), 560));
            String theme = local.getProperty("theme");
            if (theme != null) {
                for (RuntimeSettings.LAUNCHER_THEME value : RuntimeSettings.LAUNCHER_THEME.values()) {
                    if (value.name != null && value.name.equalsIgnoreCase(theme)) runtimeSettings.theme = value;
                }
                if ("common".equalsIgnoreCase(theme)) runtimeSettings.theme = RuntimeSettings.LAUNCHER_THEME.COMMON;
            }
        } catch (IOException | RuntimeException error) {
            logger.warn("Could not load launcher UI preferences from {}", file, error);
        }
    }

    private static double parseDimension(String value, double fallback) {
        if (value == null) return fallback;
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private void persistWindowSize() {
        if (mainStage == null || mainStage.getStage().isMaximized()) return;
        savedWindowWidth = Math.max(860, mainStage.getStage().getWidth());
        savedWindowHeight = Math.max(520, mainStage.getStage().getHeight());
        saveLocalUiSettings();
    }

    public void saveLocalUiSettings() {
        Path file = DirBridge.dir.resolve("launcher-ui.properties");
        Properties local = new Properties();
        local.setProperty("autoAuth", Boolean.toString(runtimeSettings.autoAuth));
        if (runtimeSettings.updatesDirPath != null && !runtimeSettings.updatesDirPath.isBlank()) {
            local.setProperty("updatesDirPath", runtimeSettings.updatesDirPath);
        }
        local.setProperty("prismVSync", Boolean.toString(runtimeSettings.globalSettings.prismVSync));
        local.setProperty("debugAllClients", Boolean.toString(runtimeSettings.globalSettings.debugAllClients));
        local.setProperty("windowWidth", Double.toString(savedWindowWidth));
        local.setProperty("windowHeight", Double.toString(savedWindowHeight));
        local.setProperty("theme", runtimeSettings.theme == null || runtimeSettings.theme.name == null
                ? "common" : runtimeSettings.theme.name);
        Path staged = null;
        try {
            Files.createDirectories(file.getParent());
            staged = Files.createTempFile(file.getParent(), "launcher-ui-", ".tmp");
            try (var output = Files.newOutputStream(staged)) {
                local.store(output, "Launcher UI preferences");
            }
            try {
                Files.move(staged, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | SecurityException error) {
            logger.warn("Could not save launcher UI preferences to {}", file, error);
        } finally {
            if (staged != null) {
                try {
                    Files.deleteIfExists(staged);
                } catch (IOException | SecurityException cleanupError) {
                    logger.warn("Could not remove staged launcher UI preferences file {}", staged, cleanupError);
                }
            }
        }
    }

    private void writePrestarterLocale(RuntimeSettings.LAUNCHER_LOCALE locale) {
        Path languageFile = DirBridge.dir.resolve("language.txt");
        try {
            Files.createDirectories(languageFile.getParent());
            Files.writeString(languageFile, locale.name, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE);
            logger.info("Saved launcher language '{}' to {}", locale.name, languageFile);
        } catch (IOException | SecurityException e) {
            logger.warn("Could not write launcher language to {}", languageFile, e);
        }
    }

    public void updateLocaleResources(String locale) throws IOException {
        try (InputStream input = getResource("runtime_%s.properties".formatted(locale))) {
            resources = new PropertyResourceBundle(input);
        }
        fxmlFactory = new FXMLFactory(resources, workers);
    }

    public void resetDirectory() {
        String themeDir = runtimeSettings.theme == null ? RuntimeSettings.LAUNCHER_THEME.COMMON.name :
                runtimeSettings.theme.name;
        resourceLayer = LauncherBackendAPIHolder.getApi().makeResourceLayer(List.of(Path.of("themes/"+themeDir)));
        if (serverButtonStateService != null) {
            serverButtonStateService.clear();
        }
        if (serverButtonCacheService != null) {
            serverButtonCacheService.clear();
        }
    }

    private CommandCategory runtimeCategory;

    private void registerCommands() {
        runtimeCategory = new BaseCommandCategory();
        runtimeCategory.registerCommand("version", new VersionCommand());
        if (ConsoleManager.isConsoleUnlock) {
            registerPrivateCommands();
        }
        ConsoleManager.handler.registerCategory(new CommandHandler.Category(runtimeCategory, "runtime"));
    }

    public void registerPrivateCommands() {
        if (runtimeCategory == null) return;
        runtimeCategory.registerCommand("runtime", new RuntimeCommand(this));
    }


    @Override
    public void stop() {
        logger.debug("JavaFX method stop invoked");
        if (windowSaveDebounce != null) windowSaveDebounce.stop();
        if (mainStage != null && runtimeSettings != null) persistWindowSize();
        try {
            LauncherEngine.modulesManager.invokeEvent(new ClientExitPhase(0));
        } finally {
            workers.shutdown();
        }
    }

    public boolean isDebugMode() {
        return debugMode;
    }

    private InputStream getResource(String name) throws IOException {
        return IOHelper.newInput(getResourceURL(name));
    }

    public static URL getResourceURL(String name) throws IOException {
        return resourceLayer.getURL(Path.of(name));
    }

    public URL tryResource(String name) {
        try {
            return getResourceURL(name);
        } catch (IOException e) {
            return null;
        }

    }

    public void setMainScene(FxScene scene) throws Exception {
        mainStage.setScene(scene, true);
    }

    public Stage newStage() {
        return newStage(StageStyle.TRANSPARENT);
    }

    public Stage newStage(StageStyle style) {
        Stage ret = new Stage();
        ret.initStyle(style);
        ret.setResizable(false);
        return ret;
    }

    public final String getTranslation(String name) {
        return getTranslation(name, "'%s'".formatted(name));
    }

    public final String getTranslation(String key, String defaultValue) {
        try {
            return resources.getString(key);
        } catch (Throwable e) {
            return defaultValue;
        }
    }

    public boolean openURL(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            String scheme = uri.getScheme();
            if (!uri.isAbsolute()
                    || scheme == null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null
                    || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("Only absolute HTTP/HTTPS URLs with a host are allowed");
            }
            getHostServices().showDocument(uri.toASCIIString());
            return true;
        } catch (Throwable e) {
            logger.error("", e);
            return false;
        }
    }

    public void beginUiAction(String action, String sourceScene, String targetScene, String state) {
        UiActionTrace trace = new UiActionTrace(action, sourceScene, targetScene, state, System.nanoTime());
        pendingUiAction.set(trace);
        logger.info("UiAction start action={} sourceScene={} targetScene={} state={} thread={}",
                action, sourceScene, targetScene, state, Thread.currentThread().getName());
    }

    public void logUiActionPhase(String phase, String details) {
        UiActionTrace trace = pendingUiAction.get();
        if (trace == null) {
            return;
        }
        logger.info("UiAction phase action={} sourceScene={} targetScene={} phase={} elapsedMs={} details={}",
                trace.action(), trace.sourceScene(), trace.targetScene(), phase,
                formatMs(System.nanoTime() - trace.startedAtNanos()), details);
    }

    public void finishUiActionForScene(String sceneName, String details) {
        UiActionTrace trace = pendingUiAction.get();
        if (trace == null) {
            return;
        }
        if (trace.targetScene() != null && !trace.targetScene().equals(sceneName)) {
            return;
        }
        if (pendingUiAction.compareAndSet(trace, null)) {
            logger.info("UiAction finish action={} sourceScene={} targetScene={} displayedScene={} elapsedMs={} details={}",
                    trace.action(), trace.sourceScene(), trace.targetScene(), sceneName,
                    formatMs(System.nanoTime() - trace.startedAtNanos()), details);
        }
    }

    private static String formatMs(long nanos) {
        return String.format("%.3f", nanos / 1_000_000.0);
    }

    private record UiActionTrace(String action, String sourceScene, String targetScene, String state,
                                 long startedAtNanos) {
    }
}
