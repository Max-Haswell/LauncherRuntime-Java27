package pro.gravit.launcher.gui.scenes.settings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Hyperlink;
import javafx.stage.DirectoryChooser;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.config.RuntimeSettings;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.scenes.settings.components.ThemeSelector;
import pro.gravit.launcher.gui.stage.ConsoleStage;
import pro.gravit.launcher.runtime.client.DirBridge;
import pro.gravit.utils.helper.IOHelper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class GlobalSettingsScene extends BaseSettingsScene {

    private static final Logger logger =
            LoggerFactory.getLogger(GlobalSettingsScene.class);

    private ThemeSelector themeSelector;
    public GlobalSettingsScene(JavaFXApplication application) {
        super("scenes/settings/globalsettings.fxml", application);
    }

    @Override
    public String getName() {
        return "globalsettings";
    }

    @Override
    protected void doInit() {
        super.doInit();
        themeSelector = new ThemeSelector(application, componentList);
        LookupHelper.<ButtonBase>lookup(header, "#controls", "#console").setOnAction((e) -> {
            try {
                if (application.gui.consoleStage == null) application.gui.consoleStage = new ConsoleStage(application);
                if (application.gui.consoleStage.isNullScene())
                    application.gui.consoleStage.setScene(application.gui.consoleScene, true);
                application.gui.consoleStage.show();
            } catch (Exception ex) {
                errorHandle(ex);
            }
        });
        Hyperlink updateDirLink = LookupHelper.lookup(componentList, "#folder", "#path");
        String directoryUpdates = DirBridge.dirUpdates.toAbsolutePath().toString();
        updateDirLink.setText(directoryUpdates);
        if (updateDirLink.getTooltip() != null) {
            updateDirLink.getTooltip().setText(directoryUpdates);
        }
        updateDirLink.setOnAction((e) -> {
            try {
                Path updatesDir = DirBridge.dirUpdates;
                if (!java.awt.Desktop.isDesktopSupported()) {
                    throw new IOException("Opening folders is not supported on this system");
                }
                java.awt.Desktop.getDesktop().open(updatesDir.toFile());
            } catch (Exception error) {
                errorHandle(error);
            }
        });
        LookupHelper.<ButtonBase>lookup(componentList, "#changeDir").setOnAction((e) -> {
            DirectoryChooser directoryChooser = new DirectoryChooser();
            directoryChooser.setTitle(application.getTranslation("runtime.scenes.settings.dirTitle"));
            directoryChooser.setInitialDirectory(DirBridge.dir.toFile());
            File choose = directoryChooser.showDialog(application.getMainStage().getStage());
            if (choose == null) return;
            Path newDir = choose.toPath().toAbsolutePath().normalize();
            Path oldUpdatesDir = DirBridge.dirUpdates.toAbsolutePath().normalize();
            if (newDir.equals(oldUpdatesDir) || newDir.startsWith(oldUpdatesDir)
                    || oldUpdatesDir.startsWith(newDir)) {
                errorHandle(new IOException(application.getTranslation("runtime.scenes.settings.dir.invalid",
                        "Папка обновлений не может совпадать с текущей папкой или быть вложенной в неё.")));
                return;
            }
            try {
                DirBridge.move(newDir);
            } catch (IOException ex) {
                DirBridge.dirUpdates = oldUpdatesDir;
                errorHandle(ex);
                return;
            }
            application.runtimeSettings.updatesDirPath = newDir.toString();
            application.runtimeSettings.updatesDir = newDir;
            application.saveLocalUiSettings();
            // TODO changeDir Java update
            /*for (ClientProfile profile : application.profilesService.getProfiles()) {
                RuntimeSettings.ProfileSettings settings = application.getProfileSettings(profile);
                if (settings.javaPath != null && settings.javaPath.startsWith(oldDir)) {
                    settings.javaPath = newDir.toString().concat(settings.javaPath.substring(oldDir.length()));
                }
            }
            application.javaService.update();*/
            updateDirLink.setText(newDir.toString());
            if (updateDirLink.getTooltip() != null) updateDirLink.getTooltip().setText(newDir.toString());
        });
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#deleteDir").ifPresent(a -> a.setOnAction(
                (e) -> application.messageManager.showApplyDialog(
                        application.getTranslation("runtime.scenes.settings.deletedir.header"),
                        application.getTranslation("runtime.scenes.settings.deletedir.description"),
                        this::deleteUpdatesDirectory, () -> {}, true)));
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#back").ifPresent(a -> a.setOnAction((e) -> {
            try {
                switchToBackScene();
            } catch (Exception exception) {
                errorHandle(exception);
            }
        }));
        reset();
    }

    private void deleteUpdatesDirectory() {
        Path target = DirBridge.dirUpdates;
        logger.debug("Delete dir: {}", target);
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                IOHelper.deleteDir(target, false);
            } catch (IOException error) {
                throw new java.util.concurrent.CompletionException(error);
            }
        }, application.workers).whenComplete((ignored, error) -> contextHelper.runInFxThread(() -> {
            if (error != null) {
                logger.error("Could not delete updates directory {}", target, error);
                application.messageManager.createNotification(
                        application.getTranslation("runtime.scenes.settings.deletedir.fail.header"),
                        application.getTranslation("runtime.scenes.settings.deletedir.fail.description"));
            }
        }));
    }

    @Override
    public void reset() {
        super.reset();
        RuntimeSettings.GlobalSettings settings = application.runtimeSettings.globalSettings;
        add("PrismVSync", settings.prismVSync, (value) -> {
            settings.prismVSync = value;
            System.setProperty("prism.vsync", Boolean.toString(value));
            application.saveLocalUiSettings();
        }, false);
        add("DebugAllClients", settings.debugAllClients, (value) -> {
            settings.debugAllClients = value;
            application.saveLocalUiSettings();
        }, false);
    }
}