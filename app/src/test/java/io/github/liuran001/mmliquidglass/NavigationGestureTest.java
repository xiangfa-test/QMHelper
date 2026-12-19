package io.github.liuran001.mmliquidglass;

import org.junit.Test;
import io.github.liuran001.mmliquidglass.MusicNavigation.CompactMode;
import static org.junit.Assert.assertEquals;
import static io.github.liuran001.mmliquidglass.NavigationGesture.Motion.*;

public class NavigationGestureTest {
    @Test public void pinnedModeOverridesIdleAndScrollUntilDisabled() {
        for (boolean idle : new boolean[]{false, true}) {
            CompactMode mode = CompactMode.resolve(idle, true);
            assertEquals(CompactMode.PINNED, mode);
            assertEquals(false, mode.allowScrollHide(true));
            CompactMode restored = CompactMode.resolve(idle, false);
            assertEquals(idle ? CompactMode.IDLE : CompactMode.OFF, restored);
            assertEquals(true, restored.allowScrollHide(true));
            assertEquals(false, restored.allowScrollHide(false));
        }
    }

    @Test public void scrollHideKeepsEnabledSwipeWithoutEnablingOtherHiddenPages() {
        assertEquals(true, NavigationGesture.allowSwipe(true, true, false));
        assertEquals(true, NavigationGesture.allowSwipe(true, false, true));
        assertEquals(false, NavigationGesture.allowSwipe(true, false, false));
        assertEquals(false, NavigationGesture.allowSwipe(false, false, true));
        assertEquals(false, NavigationGesture.allowSwipe(false, true, false));
    }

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
