package io.github.liuran001.mmliquidglass;

import org.junit.Test;
import static org.junit.Assert.*;

public class WebSurfaceTest {
    @Test public void backsOffRepeatedMissesWithoutDisablingLateDiscovery() {
        int delay = 0;
        for (int expected : new int[]{32,64,128,256,256}) {
            delay = WebSurface.nextDelay(delay);
            assertEquals(expected, delay);
        }
    }

    @Test public void ignoresClippedAndPreloadViews() {
        assertFalse(WebSurface.visible(0, 500));
        assertFalse(WebSurface.visible(500, 1));
        assertFalse(WebSurface.visible(1, 1));
        assertTrue(WebSurface.visible(1080, 600));
    }

    @Test public void unrelatedWebViewNamesAreNotEnough() {
        class CustomWebView {}
        assertFalse(WebSurface.matches(CustomWebView.class));
    }
}
