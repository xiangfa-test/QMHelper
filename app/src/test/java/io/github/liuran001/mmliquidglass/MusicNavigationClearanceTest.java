package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MusicNavigationClearanceTest {
    @Test
    public void expandedSettingsPlayerReservesWholeNativeCard() {
        int cap = MiniPlayerLayout.settingsHeightCap(384, 11, 1920, 1.75f);
        assertEquals(0, cap);
        assertEquals(384, MiniPlayerLayout.occupiedHeight(384, 11, cap));
    }

    @Test
    public void collapsedPlayerRestoresCompactSettingsBar() {
        int cap = MiniPlayerLayout.settingsHeightCap(124, 11, 1920, 1.75f);
        assertEquals(95, cap);
        assertEquals(106, MiniPlayerLayout.occupiedHeight(124, 11, cap));
        assertEquals(80, MiniPlayerLayout.occupiedHeight(80, 11, cap));
    }

    @Test
    public void compactThresholdTracksDensityAndIgnoresEmptyPlayer() {
        assertEquals(108, MiniPlayerLayout.settingsHeightCap(164, 12, 1920, 2f));
        assertEquals(0, MiniPlayerLayout.settingsHeightCap(165, 12, 1920, 2f));
        assertEquals(0, MiniPlayerLayout.occupiedHeight(0, 12, 0));
    }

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
