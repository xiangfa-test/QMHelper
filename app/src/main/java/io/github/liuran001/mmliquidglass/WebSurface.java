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

    static boolean visible(int width, int height) {
        // Ignore one-pixel preload surfaces.
        return width > 1 && height > 1;
    }
}
