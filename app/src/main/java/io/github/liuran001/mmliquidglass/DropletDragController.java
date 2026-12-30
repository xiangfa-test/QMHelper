package io.github.liuran001.mmliquidglass;

import android.os.Build;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;

/** KernelSU DampedDragAnimation port: five springs, taps until a horizontal drag exceeds touch slop. */
@RequiresApi(Build.VERSION_CODES.S)
final class DropletDragController implements LiquidGlassHostLayout.DragHandler {

    /** KernelSU: pressedScale = 78dp / 56dp. */
    private static final float PRESSED_SCALE = 78f / 56f;
    /** KernelSU: LocalFloatingBottomBarTabScale = lerp(1f, 1.2f, pressProgress). */
    private static final float FOCUS_SCALE = 1.2f;
    /** Keeps the velocity-driven drag wobble subtle while leaving resting dispersion unchanged. */
    private static final float STRETCH_LIMIT = 0.1f;
    /** KernelSU: release() waits until within 2.5% of the range. */
    private static final float SETTLE_FRACTION = 0.025f;

    /** Bar growth while held: 8dp, half KernelSU's 16dp, since the pill hugs its content. */
    private static final float PILL_GROWTH_DP = 8f;

    private WeakReference<View> mPillRef = new WeakReference<>(null);
    private WeakReference<View> mHostRef = new WeakReference<>(null);
    private final WeakReference<View> mDropletRef;
    private WeakReference<ViewGroup> mTabRowRef;
    private final int mTouchSlop;
    private final float mDensity;
    private final boolean mNight;
    private final Spring mValue;
    private final Spring mVelocity;
    private final Spring mPress;
    private final Spring mScaleX;
    private final Spring mScaleY;

    private float mDownX;
    private float mDownY;
    private float mDragStartValue;
    private boolean mDragging;
    private boolean mReleasePending;

    private long mLastFrameNs;
    private boolean mFrameScheduled;

    /** UI thread scratch for row position. */
    private final int[] mPos = new int[2];

    /** Velocity is tracked over the value (tab units), as KernelSU does. */
    private long mLastSampleMs;
    private float mLastSampleValue;

    void setPill(View pill) {
        mPillRef = new WeakReference<>(pill);
    }

    /** Container the bar growth is applied to, keeping glass, tabs and droplet locked together. */
    void setHost(View host) {
        mHostRef = new WeakReference<>(host);
    }

    DropletDragController(View droplet, ViewGroup tabRow, float density, boolean night) {
        mDropletRef = new WeakReference<>(droplet);
        mTabRowRef = new WeakReference<>(tabRow);
        mTouchSlop = ViewConfiguration.get(droplet.getContext()).getScaledTouchSlop();
        mDensity = density;
        mNight = night;

        float visibility = 0.001f;
        mValue = new Spring(1f, 1000f, visibility, 0f);
        mVelocity = new Spring(0.5f, 300f, visibility * 10f, 0f);
        mPress = new Spring(1f, 1000f, 0.001f, 0f);
        mScaleX = new Spring(0.6f, 250f, 0.001f, 1f);
        mScaleY = new Spring(0.7f, 250f, 0.001f, 1f);
    }

    /** Rebinds to the current tab row, cancelling any in-flight gesture. */
    void setTabRow(ViewGroup tabRow) {
        mTabRowRef = new WeakReference<>(tabRow);
        mDragging = false;
        mReleasePending = false;
        mLastSampleMs = 0L;
        mLastFrameNs = 0L;
        float max = tabCount(tabRow) - 1f;
        mValue.snapTo(clamp(mValue.value(), 0f, max));
        mVelocity.snapTo(0f);
        mPress.snapTo(0f);
        mScaleX.snapTo(1f);
        mScaleY.snapTo(1f);
        apply();
    }

    /* ---------------- external drive ---------------- */

    /** Selection change animation; ignored mid-drag. */
    void animateToIndex(int index, boolean immediate) {
        if (mDragging) {
            return;
        }
        ViewGroup tabRow = mTabRowRef.get();
        float target = clamp(index, 0f, tabCount(tabRow) - 1f);
        // Skip when the drag already aimed the spring here, to avoid a second pop.
        if (!immediate && Math.abs(mValue.target() - target) < 0.01f) {
            return;
        }
        if (immediate) {
            mValue.snapTo(target);
            mVelocity.snapTo(0f);
            mPress.snapTo(0f);
            mScaleX.snapTo(1f);
            mScaleY.snapTo(1f);
            apply();
            return;
        }
        press();
        mValue.animateTo(target);
        mVelocity.animateTo(0f);
        mReleasePending = true;
        schedule();
    }

    /* ---------------- gestures ---------------- */

    @Override
    public boolean onIntercept(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                mReleasePending = false;
                mDownX = ev.getX();
                mDownY = ev.getY();
                mDragging = false;
                boolean over = overDroplet(ev);
                if (over) {
                    press();
                    schedule();
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (mDragging) {
                    return true;
                }
                View droplet = mDropletRef.get();
                if (droplet == null || droplet.getVisibility() != View.VISIBLE) {
                    return false;
                }
                float dx = ev.getX() - mDownX;
                float dy = ev.getY() - mDownY;
                if (Math.abs(dx) > mTouchSlop && Math.abs(dx) > Math.abs(dy)) {
                    mDragging = true;
                    mDragStartValue = mValue.target();
                    press();
                    schedule();
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release();
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouch(MotionEvent ev) {
        ViewGroup tabRow = mTabRowRef.get();
        if (!mDragging || tabRow == null) {
            return false;
        }
        int tabCount = tabCount(tabRow);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                mValue.animateTo(dragPosition(tabRow, ev.getX() - mDownX));
                schedule();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                // Settle to the nearest index; the selection watcher drives the spring.
                int active = TabBarBridge.selectedIndex(tabRow);
                float end = dragPosition(tabRow, ev.getX() - mDownX);
                int index = Math.round(clamp(end, 0f, tabCount - 1f));
                mDragging = false;
                if (ev.getActionMasked() == MotionEvent.ACTION_UP && active != index) {
                    View tab = TabBarBridge.tabAt(tabRow, index);
                    if (tab != null) tab.performClick();
                }
                // Host may reject or defer the switch; settle on its actual selection.
                int committed = TabBarBridge.selectedIndex(tabRow);
                mValue.animateTo(committed >= 0 ? committed : Math.round(mDragStartValue));
                mVelocity.animateTo(0f);
                release();
                tabRow.postOnAnimation(() -> {
                    int selected = TabBarBridge.selectedIndex(tabRow);
                    if (selected >= 0 && tabRow.isAttachedToWindow()) animateToIndex(selected, false);
                });
                return true;
            }
            default:
                return true;
        }
    }

    private boolean overDroplet(MotionEvent ev) {
        View droplet = mDropletRef.get();
        if (droplet == null || droplet.getVisibility() != View.VISIBLE) {
            return false;
        }
        // getLeft() already carries the host's shadow padding; compare left + translationX.
        float x = ev.getX();
        float left = droplet.getLeft() + droplet.getTranslationX();
        ViewGroup.LayoutParams lp = droplet.getLayoutParams();
        float width = lp != null && lp.width > 0 ? lp.width : droplet.getWidth();
        return x >= left && x <= left + width;
    }

    /* ---------------- press / release ---------------- */

    private void press() {
        mLastSampleMs = 0L;
        mPress.animateTo(1f);
        mScaleX.animateTo(PRESSED_SCALE);
        mScaleY.animateTo(PRESSED_SCALE);
    }

    private void release() {
        // KernelSU holds the pressed scale until almost settled.
        mReleasePending = true;
        schedule();
    }

    private void maybeFinishRelease() {
        if (!mReleasePending || mDragging) {
            return;
        }
        float threshold = Math.max((tabCount(mTabRowRef.get()) - 1f)
                * SETTLE_FRACTION, 0.001f);
        if (Math.abs(mValue.value() - mValue.target()) > threshold) {
            return;
        }
        mReleasePending = false;
        mPress.animateTo(0f);
        mScaleX.animateTo(1f);
        mScaleY.animateTo(1f);
    }

    /* ---------------- frame loop ---------------- */

    private void schedule() {
        if (mFrameScheduled) {
            return;
        }
        mFrameScheduled = true;
        mLastFrameNs = 0L;
        Choreographer.getInstance().postFrameCallback(this::onFrame);
    }

    private void onFrame(long frameNs) {
        mFrameScheduled = false;
        float dt = mLastFrameNs == 0L ? 1f / 60f : (frameNs - mLastFrameNs) / 1e9f;
        mLastFrameNs = frameNs;

        boolean running = mValue.update(dt);
        sampleVelocity();
        running |= mVelocity.update(dt);
        running |= mPress.update(dt);
        running |= mScaleX.update(dt);
        running |= mScaleY.update(dt);

        apply();
        maybeFinishRelease();

        // Re-check running: the release just restarted the press/scale springs.
        running |= mPress.isRunning() || mScaleX.isRunning() || mScaleY.isRunning()
                || mValue.isRunning() || mVelocity.isRunning();

        if (running || mReleasePending || mDragging) {
            mFrameScheduled = true;
            Choreographer.getInstance().postFrameCallback(this::onFrame);
        }
    }

    /** Velocity over tab-unit value, normalised by the range (KernelSU). */
    private void sampleVelocity() {
        long now = android.os.SystemClock.uptimeMillis();
        if (mLastSampleMs == 0L) {
            mLastSampleMs = now;
            mLastSampleValue = mValue.value();
            return;
        }
        float dtMs = now - mLastSampleMs;
        if (dtMs < 8f) {
            return;
        }
        float perSecond = (mValue.value() - mLastSampleValue) * 1000f / dtMs;
        mVelocity.animateTo(perSecond
                / Math.max(1f, tabCount(mTabRowRef.get()) - 1f));
        mLastSampleMs = now;
        mLastSampleValue = mValue.value();
    }

    /* ---------------- apply ---------------- */

    private void apply() {
        View droplet = mDropletRef.get();
        ViewGroup tabRow = mTabRowRef.get();
        if (droplet == null || tabRow == null || TabBarBridge.tabCount(tabRow) == 0) {
            return;
        }
        ViewGroup.LayoutParams lp = droplet.getLayoutParams();
        float dropletW = lp != null && lp.width > 0 ? lp.width : droplet.getWidth();
        View hostView = mHostRef.get();
        float rowOffset = hostView instanceof ViewGroup && ViewGeom.positionIn(tabRow, hostView, mPos)
                ? mPos[0] - ((ViewGroup) hostView).getPaddingLeft() : tabRow.getLeft();
        droplet.setTranslationX(rowOffset + centerAt(tabRow, mValue.value()) - dropletW * 0.5f);

        float v = mVelocity.value() / 10f;
        float along = clamp(v * 0.45f, -STRETCH_LIMIT, STRETCH_LIMIT);
        float across = clamp(v * 0.15f, -STRETCH_LIMIT, STRETCH_LIMIT);
        droplet.setScaleX(mScaleX.value() / (1f - along));
        droplet.setScaleY(mScaleY.value() * (1f - across));

        float p = mPress.value();
        if (droplet instanceof DropletPanel) {
            DropletPanel panel = (DropletPanel) droplet;
            panel.setProgress(p);
            // translationX does not redraw; refresh so the lens tracks what it passes over.
            panel.refresh();
        }
        View pill = mPillRef.get();
        if (pill != null && pill.getWidth() > 0) {
            float grow = 1f + (PILL_GROWTH_DP * mDensity / pill.getWidth()) * p;
            View host = mHostRef.get();
            View grown = host != null ? host : pill;
            // Reveal uses a bottom pivot. Reset it before the press scale so the
            // bar grows around its visual centre instead of drifting down/right.
            if (grown.getWidth() > 0 && grown.getHeight() > 0) {
                grown.setPivotX(grown.getWidth() * 0.5f);
                grown.setPivotY(grown.getHeight() * 0.5f);
            }
            grown.setScaleX(grow);
            grown.setScaleY(grow);
            if (grown != pill && pill.getScaleX() != 1f) {
                pill.setScaleX(1f);
                pill.setScaleY(1f);
            }
            if (pill instanceof LiquidGlassPanel) {
                // Droplet centre in pill coordinates (translationX is offset from the padded left).
                float centre = droplet.getLeft() + droplet.getTranslationX()
                        + dropletW * 0.5f - pill.getLeft();
                ((LiquidGlassPanel) pill).setInteraction(p, centre);
            }
        }
        applyFocusZoom(tabRow, p);
    }

    /** Keeps tabs at natural size; the enlarged copy is drawn by the droplet (see {@link DropletPanel}). */
    private void applyFocusZoom(ViewGroup tabRow, float p) {
        for (int i = 0; i < tabRow.getChildCount(); i++) {
            View tab = tabRow.getChildAt(i);
            if (tab.getScaleX() != 1f) {
                tab.setScaleX(1f);
                tab.setScaleY(1f);
            }
        }
    }

    private static float centerAt(ViewGroup row, float value) {
        int count = TabBarBridge.tabCount(row);
        if (count == 0) return 0f;
        float index = clamp(value, 0f, count - 1f);
        int first = (int) index;
        float from = center(TabBarBridge.tabAt(row, first));
        if (first == count - 1) return from;
        float to = center(TabBarBridge.tabAt(row, first + 1));
        return from + (to - from) * (index - first);
    }

    private float dragPosition(ViewGroup row, float delta) {
        int count = TabBarBridge.tabCount(row);
        if (count < 2) return 0f;
        float wanted = centerAt(row, mDragStartValue) + delta;
        float first = center(TabBarBridge.tabAt(row, 0));
        float last = center(TabBarBridge.tabAt(row, count - 1));
        boolean ascending = last >= first;
        if (ascending ? wanted <= first : wanted >= first) return 0f;
        if (ascending ? wanted >= last : wanted <= last) return count - 1f;
        for (int i = 1; i < count; i++) {
            float next = center(TabBarBridge.tabAt(row, i));
            if (next != first && wanted >= Math.min(first, next) && wanted <= Math.max(first, next)) {
                return i - 1f + (wanted - first) / (next - first);
            }
            first = next;
        }
        return mValue.target();
    }

    private static float center(View tab) {
        return tab.getLeft() + tab.getTranslationX() + tab.getWidth() * 0.5f;
    }

    private static int tabCount(ViewGroup tabRow) {
        return Math.max(1, TabBarBridge.tabCount(tabRow));
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
