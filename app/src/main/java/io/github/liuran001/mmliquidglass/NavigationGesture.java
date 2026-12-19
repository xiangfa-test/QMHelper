package io.github.liuran001.mmliquidglass;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RequiresApi;
import me.kofua.qmhelper.utils.ModuleDiagnostics;
import android.graphics.Rect;
import android.view.MotionEvent;

/** 识别桌面翻页与底栏收放手势，动画由导航绑定控制。 */
@RequiresApi(Build.VERSION_CODES.S)
final class NavigationGesture {
    private final float density;
    private final Rect bounds = new Rect();
    private final Rect childBounds = new Rect();
    private float downX, downY;
    private boolean tracking, scrollCandidate;
    private long recording;
    private String scrollReason, pagerReason;
    private float dx, dy;

    void finish(boolean cancelled) {
        if (recording != 0 && recording == ModuleDiagnostics.sessionId()) {
            ModuleDiagnostics.event("navigationGesture", "scroll=" + scrollReason + " pager=" + pagerReason
                    + " dx=" + Math.round(dx) + " dy=" + Math.round(dy)
                    + " threshold=" + Math.round(48 * density) + " cancelled=" + cancelled);
            ModuleDiagnostics.result("gesture", scrollReason, false);
        }
        recording = 0;
        cancelScroll();
    }

    void multiTouch() {
        if (scrollCandidate) scrollReason = "MULTI_TOUCH";
        cancelScroll();
    }

    void pageChanged() { scrollReason = "PAGE_CHANGED"; }

    NavigationGesture(float density) { this.density = density; }

    boolean tracking() { return tracking; }
    void finishPager() { tracking = false; }
    void cancelScroll() { scrollCandidate = false; }
    void reset() { tracking = scrollCandidate = false; }

    // 滚动收起只影响底栏显示，其他原因隐藏时仍不接管横滑。
    static boolean allowSwipe(boolean enabled, boolean visible, boolean scrollHidden) {
        return enabled && (visible || scrollHidden);
    }

    void begin(MotionEvent event, View desktop, ViewGroup row, boolean scroll, boolean swipe) {
        reset();
        recording = ModuleDiagnostics.sessionId();
        dx = dy = 0;
        scrollReason = scroll ? "NO_DESKTOP" : "DISABLED";
        pagerReason = swipe ? "NO_DESKTOP" : "DISABLED_OR_HIDDEN";
        if (desktop == null || !desktop.getGlobalVisibleRect(bounds)) return;
        downX = event.getRawX();
        downY = event.getRawY();
        scrollCandidate = scroll && bounds.contains((int) downX, (int) downY)
                && downY > bounds.top + 32 * density && downY < bounds.bottom - 96 * density;
        int gutter = Math.round(32 * density);
        if (scroll) scrollReason = scrollCandidate ? "BELOW_THRESHOLD_OR_DIAGONAL" : "OUTSIDE_AREA";
        if (!swipe) return;
        if (TabBarBridge.selectedIndex(row) < 0) {
            pagerReason = "NO_SELECTION";
            return;
        }
        tracking = downX > bounds.left + gutter && downX < bounds.right - gutter
                && downY > bounds.top + bounds.height() * .20f
                && downY < bounds.top + bounds.height() * .75f;
        pagerReason = tracking ? "ELIGIBLE" : "OUTSIDE_AREA";
        if (tracking && conflictingChild(desktop, (int) downX, (int) downY)) tracking = false;
    }

    enum Motion { WAIT, CANCEL, HIDE, SHOW }

    static Motion classify(float dx, float dy, float density) {
        float x = Math.abs(dx), y = Math.abs(dy);
        if (x > 32 * density && x > y) return Motion.CANCEL;
        if (y > 48 * density && y > 1.6f * x) return dy < 0 ? Motion.HIDE : Motion.SHOW;
        return Motion.WAIT;
    }

    Motion move(MotionEvent event) {
        if (!scrollCandidate) return Motion.WAIT;
        Motion motion = classify(event.getRawX() - downX, event.getRawY() - downY, density);
        if (recording != 0) {
            dx = event.getRawX() - downX;
            dy = event.getRawY() - downY;
            if (motion != Motion.WAIT) scrollReason = motion == Motion.CANCEL ? "HORIZONTAL" : motion.name();
        }
        if (motion != Motion.WAIT) scrollCandidate = false;
        return motion;
    }

    private boolean conflictingChild(View v, int x, int y) {
        Rect bounds = childBounds;
        if (!v.getGlobalVisibleRect(bounds) || !bounds.contains(x,y)) return false;
        if (!v.getClass().getName().endsWith(".MainDeskViewPager") && (v.canScrollHorizontally(-1) || v.canScrollHorizontally(1)
                || v instanceof android.widget.SeekBar || v instanceof android.widget.EditText || v instanceof android.webkit.WebView)) {
            if (recording != 0) pagerReason = "CONFLICT:" + v.getClass().getSimpleName();
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for(int i=group.getChildCount()-1;i>=0;i--) if(conflictingChild(group.getChildAt(i),x,y)) return true;
        }
        return false;
    }
}
