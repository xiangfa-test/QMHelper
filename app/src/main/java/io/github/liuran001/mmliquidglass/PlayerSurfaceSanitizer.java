package io.github.liuran001.mmliquidglass;

import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** Keeps host backing surfaces out of the glass without touching interactive rows. */
final class PlayerSurfaceSanitizer {
    private PlayerSurfaceSanitizer() { }

    static void clearBackground(View view) {
        if (view == null) return;
        Drawable background = view.getBackground();
        if (background == null) return;
        boolean opaque = background.getOpacity() == PixelFormat.OPAQUE;
        boolean knownFill = background instanceof android.graphics.drawable.ColorDrawable
                || background instanceof android.graphics.drawable.GradientDrawable;
        if (!opaque && !knownFill) return;
        view.setBackground(null);
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("playerLayout",
                "clearBackground=" + view.getClass().getName() + ":" + background.getClass().getName());
    }

    static void clearAncestorFills(View dock, FrameLayout outerDock) {
        if (dock == null || outerDock == null) return;
        for (View current = dock; current != null && current != outerDock; ) {
            ViewParent parent = current.getParent();
            if (!(parent instanceof View)) break;
            View ancestor = (View) parent;
            if (!ancestor.isClickable() && ancestor.getWidth() >= dock.getWidth() * .85f) {
                clearBackground(ancestor);
                if (ancestor instanceof ViewGroup && ancestor.getForeground() != null) {
                    ancestor.setForeground(null);
                }
            }
            current = ancestor;
        }
    }
}
