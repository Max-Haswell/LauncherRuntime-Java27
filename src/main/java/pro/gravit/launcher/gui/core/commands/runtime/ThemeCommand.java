package pro.gravit.launcher.gui.core.commands.runtime;

import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.config.RuntimeSettings;
import pro.gravit.launcher.gui.core.impl.ContextHelper;
import pro.gravit.utils.command.Command;

public class ThemeCommand extends Command {
    private final JavaFXApplication application;

    public ThemeCommand(JavaFXApplication application) {
        this.application = application;
    }

    @Override
    public String getArgsDescription() {
        return "[theme]";
    }

    @Override
    public String getUsageDescription() {
        return "Change theme and reload";
    }

    @Override
    public void invoke(String... args) throws Exception {
        verifyArgs(args, 1);
        RuntimeSettings.LAUNCHER_THEME theme;
        try {
            theme = RuntimeSettings.LAUNCHER_THEME.valueOf(args[0].toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unknown theme '%s'. Valid values: %s".formatted(args[0],
                    java.util.Arrays.toString(RuntimeSettings.LAUNCHER_THEME.values())), error);
        }
        ContextHelper.runInFxThreadStatic(() -> {
            application.runtimeSettings.theme = theme;
            application.saveLocalUiSettings();
            application.gui.reload();
        }).get();
    }
}
