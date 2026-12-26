package pro.gravit.launcher.gui.core.commands.runtime;

import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.core.impl.ContextHelper;
import pro.gravit.launcher.gui.core.impl.FxOverlay;
import pro.gravit.launcher.gui.core.impl.FxScene;
import pro.gravit.launcher.gui.stage.PrimaryStage;
import pro.gravit.utils.command.Command;

public class WarpCommand extends Command {
    private JavaFXApplication application;

    public WarpCommand(JavaFXApplication application) {
        this.application = application;
    }

    @Override
    public String getArgsDescription() {
        return "[scene/overlay] [name]";
    }

    @Override
    public String getUsageDescription() {
        return "warp to any scene/overlay";
    }

    @Override
    public void invoke(String... args) throws Exception {
        verifyArgs(args, 2);
        if (args.length != 2) throw new IllegalArgumentException(getArgsDescription());
        if (application == null) application = JavaFXApplication.getInstance();
        if (args[0].equals("scene")) {
            var component = application.gui.getByName(args[1]);
            if (!(component instanceof FxScene scene)) {
                throw new IllegalArgumentException("Scene %s not found".formatted(args[1]));
            }
            PrimaryStage stage = application.getMainStage();
            ContextHelper.runInFxThreadStatic(() -> {
                stage.setScene(scene, true);
                if (!stage.isShowing()) {
                    stage.show();
                }
            }).get();
        } else if (args[0].equals("overlay")) {
            var component = application.gui.getByName(args[1]);
            if (!(component instanceof FxOverlay overlay)) {
                throw new IllegalArgumentException("Overlay %s not found".formatted(args[1]));
            }
            PrimaryStage stage = application.getMainStage();
            if (stage.isNullScene()) throw new IllegalStateException("Please wrap to scene before");
            FxScene scene = (FxScene) stage.getVisualComponent();
            ContextHelper.runInFxThreadStatic(() -> scene.showOverlay(overlay, e -> {
            })).get();
        } else throw new IllegalArgumentException("%s not found".formatted(args[0]));
    }
}
