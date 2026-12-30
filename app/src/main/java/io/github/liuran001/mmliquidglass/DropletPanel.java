package io.github.liuran001.mmliquidglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.Objects;

/** KernelSU selection droplet (lens + inner shadow) over the page plus tab rows at 1 + 0.2 * progress. */
@RequiresApi(Build.VERSION_CODES.S)
@android.annotation.SuppressLint("ViewConstructor") // 由导航代码传入宿主视图，不从 XML 加载。
final class DropletPanel extends View {

    /** KernelSU: refractionHeight = 10.dp * progress, on a 56dp-tall droplet. */
    private static final float REFRACTION_DP = 10f;
    /** KernelSU: refractionAmount = 14.dp * progress, on a 56dp-tall droplet. */
    private static final float AMOUNT_DP = 14f;
    /** KernelSU: chromaticAberration = 0.5f. Dynamic drag damping is handled separately. */
    private static final float ABERRATION = 0.5f;
    /** Slightly wider than the previous ~15% rim, without reaching the centre. */
    private static final float REFRACTION_FRACTION = 0.18f;
    /** Keep the pressed backdrop on the same material as the resting pill. */
    private static final float BACKDROP_BLUR_DP = 4f;
    private static final float BACKDROP_SATURATION = 1.5f;
    /** KernelSU: lerp(1f, 1.2f, progress), halved here since the droplet is shorter than 56dp. */
    private static final float TAB_ZOOM = 0.1f;

    private static final String LENS_SHADER = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float2 offset;\n"
            + "uniform float4 cornerRadii;\n"
            + "uniform float refractionHeight;\n"
            + "uniform float refractionAmount;\n"
            + "uniform float depthEffect;\n"
            + "uniform float chromaticAberration;\n"
            + LiquidGlassPanel.SDF_SOURCE
            + "float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = size * 0.5;\n"
            + "    float2 centeredCoord = (coord + offset) - halfSize;\n"
            + "    float radius = radiusAt(coord, cornerRadii);\n"
            + "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n"
            + "    if (-sd >= refractionHeight) { return content.eval(coord); }\n"
            + "    sd = min(sd, 0.0);\n"
            + "    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;\n"
            + "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n"
            + "    float2 grad = safeUnit(gradSdRoundedRect(centeredCoord, halfSize,"
            + "            gradRadius) + depthEffect * safeUnit(centeredCoord));\n"
            + "    float2 refractedCoord = coord + d * grad;\n"
            + "    float dispersionIntensity = chromaticAberration"
            + "            * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));\n"
            + "    float2 dispersedCoord = d * grad * dispersionIntensity;\n"
            + "    half4 color = half4(0.0);\n"
            + "    half4 red = content.eval(refractedCoord + dispersedCoord);\n"
            + "    color.r += red.r / 3.5; color.a += red.a / 7.0;\n"
            + "    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));\n"
            + "    color.r += orange.r / 3.5; color.g += orange.g / 7.0; color.a += orange.a / 7.0;\n"
            + "    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));\n"
            + "    color.r += yellow.r / 3.5; color.g += yellow.g / 3.5; color.a += yellow.a / 7.0;\n"
            + "    half4 green = content.eval(refractedCoord);\n"
            + "    color.g += green.g / 3.5; color.a += green.a / 7.0;\n"
            + "    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));\n"
            + "    color.g += cyan.g / 3.5; color.b += cyan.b / 3.0; color.a += cyan.a / 7.0;\n"
            + "    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));\n"
            + "    color.b += blue.b / 3.0; color.a += blue.a / 7.0;\n"
            + "    half4 purple = content.eval(refractedCoord - dispersedCoord);\n"
            + "    color.r += purple.r / 7.0; color.b += purple.b / 3.0; color.a += purple.a / 7.0;\n"
            + "    return color;\n"
            + "}\n";

    /** KernelSU inner shadow: 8dp * progress radius, black @ 0.15, alpha = progress, rounded-rect SDF. */
    private static final String INNER_SHADOW_SHADER = ""
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float blur;\n"
            + "uniform float alpha;\n"
            + LiquidGlassPanel.SDF_SOURCE
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = size * 0.5;\n"
            + "    float sd = sdRoundedRect(coord - halfSize, halfSize, radius);\n"
            + "    float t = 1.0 - smoothstep(0.0, blur, -sd);\n"
            + "    half a = half(alpha * t * t);\n"
            + "    return half4(0.0, 0.0, 0.0, a);\n"
            + "}\n";

    private final WeakReference<ViewGroup> mPagerRef;
    private WeakReference<ViewGroup> mTabRowRef;
    private final float mDensity;
    private final int mPad;
    private boolean mNight;

    private final RenderNode mNode = new RenderNode("wxDroplet");
    /** Blurred page-only layer under the tab copy. */
    private final RenderNode mBackdropNode = new RenderNode("wxDropletBackdrop");
    private RenderEffect mBackdropEffect;
    /** AGSL (Android 13+); null when unsupported, leaving the plain tinted capsule. */
    private RuntimeShader mLens;
    private RuntimeShader mInnerShader;

    private final Paint mWash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mPressTint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHighlight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInnerShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClip = new Path();
    private final Paint mPillSurface = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Reused across draws rather than allocated per frame.
    private final int[] mTmp = new int[2];
    private final int[] mSelf = new int[2];
    private final int[] mSrc = new int[2];
    private WeakReference<View> mPillRef = new WeakReference<>(null);

    /** The glass pill, redrawn into the droplet's backdrop as KernelSU does. */
    void setPill(View pill) {
        mPillRef = new WeakReference<>(pill);
    }

    private static final android.graphics.PorterDuffXfermode SRC_ATOP =
            new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.SRC_ATOP);
    private final Paint mAccent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mAccentCache;
    private Integer mCustomContentColor;

    void setSelectionContentColor(Integer color) {
        if (Objects.equals(mCustomContentColor, color)) return;
        mCustomContentColor = color;
        invalidate();
    }

    /** Selected-tab colour read from the app's own theme. */
    private int accentColour(ViewGroup tabRow) {
        for (int i = 0; i < tabRow.getChildCount(); i++) {
            View tab = tabRow.getChildAt(i);
            if (!tab.isSelected()) {
                continue;
            }
            int c = firstLabelColour(tab, 0);
            // Reject near-neutral colours: an unsettled selection may read an unselected label.
            if (c != 0 && !isNeutral(c)) {
                mAccentCache = c;
                return c;
            }
        }
        return mAccentCache != 0 ? mAccentCache : 0xFF07C160; // WeChat green
    }

    private static boolean isNeutral(int c) {
        int r = (c >> 16) & 0xFF;
        int g = (c >> 8) & 0xFF;
        int b = c & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max - min < 24;
    }

    private int firstLabelColour(View v, int depth) {
        if (depth > 4 || v.getVisibility() != VISIBLE) {
            return 0;
        }
        if (v instanceof android.widget.TextView) {
            android.widget.TextView tv = (android.widget.TextView) v;
            if (tv.getBackground() == null && tv.getText() != null
                    && tv.getText().length() > 0) {
                android.content.res.ColorStateList nativeColors = tv.getTextColors();
                return nativeColors.getColorForState(tv.getDrawableState(), nativeColors.getDefaultColor()) | 0xFF000000;
            }
            return 0;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                int c = firstLabelColour(g.getChildAt(i), depth + 1);
                if (c != 0) {
                    return c;
                }
            }
        }
        return 0;
    }

    /** Draws a tab tinted with the accent; views that own their colour are repainted untinted above. */
    private void drawTab(Canvas c, View tab, int accent) {
        if (tab.getVisibility() != VISIBLE
                || tab.getWidth() <= 0 || tab.getHeight() <= 0) {
            return;
        }
        int w = tab.getWidth();
        int h = tab.getHeight();
        // The badge can reach past the tab bounds, so grow the layer instead of clipping.
        float pad = h * 0.5f;
        int l = c.saveLayer(-pad, -pad, w + pad, h + pad, null);
        tab.draw(c);
        mAccent.setColor(accent);
        mAccent.setXfermode(SRC_ATOP);
        c.drawRect(-pad, -pad, w + pad, h + pad, mAccent);
        mAccent.setXfermode(null);
        c.restoreToCount(l);
        // Badge views paint from a parent, so redraw the tab clipped to badge bounds;
        // willNotDraw() is what separates a badge from a plain background.
        if (tab instanceof ViewGroup) {
            mBadgeCount = 0;
            collectBadges((ViewGroup) tab, 0f, 0f, 0);
            if (mBadgeCount > 0) {
                int s = c.save();
                mBadgeClip.reset();
                for (int i = 0; i < mBadgeCount; i++) {
                    android.graphics.RectF r = mBadges.get(i);
                    float rr = r.height() * 0.5f;
                    mBadgeClip.addRoundRect(r, rr, rr, Path.Direction.CW);
                }
                c.clipPath(mBadgeClip);
                tab.draw(c);
                c.restoreToCount(s);
            }
        }
    }

    /** True for views that own their colour and must survive the accent tint. */
    private static boolean ownsItsColour(View v) {
        // QQ Music's 1px layout anchors would cut stripes into the tinted icon.
        return v.getClass().getSimpleName().contains("Badge");
    }

    /** Badge bounds, pooled because this runs on every drag frame. */
    private final java.util.ArrayList<android.graphics.RectF> mBadges =
            new java.util.ArrayList<>(4);
    private int mBadgeCount;
    private final Path mBadgeClip = new Path();

    private void addBadge(float l, float t, float r, float b) {
        if (mBadgeCount == mBadges.size()) {
            mBadges.add(new android.graphics.RectF());
        }
        mBadges.get(mBadgeCount++).set(l, t, r, b);
    }

    /** Collects the bounds of everything in the tab that owns its colour. */
    private void collectBadges(ViewGroup parent, float ox, float oy, int depth) {
        if (depth > 4) {
            return;
        }
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() != VISIBLE
                    || child.getWidth() <= 0 || child.getHeight() <= 0) {
                continue;
            }
            // Use translation too: QUIBadge is centred with translationY, not laid out there.
            float cx = ox + child.getLeft() + child.getTranslationX();
            float cy = oy + child.getTop() + child.getTranslationY();
            if (child instanceof ViewGroup && ((ViewGroup) child).getChildCount() > 0) {
                collectBadges((ViewGroup) child, cx, cy, depth + 1);
            } else if (ownsItsColour(child) && !child.willNotDraw()) {
                addBadge(cx, cy, cx + child.getWidth(), cy + child.getHeight());
            }
        }
    }

    /** Half-height of the tab's content stack from its centre. */
    private static float contentHalfHeight(ViewGroup tabRow) {
        if (tabRow == null || tabRow.getChildCount() == 0) {
            return 0f;
        }
        View tab = TabBarBridge.tabAt(tabRow, 0);
        if (tab == null || tab.getHeight() <= 0) {
            return 0f;
        }
        float centre = tab.getHeight() * 0.5f;
        if (!(tab instanceof ViewGroup) || ((ViewGroup) tab).getChildCount() == 0) {
            return centre;
        }
        View content = ((ViewGroup) tab).getChildAt(0);
        // QQ's full-column child is not the icon+label stack; signal no usable content.
        if (content.getVisibility() != VISIBLE || content.getHeight() <= 0
                || (content.getTop() <= 1
                && content.getBottom() >= tab.getHeight() - 1)) {
            return -1f;
        }
        return Math.max(centre - content.getTop(),
                content.getTop() + content.getHeight() - centre);
    }

    private float mProgress;

    DropletPanel(Context ctx, ViewGroup pager, ViewGroup tabRow,
                 float density, boolean night) {
        super(ctx);
        mPagerRef = new WeakReference<>(pager);
        mTabRowRef = new WeakReference<>(tabRow);
        mDensity = density;
        mPad = Math.round(AMOUNT_DP * density) + Math.round(density * 4f);

        if (Build.VERSION.SDK_INT >= LiquidGlassPanel.LENS_MIN_SDK) {
            try {
                mLens = new RuntimeShader(LENS_SHADER);
                mInnerShader = new RuntimeShader(INNER_SHADOW_SHADER);
                ColorMatrix saturation = new ColorMatrix();
                saturation.setSaturation(BACKDROP_SATURATION);
                RenderEffect saturate = RenderEffect.createColorFilterEffect(
                        new ColorMatrixColorFilter(saturation));
                float blur = BACKDROP_BLUR_DP * density;
                mBackdropEffect = RenderEffect.createBlurEffect(
                        blur, blur, saturate, Shader.TileMode.CLAMP);
            } catch (Throwable t) {
                mLens = null;
                LiquidGlassModule.logErr("droplet shader rejected", t);
            }
        }
        setTheme(night);
        mPressTint.setColor(0x08000000);
        mHighlight.setStyle(Paint.Style.STROKE);
        mHighlight.setStrokeWidth(density);
        mHighlight.setColor(0x1FFFFFFF);
        mInnerShadow.setStyle(Paint.Style.FILL);
        setWillNotDraw(false);
    }

    /** Updates the resting wash and lens fallback without stacking a background. */
    void setTheme(boolean night) {
        mNight = night;
        // Same 40% wash as LiquidGlassPanel.
        mPillSurface.setColor(night ? 0x662C2C2E : 0x66F2F2F7);
        mWash.setColor(night ? 0x1AFFFFFF : 0x1A000000);
        invalidate();
    }

    /** Rebinds the tab row when the host app rebuilds its dynamic bottom bar. */
    void setTabRow(ViewGroup tabRow) {
        mTabRowRef = new WeakReference<>(tabRow);
        invalidate();
    }

    /** Press progress, 0..1, driven by the drag controller's spring. */
    void setProgress(float p) {
        if (mProgress != p) {
            mProgress = p;
            invalidate();
        }
    }

    /** translationX moves the view without redrawing; invalidate so the lens follows what is underneath. */
    void refresh() {
        if (mProgress > 0.01f) {
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        mClip.reset();
        float r = h * 0.5f;
        mClip.addRoundRect(0, 0, w, h, r, r, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float radius = h * 0.5f;
        float p = mProgress;

        boolean drewLens = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && mLens != null && p > 0.01f && canvas.isHardwareAccelerated()) {
            try {
                drewLens = drawLens(canvas, w, h, radius, p);
            } catch (Throwable t) {
                mLens = null;
                LiquidGlassModule.logErr("droplet lens failed", t);
            }
        }

        // With the lens active these tints are inside its backdrop; the fallback keeps the same order.
        if (!drewLens) {
            drawSurfaceTints(canvas, 0f, 0f, w, h, radius, p);
            if (mCustomContentColor != null && p > 0.01f
                    && ViewGeom.unscaledScreenPos(this, mSelf)) {
                int save = canvas.save();
                try {
                    canvas.clipPath(mClip);
                    drawTintedTabs(canvas, mTabRowRef.get(), mSelf, 0, p, mCustomContentColor);
                } finally {
                    canvas.restoreToCount(save);
                }
            } else {
                drawRestingTab(canvas);
            }
        }
        if (p > 0f) {
            mHighlight.setAlpha(Math.round(0x1F * p));
            float half = mHighlight.getStrokeWidth() * 0.5f;
            canvas.drawRoundRect(half, half, w - half, h - half,
                    radius - half, radius - half, mHighlight);

            float inner = 8f * mDensity * p;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && inner > 0.5f && mInnerShader != null
                    && canvas.isHardwareAccelerated()) {
                mInnerShader.setFloatUniform("size", w, h);
                mInnerShader.setFloatUniform("radius", radius);
                mInnerShader.setFloatUniform("blur", inner);
                mInnerShader.setFloatUniform("alpha", 0.15f * p);
                mInnerShadow.setShader(mInnerShader);
                mInnerShadow.setAlpha(255);
                canvas.drawRoundRect(0, 0, w, h, radius, radius, mInnerShadow);
            }
        }
    }

    /** Draws the resting wash and press tint below tab content. */
    private void drawSurfaceTints(Canvas canvas, float left, float top,
                                  float right, float bottom, float radius, float p) {
        // Black wash reads heavier than white; the light capsule uses half the opacity.
        int restingAlpha = mNight ? 0x1A : 0x0D;
        int washAlpha = Math.round(restingAlpha * (1f - p));
        if (washAlpha > 0) {
            mWash.setAlpha(washAlpha);
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, mWash);
        }
        int pressAlpha = Math.round(0x08 * p);
        if (pressAlpha > 0) {
            mPressTint.setAlpha(pressAlpha);
            canvas.drawRoundRect(left, top, right, bottom,
                    radius, radius, mPressTint);
        }
    }

    /** Repaints the selected tab above the capsule so only the background is tinted. */
    private void drawRestingTab(Canvas canvas) {
        ViewGroup tabRow = mTabRowRef.get();
        int index = TabBarBridge.selectedIndex(tabRow);
        View tab = TabBarBridge.tabAt(tabRow, index);
        if (tab == null || tab.getVisibility() != VISIBLE
                || !ViewGeom.unscaledScreenPos(this, mSelf)
                || !ViewGeom.unscaledScreenPos(tab, mSrc)) {
            return;
        }
        int save = canvas.save();
        try {
            canvas.clipPath(mClip);
            canvas.translate(mSrc[0] - mSelf[0], mSrc[1] - mSelf[1]);
            tab.draw(canvas);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    /** Records the whole droplet-sized page capture before any tabs are added. */
    private void recordBlurredBackdrop(int nw, int nh, int[] self) {
        ViewGroup pager = mPagerRef.get();
        if (pager == null) {
            return;
        }
        mBackdropNode.setPosition(0, 0, nw, nh);
        RecordingCanvas c = mBackdropNode.beginRecording(nw, nh);
        try {
            Backdrop.draw(c, pager, mNight, self[0] - mPad, self[1] - mPad, nw, nh);
        } finally {
            mBackdropNode.endRecording();
        }
        mBackdropNode.setRenderEffect(mBackdropEffect);
    }

    /** Builds the lens input from the blurred page, the glass surface and the enlarged tab copy. */
    private void paintBackdrop(Canvas c, int nw, int nh, int[] self,
                               float p, float viewScale) {
        ViewGroup tabRow = mTabRowRef.get();
        int[] src = mSrc;
        // Scale-compensate while compositing the node so the 4dp blur stays 4dp.
        int pageSave = c.save();
        if (Math.abs(viewScale - 1f) > 0.001f) {
            c.scale(1f / viewScale, 1f / viewScale,
                    nw * 0.5f, nh * 0.5f);
        }
        c.drawRenderNode(mBackdropNode);
        c.restoreToCount(pageSave);

        // The glass wash belongs to the growing droplet, so it is not inverse-scaled.
        float radius = (nh - mPad * 2) * 0.5f;
        c.drawRoundRect(mPad, mPad, nw - mPad, nh - mPad,
                radius, radius, mPillSurface);

        // Keep the exact resting pill material; the new node only supplies the overflow.
        View pill = mPillRef.get();
        if (tabRow != null && ViewGeom.unscaledScreenPos(tabRow, src)) {
            int save = c.save();
            if (Math.abs(viewScale - 1f) > 0.001f) {
                c.scale(1f / viewScale, 1f / viewScale,
                        nw * 0.5f, nh * 0.5f);
            }
            c.translate(mPad - (self[0] - src[0]), mPad - (self[1] - src[1]));
            if (pill instanceof LiquidGlassPanel
                    && ViewGeom.unscaledScreenPos(pill, mTmp)) {
                int ps = c.save();
                c.translate(mTmp[0] - src[0], mTmp[1] - src[1]);
                ((LiquidGlassPanel) pill).drawEmbedded(c);
                c.restoreToCount(ps);
            }
            c.restoreToCount(save);
        }

        // Tints belong to the surface, below the tab copy, so press/release does not jump.
        drawSurfaceTints(c, mPad, mPad, nw - mPad, nh - mPad, radius, p);

        if (tabRow != null) {
            int accent = mCustomContentColor == null ? accentColour(tabRow) : mCustomContentColor;
            drawTintedTabs(c, tabRow, self, mPad, p, accent);
        }
    }

    /** Draws the tab copies sampled by the moving capsule. */
    private void drawTintedTabs(Canvas canvas, ViewGroup tabRow, int[] self, int pad,
                                float progress, int accent) {
        if (tabRow == null || !ViewGeom.unscaledScreenPos(tabRow, mSrc)) return;

        int save = canvas.save();
        try {
            // Cancel the capsule's stretch so the copied labels stay on the same baseline.
            float lensScaleX = Math.max(0.01f, getScaleX());
            float lensScaleY = Math.max(0.01f, getScaleY());
            canvas.scale(1f / lensScaleX, 1f / lensScaleY,
                    pad + getWidth() * 0.5f, pad + getHeight() * 0.5f);
            canvas.translate(pad - (self[0] - mSrc[0]), pad - (self[1] - mSrc[1]));
            float scale = 1f + TAB_ZOOM * progress;
            for (int i = 0; i < tabRow.getChildCount(); i++) {
                View tab = tabRow.getChildAt(i);
                if (tab.getVisibility() != VISIBLE) continue;

                int tabSave = canvas.save();
                try {
                    float x = tab.getLeft() + tab.getTranslationX();
                    float y = tab.getTop() + tab.getTranslationY();
                    canvas.scale(scale, scale, x + tab.getWidth() * 0.5f,
                            y + tab.getHeight() * 0.5f);
                    canvas.translate(x, y);
                    drawTab(canvas, tab, accent);
                } finally {
                    canvas.restoreToCount(tabSave);
                }
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private boolean webBackdrop;

    void setWebBackdrop(boolean value) {
        if (webBackdrop == value) return;
        webBackdrop = value;
        invalidate();
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private boolean drawLens(Canvas canvas, int w, int h, float radius, float p) {
        if (webBackdrop) return false;
        ViewGroup pager = mPagerRef.get();
        ViewGroup tabRow = mTabRowRef.get();
        if (pager == null) {
            return false;
        }

        int nw = w + mPad * 2;
        int nh = h + mPad * 2;
        mNode.setPosition(0, 0, nw, nh);

        // getLocationOnScreen includes the 78/56 drag scale; derive the unscaled position from an ancestor.
        int[] self = mSelf;
        if (!ViewGeom.unscaledScreenPos(this, self)) {
            return false;
        }

        float viewScale = ViewGeom.cumulativeScale(this);
        recordBlurredBackdrop(nw, nh, self);

        RecordingCanvas rc = mNode.beginRecording(nw, nh);
        try {
            paintBackdrop(rc, nw, nh, self, p, viewScale);
        } finally {
            mNode.endRecording();
        }

        mLens.setFloatUniform("size", w, h);
        mLens.setFloatUniform("offset", -mPad, -mPad);
        mLens.setFloatUniform("cornerRadii", radius, radius, radius, radius);
        // Limit the band to the room the content leaves, never above KernelSU's 10dp value.
        float band = REFRACTION_DP * mDensity;
        float half = contentHalfHeight(tabRow);
        if (half > 0f) {
            float scale = ViewGeom.cumulativeScale(this);
            float contentSafe = Math.max(0f,
                    h * 0.5f - half * (1f + TAB_ZOOM * p) / scale);
            // Let the wider rim overlap content bounds slightly instead of a strict clamp.
            float preferred = Math.min(band, h * REFRACTION_FRACTION);
            band = Math.min(band, Math.max(contentSafe, preferred));
        } else if (LiquidGlassModule.app() == HostApp.QQ) {
            // QQ's first child is layout chrome; use the widened fraction with 10dp cap.
            band = Math.min(band, h * REFRACTION_FRACTION);
        }
        mLens.setFloatUniform("refractionHeight", band * p);
        mLens.setFloatUniform("refractionAmount", -band * (AMOUNT_DP / REFRACTION_DP) * p);
        // depthEffect draws a visible ring at the boundary on this flat droplet; keep it off.
        mLens.setFloatUniform("depthEffect", 0f);
        mLens.setFloatUniform("chromaticAberration", ABERRATION);
        mNode.setRenderEffect(
                RenderEffect.createRuntimeShaderEffect(mLens, "content"));

        canvas.save();
        canvas.clipPath(mClip);
        canvas.translate(-mPad, -mPad);
        canvas.drawRenderNode(mNode);
        canvas.restore();
        return true;
    }
}
