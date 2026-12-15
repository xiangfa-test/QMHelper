package io.github.liuran001.mmliquidglass;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Runs an action at most once per interval; always posted on the UI thread, never inline. */
final class ClockThrottle {

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final long mIntervalMs;
    private final Runnable mAction;
    private final Runnable mRun = this::run;
    private long mLastRunMs;
    private boolean mPending;

    ClockThrottle(long intervalMs, Runnable action) {
        mIntervalMs = intervalMs;
        mAction = action;
    }

    /** Schedules a run: straight away if the interval has passed, else when it does. */
    void request() {
        if (mPending) {
            return;
        }
        mPending = true;
        long wait = mLastRunMs + mIntervalMs - SystemClock.uptimeMillis();
        mHandler.postDelayed(mRun, Math.max(0L, wait));
    }

    /** Drops a pending run; the next request starts afresh. */
    void cancel() {
        mHandler.removeCallbacks(mRun);
        mPending = false;
    }

    private void run() {
        mPending = false;
        mLastRunMs = SystemClock.uptimeMillis();
        mAction.run();
    }
}
