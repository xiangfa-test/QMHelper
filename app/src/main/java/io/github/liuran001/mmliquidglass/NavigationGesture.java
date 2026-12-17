package io.github.liuran001.mmliquidglass;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RequiresApi;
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

    NavigationGesture(float density) { this.density = density; }

    boolean tracking() { return tracking; }
    void finishPager() { tracking = false; }
    void cancelScroll() { scrollCandidate = false; }
    void reset() { tracking = scrollCandidate = false; }

    void begin(MotionEvent event, View desktop, ViewGroup row, boolean scroll, boolean swipe) {
        reset();
        if (desktop == null || !desktop.getGlobalVisibleRect(bounds)) return;
        downX = event.getRawX();
        downY = event.getRawY();
        scrollCandidate = scroll && bounds.contains((int) downX, (int) downY)
                && downY > bounds.top + 32 * density && downY < bounds.bottom - 96 * density;
        int gutter = Math.round(32 * density);
        tracking = swipe && TabBarBridge.selectedIndex(row) >= 0
                && downX > bounds.left + gutter && downX < bounds.right - gutter
                && downY > bounds.top + bounds.height() * .20f
                && downY < bounds.top + bounds.height() * .75f
                && !conflictingChild(desktop, (int) downX, (int) downY);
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
        if (motion != Motion.WAIT) scrollCandidate = false;
        return motion;
    }

    private boolean conflictingChild(View v, int x, int y) {
        Rect bounds = childBounds;
        if (!v.getGlobalVisibleRect(bounds) || !bounds.contains(x,y)) return false;
        if (!v.getClass().getName().endsWith(".MainDeskViewPager") && (v.canScrollHorizontally(-1) || v.canScrollHorizontally(1)
                || v instanceof android.widget.SeekBar || v instanceof android.widget.EditText || v instanceof android.webkit.WebView)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for(int i=group.getChildCount()-1;i>=0;i--) if(conflictingChild(group.getChildAt(i),x,y)) return true;
        }
        return false;
    }
}
