package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MusicNavigationClearanceTest {
    @Test
    public void clearsProductionGestureBarWithAnEightDpGap() {
        // At 420 dpi, the device's 16 dp gesture inset and the 8 dp gap are 42 and 21 pixels.
        int offset = MusicNavigation.bottomNavigationClearance(2379, 2400, 42, 21);
        assertEquals(42, offset);
        assertEquals(2337, 2379 - offset);
    }

    @Test
    public void respectsClearanceAlreadyProvidedByHost() {
        assertEquals(0, MusicNavigation.bottomNavigationClearance(2316, 2400, 42, 21));
        assertEquals(7, MusicNavigation.bottomNavigationClearance(2344, 2400, 42, 21));
    }

    @Test
    public void keepsOriginalAnchorWhenThereIsNoSystemNavigationInset() {
        assertEquals(0, MusicNavigation.bottomNavigationClearance(1906, 1920, 0, 14));
    }
}
