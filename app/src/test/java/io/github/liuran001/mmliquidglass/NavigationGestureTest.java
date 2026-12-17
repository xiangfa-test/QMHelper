package io.github.liuran001.mmliquidglass;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static io.github.liuran001.mmliquidglass.NavigationGesture.Motion.*;

public class NavigationGestureTest {
    @Test public void verticalMovementMustCrossDensityAdjustedThreshold() {
        assertEquals(WAIT, NavigationGesture.classify(0, -96, 2f));
        assertEquals(HIDE, NavigationGesture.classify(0, -97, 2f));
        assertEquals(SHOW, NavigationGesture.classify(0, 97, 2f));
    }

    @Test public void horizontalSwipeCancelsOnlyAfterGutter() {
        assertEquals(WAIT, NavigationGesture.classify(64, 10, 2f));
        assertEquals(CANCEL, NavigationGesture.classify(-65, 10, 2f));
    }

    @Test public void diagonalDragDoesNotHideNavigation() {
        assertEquals(WAIT, NavigationGesture.classify(100, -160, 2f));
        assertEquals(HIDE, NavigationGesture.classify(100, -161, 2f));
    }
}
