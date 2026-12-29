package io.github.liuran001.mmliquidglass;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RequiresApi;
import android.graphics.Color;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import java.util.WeakHashMap;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** 按原始布局基准计算底栏和系统手势区域的间距。 */
@RequiresApi(Build.VERSION_CODES.S)
final class NavigationClearance {
    static int bottomNavigationClearance(int floatingBottom, int windowBottom, int systemInset, int gap) {
        return systemInset > 0 ? Math.max(0, floatingBottom - (windowBottom - systemInset - gap)) : 0;
    }

    private static final float SYSTEM_NAVIGATION_GAP_DP = 8f;
    private static boolean gestureAreaEnabled;
    private static final WeakHashMap<Window, Integer> originalNavigationColors = new WeakHashMap<>();
    private final float density;
    private final FrameLayout dockSlot;
    private final int nativeSlotHeight;
    final int paddedSlotHeight;
    private FrameLayout outerDock;
    private View navigationContainer;
    private int navigationBleed;
    private int baseDockPadding;
    private int navigationClearance;
    private int baseNavigationMargin;
    private int systemBottomClearance;
    private final int[] dockPosition = new int[2];
    private final int[] windowPosition = new int[2];

    NavigationClearance(FrameLayout slot, int nativeHeight, int extraHeight, float density) {
        this.density = density;
        dockSlot = slot;
        nativeSlotHeight = nativeHeight;
        navigationClearance = extraHeight;
        paddedSlotHeight = nativeHeight >= 0 ? nativeHeight + extraHeight : nativeHeight;
    }

    void bindOuter(FrameLayout dock, View container, int lift, int bleed) {
        outerDock = dock;
        navigationContainer = container;
        navigationBleed = bleed;
        baseDockPadding = dock.getPaddingBottom() + lift + Math.round(8 * density);
        baseNavigationMargin = ((FrameLayout.LayoutParams) container.getLayoutParams()).bottomMargin;
    }

    static void setGestureAreaEnabled(boolean enabled) {
        gestureAreaEnabled = enabled;
    }

    static void blendGestureArea(Window window, WindowInsets insets) {
        if (window == null) return;
        if (!gestureAreaEnabled) {
            Integer original = originalNavigationColors.remove(window);
            if (original != null) window.setNavigationBarColor(original);
            return;
        }
        if (insets == null || insets.isVisible(WindowInsets.Type.ime())) return;
        boolean gestureBar = insets.getInsets(WindowInsets.Type.navigationBars()).bottom > 0
                && insets.getInsets(WindowInsets.Type.tappableElement()).bottom == 0;
        // Show the page stack through the gesture bar; keep the host's status bar and button navigation.
        if (gestureBar) {
            if (!originalNavigationColors.containsKey(window)) {
                originalNavigationColors.put(window, window.getNavigationBarColor());
            }
            if (window.getNavigationBarColor() != Color.TRANSPARENT) window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.setNavigationBarContrastEnforced(false);
                window.setNavigationBarDividerColor(Color.TRANSPARENT);
            }
        }
    }

    void updateSystemBottomClearance(boolean navigationVisible, WindowInsets insets) {
        if (!navigationVisible || outerDock == null || !outerDock.isAttachedToWindow()
                || insets == null || outerDock.getHeight() <= 0) {
            return;
        }
        int bottomInset = insets.getInsets(
                WindowInsets.Type.navigationBars() | WindowInsets.Type.mandatorySystemGestures()).bottom;
        View window = outerDock.getRootView();
        window.getLocationInWindow(windowPosition);
        outerDock.getLocationInWindow(dockPosition);

        // Measure against the unadjusted anchor so repeated layout passes keep the same clearance.
        int floatingBottom = dockPosition[1] + outerDock.getHeight()
                - baseDockPadding - baseNavigationMargin - navigationBleed;
        int windowBottom = windowPosition[1] + window.getHeight();
        int clearance = bottomNavigationClearance(
                floatingBottom, windowBottom, bottomInset, Math.round(SYSTEM_NAVIGATION_GAP_DP * density));
        if (ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.changed("insets", "nav="
                    + insets.getInsets(WindowInsets.Type.navigationBars())
                    + " mandatory=" + insets.getInsets(WindowInsets.Type.mandatorySystemGestures())
                    + " tappable=" + insets.getInsets(WindowInsets.Type.tappableElement())
                    + " anchorBottom=" + floatingBottom + " windowBottom=" + windowBottom
                    + " dockLift=" + clearance);
        }
        if (systemBottomClearance != clearance) {
            systemBottomClearance = clearance;
            updateDockClearance(true);
        }
    }

    void updateDockClearance(boolean show) {
        if (outerDock != null) {
            int clearance = show ? navigationClearance : 0;
            // Taller tabs reserve layout space. System navigation clearance lifts the entire dock.
            int bottomPadding = baseDockPadding + clearance + (show ? systemBottomClearance : 0);
            if (outerDock.getPaddingBottom() != bottomPadding) {
                outerDock.setPadding(outerDock.getPaddingLeft(), outerDock.getPaddingTop(),
                        outerDock.getPaddingRight(), bottomPadding);
            }
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) navigationContainer.getLayoutParams();
            int bottomMargin = baseNavigationMargin - clearance;
            if (params.bottomMargin != bottomMargin) {
                params.bottomMargin = bottomMargin;
                navigationContainer.setLayoutParams(params);
            }
            return;
        }
        ViewGroup.LayoutParams slotParams = dockSlot.getLayoutParams();
        int wantedHeight = show ? paddedSlotHeight : nativeSlotHeight;
        if (slotParams.height != wantedHeight) {
            slotParams.height = wantedHeight;
            dockSlot.setLayoutParams(slotParams);
        }
    }
}
