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
import android.view.ViewTreeObserver;

import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;

/** KernelSU's saturation, blur and Kyant0 SDF lens: Android 12 for blur, 13 for AGSL lens and highlight. */
@RequiresApi(Build.VERSION_CODES.S)
@android.annotation.SuppressLint("ViewConstructor") // 由导航代码传入宿主视图，不从 XML 加载。
final class LiquidGlassPanel extends View {

    /** RenderNode capture + RenderEffect blur; no glass panel below this. */
    static final int MIN_SDK = 31;
    /** AGSL, for the refracting rim and the drag highlight. */
    static final int LENS_MIN_SDK = 33;

    /** KernelSU: lens(refractionHeight = 24.dp, refractionAmount = 24.dp). */
    private static final float REFRACTION_DP = 24f;
    /** KernelSU: blur(4.dp, 4.dp). */
    private static final float BLUR_DP = 4f;
    /** KernelSU: vibrancy() -> colorControls(saturation = 1.5f). */
    private static final float SATURATION = 1.5f;

    static final String SDF_SOURCE = ""
            + "float2 safeUnit(float2 v) { return v / max(length(v), 0.0001); }\n"
            + "float radiusAt(float2 coord, float4 radii) {\n"
            + "    if (coord.x >= 0.0) {\n"
            + "        if (coord.y <= 0.0) return radii.y; else return radii.z;\n"
            + "    } else {\n"
            + "        if (coord.y <= 0.0) return radii.x; else return radii.w;\n"
            + "    }\n"
            + "}\n"
            + "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n"
            + "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n"
            + "    float outside = length(max(cornerCoord, 0.0)) - radius;\n"
            + "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n"
            + "    return outside + inside;\n"
            + "}\n"
            + "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n"
            + "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n"
            + "    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {\n"
            + "        return sign(coord) * safeUnit(max(cornerCoord, 0.0));\n"
            + "    } else {\n"
            + "        float gradX = step(cornerCoord.y, cornerCoord.x);\n"
            + "        return sign(coord) * float2(gradX, 1.0 - gradX);\n"
            + "    }\n"
            + "}\n";

    private static final String LENS_SHADER = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float2 offset;\n"
            + "uniform float4 cornerRadii;\n"
            + "uniform float refractionHeight;\n"
            + "uniform float refractionAmount;\n"
            + "uniform float depthEffect;\n"
            + SDF_SOURCE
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
            + "    return content.eval(refractedCoord);\n"
            + "}\n";

    private final WeakReference<ViewGroup> mBackdropRef;
    private final float mDensity;
    private final int mPad;

    private final RenderNode mNode = new RenderNode("wxLiquidGlass");
    /** Separate display list used when the droplet reuses this blurred surface. */
    private final RenderNode mEmbeddedNode = new RenderNode("wxLiquidGlassEmbedded");
    // Reused every frame; allocating here would churn the heap.
    private final int[] mSelf = new int[2];
    private final int[] mProbe = new int[2];
    /** Last capture origin and scale; see {@link #backdropStale}. */
    private final int[] mCapturedAt = new int[2];
    private float mCapturedScale;
    private boolean mCaptured;
    private boolean mRecapturedLastFrame;
    private boolean mBackdropUpdatesPaused;
    private RuntimeShader mLens;
    private RenderEffect mChain;
    private int mChainW;
    private int mChainH;
    private final RenderEffect mSaturate;

    /** KernelSU InteractiveHighlight bloom; returns premultiplied alpha to avoid colour blowout. */
    private static final String HIGHLIGHT_SHADER = ""
            + "uniform float2 size;\n"
            + "uniform float alpha;\n"
            + "uniform float radius;\n"
            + "uniform float2 position;\n"
            + "half4 main(float2 coord) {\n"
            + "    float dist = distance(coord, position);\n"
            + "    float intensity = smoothstep(radius, radius * 0.5, dist);\n"
            + "    half a = half(alpha * intensity);\n"
            + "    return half4(a, a, a, a);\n"
            + "}\n";

    private RuntimeShader mHighlightShader;
    private final Paint mBloom = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mWashPlus = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float mInteraction;
    private float mInteractionX;
    private float mGravityX;
    private float mGravityY;
    private boolean mGravityHighlight;

    /** Press progress and droplet centre, in this view's coordinates. */
    void setInteraction(float progress, float centreX) {
        if (mInteraction != progress || mInteractionX != centreX) {
            mInteraction = progress;
            mInteractionX = centreX;
            invalidate();
        }
    }

    void setGravityHighlight(float x, float y, boolean enabled) {
        if (mGravityX != x || mGravityY != y || mGravityHighlight != enabled) {
            mGravityX = x;
            mGravityY = y;
            mGravityHighlight = enabled;
            invalidate();
        }
    }

    private final float mMaxCornerRadius;
    private boolean mNight;
    private final Paint mSurfacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClip = new Path();

    /** Cleared if drawing the glass ever throws; the flat wash stays. */
    private boolean mSupported = true;

    /** Invalidates when the capture is stale, so a still screen stops drawing. */
    private final ViewTreeObserver.OnDrawListener mStaleCheck = () -> {
        if (backdropStale()) {
            invalidate();
        }
    };

    LiquidGlassPanel(Context ctx, ViewGroup backdrop, float density, boolean night) {
        this(ctx, backdrop, density, night, Float.POSITIVE_INFINITY);
    }

    LiquidGlassPanel(Context ctx, ViewGroup backdrop, float density, boolean night,
                     float maxCornerRadiusDp) {
        super(ctx);
        mMaxCornerRadius = maxCornerRadiusDp * density;
        mBackdropRef = new WeakReference<>(backdrop);
        mDensity = density;
        // The lens samples outside its bounds; grow the capture by the refraction amount per side.
        mPad = Math.round(REFRACTION_DP * density);

        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(SATURATION);
        mSaturate = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm));

        if (Build.VERSION.SDK_INT >= LENS_MIN_SDK) {
            try {
                mLens = new RuntimeShader(LENS_SHADER);
                mHighlightShader = new RuntimeShader(HIGHLIGHT_SHADER);
            } catch (Throwable t) {
                // Still frosted, just without the bent rim.
                mLens = null;
                LiquidGlassModule.logErr("lens shader rejected", t);
            }
        }
        setTheme(night);
        setWillNotDraw(false);
    }

    /** KernelSU: containerColor = surfaceContainer.copy(0.4f). */
    void setTheme(boolean night) {
        mNight = night;
        updateSurfaceColor();
        // iosIndicatorSpecular: BloomStroke(white @ 0.12), width 1.dp, alpha 0.75.
        mHighlightPaint.setStyle(Paint.Style.STROKE);
        mHighlightPaint.setStrokeWidth(mDensity);
        mHighlightPaint.setColor(night ? 0x1FFFFFFF : 0x2EFFFFFF);
        invalidate();
    }

    void setBackdropUpdatesPaused(boolean paused) {
        if (mBackdropUpdatesPaused == paused) return;
        mBackdropUpdatesPaused = paused;
        if (!paused) {
            mCaptured = false;
            invalidate();
        }
    }

    private void updateSurfaceColor() {
        mSurfacePaint.setColor(webBackdrop && !webMasked ? (mNight ? 0xDC2C2C2E : 0xE6F2F2F7)
                : (mNight ? 0x382C2C2E : 0x40F2F2F7));
    }

    boolean usesLightTheme() { return !mNight; }

    private boolean slideReveal;
    private boolean webBackdrop;
    private boolean webMasked;
    void webMask(boolean active) {
        if (active == webMasked) return;
        webMasked = active;
        updateSurfaceColor();
        invalidate();
    }
    void setWebBackdrop(boolean value) {
        if (webBackdrop == value) return;
        webBackdrop = value;
        updateSurfaceColor();
        mCaptured = false;
        invalidate();
    }
    void setSlideReveal(boolean value) {
        slideReveal = value;
        invalidate();
    }

    float surfaceCornerRadius() { return cornerRadius(getWidth(), getHeight()); }

    boolean hasLens() {
        return mLens != null;
    }

    /** Contributes nothing to a WRAP_CONTENT parent (measured to 0 unless EXACTLY). */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(
                MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(widthSpec) : 0,
                MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(heightSpec) : 0);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        mClip.reset();
        float r = cornerRadius(w, h);
        mClip.addRoundRect(0, 0, w, h, r, r, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // Note the capture regardless: a failed capture must not read as permanently stale.
        mCaptured = true;
        ViewGeom.unscaledScreenPos(this, mCapturedAt);
        mCapturedScale = ViewGeom.cumulativeScale(this);
        drawPanel(canvas, w, h, cornerRadius(w, h), mNode, mCapturedAt, mCapturedScale);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnDrawListener(mStaleCheck);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnDrawListener(mStaleCheck);
        super.onDetachedFromWindow();
    }

    /** Fresh capture needed only when the pager is dirty, redrawn externally, or this view moved/scaled. */
    private boolean backdropStale() {
        if (webBackdrop || mBackdropUpdatesPaused) return false;
        ViewGroup pager = mBackdropRef.get();
        if (!mSupported || pager == null || getWidth() <= 0 || getHeight() <= 0
                || !isShown() || getAlpha() == 0f || !pager.isShown()) {
            // Nothing to show it on: taken afresh once there is again.
            mCaptured = false;
            mRecapturedLastFrame = false;
            return false;
        }
        boolean stale = !mCaptured || !mRecapturedLastFrame || pager.isDirty();
        if (!stale) {
            ViewGeom.unscaledScreenPos(this, mProbe);
            stale = mProbe[0] != mCapturedAt[0] || mProbe[1] != mCapturedAt[1]
                    || ViewGeom.cumulativeScale(this) != mCapturedScale;
        }
        mRecapturedLastFrame = stale;
        return stale;
    }

    /** Draws the resting pill material into the droplet's combined backdrop. */
    void drawEmbedded(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        ViewGeom.unscaledScreenPos(this, mSelf);
        drawPanel(canvas, w, h, cornerRadius(w, h), mEmbeddedNode, mSelf, 1f);
    }

    private float cornerRadius(int w, int h) {
        return Math.min(mMaxCornerRadius, Math.min(w, h) * 0.5f);
    }

    /** @param self unscaled screen position; getLocationOnScreen would include the drag scale. */
    private void drawPanel(Canvas canvas, int w, int h, float radius,
                           RenderNode node, int[] self, float captureScale) {
        if (!webBackdrop && !slideReveal && mSupported && canvas.isHardwareAccelerated()) {
            try {
                drawGlass(canvas, w, h, radius, node, self, captureScale);
            } catch (Throwable t) {
                mSupported = false;
                LiquidGlassModule.logErr("glass draw failed, flat fallback", t);
            }
        }

        // Surface wash and rim highlight carry legibility on top of the refracted backdrop.
        canvas.drawRoundRect(0, 0, w, h, radius, radius, mSurfacePaint);
        drawInteractiveHighlight(canvas, w, h, radius);
        float half = mHighlightPaint.getStrokeWidth() * 0.5f;
        canvas.drawRoundRect(half, half, w - half, h - half,
                radius - half, radius - half, mHighlightPaint);
    }

    /** KernelSU's InteractiveHighlight, drawn over the pill while dragging. */
    private void drawInteractiveHighlight(Canvas canvas, int w, int h, float radius) {
        float p = mInteraction;
        if (p <= 0.01f && !mGravityHighlight) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(mClip);
        // Paint colours are premultiplied by Skia, so this lands at the 6% KernelSU asks for.
        mWashPlus.setColor(0xFFFFFFFF);
        float gravityAlpha = mGravityHighlight ? 0.42f : 0f;
        mWashPlus.setAlpha(Math.round(0x0F * Math.max(p, gravityAlpha)));
        mWashPlus.setBlendMode(android.graphics.BlendMode.PLUS);
        canvas.drawRect(0, 0, w, h, mWashPlus);

        // KernelSU: White 0.12 * progress, radius = minDimension * 1.2; bloom is AGSL.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mHighlightShader != null) {
            mHighlightShader.setFloatUniform("size", w, h);
            mHighlightShader.setFloatUniform("alpha", 0.12f * Math.max(p, gravityAlpha));
            mHighlightShader.setFloatUniform("radius", Math.min(w, h) * 1.2f);
            float positionX = mGravityHighlight ? w * (0.5f + mGravityX * 0.5f) : mInteractionX;
            float positionY = mGravityHighlight ? h * (0.5f - mGravityY * 0.5f) : h * 0.5f;
            mHighlightShader.setFloatUniform("position", Math.max(0f, Math.min(positionX, w)),
                    Math.max(0f, Math.min(positionY, h)));
            mBloom.setShader(mHighlightShader);
            mBloom.setBlendMode(android.graphics.BlendMode.PLUS);
            canvas.drawRect(0, 0, w, h, mBloom);
        }
        canvas.restoreToCount(save);
    }

    private void drawGlass(Canvas canvas, int w, int h, float radius,
                           RenderNode node, int[] self, float captureScale) {
        ViewGroup pager = mBackdropRef.get();
        if (pager == null || pager.getWidth() <= 0) {
            return;
        }

        int nw = w + mPad * 2;
        int nh = h + mPad * 2;
        if (!mBackdropUpdatesPaused || !node.hasDisplayList()
                || node.getWidth() != nw || node.getHeight() != nh) {
            node.setPosition(0, 0, nw, nh);

            RecordingCanvas rc = node.beginRecording(nw, nh);
            try {
                // Undo this view's and ancestors' scale so the backdrop is not stretched.
                if (Math.abs(captureScale - 1f) > 0.001f) {
                    rc.scale(1f / captureScale, 1f / captureScale,
                            nw * 0.5f, nh * 0.5f);
                }
                Backdrop.draw(rc, pager, mNight, self[0] - mPad, self[1] - mPad, nw, nh);
            } finally {
                node.endRecording();
            }
        }

        // Uniforms depend only on size; rebuilding per frame churned native objects.
        if (mChain == null || mChainW != w || mChainH != h) {
            float blur = BLUR_DP * mDensity;
            RenderEffect frost = RenderEffect.createBlurEffect(blur, blur, mSaturate,
                    Shader.TileMode.CLAMP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mLens != null) {
                mLens.setFloatUniform("size", w, h);
                mLens.setFloatUniform("offset", -mPad, -mPad);
                mLens.setFloatUniform("cornerRadii", radius, radius, radius, radius);
                float band = Math.min(REFRACTION_DP * mDensity, .44f * Math.min(w, h));
                mLens.setFloatUniform("refractionHeight", band);
                // KernelSU passes the amount negated.
                mLens.setFloatUniform("refractionAmount", -band);
                mLens.setFloatUniform("depthEffect", 0f);
                mChain = RenderEffect.createChainEffect(
                        RenderEffect.createRuntimeShaderEffect(mLens, "content"), frost);
            } else {
                mChain = frost;
            }
            mChainW = w;
            mChainH = h;
        }
        node.setRenderEffect(mChain);

        canvas.save();
        canvas.clipPath(mClip);
        canvas.translate(-mPad, -mPad);
        canvas.drawRenderNode(node);
        canvas.restore();
    }
}
