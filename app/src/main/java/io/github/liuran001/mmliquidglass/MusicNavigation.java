package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.util.Log;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import me.kofua.qmhelper.R;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

import androidx.annotation.RequiresApi;

/** QQ Music adapter. Only the native navigation row is wrapped; the mini-player stays in its own host row. */
@RequiresApi(Build.VERSION_CODES.S)
public final class MusicNavigation {
    private MusicNavigation() {}

    enum CompactMode {
        OFF, IDLE, PINNED;

        static CompactMode resolve(boolean idle, boolean pinned) {
            return pinned ? PINNED : idle ? IDLE : OFF;
        }

        boolean allowScrollHide(boolean enabled) { return enabled && this != PINNED; }
    }

    private static CompactMode compactMode = CompactMode.OFF;
    private static boolean halfSwipe, scrollHide, classic, alwaysHidden;
    private static boolean gravityHighlight;
    private static final java.util.WeakHashMap<Window, java.lang.ref.WeakReference<Binding>> bindings = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, Boolean> compactPages = new java.util.WeakHashMap<>();
    public static void configureMotion(boolean idle, boolean swipe, boolean scroll, boolean legacy, boolean pinned, boolean hidden) {
        boolean visibilityChanged = alwaysHidden != hidden;
        alwaysHidden = hidden;
        compactMode = hidden ? CompactMode.OFF : CompactMode.resolve(idle, pinned);
        halfSwipe = hidden || swipe;
        scrollHide = !hidden && compactMode.allowScrollHide(scroll);
        classic = legacy;
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("compactMode",
                "mode=" + compactMode + " classic=" + classic + " scrollHide=" + scrollHide + " swipe=" + halfSwipe + " hidden=" + hidden);
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding b = ref.get();
            if (b == null) continue;
            b.gesture.reset();
            if (visibilityChanged || (!scrollHide && b.scrollHidden)) {
                b.setScrollHidden(hidden && b.isDesktopOnTop());
                b.sync();
            }
            b.applyCompactMode();
        }
    }
    public static void setClassicStyle(boolean legacy) {
        if (classic == legacy) return;
        classic = legacy;
        if (compactMode == CompactMode.OFF) return;
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding binding = ref.get();
            if (binding != null) binding.applyIdleFrame();
        }
    }
    public static void configureGravityHighlight(boolean enabled) {
        gravityHighlight = enabled;
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("gravity", "enabled=" + enabled);
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding binding = ref.get();
            if (binding != null) binding.gravity.setEnabled(enabled);
        }
    }
    public static void configureGestureArea(boolean enabled) {
        NavigationClearance.setGestureAreaEnabled(enabled);
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("navigationGesture", "gestureArea=" + enabled);
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding binding = ref.get();
            if (binding != null) binding.applyGestureArea();
        }
    }
    public static void markMorePage(View page) { compactPages.put(page, true); page.requestLayout(); }
    public static void finishPagerGesture(Window window) {
        java.lang.ref.WeakReference<Binding> ref = bindings.get(window);
        Binding b = ref == null ? null : ref.get();
        if (b != null) b.gesture.finishPager();
    }
    public static boolean allowPagerGesture(View pager) {
        if (!halfSwipe) return false;
        java.lang.ref.WeakReference<Binding> ref = bindings.get(activityWindow(pager.getContext()));
        Binding b = ref == null ? null : ref.get();
        if (b == null || !b.gesture.tracking() || !b.isDesktopOnTop()) return false;
        for (View v = pager; v != null; v = v.getParent() instanceof View ? (View)v.getParent() : null)
            if (v == b.desktopPage) return true;
        return false;
    }
    private static boolean webPanelEnabled;

    public static void setWebPanelEnabled(boolean enabled) {
        webPanelEnabled = enabled;
    }

    public static boolean onWindowTouch(Window window, MotionEvent e) {
        if ((!webPanelEnabled || webStacks.isEmpty()) && compactMode != CompactMode.IDLE && !halfSwipe && !scrollHide) return false;
        java.lang.ref.WeakReference<Binding> ref = bindings.get(window);
        Binding b = ref == null ? null : ref.get();
        if (b == null || !b.host.isAttachedToWindow()) return false;
        if (webPanelEnabled && b.blur != null && e.getRawY() >= b.host.getRootView().getHeight() * 0.86f)
            b.blur.interact();
        return (compactMode == CompactMode.IDLE || halfSwipe || scrollHide) && b.touch(e);
    }

    private static Window activityWindow(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return ((Activity) context).getWindow();
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return null;
    }

    private static Integer selectionContentColor;

    public static void setSelectionContentColor(Integer color) {
        selectionContentColor = color;
    }

    public static void refresh(ViewGroup bar) {
        if (!bar.isAttachedToWindow() || bar.getWidth()==0) {
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.changed("binding", "waiting for host row: attached="
                        + bar.isAttachedToWindow() + " width=" + bar.getWidth());
            }
            return;
        }
        if (bar.getParent() instanceof LiquidGlassHostLayout) {
            ViewParent slot=bar.getParent().getParent();
            Object state=slot instanceof View ? ((View)slot).getTag() : null;
            if (state instanceof Binding) ((Binding)state).sync();
            return;
        }
        if (!(bar.getParent() instanceof ViewGroup)) return;
        ViewGroup dock=(ViewGroup)bar.getParent();
        View branch=dock; ViewGroup page=null;
        for(int level=0;level<5 && branch.getParent() instanceof ViewGroup && page==null;level++) {
            ViewGroup parent=(ViewGroup)branch.getParent();
            for(int i=parent.indexOfChild(branch)-1;i>=0;i--) {
                View sibling=parent.getChildAt(i);
                if(sibling instanceof ViewGroup && sibling.isShown() && sibling.getWidth()>=bar.getWidth()/2 && sibling.getHeight()>2*bar.getHeight()) { page=(ViewGroup)sibling; break; }
            }
            branch=parent;
        }
        if (page == null) {
            ModuleDiagnostics.changed("binding", "page backdrop not found");
            return;
        }
        new Binding(bar,dock,page);
    }
    // Only the UI thread touches this registry. Never retain pages or URLs.
    private static final java.util.WeakHashMap<View, Boolean> webViews = new java.util.WeakHashMap<>();

    private static final java.util.WeakHashMap<View, Boolean> webStacks = new java.util.WeakHashMap<>();

    public static boolean suppressWebMinibarLayer(View stack) {
        return webStacks.containsKey(stack);
    }

    public static void trackWebView(View view) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
            webViews.put(view, Boolean.TRUE);
    }

    private static final class Binding {
        final ViewGroup row; final LiquidGlassHostLayout host; final DropletPanel drop;
        private final ViewGroup pageStack;
        private BottomNavigationInspector inspector;
        private final Window window;
        private final Method topPage;
        private static final long PAGE_TRANSITION_MS = 200L;
        private static final PathInterpolator PAGE_TRANSITION =
                new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        private static final float NAVIGATION_EXTRA_HEIGHT_DP = 4f;
        private static final float NAVIGATION_SHORT_ROW_TAB_WIDTH_DP = 76f;
        private static final float NAVIGATION_TAB_WIDTH_DP = 86f;
        private static final float NAVIGATION_HORIZONTAL_INSET_DP = 24f;
        private static final float NAVIGATION_SCREEN_GUTTER_DP = 20f;
        private final View desktopPage;
        private final View navigationContainer;
        private final FrameLayout dockSlot;
        private final LiquidGlassPanel navigationGlass;
        private final int nativeSlotHeight;
        private final int expandedPillHeight;
        private float idleProgress;
        private boolean navigationVisible;
        private int navigationBleed;
        private int lastSelectionLayoutWidth;
        private int lastSelectedLeft;
        final DropletDragController drag; final float density; int index=-1;
        Binding(ViewGroup bar,ViewGroup dock,ViewGroup page) {
            row=bar; density=bar.getResources().getDisplayMetrics().density;
            pageStack=page;
            window = activityWindow(bar.getContext());
            topPage=findStackTop(page);
            desktopPage=topPage == null ? null : findDesktopPage(page);
            host=new LiquidGlassHostLayout(bar.getContext(),page,bar);
            gesture = new NavigationGesture(density);
            playerLayout = new MiniPlayerLayout(host, density, this::applyPlayerTravel, this::visibleMorePage);
            boolean dark = host.isDarkMode();
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.event("binding", "native row=" + bar.getClass().getName()
                        + " width=" + bar.getWidth() + " height=" + bar.getHeight()
                        + " dock=" + dock.getClass().getName() + " backdrop=" + page.getClass().getName());
                inspector = new BottomNavigationInspector();
                inspector.tabs(bar, "nativeTabs");
            }
            navigationGlass = new LiquidGlassPanel(bar.getContext(), page, density, dark);
            drop=new DropletPanel(bar.getContext(),page,bar,density,dark);
            drag=new DropletDragController(drop,bar,density,dark); drag.setPill(navigationGlass); drag.setHost(host); drop.setPill(navigationGlass);
            gravity = new GlassGravityController(bar.getContext(), (x, y, available) -> {
                if (!host.isShown()) return;
                navigationGlass.setGravityHighlight(x, y, available);
                LiquidGlassPanel player = playerLayout.webPlate();
                if (player != null) player.setGravityHighlight(x, y, available);
            });
            gravity.setEnabled(gravityHighlight);
            host.setDragHandler(drag); host.setClipChildren(false); host.setClipToPadding(false);
            host.setGlassTuner(new LiquidGlassHostLayout.GlassTuner() {
                @Override public void onSize(int w, int h, float radius) {
                    navigationGlass.invalidate();
                }

                @Override public void onTheme(boolean darkMode) {
                    ModuleDiagnostics.changed("theme", darkMode ? "dark" : "light");
                    NavigationClearance.blendGestureArea(window, host.getRootWindowInsets());
                    navigationGlass.setTheme(darkMode);
                    drop.setTheme(darkMode);
                    playerLayout.setTheme(darkMode);
                }

                @Override public void onPreDraw() {
                    drop.setSelectionContentColor(selectionContentColor);
                    if (navigationVisible && row.isShown() && host.getHeight() > 0 && row.getHeight() > 0) {
                        centerTabContents();
                        if (ModuleDiagnostics.isRecording()) {
                            if (inspector == null) inspector = new BottomNavigationInspector();
                            inspector.sample(row, host, dock, outerDock, navigationContainer, drop,
                                    index, host.isDarkMode(), navigationGlass.hasLens());
                        }
                    }
                }

                @Override public boolean isCompanionVisible() {
                    return playerLayout.isShown();
                }
            });
            FrameLayout slot=new FrameLayout(bar.getContext()); slot.setClipChildren(false); slot.setClipToPadding(false);
            int id=bar.getId(), pos=dock.indexOfChild(bar), available=bar.getWidth(); ViewGroup.LayoutParams original=bar.getLayoutParams();
            int contentHeight = Math.max(1, bar.getHeight());
            int extraHeight = Math.round(NAVIGATION_EXTRA_HEIGHT_DP * density);
            int height = contentHeight + extraHeight;
            expandedPillHeight = height;
            dockSlot = slot;
            nativeSlotHeight = original.height == ViewGroup.LayoutParams.WRAP_CONTENT
                    ? contentHeight : original.height;
            clearance = new NavigationClearance(slot, nativeSlotHeight, extraHeight, density);
            boolean showNavigation = !alwaysHidden && isDesktopOnTop();
            original.height = showNavigation ? clearance.paddedSlotHeight : nativeSlotHeight;
            // Reserve the player lift as layout margin above the bottom-anchored tabs.
            int lift=Math.round(4*density);
            if(original instanceof ViewGroup.MarginLayoutParams){
                ((ViewGroup.MarginLayoutParams)original).topMargin+=lift;
            }
            dock.removeViewAt(pos); slot.setId(id); dock.addView(slot,pos,original);
            int width = navigationWidth(available);
            // Fill the native row rather than extending below the clipped dock.
            FrameLayout.LayoutParams pillParams=new FrameLayout.LayoutParams(Math.max(1,width),Math.max(1,height),Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            slot.addView(host,pillParams);
            host.addView(navigationGlass,new FrameLayout.LayoutParams(-1,-1));
            bar.setBackground(null); host.addView(bar,new FrameLayout.LayoutParams(-1,-1));
            host.addView(drop,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT)); drop.setVisibility(View.INVISIBLE);
            View container = slot;
            playerLayout.update(dock, page, outerDock);
            slot.setTag(this);
            // Reserve space below the whole dock instead of squeezing the player or tabs.
            if(dock.getClass().getName().endsWith(".ClipBottomConstraintLayout") && dock.getParent() instanceof FrameLayout){
                View frame=(View)dock.getParent();
                if(frame.getTag(R.id.qm_glass_dock_inset)==null && frame.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
                    // The outer frame owns the clearance above the floating navigation.
                    outerDock = (FrameLayout) frame;
                    PlayerSurfaceSanitizer.clearBackground(outerDock);
                    original.height = nativeSlotHeight;
                    slot.setLayoutParams(original);
                    // Draw the pill in the outer frame: the host dock clips at its own measured height.
                    FrameLayout outer=(FrameLayout)frame;
                    slot.removeView(host);
                    FrameLayout pillSlot=new FrameLayout(bar.getContext()) {
                        final android.graphics.Paint shade = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                        final android.graphics.Path cutout = new android.graphics.Path();
                        { shade.setColor(android.graphics.Color.BLACK);
                          shade.setShadowLayer(8f*density, 0f, 1.5f*density, 0x16000000); }
                        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                            if (!host.isDarkMode() && host.getVisibility()==View.VISIBLE && host.getHeight()>0) {
                                int save=canvas.save();
                                canvas.translate(host.getLeft(),host.getTop());
                                canvas.concat(host.getMatrix());
                                float w=host.getWidth(), h=host.getHeight(), r=h*.5f;
                                cutout.rewind();
                                cutout.addRoundRect(0,0,w,h,r,r,android.graphics.Path.Direction.CW);
                                canvas.clipOutPath(cutout); // shadow outside only; keep the glass transparent
                                canvas.drawRoundRect(0,0,w,h,r,r,shade);
                                canvas.restoreToCount(save);
                            }
                            super.dispatchDraw(canvas);
                        }
                    };
                    pillSlot.setTag(this); pillSlot.setClipChildren(false); pillSlot.setClipToPadding(false);
                    // Drawing gutter for the pressed lens (scales to 78/56) and spring overshoot.
                    navigationBleed = Math.round(16 * density);
                    FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(
                            width + 2 * navigationBleed, height + 2 * navigationBleed,
                            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    position.bottomMargin = -lift - navigationBleed;
                    outer.setClipChildren(false); outer.setClipToPadding(false); outer.addView(pillSlot,position);
                    pillSlot.addView(host,new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
                    container = pillSlot;
                    frame.setTag(R.id.qm_glass_dock_inset,Boolean.TRUE);
                }
            }
            navigationContainer = container;
            if (outerDock != null) clearance.bindOuter(outerDock, container, lift, navigationBleed);
            navigationVisible = showNavigation;
            idleAnimator.setDuration(180);
            scrollTravel.setDuration(PAGE_TRANSITION_MS);
            scrollTravel.setInterpolator(PAGE_TRANSITION);
            scrollTravel.addUpdateListener(a -> {
                scrollFraction = (float)a.getAnimatedValue();
                applyPlayerTravel(playerLayout.container());
            });
            idleAnimator.setInterpolator(PAGE_TRANSITION);
            idleAnimator.addUpdateListener(a -> {
                idleProgress = (float)a.getAnimatedValue();
                applyIdleFrame();
            });
            if (window != null) bindings.put(window, new java.lang.ref.WeakReference<>(this));
            applyCompactMode();
            ViewTreeObserver.OnPreDrawListener guard = () -> {
                if (webStopped || !webViews.isEmpty()) applyWebBackdrop(false);
                return true;
            };
            ViewTreeObserver.OnGlobalLayoutListener layout = () -> {
                playerLayout.update(dock, page, outerDock);
                updateWebBackdrop();
                sync();
            };
            host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) {
                    host.getViewTreeObserver().addOnGlobalLayoutListener(layout);
                    host.getViewTreeObserver().addOnPreDrawListener(guard);
                    gravity.setEnabled(gravityHighlight);
                    applyCompactMode();
                }
                public void onViewDetachedFromWindow(View v) {
                    ViewTreeObserver observer = host.getViewTreeObserver();
                    if (observer.isAlive()) {
                        observer.removeOnGlobalLayoutListener(layout);
                        observer.removeOnPreDrawListener(guard);
                    }
                    host.removeCallbacks(compactAfterIdle);
                    host.removeCallbacks(recheckWeb);
                    webPending = false;
                    webStacks.remove(pageStack);
                    webStopped = false;
                    if (blur != null) blur.stop();
                    blur = null;
                    scannedPage = webContent = null;
                    idleAnimator.cancel();
                    scrollTravel.cancel();
                    scrollFraction = 0;
                    scrollHidden = fingerDown = false;
                    gesture.reset();
                    gravity.close();
                    applyPlayerTravel(playerLayout.container());
                }
            });
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.event("binding", "applied: outer=" + (outerDock != null)
                        + " visible=" + showNavigation + " slotHeight=" + nativeSlotHeight
                        + " extraHeight=" + extraHeight + " bleed=" + navigationBleed
                        + " initialPill=" + width + "x" + height);
            }
            clearance.updateDockClearance(navigationVisible);
            if (!navigationVisible) {
                setNavigationInteractive(false);
                navigationContainer.setVisibility(View.INVISIBLE);
            }
            // 同一次布局中 bar 的变化由全局回调统一处理。
            if (host.isAttachedToWindow()) {
                host.getViewTreeObserver().addOnGlobalLayoutListener(layout);
                host.getViewTreeObserver().addOnPreDrawListener(guard);
            }
            updateWebBackdrop();
            host.setOnApplyWindowInsetsListener((view, insets) -> {
                NavigationClearance.blendGestureArea(window, insets);
                clearance.updateSystemBottomClearance(navigationVisible, insets);
                return insets;
            });
            host.requestApplyInsets();
            host.attach();
            bar.post(this::sync);
        }
        private void applyGestureArea() {
            NavigationClearance.blendGestureArea(window, host.getRootWindowInsets());
        }
        private FrameLayout outerDock;
        private final int[] dockPosition = new int[2];
        private final int[] miniPos = new int[2];
        private final MiniPlayerLayout playerLayout;
        private final NavigationGesture gesture;
        private final NavigationClearance clearance;
        final GlassGravityController gravity;

        private View visibleMorePage() {
            if (topPage == null || compactPages.isEmpty()) return null;
            try {
                Object top = topPage.invoke(pageStack);
                for (View page : compactPages.keySet()) {
                    if (page == null || !page.isShown()) continue;
                    for (View v = page; v != null; v = v.getParent() instanceof View ? (View)v.getParent() : null)
                        if (v == top) return page;
                }
            } catch (ReflectiveOperationException ignored) {}
            return null;
        }
        private boolean compact, fingerDown;
        private boolean scrollHidden;
        private final android.animation.ValueAnimator scrollTravel = new android.animation.ValueAnimator();
        private float scrollFraction;
        private void setScrollHidden(boolean hidden) {
            if (scrollHidden == hidden) return;
            scrollHidden = hidden;
            scrollTravel.cancel();
            scrollTravel.setFloatValues(scrollFraction, hidden ? 1f : 0f);
            scrollTravel.start();
        }
        private float playerOffset, appliedPlayerY = Float.NaN;
        private View travelOwner;
        private void applyPlayerTravel(View player) {
            if (player == null) return;
            View owner = outerDock != null && player.getParent() instanceof View && ((View)player.getParent()).getParent() == outerDock
                    ? (View)player.getParent() : player;
            if (travelOwner != owner) {
                if (travelOwner != null && travelOwner.getTranslationY() == appliedPlayerY) travelOwner.setTranslationY(appliedPlayerY-playerOffset);
                travelOwner = owner; appliedPlayerY = Float.NaN; playerOffset = 0;
            }
            float y = owner.getTranslationY();
            float base = y == appliedPlayerY ? y - playerOffset : y;
            float idle = classic ? expandedPillHeight*.26f*idleProgress : idleTravel();
            int room = player.getParent() instanceof View ? Math.max(0, ((View)player.getParent()).getHeight()-player.getBottom()) : 0;
            if (owner != player) {
                outerDock.getLocationOnScreen(dockPosition); player.getLocationOnScreen(miniPos);
                room = Math.max(0, Math.round(dockPosition[1]+outerDock.getHeight()-outerDock.getPaddingBottom()
                        -(miniPos[1]+player.getHeight())+(y==appliedPlayerY ? playerOffset : 0)));
            }
            playerOffset = (navigationVisible || scrollHidden || scrollFraction>0) ? idle*(1-scrollFraction)
                    + Math.min(room,expandedPillHeight)*scrollFraction : 0f;
            appliedPlayerY = base + playerOffset;
            if (y != appliedPlayerY) owner.setTranslationY(appliedPlayerY);
            if (scrollHidden && scrollFraction == 1f && ModuleDiagnostics.isRecording())
                ModuleDiagnostics.changed("playerTravel", "room="+room+" offset="+playerOffset+" dock="+(owner!=player));
        }
        private final Runnable compactAfterIdle = () -> setCompact(true);

        private void applyIdleFrame() {
            updateNavigationWidth();
            int height = expandedPillHeight - (classic ? 0 : idleTravel());
            ViewGroup.LayoutParams hp = host.getLayoutParams();
            if (hp.height != height) { hp.height = height; host.setLayoutParams(hp); }
            if (navigationContainer != dockSlot) {
                ViewGroup.LayoutParams cp = navigationContainer.getLayoutParams();
                int slotHeight = height + 2 * navigationBleed;
                if (cp.height != slotHeight) { cp.height = slotHeight; navigationContainer.setLayoutParams(cp); }
            }
            navigationContainer.setPivotY(navigationContainer.getHeight() - navigationBleed);
            navigationContainer.setScaleY(classic ? 1f - .26f * idleProgress : 1f);
            applyPlayerTravel(playerLayout.container());
            host.invalidate();
        }

        private int idleTravel() {
            int compactHeight = Math.min(expandedPillHeight, Math.max(Math.round(40*density), Math.round(expandedPillHeight*.74f)));
            return Math.round((expandedPillHeight - compactHeight) * idleProgress);
        }

        private void setCompact(boolean value) {
            if (value && (!navigationVisible || fingerDown || !host.isShown())) return;
            if (compact == value) return;
            compact = value;
            // Use a separate animation channel from the host press and page slide animations.
            idleAnimator.cancel();
            idleAnimator.setFloatValues(idleProgress, value ? 1f : 0f);
            idleAnimator.start();
        }
        private final android.animation.ValueAnimator idleAnimator = new android.animation.ValueAnimator();
        private void applyCompactMode() {
            host.removeCallbacks(compactAfterIdle);
            if (compactMode == CompactMode.PINNED) {
                // 页面返回和重新挂载时直接使用最终尺寸，不先显示展开态。
                idleAnimator.cancel();
                compact = true;
                idleProgress = 1f;
                applyIdleFrame();
            } else if (compactMode == CompactMode.IDLE) {
                resetIdle();
            } else {
                setCompact(false);
                restoreLabelAlpha();
            }
        }

        private void resetIdle() {
            if (compactMode != CompactMode.IDLE) return;
            host.removeCallbacks(compactAfterIdle);
            setCompact(false);
            if (navigationVisible && !fingerDown) host.postDelayed(compactAfterIdle, 5000);
        }
        private boolean touch(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                fingerDown = true;
                resetIdle();
                boolean swipe = NavigationGesture.allowSwipe(halfSwipe, navigationVisible, scrollHidden);
                boolean desktop = (scrollHide || swipe) && isDesktopOnTop();
                gesture.begin(e, desktop ? desktopPage : null, row, scrollHide, swipe);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                gesture.multiTouch();
            } else if (action == MotionEvent.ACTION_MOVE) {
                NavigationGesture.Motion motion = gesture.move(e);
                if (motion == NavigationGesture.Motion.HIDE || motion == NavigationGesture.Motion.SHOW) {
                    if (!isDesktopOnTop()) {
                        gesture.pageChanged();
                        return false;
                    }
                    setScrollHidden(motion == NavigationGesture.Motion.HIDE);
                    animateNavigation(!scrollHidden);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                fingerDown = false;
                resetIdle();
                gesture.finish(action == MotionEvent.ACTION_CANCEL);
            }
            return false;
        }
        private java.lang.ref.WeakReference<View> webContent, scannedPage;
        private long nextWebScan;
        private int webMissDelay;
        private boolean webPending;
        private final Runnable recheckWeb = () -> {
            webPending = false;
            nextWebScan = 0;
            updateWebBackdrop();
        };
        private static View findVisibleWebView(View view) {
            if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0f) return null;
            if (view instanceof android.webkit.WebView || WebSurface.matches(view.getClass())) return view;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup)view;
                for (int i = group.getChildCount()-1; i >= 0; i--) {
                    View child = findVisibleWebView(group.getChildAt(i));
                    if (child != null) return child;
                }
            }
            return null;
        }
        private void updateWebBackdrop() {
            View front = null;
            if (topPage != null) try {
                Object top = topPage.invoke(pageStack);
                if (top instanceof View && top != desktopPage) front = (View)top;
            } catch (ReflectiveOperationException ignored) {}
            View content = webContent == null ? null : webContent.get();
            if (front == null) {
                scannedPage = webContent = null;
                webMissDelay = 0;
                content = null;
            } else if (content == null || !content.isShown() || !within(content, front)) {
                long now = android.os.SystemClock.uptimeMillis();
                // 同页未命中时合并连续重排，末次仍要检查异步插入的 WebView。
                if (content == null && scannedPage != null && scannedPage.get() == front && now < nextWebScan) {
                    if (!webPending) webPending = host.postDelayed(recheckWeb, nextWebScan - now);
                    return;
                }
                if (webPending) {
                    host.removeCallbacks(recheckWeb);
                    webPending = false;
                }
                if (scannedPage == null || scannedPage.get() != front) {
                    scannedPage = new java.lang.ref.WeakReference<>(front);
                    webMissDelay = 0;
                }
                content = findVisibleWebView(front);
                webMissDelay = content == null ? WebSurface.nextDelay(webMissDelay) : 0;
                nextWebScan = now + webMissDelay;
                webContent = content == null ? null : new java.lang.ref.WeakReference<>(content);
            }
            if (content != null) trackWebView(content);
            applyWebBackdrop(true);
        }

        private final android.graphics.Rect webBounds = new android.graphics.Rect();
        private boolean webStopped;
        private WebBlur blur;

        private boolean visibleInStack(View view) {
            if (!view.isAttachedToWindow()) return false;
            for (View v = view; v != pageStack; ) {
                if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0f ||
                        !(v.getParent() instanceof View)) return false;
                v = (View)v.getParent();
            }
            return pageStack.isShown() && view.getGlobalVisibleRect(webBounds)
                    && WebSurface.visible(webBounds.width(), webBounds.height());
        }

        private View visibleWebSurface() {
            if (blur != null && visibleInStack(blur.web)) return blur.web;
            if (webViews.isEmpty()) return null;
            for (java.util.Iterator<View> it = webViews.keySet().iterator(); it.hasNext();) {
                View view = it.next();
                if (!view.isAttachedToWindow()) {
                    it.remove();
                    continue;
                }
                if (visibleInStack(view)) return view;
            }
            return null;
        }

        private void applyWebBackdrop(boolean layout) {
            View web = visibleWebSurface();
            boolean skip = web != null;
            // A layout can recreate the mini player while the mode stays unchanged.
            if (skip && (blur == null || blur.web != web || blur.player != playerLayout.webPlate())) {
                if (blur != null) blur.stop();
                layout = true;
                blur = new WebBlur(web, navigationGlass, playerLayout.webPlate(), webPanelEnabled ? outerDock : null);
            } else if (!skip && blur != null) {
                blur.stop();
                blur = null;
            }
            if (blur != null) blur.update(layout);
            if (!layout && skip == webStopped) return;
            if (webStopped != skip) {
                if (skip) webStacks.put(pageStack, Boolean.TRUE);
                else webStacks.remove(pageStack);
                pageStack.invalidate();
            }
            webStopped = skip;
            navigationGlass.setWebBackdrop(skip);
            playerLayout.setWebBackdrop(skip);
            drop.setWebBackdrop(skip);
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("webBackdrop", skip ? "guard type=" + web.getClass().getName() : "sampled");
        }
        private static boolean within(View child, View parent) {
            for (View v=child; v!=null; v=v.getParent() instanceof View ? (View)v.getParent() : null)
                if (v==parent) return true;
            return false;
        }
        private static Method findStackTop(ViewGroup page) {
            if (!page.getClass().getName().endsWith(".StackLayout")) return null;
            try {
                Method method = page.getClass().getMethod("top");
                return View.class.isAssignableFrom(method.getReturnType()) ? method : null;
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }

        private static View findDesktopPage(ViewGroup stack) {
            for (int i = 0; i < stack.getChildCount(); i++) {
                View page = stack.getChildAt(i);
                if (containsDesktopPager(page)) return page;
            }
            return null;
        }

        private static boolean containsDesktopPager(View view) {
            if (view.getClass().getName().endsWith(".MainDeskViewPager")) return true;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (containsDesktopPager(group.getChildAt(i))) return true;
                }
            }
            return false;
        }

        private boolean isDesktopOnTop() {
            if (desktopPage == null || desktopPage.getParent() != pageStack) return true;
            try {
                Object current = topPage.invoke(pageStack);
                return current == null || current == desktopPage;
            } catch (ReflectiveOperationException ignored) {
                return true;
            }
        }

        private void setNavigationInteractive(boolean enabled) {
            host.setNavigationInteractive(enabled);
            navigationContainer.setImportantForAccessibility(enabled
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }

        @SuppressWarnings("deprecation")
        private void animateNavigation(boolean show) {
            if (navigationVisible == show) return;
            navigationVisible = show;
            resetIdle();
            if (compactMode == CompactMode.PINNED) applyPlayerTravel(playerLayout.container());
            ModuleDiagnostics.event("page", show ? "show navigation" : "hide navigation");
            setNavigationInteractive(show);
            // The outgoing tabs can slide with the previous backdrop while the new page lays out.
            navigationGlass.setBackdropUpdatesPaused(!show);
            navigationGlass.setSlideReveal(show);
            clearance.updateDockClearance(show);

            float offset = 24f * density;
            ViewPropertyAnimator animator = navigationContainer.animate();
            animator.cancel();
            if (show && navigationContainer.getVisibility() != View.VISIBLE) {
                navigationContainer.setAlpha(0f);
                navigationContainer.setTranslationY(offset);
                navigationContainer.setVisibility(View.VISIBLE);
            }
            animator.alpha(show ? 1f : 0f)
                    .translationY(show ? 0f : offset)
                    .setDuration(PAGE_TRANSITION_MS)
                    .setInterpolator(PAGE_TRANSITION)
                    .withEndAction(() -> {
                        navigationGlass.setSlideReveal(false);
                        if (!navigationVisible) navigationContainer.setVisibility(View.INVISIBLE);
                    })
                    .start();
        }

        private void centerTabContents() {
            float rowTop = (host.getHeight() - row.getHeight()) * 0.5f;
            row.setTranslationY(rowTop - row.getTop());

            for (int position = 0; position < row.getChildCount(); position++) {
                View view = row.getChildAt(position);
                if (!(view instanceof ViewGroup) || view.getVisibility() != View.VISIBLE) continue;
                ViewGroup tab = (ViewGroup) view;
                View icon = null;
                View themedIcon = null;
                TextView label = null;
                for (int index = 0; index < tab.getChildCount(); index++) {
                    View child = tab.getChildAt(index);
                    if (child.getVisibility() != View.VISIBLE || child.getHeight() <= 0) continue;
                    if (child.getClass().getName().endsWith(".BottomNavigateBackView")) themedIcon = child;
                    if (icon == null && child instanceof ImageView) icon = child;
                    if (label == null && child instanceof TextView) label = (TextView) child;
                }
                float tabTop = rowTop + tab.getTop() + tab.getTranslationY();
                if (compactMode != CompactMode.OFF && label != null) label.setAlpha(classic ? 1f : 1f-idleProgress);
                if (themedIcon == null && icon != null && icon.getWidth() > 44 * density) themedIcon = icon;
                if (themedIcon != null) {
                    fitThemedIcon(tab, themedIcon, label, tabTop);
                    continue;
                }
                if (icon == null || label == null) continue;

                float gap = Math.round(4 * density);
                float contentHeight = icon.getHeight() + (gap + label.getHeight()) * (classic ? 1f : 1f-idleProgress);
                if (contentHeight > host.getHeight()) continue;
                float iconTop = (host.getHeight() - contentHeight) * 0.5f - tabTop;
                // Keep icon and label slots independent: the host may re-lay-out only the selected label.
                icon.setTranslationY(iconTop - icon.getTop());
                label.setTranslationY(iconTop + icon.getHeight() + gap - label.getTop());

                for (int index = 0; index < tab.getChildCount(); index++) {
                    View child = tab.getChildAt(index);
                    if (child instanceof FrameLayout && child.getLeft() == icon.getLeft()
                            && child.getWidth() == icon.getWidth() && child.getHeight() == icon.getHeight()) {
                        child.setTranslationY(iconTop - child.getTop());
                    }
                }
            }
        }

        private void restoreLabelAlpha() {
            for (int i = 0; i < row.getChildCount(); i++) {
                if (!(row.getChildAt(i) instanceof ViewGroup)) continue;
                ViewGroup tab = (ViewGroup) row.getChildAt(i);
                for (int j = 0; j < tab.getChildCount(); j++) {
                    View child = tab.getChildAt(j);
                    if (child instanceof TextView) { child.setAlpha(1f); break; }
                }
            }
        }

        private void fitThemedIcon(ViewGroup tab, View icon, View label, float tabTop) {
            float inset = Math.round(4 * density);
            float labelSpace = label == null ? 0f : label.getHeight() + inset;
            float height = expandedPillHeight - 2 * inset - labelSpace;
            if (!classic) labelSpace *= 1f-idleProgress;
            float width = tab.getWidth() - 2 * inset;
            if (height <= 0 || width <= 0 || icon.getWidth() <= 0) return;
            float scale = Math.min(1f, Math.min(width / icon.getWidth(), height / icon.getHeight()));
            float iconHeight = scale * icon.getHeight();
            float iconTop = (host.getHeight() - iconHeight - labelSpace) * 0.5f - tabTop;
            icon.setPivotX(icon.getWidth() * 0.5f);
            icon.setPivotY(0f);
            icon.setScaleX(scale);
            icon.setScaleY(scale);
            icon.setTranslationY(iconTop - icon.getTop());
            if (label != null) label.setTranslationY(iconTop + iconHeight + inset - label.getTop());
        }

        private int navigationWidth(int available) {
            int tabs = Math.max(1, TabBarBridge.tabCount(row));
            float tabWidth = tabs <= 2 ? NAVIGATION_SHORT_ROW_TAB_WIDTH_DP : NAVIGATION_TAB_WIDTH_DP;
            int preferred = Math.round((tabs * tabWidth + NAVIGATION_HORIZONTAL_INSET_DP) * density);
            int limit = available - Math.round(NAVIGATION_SCREEN_GUTTER_DP * density);
            int width = Math.max(1, Math.min(preferred, limit));
            // Leave at least 48 dp per tab when trimming the compact pill.
            int spare = Math.max(0, width - Math.round(tabs * 48f * density));
            if (!classic) width -= Math.round(idleProgress * Math.min(spare, 32f * density));
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.changed("width", "tabs=" + tabs + " availablePx=" + available
                        + " preferredPx=" + preferred + " limitPx=" + limit + " appliedPx=" + width);
            }
            return width;
        }

        private int updateNavigationWidth() {
            int available = dockSlot.getWidth();
            ViewGroup.LayoutParams hostParams = host.getLayoutParams();
            if (available <= 0) return hostParams.width;

            // Labels can be added or removed after binding; the slot keeps native width while the glass row resizes.
            int width = navigationWidth(available);
            if (hostParams.width != width) {
                hostParams.width = width;
                host.setLayoutParams(hostParams);
                if (outerDock != null) {
                    ViewGroup.LayoutParams containerParams = navigationContainer.getLayoutParams();
                    containerParams.width = width + 2 * navigationBleed;
                    navigationContainer.setLayoutParams(containerParams);
                }
            }
            return width;
        }

        void sync() {
            boolean show = isDesktopOnTop();
            if (!show || alwaysHidden) setScrollHidden(show && alwaysHidden);
            show = show && !scrollHidden;
            int width = updateNavigationWidth();
            animateNavigation(show);
            NavigationClearance.blendGestureArea(window, host.getRootWindowInsets());
            if (!show) return;
            clearance.updateSystemBottomClearance(navigationVisible, host.getRootWindowInsets());
            if (host.getWidth() != width || host.getHeight() <= 0) {
                if (ModuleDiagnostics.isRecording()) {
                    ModuleDiagnostics.changed("selectionReady", "waiting for layout: glass="
                            + host.getWidth() + "x" + host.getHeight() + " wantedWidth=" + width);
                }
                return;
            }

            int hostIndex = TabBarBridge.selectedIndex(row);
            int selected = hostIndex;
            if (selected < 0) {
                selected = Math.max(0, Math.min(index, TabBarBridge.tabCount(row) - 1));
            }
            View tab = TabBarBridge.tabAt(row, selected);
            if (tab == null || tab.getWidth() <= 0) {
                if (ModuleDiagnostics.isRecording()) {
                    ModuleDiagnostics.changed("selectionReady", "no measured tab: index=" + selected);
                }
                return;
            }
            ModuleDiagnostics.changed("selectionReady", "ready");

            ViewGroup.LayoutParams params = drop.getLayoutParams();
            // Give the selected droplet a little more room while dragging. The
            // extra 2dp stays inside the host so it cannot steal edge gestures.
            int inset = Math.round(4 * density);
            int selectionWidth = Math.max(1, tab.getWidth() - 2 * inset);
            int selectionHeight = Math.max(1, host.getHeight() - 2 * inset);
            boolean resized = params.width != selectionWidth || params.height != selectionHeight;
            if (resized) {
                params.width = selectionWidth;
                params.height = selectionHeight;
                drop.setLayoutParams(params);
            }
            drop.setTranslationY((host.getHeight() - selectionHeight) * 0.5f);
            drop.setVisibility(View.VISIBLE);
            boolean selectedSlotMoved = selected == index && tab.getLeft() != lastSelectedLeft;
            boolean snap = lastSelectionLayoutWidth != width || index < 0
                    || selectedSlotMoved || (resized && selected == index);
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.changed("selection", "hostIndex=" + hostIndex + " effectiveIndex=" + selected
                        + " viewId=0x" + Integer.toHexString(tab.getId())
                        + " tabLeft=" + tab.getLeft() + " tabWidth=" + tab.getWidth()
                        + " inset=" + inset + " requested=" + selectionWidth + "x" + selectionHeight
                        + " immediate=" + snap);
            }
            drag.animateToIndex(selected, snap);
            lastSelectionLayoutWidth = width;
            lastSelectedLeft = tab.getLeft();
            index = selected;
        }
    }
}
final class TabBarBridge {
    static int tabCount(ViewGroup row){int n=0;for(int i=0;i<row.getChildCount();i++)if(row.getChildAt(i).getVisibility()==View.VISIBLE)n++;return n;}
    static View tabAt(ViewGroup row,int slot){for(int i=0;i<row.getChildCount();i++){View v=row.getChildAt(i);if(v.getVisibility()==View.VISIBLE && slot--==0)return v;}return null;}
    // Resolve the selected model to a visible child, not its sparse host ID.
    private static final java.util.Map<Class<?>,java.util.function.Function<ViewGroup,View>> readers=new java.util.WeakHashMap<>();
    private static java.util.function.Function<ViewGroup,View> reader(Class<?> type){
        try {
            java.lang.reflect.Method get=type.getMethod("getSelectedItem");
            Class<?> model=get.getReturnType();
            for(java.lang.reflect.Field holder:model.getDeclaredFields()){
                if(holder.getType().getDeclaringClass()!=model || java.lang.reflect.Modifier.isStatic(holder.getModifiers()))continue;
                for(java.lang.reflect.Field root:holder.getType().getDeclaredFields())if(root.getType()==View.class && !java.lang.reflect.Modifier.isStatic(root.getModifiers())){
                    get.setAccessible(true);holder.setAccessible(true);root.setAccessible(true);
                    return bar->{try {Object item=get.invoke(bar);Object h=item==null?null:holder.get(item);return h==null?null:(View)root.get(h);}catch(ReflectiveOperationException e){return null;}};
                }
            }
        }catch(ReflectiveOperationException | SecurityException ignored){}
        return bar->null;
    }
    static int selectedIndex(ViewGroup row) {
        View active = readers.computeIfAbsent(row.getClass(), TabBarBridge::reader).apply(row);
        while (active != null && active.getParent() != row) {
            active = active.getParent() instanceof View ? (View) active.getParent() : null;
        }
        int count = tabCount(row);
        if (active != null) {
            for (int i = 0; i < count; i++) if (tabAt(row, i) == active) return traceSelection("hostModel", i);
        }
        for (int i = 0; i < count; i++) {
            if (tabAt(row, i).isSelected()) return traceSelection("viewSelected", i);
        }
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo node = tabAt(row, i).createAccessibilityNodeInfo();
            if (node == null) continue;
            boolean selected = node.isSelected();
            node.recycle();
            if (selected) return traceSelection("accessibility", i);
        }
        return traceSelection("unresolved", -1);
    }

    private static int traceSelection(String source, int index) {
        ModuleDiagnostics.changed("selectionSource", source);
        return index;
    }
}
enum HostApp { QQ; final boolean preferTextColorProbe=true; boolean isTabIconClass(String n){return n.endsWith("ImageView");} }
final class LiquidGlassModule {static HostApp app(){return HostApp.QQ;} static void log(int p,String s){Log.println(p,"QMHelperGlass",s);} static void logErr(String s,Throwable t){Log.w("QMHelperGlass",s,t);} }
