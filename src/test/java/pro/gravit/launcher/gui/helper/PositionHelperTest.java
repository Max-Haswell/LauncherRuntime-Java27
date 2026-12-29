package pro.gravit.launcher.gui.helper;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PositionHelperTest {
    @Test
    void calculatesBottomLeftWithoutOverflowingPastBottomEdge() {
        LookupHelper.Point2D point = PositionHelper.calculate(
                PositionHelper.PositionInfo.BOTTOM_LEFT, 100, 40, 0, 30, 800, 600);

        assertEquals(0, point.x, 0.0001);
        assertEquals(530, point.y, 0.0001);
    }

    @Test
    void calculatesEveryCornerInsideItsBounds() {
        assertPoint(0, 30, PositionHelper.PositionInfo.TOP_LEFT);
        assertPoint(700, 30, PositionHelper.PositionInfo.TOP_RIGHT);
        assertPoint(0, 530, PositionHelper.PositionInfo.BOTTOM_LEFT);
        assertPoint(700, 530, PositionHelper.PositionInfo.BOTTOM_RIGHT);
    }

    private void assertPoint(double expectedX, double expectedY, PositionHelper.PositionInfo corner) {
        LookupHelper.Point2D point = PositionHelper.calculate(corner, 100, 40, 0, 30, 800, 600);
        assertEquals(expectedX, point.x, 0.0001);
        assertEquals(expectedY, point.y, 0.0001);
    }
}
