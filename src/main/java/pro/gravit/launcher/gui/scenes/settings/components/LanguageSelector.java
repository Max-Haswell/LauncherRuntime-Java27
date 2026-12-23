package pro.gravit.launcher.gui.scenes.settings.components;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.Pane;
import javafx.util.StringConverter;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.config.RuntimeSettings;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.runtime.client.DirBridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

public class LanguageSelector {

    private static final Logger logger =
            LoggerFactory.getLogger(LanguageSelector.class);

    private final JavaFXApplication application;
    private final ComboBox<RuntimeSettings.LAUNCHER_LOCALE> comboBox;

    public LanguageSelector(JavaFXApplication application, Pane layout) {
        this.application = application;
        comboBox = LookupHelper.lookup(layout, "#languageCombo");
        comboBox.getItems().clear();
        comboBox.setConverter(new ThemeConverter());
        for(var e : RuntimeSettings.LAUNCHER_LOCALE.values()) {
            comboBox.getItems().add(e);
        }
        comboBox.getSelectionModel().select(Objects.requireNonNullElse(application.runtimeSettings.locale,
                                                                       RuntimeSettings.LAUNCHER_LOCALE.ENGLISH));
        comboBox.setOnAction(e -> {
            RuntimeSettings.LAUNCHER_LOCALE locale = comboBox.getValue();
            if (locale == null) return;
            if(locale == application.runtimeSettings.locale) return;
            try {
                application.updateLocaleResources(locale.name);
                application.runtimeSettings.locale = locale;
                application.gui.reload();
                writePrestarterLocale(locale);
            } catch (Exception ex) {
                logger.error("", ex);
            }
        });
    }

    private void writePrestarterLocale(RuntimeSettings.LAUNCHER_LOCALE locale) {
        Path languageFile = DirBridge.dir.resolve("language.txt");
        try {
            Files.createDirectories(languageFile.getParent());
            Files.writeString(languageFile, locale.name, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            logger.info("Saved launcher language '{}' to {}", locale.name, languageFile);
        } catch (IOException | SecurityException e) {
            logger.warn("Could not write launcher language to {}", languageFile, e);
        }
    }

    private class ThemeConverter extends StringConverter<RuntimeSettings.LAUNCHER_LOCALE> {

        @Override
        public String toString(RuntimeSettings.LAUNCHER_LOCALE object) {
            if (object == null) return "Unknown";
            return application.getTranslation(String.format("runtime.themes.%s", object.displayName), object.displayName);
        }

        @Override
        public RuntimeSettings.LAUNCHER_LOCALE fromString(String string) {
            return null;
        }
    }
}