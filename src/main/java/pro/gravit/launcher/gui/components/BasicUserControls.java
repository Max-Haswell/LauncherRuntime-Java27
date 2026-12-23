package pro.gravit.launcher.gui.components;

import javafx.scene.control.ButtonBase;
import javafx.scene.layout.Pane;
import pro.gravit.launcher.core.backend.LauncherBackendAPIHolder;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.config.RuntimeSettings;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.core.impl.FxComponent;
import pro.gravit.launcher.gui.core.impl.ContextHelper;

public class BasicUserControls extends FxComponent {

    public BasicUserControls(Pane layout, JavaFXApplication application) {
        super(layout, application);
    }

    @Override
    public String getName() {
        return "userControls";
    }

    @Override
    protected void doInit() {
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#controls", "#exit")
                    .ifPresent((b) -> b.setOnAction((e) -> onExit()));
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#controls", "#minimize")
                    .ifPresent((b) -> b.setOnAction((e) -> onMinimize()));
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#controls", "#deauth").ifPresent(b -> b.setOnAction(
                (e) -> onDeauth()));
        bindLanguageButton("#langRu", RuntimeSettings.LAUNCHER_LOCALE.RUSSIAN);
        bindLanguageButton("#langEn", RuntimeSettings.LAUNCHER_LOCALE.ENGLISH);
    }

    private void bindLanguageButton(String selector, RuntimeSettings.LAUNCHER_LOCALE locale) {
        LookupHelper.<ButtonBase>lookupIfPossible(layout, "#controls", selector).ifPresent(button -> {
            button.getStyleClass().removeAll("locale-active");
            RuntimeSettings.LAUNCHER_LOCALE current = application.runtimeSettings.locale;
            boolean selected = locale == RuntimeSettings.LAUNCHER_LOCALE.RUSSIAN
                    ? current == RuntimeSettings.LAUNCHER_LOCALE.RUSSIAN
                            || current == RuntimeSettings.LAUNCHER_LOCALE.BELARUSIAN
                            || current == RuntimeSettings.LAUNCHER_LOCALE.UKRAINIAN
                    : current == RuntimeSettings.LAUNCHER_LOCALE.ENGLISH
                            || current == RuntimeSettings.LAUNCHER_LOCALE.POLISH;
            if (selected) button.getStyleClass().add("locale-active");
            button.setOnAction(event -> {
                try {
                    application.changeLanguage(locale);
                } catch (Exception e) {
                    errorHandle(e);
                }
            });
        });
    }

    protected void onExit() {
        currentStage.close();
    }

    protected void onMinimize() {
        currentStage.hide();
    }

    protected void onDeauth() {
        application.messageManager.showApplyDialog(
                application.getTranslation("runtime.scenes.settings.exitDialog.header"),
                application.getTranslation("runtime.scenes.settings.exitDialog.description"),
                this::userExit, () -> {}, true);
    }

    protected void userExit() {
        processRequest(application.getTranslation("runtime.scenes.settings.exitDialog.processing"),
                       LauncherBackendAPIHolder.getApi().userExit(),
                       (event) -> {
                           // Exit to main menu
                           ContextHelper.runInFxThreadStatic(() -> {
                               application.gui.loginScene.reset();
                               try {
                                   application.authService.exit();
                                   switchScene(application.gui.loginScene);
                               } catch (Exception ex) {
                                   errorHandle(ex);
                               }
                           });
                       }, (event) -> {});
    }

    @Override
    public void reset() {

    }
}
