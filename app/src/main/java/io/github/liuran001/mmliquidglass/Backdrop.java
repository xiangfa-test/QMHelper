package io.github.liuran001.mmliquidglass;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.RequiresApi;

import java.lang.reflect.Method;

/** Paints host pages via recorded display lists, redrawing them when reflection is unavailable. */
@RequiresApi(Build.VERSION_CODES.Q)
final class Backdrop {

    private static Method sDrawChild;
    private static boolean sDrawChildResolved;

    /** UI thread scratch. */
    private static final int[] sPos = new int[2];
    private static final Rect sVisible = new Rect();
    /** Reused drawChild arguments. */
    private static final Object[] sArgs = new Object[3];

    private Backdrop() {
    }

    /** Draws the visible pages of {@code pager}, clipped to the given size. */
    static void draw(RecordingCanvas c, ViewGroup pager, boolean night,
                     int left, int top, int width, int height) {
        // Base fill: uncovered areas turn opaque black after the blur.
        c.drawColor(night ? 0xFF111111 : 0xFFF7F7F7);
        Method drawChild = drawChild();
        boolean recorded = false;
        boolean sawPage = false;
        if (drawChild != null) {
            try {
                if (pager.getClass().getName().endsWith(".StackLayout")
                        && pager.getParent() instanceof ViewGroup && pager.getAnimation() == null) {
                    drawRecordedStack(c, (ViewGroup) pager.getParent(), pager, drawChild, left, top, width, height);
                    sawPage = true;
                } else {
                    sawPage = drawRecorded(c, pager, drawChild, left, top, width, height);
                }
                recorded = true;
            } catch (Throwable t) {
                // Not retried: a failed reflective call fails again.
                sDrawChild = null;
                LiquidGlassModule.logErr("recorded page capture failed, redrawing pages", t);
            }
        }
        if (!recorded) {
            sawPage = drawRedrawn(c, pager, left, top, width, height);
        }
        if (!sawPage) {
            drawPager(c, pager, left, top);
        }
    }

    /** Replays QQ Music's stack display list as a unit, background and clip included. */
    private static void drawRecordedStack(Canvas canvas, ViewGroup containingView, ViewGroup stack,
                                          Method drawChild, int left, int top, int width, int height)
            throws ReflectiveOperationException {
        ViewGeom.unscaledScreenPos(containingView, sPos);
        int saved = canvas.save();
        try {
            canvas.clipRect(0, 0, width, height);
            canvas.translate(sPos[0] - containingView.getScrollX() - left,
                    sPos[1] - containingView.getScrollY() - top);
            sArgs[0] = canvas;
            sArgs[1] = stack;
            sArgs[2] = containingView.getDrawingTime();
            drawChild.invoke(containingView, sArgs);
        } finally {
            canvas.restoreToCount(saved);
            sArgs[0] = null;
            sArgs[1] = null;
            sArgs[2] = null;
        }
    }

    /** Draws pages from the pager's recorded display lists; returns whether any page is visible. */
    private static boolean drawRecorded(Canvas c, ViewGroup pager, Method drawChild,
                                        int left, int top, int width, int height)
            throws ReflectiveOperationException {
        // Content-space origin; drawChild adds each page's own position and transform.
        ViewGeom.unscaledScreenPos(pager, sPos);
        float ox = sPos[0] - pager.getScrollX() - left;
        float oy = sPos[1] - pager.getScrollY() - top;
        float cl = -ox;
        float ct = -oy;
        float cr = cl + width;
        float cb = ct + height;
        Object[] args = sArgs;
        args[0] = c;
        args[2] = pager.getDrawingTime();
        boolean sawPage = false;
        int save = c.save();
        try {
            c.translate(ox, oy);
            c.clipRect(cl, ct, cr, cb);
            for (int i = 0; i < pager.getChildCount(); i++) {
                View page = pager.getChildAt(i);
                if (page.getVisibility() != View.VISIBLE) {
                    continue;
                }
                sawPage = true;
                float pl = page.getLeft() + page.getTranslationX();
                float pt = page.getTop() + page.getTranslationY();
                if (pl >= cr || pt >= cb
                        || pl + page.getWidth() <= cl || pt + page.getHeight() <= ct) {
                    continue; // nowhere near the pill
                }
                if (page.getAnimation() != null) {
                    // Legacy Animation already stepped by the pager's pass.
                    int s = c.save();
                    c.translate(pl, pt);
                    page.draw(c);
                    c.restoreToCount(s);
                } else {
                    args[1] = page;
                    drawChild.invoke(pager, args);
                }
            }
        } finally {
            c.restoreToCount(save);
            // Held statically; must not keep the canvas or a page alive.
            args[0] = null;
            args[1] = null;
            args[2] = null;
        }
        return sawPage;
    }

    /** Redraw path: draws each visible page at its own screen position. */
    private static boolean drawRedrawn(Canvas c, ViewGroup pager,
                                       int left, int top, int width, int height) {
        boolean drewAny = false;
        for (int i = 0; i < pager.getChildCount(); i++) {
            View page = pager.getChildAt(i);
            if (page.getVisibility() != View.VISIBLE
                    || !page.getGlobalVisibleRect(sVisible) || sVisible.isEmpty()) {
                continue;
            }
            page.getLocationOnScreen(sPos);
            float dx = sPos[0] - left;
            float dy = sPos[1] - top;
            int save = c.save();
            c.translate(dx, dy);
            // Clip in page coordinates so ViewGroup can reject non-intersecting children.
            c.clipRect(-dx, -dy, -dx + width, -dy + height);
            page.draw(c);
            c.restoreToCount(save);
            drewAny = true;
        }
        return drewAny;
    }

    /** Fallback: the pager as a whole. */
    private static void drawPager(Canvas c, ViewGroup pager, int left, int top) {
        pager.getLocationOnScreen(sPos);
        int save = c.save();
        c.translate(sPos[0] - left, sPos[1] - top);
        pager.draw(c);
        c.restoreToCount(save);
    }

    private static Method drawChild() {
        if (!sDrawChildResolved) {
            sDrawChildResolved = true;
            try {
                Method m = ViewGroup.class.getDeclaredMethod("drawChild",
                        Canvas.class, View.class, long.class);
                m.setAccessible(true);
                sDrawChild = m;
            } catch (Throwable t) {
                LiquidGlassModule.logErr(
                        "ViewGroup.drawChild out of reach, pages are redrawn", t);
            }
        }
        return sDrawChild;
    }
}
