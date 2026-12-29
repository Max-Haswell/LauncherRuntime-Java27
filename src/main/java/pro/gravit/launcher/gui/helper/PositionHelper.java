package pro.gravit.launcher.gui.helper;

public class PositionHelper {
    public enum PositionInfo {
        TOP_LEFT(0, 0, true, true),
        TOP_RIGHT(Double.MAX_VALUE, 0, false, true),
        BOTTOM_LEFT(0, Double.MAX_VALUE, true, false),
        BOTTOM_RIGHT(Double.MAX_VALUE, Double.MAX_VALUE, false, false);
        public final double startX;
        public final double startY;
        public final boolean offsetXPlus;
        public final boolean offsetYPlus;

        PositionInfo(double startX, double startY, boolean offsetXPlus, boolean offsetYPlus) {
            this.startX = startX;
            this.startY = startY;
            this.offsetXPlus = offsetXPlus;
            this.offsetYPlus = offsetYPlus;
        }
    }

    private PositionHelper() {
        throw new UnsupportedOperationException();
    }

    public static LookupHelper.Point2D calculate(PositionInfo info, double width, double height, double offsetX,
            double offsetY, double maxX, double maxY) {
        double boundedMaxX = Math.max(0, maxX);
        double boundedMaxY = Math.max(0, maxY);
        double boundedWidth = Math.max(0, Math.min(width, boundedMaxX));
        double boundedHeight = Math.max(0, Math.min(height, boundedMaxY));
        double x = info.offsetXPlus ? offsetX : boundedMaxX - boundedWidth - offsetX;
        double y = info.offsetYPlus ? offsetY : boundedMaxY - boundedHeight - offsetY;
        x = Math.max(0, Math.min(x, boundedMaxX - boundedWidth));
        y = Math.max(0, Math.min(y, boundedMaxY - boundedHeight));
        return new LookupHelper.Point2D(x, y);
    }
}
