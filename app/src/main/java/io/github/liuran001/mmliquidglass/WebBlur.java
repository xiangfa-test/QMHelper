package io.github.liuran001.mmliquidglass;

import android.graphics.*;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RequiresApi;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** Blur the web layer in place. Never draw the WebView a second time. */
@RequiresApi(31)
final class WebBlur {
    final View web;
    final LiquidGlassPanel player;
    private final LiquidGlassPanel nav;
    private final int[] origin = new int[2], pos = new int[2];
    private final Rect bar = new Rect(), mini = new Rect(), tmp = new Rect();
    private boolean applied, failed;
    private int width, height;
    private final Rect region = new Rect();
    private RenderEffect blurred, source;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix scale = new Matrix();
    private final Rect maskBar = new Rect(), maskMini = new Rect();
    private Bitmap mask;
    private float barRadius, miniRadius;

    private DockWindow window;
    WebBlur(View web, LiquidGlassPanel nav, LiquidGlassPanel player, View dock) {
        if (dock != null) {
            try {
                window = new DockWindow(dock, nav, player);
            } catch (RuntimeException e) {
                LiquidGlassModule.logErr("web panel unavailable, using local blur", e);
            }
        }
        this.web = web;
        this.nav = nav;
        this.player = player;
        // The host reserves two separate bottom insets on its desktop web tab.
        // Leave the WebView and touch hierarchy intact. Restore the pager constraints on exit.
        View childPager = null;
        boolean desktopWeb = false;
        for (View v = web; v.getParent() instanceof ViewGroup; v = (View)v.getParent()) {
            String type = v.getClass().getName();
            if (type.endsWith(".WebMainDeskWebView")) desktopWeb = true;
            if (type.endsWith(".MainDesckChildViewPager")) childPager = v;
            if (type.endsWith(".MainDeskViewPager") && desktopWeb && childPager != null) {
                desktop = v;
                tabs = childPager;
                break;
            }
        }
    }

    private View desktop, tabs;
    private boolean measuring;

    // The host changes its margins as tabs change. Leave LayoutParams untouched
    // so the next native layout always uses the host's current constraints.
    private void fitPager(View desktop) {
        if (desktop == null || measuring || !(desktop.getParent() instanceof View)) return;
        View parent = (View) desktop.getParent();
        int bottom = parent.getHeight() - parent.getPaddingBottom();
        int gap = bottom - desktop.getBottom();
        if (gap <= 0 || gap > bottom/5 || desktop.getWidth() <= 0) return;
        measuring = true;
        try {
            desktop.measure(View.MeasureSpec.makeMeasureSpec(desktop.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bottom-desktop.getTop(), View.MeasureSpec.EXACTLY));
            desktop.layout(desktop.getLeft(), desktop.getTop(), desktop.getRight(), bottom);
        } finally {
            measuring = false;
        }
    }

    private boolean bounds(View panel, Rect dest) {
        tmp.setEmpty();
        if (panel != null && panel.isShown() && panel.getAlpha() > 0f) {
            panel.getLocationInWindow(pos);
            tmp.set(0, 0, panel.getWidth(), panel.getHeight());
            tmp.offset(pos[0]-origin[0], pos[1]-origin[1]);
            if (!tmp.intersects(0,0,width,height)) tmp.setEmpty();
        }
        if (tmp.equals(dest)) return false;
        dest.set(tmp);
        return true;
    }

    void interact() {
        if (window != null) window.interact();
    }

    void update(boolean layout) {
        if (failed || measuring || !web.isHardwareAccelerated()) return;
        if (layout) {
            fitPager(desktop);
            fitPager(tabs);
        }
        web.getLocationInWindow(origin);
        boolean resized = width != web.getWidth() || height != web.getHeight();
        boolean changed = resized;
        width = web.getWidth();
        height = web.getHeight();
        changed |= bounds(nav, bar);
        changed |= bounds(player, mini);
        if (window != null) {
            if (window.sync(changed)) {
                nav.webMask(true);
                if (player != null) player.webMask(true);
                return;
            }
            window.close();
            window = null;
            changed = true;
        }
        if (!changed) return;
        if (resized && ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("webMask",
                "web=" + width + "x" + height + " y=" + origin[1] + " bar=" + bar + " mini=" + mini);
        if (bar.isEmpty() && mini.isEmpty()) { clear(); return; }
        try {
            region.set(bar);
            region.union(mini);
            // The render thread may still reference the previous bitmap. Reuse it
            // unchanged for translations, never erase or recycle a submitted mask.
            int w = (region.width()+3)/4, h = (region.height()+3)/4;
            float r = bar.isEmpty() ? 0 : nav.surfaceCornerRadius();
            float m = mini.isEmpty() ? 0 : player.surfaceCornerRadius();
            boolean same = sameShape(bar, maskBar) & sameShape(mini, maskMini);
            if (mask == null || mask.getWidth() != w || mask.getHeight() != h ||
                    r != barRadius || m != miniRadius ||
                    !same) {
                mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
                Canvas c = new Canvas(mask);
                c.scale(.25f,.25f);
                if (!bar.isEmpty()) c.drawRoundRect(maskBar.left,maskBar.top,maskBar.right,maskBar.bottom,r,r,paint);
                if (!mini.isEmpty()) c.drawRoundRect(maskMini.left,maskMini.top,maskMini.right,maskMini.bottom,m,m,paint);
                barRadius = r;
                miniRadius = m;
            }
            BitmapShader shader = new BitmapShader(mask, Shader.TileMode.DECAL, Shader.TileMode.DECAL);
            scale.setScale(4,4);
            scale.postTranslate(region.left, region.top);
            shader.setLocalMatrix(scale);
            float radius = 10 * web.getResources().getDisplayMetrics().density;
            if (blurred == null) blurred = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
            // WebView text can be drawn on transparent pixels. Keeping the sharp
            // source underneath the blur makes those glyphs visible a second time.
            RenderEffect coverage = RenderEffect.createShaderEffect(shader);
            if (source == null) source = RenderEffect.createOffsetEffect(0, 0);
            RenderEffect outside = RenderEffect.createBlendModeEffect(source, coverage, BlendMode.DST_OUT);
            RenderEffect inside = RenderEffect.createBlendModeEffect(blurred, coverage, BlendMode.DST_IN);
            // Complementary premultiplied weights also preserve antialiased edges.
            web.setRenderEffect(RenderEffect.createBlendModeEffect(outside, inside, BlendMode.PLUS));
            applied = true;
            nav.webMask(!bar.isEmpty());
            if (player != null) player.webMask(!mini.isEmpty());
        } catch (RuntimeException ex) {
            failed = true;
            clear();
            LiquidGlassModule.logErr("web mask failed", ex);
        }
    }

    private boolean sameShape(Rect panel, Rect saved) {
        tmp.set(panel);
        if (!tmp.isEmpty()) tmp.offset(-region.left, -region.top);
        if (saved.equals(tmp)) return true;
        saved.set(tmp);
        return false;
    }

    private void clear() {
        if (applied) web.setRenderEffect(null);
        applied = false;
        nav.webMask(false);
        if (player != null) player.webMask(false);
    }

    void stop() {
        if (window != null) window.close();
        clear();
        if (desktop != null) {
            tabs.forceLayout();
            desktop.forceLayout();
            desktop.requestLayout();
        }
    }
}
