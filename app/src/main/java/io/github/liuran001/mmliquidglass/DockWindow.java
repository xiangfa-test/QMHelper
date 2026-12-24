package io.github.liuran001.mmliquidglass;

import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import androidx.annotation.RequiresApi;
import java.lang.reflect.Method;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** Host-owned drawing surface. The original controls still handle all input. */
@RequiresApi(31)
@android.annotation.SuppressLint("ViewConstructor")
final class DockWindow extends View {
    private final View dock;
    private final WindowManager wm;
    private final int[] origin = new int[2], xy = new int[2];
    private final WindowManager.LayoutParams lp;
    private Drawable bar, mini;
    private Method corner;
    private boolean added, hidden, broken;
    private float original;
    private final LiquidGlassPanel navigation, player;

    DockWindow(View dock, LiquidGlassPanel nav, LiquidGlassPanel plate) {
        super(dock.getContext());
        this.dock = dock;
        navigation = nav;
        player = plate;
        wm = getContext().getSystemService(WindowManager.class);
        lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setFitInsetsTypes(0);
        lp.setTitle("QMHelper.WebPanel");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private boolean queued, immediate;
    private long lastFrame, interactiveUntil;
    private final Runnable redraw = () -> {
        queued = immediate = false;
        if (added && !broken) invalidate();
    };

    void interact() {
        interactiveUntil = android.os.SystemClock.uptimeMillis() + 300L;
    }

    boolean sync(boolean moving) {
        if (broken || !dock.isAttachedToWindow() || wm == null) return false;
        try {
            if (!wm.isCrossWindowBlurEnabled()) {
                report("fallback: system blur disabled");
                return false;
            }
            int h = Math.min(dock.getRootView().getHeight(), dock.getHeight() * 2);
            int w = dock.getRootView().getWidth();
            int y = dock.getRootView().getHeight()-h;
            if (w <= 0 || h <= 0) return false;
            if (!added || lp.width != w || lp.height != h || lp.y != y) {
                lp.width = w;
                lp.height = h;
                lp.y = y;
                lp.token = dock.getApplicationWindowToken();
                if (!added) {
                    wm.addView(this, lp);
                    added = true;
                } else wm.updateViewLayout(this, lp);
            }
            // SurfaceFlinger updates the backdrop independently. Only redraw the
            // controls at full rate while their geometry or touch state is changing.
            long now = android.os.SystemClock.uptimeMillis();
            boolean quick = moving || now < interactiveUntil || dock.isDirty();
            // A web scroll may invalidate only the host. The compositor tracks
            // backdrop changes without redrawing a stationary dock each frame.
            if (!quick && lastFrame != 0 && now - lastFrame < 100) return true;
            if (quick && queued && !immediate) {
                removeCallbacks(redraw);
                queued = false;
            }
            if (!queued) {
                queued = true;
                immediate = quick;
                // Begin a separate traversal on vsync rather than invalidating from
                // inside the host's pre-draw, which can miss the panel's deadline.
                if (quick) postOnAnimation(redraw);
                else postOnAnimationDelayed(redraw, Math.max(0L, 33L - (now - lastFrame)));
            }
            return true;
        } catch (RuntimeException ex) {
            fail(ex);
            return false;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!added) return;
        try {
            Object root = View.class.getMethod("getViewRootImpl").invoke(this);
            Method create = root.getClass().getMethod("createBackgroundBlurDrawable");
            bar = (Drawable) create.invoke(root);
            mini = (Drawable) create.invoke(root);
            corner = bar.getClass().getMethod("setCornerRadius", float.class);
            Method blur = bar.getClass().getMethod("setBlurRadius", int.class);
            int radius = Math.round(22 * getResources().getDisplayMetrics().density);
            blur.invoke(bar,radius);
            blur.invoke(mini,radius);
            original = dock.getTransitionAlpha();
            dock.setTransitionAlpha(0f);
            hidden = true;
            report("attached");
        } catch (Exception ex) { fail(ex); }
    }

    private void paint(Canvas c, Drawable effect, LiquidGlassPanel panel) throws ReflectiveOperationException {
        boolean draw = panel != null && panel.isShown() && panel.getAlpha() > 0 && panel.getWidth()>0;
        effect.setVisible(draw,false);
        if (!draw) return;
        panel.getLocationOnScreen(xy);
        int x = xy[0]-origin[0], y = xy[1]-origin[1];
        effect.setBounds(x,y,x+panel.getWidth(),y+panel.getHeight());
        corner.invoke(effect, panel.surfaceCornerRadius());
        effect.draw(c);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (broken || !hidden || !dock.isShown()) return;
        lastFrame = android.os.SystemClock.uptimeMillis();
        int save = canvas.save();
        try {
            getLocationOnScreen(origin);
            paint(canvas, bar, navigation);
            paint(canvas, mini, player);
            dock.getLocationOnScreen(xy);
            canvas.translate(xy[0]-origin[0],xy[1]-origin[1]);
            dock.draw(canvas);
        } catch (Exception ex) { fail(ex); }
        finally { canvas.restoreToCount(save); }
    }

    private void fail(Exception e) {
        broken = true;
        report("failed " + e);
        restore();
        dock.invalidate();
    }
    private void report(String text) {
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("webPanel", text);
    }
    private void restore() {
        if (hidden) dock.setTransitionAlpha(original);
        hidden = false;
    }
    @Override protected void onDetachedFromWindow() {
        if (added) {
            broken = true;
            dock.invalidate();
        }
        restore();
        super.onDetachedFromWindow();
    }
    void close() {
        removeCallbacks(redraw);
        restore();
        if (added) {
            added = false;
            try { wm.removeView(this); }
            catch (IllegalArgumentException detached) { report("already detached"); return; }
            report("removed");
        }
    }
}
