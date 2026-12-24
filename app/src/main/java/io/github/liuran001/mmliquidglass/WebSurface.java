package io.github.liuran001.mmliquidglass;

final class WebSurface {
    static boolean matches(Class<?> type) {
        for (; type != null; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.equals("com.tencent.smtt.sdk.WebView")
                    || name.equals("com.tencent.mobileqq.webviewplugin.CustomWebView")) return true;
        }
        return false;
    }

    static int nextDelay(int previous) {
        return previous == 0 ? 32 : Math.min(256, previous * 2);
    }

    static boolean visible(int width, int height) {
        // Ignore one-pixel preload surfaces.
        return width > 1 && height > 1;
    }
}
