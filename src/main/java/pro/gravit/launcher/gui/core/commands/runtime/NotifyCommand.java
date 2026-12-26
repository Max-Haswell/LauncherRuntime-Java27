package pro.gravit.launcher.gui.core.commands.runtime;

import pro.gravit.launcher.gui.core.impl.MessageManager;
import pro.gravit.utils.command.Command;

public class NotifyCommand extends Command {
    private final MessageManager messageManager;

    public NotifyCommand(MessageManager messageManager) {
        this.messageManager = messageManager;
    }

    @Override
    public String getArgsDescription() {
        return "[header] [message] (launcher/native/default)";
    }

    @Override
    public String getUsageDescription() {
        return "show notify message";
    }

    @Override
    public void invoke(String... args) throws Exception {
        verifyArgs(args, 2);
        if (args.length > 3) throw new IllegalArgumentException(getArgsDescription());
        String header = args[0];
        String message = args[1];
        String mode = args.length <= 2 ? "default" : args[2].toLowerCase(java.util.Locale.ROOT);
        switch (mode) {
            case "default" -> messageManager.createNotification(header, message);
            case "launcher" -> messageManager.createNotification(header, message, true);
            case "native" -> messageManager.createNotification(header, message, false);
            default -> throw new IllegalArgumentException("Notification mode must be default, launcher, or native");
        }
    }
}
