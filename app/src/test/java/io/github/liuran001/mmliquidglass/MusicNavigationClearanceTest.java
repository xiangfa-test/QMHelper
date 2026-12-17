package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MusicNavigationClearanceTest {
    @Test
    public void topTipClearsPlayerAndKeepsLargerHostSpacing() {
        assertEquals(144, MiniPlayerLayout.tipBottomMargin(77, 136, 8));
        assertEquals(160, MiniPlayerLayout.tipBottomMargin(160, 136, 8));
    }

    @Test
    public void topTipFollowsCollapseWithoutAccumulatingOffsets() {
        assertEquals(204, MiniPlayerLayout.tipBottomMargin(77, 196, 8));
        assertEquals(144, MiniPlayerLayout.tipBottomMargin(77, 136, 8));
        assertEquals(77, MiniPlayerLayout.tipBottomMargin(77, 0, 8));
    }

    @Test
    public void clearsProductionGestureBarWithAnEightDpGap() {
        // At 420 dpi, the device's 16 dp gesture inset and the 8 dp gap are 42 and 21 pixels.
        int offset = NavigationClearance.bottomNavigationClearance(2379, 2400, 42, 21);
        assertEquals(42, offset);
        assertEquals(2337, 2379 - offset);
    }

    @Test
    public void respectsClearanceAlreadyProvidedByHost() {
        assertEquals(0, NavigationClearance.bottomNavigationClearance(2316, 2400, 42, 21));
        assertEquals(7, NavigationClearance.bottomNavigationClearance(2344, 2400, 42, 21));
    }

    @Test
    public void keepsOriginalAnchorWhenThereIsNoSystemNavigationInset() {
        assertEquals(0, NavigationClearance.bottomNavigationClearance(1906, 1920, 0, 14));
    }
}
