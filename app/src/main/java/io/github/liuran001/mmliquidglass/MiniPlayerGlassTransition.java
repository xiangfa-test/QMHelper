package io.github.liuran001.mmliquidglass;

import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.RequiresApi;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** Animates the glass and its controls when QQ Music swaps between player layouts. */
@RequiresApi(Build.VERSION_CODES.S)
@android.annotation.SuppressLint("ViewConstructor") // 由导航代码传入宿主视图，不从 XML 加载。
final class MiniPlayerGlassTransition extends FrameLayout {
    private static final long DURATION_MS = 320;
    private static final PathInterpolator EASING = new PathInterpolator(0.2f, 0f, 0.2f, 1f);

    private final LiquidGlassPanel plate;
    private final int[] origin = new int[2];
    private final int[] anchorPosition = new int[2];
    private final ValueAnimator resize = ValueAnimator.ofFloat(0f, 1f);
    private final ViewTreeObserver.OnPreDrawListener trackBounds = () -> {
        syncBounds();
        return true;
    };
    private final OnAttachStateChangeListener resetWhenDetached = new OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {}

        @Override public void onViewDetachedFromWindow(View view) {
            reset();
        }
    };

    private View anchor;
    private int sideInset;
    private int bottomInset;
    private int left;
    private int right;
    private int bottom;
    private int targetHeight;
    private int heightCap;
    private int visibleHeight;
    private int segmentHeight;
    private float segmentFraction;
    private final Runnable onResize;
    private final android.graphics.Paint shadow = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path shadowCutout = new android.graphics.Path();

    int drawnHeight() { return visibleHeight; }

    MiniPlayerGlassTransition(FrameLayout root, ViewGroup page, LiquidGlassPanel plate, float density, Runnable onResize) {
        super(root.getContext());
        this.onResize = onResize;
        this.plate = plate;
        shadow.setColor(android.graphics.Color.BLACK);
        // Keep the light-theme separation subtle. A wide shadow here is drawn on
        // the page root and looks like a grey strip on collection/more pages.
        shadow.setShadowLayer(5f * density, 0f, 1f * density, 0x0C000000);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        plate.setVisibility(INVISIBLE);
        addView(plate, new LayoutParams(0, 0));
        resize.setDuration(DURATION_MS);
        resize.setInterpolator(EASING);
        resize.addUpdateListener(animation -> {
            float fraction = animation.getAnimatedFraction();
            float remaining = 1f - segmentFraction;
            float progress = remaining > 0f ? (fraction - segmentFraction) / remaining : 1f;
            visibleHeight = Math.round(segmentHeight + (targetHeight - segmentHeight) * progress);
            placePlate();
            onResize.run();
        });
        root.addView(this, root.indexOfChild(page) + 1,
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(trackBounds);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(trackBounds);
        if (anchor != null) anchor.removeOnAttachStateChangeListener(resetWhenDetached);
        reset();
        anchor = null;
        super.onDetachedFromWindow();
    }

    void bind(View anchor, int sideInset, int bottomInset, int heightCap) {
        if (this.anchor != anchor) {
            if (this.anchor != null) this.anchor.removeOnAttachStateChangeListener(resetWhenDetached);
            reset();
            anchor.addOnAttachStateChangeListener(resetWhenDetached);
            this.anchor = anchor;
        }
        this.sideInset = sideInset;
        this.bottomInset = bottomInset;
        this.heightCap = heightCap;
        syncBounds();
    }

    private void reset() {
        resize.cancel();
        targetHeight = 0;
        visibleHeight = 0;
        plate.setVisibility(INVISIBLE);
    }

    private void syncBounds() {
        if (anchor == null || !anchor.isShown() || !anchor.isAttachedToWindow()
                || anchor.getWidth() <= 2 * sideInset || anchor.getHeight() <= bottomInset) {
            if (visibleHeight > 0) reset();
            return;
        }
        float alpha = 1f;
        ViewParent root = getParent();
        for (View view = anchor; view != root && view != null; ) {
            alpha *= view.getAlpha();
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        if (alpha == 0f) {
            if (visibleHeight > 0) reset();
            return;
        }
        if (plate.getAlpha() != alpha) plate.setAlpha(alpha);
        getLocationInWindow(origin);
        anchor.getLocationInWindow(anchorPosition);
        left = anchorPosition[0] - origin[0] + sideInset;
        right = left + anchor.getWidth() - sideInset * 2;
        bottom = anchorPosition[1] - origin[1] + anchor.getHeight() - bottomInset;

        int height = anchor.getHeight() - bottomInset;
        if (heightCap > 0) height = Math.min(height, heightCap);
        if (height != targetHeight) {
            boolean resizing = resize.isRunning();
            boolean sameDirection = (height >= visibleHeight && targetHeight >= visibleHeight)
                    || (height <= visibleHeight && targetHeight <= visibleHeight);
            targetHeight = height;
            if (resizing && sameDirection) {
                // Retarget from the current position when the host lays out intermediate sizes.
                segmentHeight = visibleHeight;
                segmentFraction = resize.getAnimatedFraction();
            } else if (visibleHeight > 0 && (resizing || Math.abs(height - visibleHeight) > 1)) {
                resize.cancel();
                segmentHeight = visibleHeight;
                segmentFraction = 0f;
                resize.start();
            } else {
                visibleHeight = height;
            }
        }
        placePlate();
        if (plate.getVisibility() != VISIBLE) plate.setVisibility(VISIBLE);
    }

    private void reportPlate() {
        ModuleDiagnostics.changed("playerPlate", "top=" + (origin[1] + bottom - visibleHeight)
                + " bottom=" + (origin[1] + bottom) + " height=" + visibleHeight
                + " anchorHeight=" + (anchor == null ? -1 : anchor.getHeight()) + " cap=" + heightCap);
    }

    private void placePlate() {
        int top = bottom - visibleHeight;
        if (plate.getLeft() != left || plate.getTop() != top
                || plate.getRight() != right || plate.getBottom() != bottom) {
            plate.layout(left, top, right, bottom);
            if (ModuleDiagnostics.isRecording() && (!resize.isRunning() || visibleHeight == targetHeight)) reportPlate();
        }
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        if (plate.usesLightTheme() && plate.getVisibility() == VISIBLE && plate.getAlpha() > 0f
                && right > left && visibleHeight > 0) {
            float radius = plate.surfaceCornerRadius();
            float top = bottom - visibleHeight;
            shadowCutout.rewind();
            shadowCutout.addRoundRect(left, top, right, bottom, radius, radius, android.graphics.Path.Direction.CW);
            int save = canvas.save();
            float pad = 7f * getResources().getDisplayMetrics().density;
            canvas.clipRect(left - pad, top - pad, right + pad, bottom + pad);
            canvas.clipOutPath(shadowCutout);
            shadow.setAlpha(Math.round(255 * plate.getAlpha()));
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, shadow);
            canvas.restoreToCount(save);
        }
        super.dispatchDraw(canvas);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        placePlate();
    }
}
