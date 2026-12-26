package pro.gravit.launcher.gui.dialogs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import pro.gravit.launcher.gui.core.JavaFXApplication;
import pro.gravit.launcher.gui.helper.LookupHelper;
import pro.gravit.launcher.gui.helper.PositionHelper;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.function.Consumer;

public class NotificationDialog extends AbstractDialog {

    private static final Logger logger =
            LoggerFactory.getLogger(NotificationDialog.class);

    public record NotificationSlot(Consumer<Double> onScroll, double size) {
    }

    private static class NotificationSlotsInfo {
        private final LinkedList<NotificationSlot> stack = new LinkedList<>();

        double add(NotificationSlot slot) {
            double offset = 0;
            for (NotificationSlot slot1 : stack) {
                offset += slot1.size;
            }
            stack.add(slot);
            return offset;
        }

        void remove(NotificationSlot removeSlot) {
            if (removeSlot == null) return;
            boolean found = false;
            for (NotificationSlot slot : stack) {
                if (found) {
                    if (slot.onScroll != null) slot.onScroll.accept(removeSlot.size);
                } else if (removeSlot == slot) {
                    found = true;
                }
            }
            stack.remove(removeSlot);
        }
    }

    private static final Map<PositionHelper.PositionInfo, NotificationSlotsInfo> slots = new HashMap<>();
    private String header;
    private String text;

    private Label textHeader;
    private Label textDescription;
    private PositionHelper.PositionInfo positionInfo;
    private NotificationSlot positionSlot;
    private double positionOffset;

    public NotificationDialog(JavaFXApplication application, String header, String text) {
        super("components/notification.fxml", application);
        this.header = header;
        this.text = text;
    }

    public static boolean isErrorHeader(String header) {
        if (header == null) return false;
        String normalized = header.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("error") || normalized.contains("ошиб")
                || normalized.contains("памыл") || normalized.contains("помил")
                || normalized.contains("błąd");
    }

    @Override
    public String getName() {
        return "notify";
    }

    @Override
    protected void doInit() {
        textHeader = LookupHelper.lookup(layout, "#notificationHeading");
        textDescription = LookupHelper.lookup(layout, "#notificationText");
        layout.setOnMouseClicked((e) -> {
            try {
                close();
            } catch (Throwable throwable) {
                errorHandle(throwable);
            }
        });
        textHeader.setText(header);
        textDescription.setText(text);
        if (isErrorHeader(header)) {
            layout.getStyleClass().add("notification-error");
            javafx.scene.control.Tooltip.install(layout, new javafx.scene.control.Tooltip(
                    application.getTranslation("runtime.notifications.error.tooltip", "Click to inspect and dismiss this error")));
            layout.setOnMouseClicked((e) -> {
                try {
                    javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                            javafx.scene.control.Alert.AlertType.ERROR, text);
                    alert.setTitle(header);
                    alert.setHeaderText(header);
                    alert.showAndWait();
                    close();
                } catch (Throwable throwable) {
                    errorHandle(throwable);
                }
            });
        }
        setOnClose(this::removePositionSlot);
    }

    @Override
    public void reset() {
        super.reset();
    }

    public void setPosition(PositionHelper.PositionInfo position, NotificationSlot positionSlot) {
        removePositionSlot();
        this.positionInfo = position;
        this.positionSlot = positionSlot;
        this.positionOffset = 0;
        logger.info("Notification position: {}", position);
        if (position == null || positionSlot == null) return;
        NotificationSlotsInfo slotsInfo = slots.computeIfAbsent(position, key -> new NotificationSlotsInfo());
        this.positionOffset = slotsInfo.add(positionSlot);
    }

    private void removePositionSlot() {
        if (positionInfo == null || positionSlot == null) return;
        NotificationSlotsInfo slotsInfo = slots.get(positionInfo);
        if (slotsInfo != null) {
            slotsInfo.remove(positionSlot);
            if (slotsInfo.stack.isEmpty()) slots.remove(positionInfo, slotsInfo);
        }
        positionSlot = null;
        positionInfo = null;
        positionOffset = 0;
    }

    public void setHeader(String header) {
        this.header = header;
        if (isInit()) textHeader.setText(header);
    }

    public void setText(String text) {
        this.text = text;
        if (isInit()) textDescription.setText(text);
    }

    @Override
    public LookupHelper.Point2D getOutSceneCoords(Rectangle2D bounds) {
        if (positionInfo == null) {
            logger.info("Notification position: using central");
            return super.getOutSceneCoords(bounds);
        }
        return PositionHelper.calculate(positionInfo, layout.getPrefWidth(), layout.getPrefHeight(), 0,
                                        30 + positionOffset, bounds.getMaxX(), bounds.getMaxY());
    }

    @Override
    public LookupHelper.Point2D getSceneCoords(Pane root) {
        if (positionInfo == null) return super.getSceneCoords(root);
        return PositionHelper.calculate(positionInfo, layout.getPrefWidth(), layout.getPrefHeight(), 0,
                                        30 + positionOffset, root.getPrefWidth(), root.getPrefHeight());
    }

    @Override
    public void errorHandle(Throwable e) {
        // No Stack Overflow
        logger.error("", e);
    }
}