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

    private static boolean idleCompact, halfSwipe, scrollHide, classic;
    private static final java.util.WeakHashMap<Window, java.lang.ref.WeakReference<Binding>> bindings = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, Boolean> compactPages = new java.util.WeakHashMap<>();
    public static void configureMotion(boolean idle, boolean swipe, boolean scroll, boolean legacy) {
        idleCompact = idle; halfSwipe = swipe; scrollHide = scroll; classic = legacy;
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding b = ref.get();
            if (b == null) continue;
            b.tracking = false; b.scrollCandidate = false;
            if (!scroll && b.scrollHidden) { b.setScrollHidden(false); b.sync(); }
            b.host.removeCallbacks(b.compactAfterIdle);
            if (idle) b.resetIdle(); else {
                b.setCompact(false);
                b.restoreLabelAlpha();
            }
        }
    }
    public static void setClassicStyle(boolean legacy) {
        if (classic == legacy) return;
        classic = legacy;
        if (!idleCompact) return;
        for (java.lang.ref.WeakReference<Binding> ref : bindings.values()) {
            Binding binding = ref.get();
            if (binding != null) binding.applyIdleFrame();
        }
    }
    public static void markMorePage(View page) { compactPages.put(page, true); page.requestLayout(); }
    public static void finishPagerGesture(Window window) {
        java.lang.ref.WeakReference<Binding> ref = bindings.get(window);
        Binding b = ref == null ? null : ref.get();
        if (b != null) b.tracking = false;
    }
    public static boolean allowPagerGesture(View pager) {
        if (!halfSwipe) return false;
        java.lang.ref.WeakReference<Binding> ref = bindings.get(activityWindow(pager.getContext()));
        Binding b = ref == null ? null : ref.get();
        if (b == null || !b.tracking || !b.isDesktopOnTop()) return false;
        for (View v = pager; v != null; v = v.getParent() instanceof View ? (View)v.getParent() : null)
            if (v == b.desktopPage) return true;
        return false;
    }
    public static boolean onWindowTouch(Window window, MotionEvent e) {
        if (!idleCompact && !halfSwipe && !scrollHide) return false;
        java.lang.ref.WeakReference<Binding> ref = bindings.get(window);
        Binding b = ref == null ? null : ref.get();
        return b != null && b.host.isAttachedToWindow() && b.touch(e);
    }

    static int bottomNavigationClearance(int floatingBottom, int windowBottom, int systemInset, int gap) {
        return systemInset > 0 ? Math.max(0, floatingBottom - (windowBottom - systemInset - gap)) : 0;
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
        private static final float SYSTEM_NAVIGATION_GAP_DP = 8f;
        private final View desktopPage;
        private final View navigationContainer;
        private final FrameLayout dockSlot;
        private final LiquidGlassPanel navigationGlass;
        private final int nativeSlotHeight;
        private final int expandedPillHeight;
        private float idleProgress;
        private final int paddedSlotHeight;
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
            host.setDragHandler(drag); host.setClipChildren(false); host.setClipToPadding(false);
            host.setGlassTuner(new LiquidGlassHostLayout.GlassTuner() {
                @Override public void onSize(int w, int h, float radius) {
                    navigationGlass.invalidate();
                }

                @Override public void onTheme(boolean darkMode) {
                    ModuleDiagnostics.changed("theme", darkMode ? "dark" : "light");
                    blendGestureArea(host.getRootWindowInsets());
                    navigationGlass.setTheme(darkMode);
                    drop.setTheme(darkMode);
                    if (miniPlate != null) miniPlate.setTheme(darkMode);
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
                    return miniPlate != null && miniPlate.isShown();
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
            paddedSlotHeight = nativeSlotHeight >= 0 ? nativeSlotHeight + extraHeight : nativeSlotHeight;
            boolean showNavigation = isDesktopOnTop();
            original.height = showNavigation ? paddedSlotHeight : nativeSlotHeight;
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
            separateMiniPlayer(dock, page);
            slot.setTag(this);
            // Reserve space below the whole dock instead of squeezing the player or tabs.
            if(dock.getClass().getName().endsWith(".ClipBottomConstraintLayout") && dock.getParent() instanceof FrameLayout){
                View frame=(View)dock.getParent();
                if(frame.getTag(R.id.qm_glass_dock_inset)==null && frame.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
                    // The outer frame owns the clearance above the floating navigation.
                    outerDock = (FrameLayout) frame;
                    clearDockFill(outerDock);
                    baseDockPadding = frame.getPaddingBottom() + lift + Math.round(8 * density);
                    navigationClearance = extraHeight;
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
                    baseNavigationMargin = -lift - navigationBleed;
                    position.bottomMargin = baseNavigationMargin;
                    outer.setClipChildren(false); outer.setClipToPadding(false); outer.addView(pillSlot,position);
                    pillSlot.addView(host,new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
                    container = pillSlot;
                    frame.setTag(R.id.qm_glass_dock_inset,Boolean.TRUE);
                }
            }
            navigationContainer = container;
            navigationVisible = showNavigation;
            idleAnimator.setDuration(180);
            scrollTravel.setDuration(PAGE_TRANSITION_MS);
            scrollTravel.setInterpolator(PAGE_TRANSITION);
            scrollTravel.addUpdateListener(a -> {
                scrollFraction = (float)a.getAnimatedValue();
                applyPlayerTravel(activeContainer);
            });
            idleAnimator.setInterpolator(PAGE_TRANSITION);
            idleAnimator.addUpdateListener(a -> {
                idleProgress = (float)a.getAnimatedValue();
                applyIdleFrame();
            });
            if (window != null) bindings.put(window, new java.lang.ref.WeakReference<>(this));
            if (idleCompact && showNavigation) host.postDelayed(compactAfterIdle, 5000);
            host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { resetIdle(); }
                public void onViewDetachedFromWindow(View v) { host.removeCallbacks(compactAfterIdle); idleAnimator.cancel(); scrollTravel.cancel(); scrollFraction=0; scrollHidden=false; applyPlayerTravel(activeContainer); tracking = false; fingerDown = false; }
            });
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.event("binding", "applied: outer=" + (outerDock != null)
                        + " visible=" + showNavigation + " slotHeight=" + nativeSlotHeight
                        + " extraHeight=" + extraHeight + " bleed=" + navigationBleed
                        + " initialPill=" + width + "x" + height);
            }
            updateDockClearance(navigationVisible);
            if (!navigationVisible) {
                setNavigationInteractive(false);
                navigationContainer.setVisibility(View.INVISIBLE);
            }
            dock.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                separateMiniPlayer(dock, page);
                updateWebBackdrop();
                sync();
            });
            updateWebBackdrop();
            bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sync());
            host.setOnApplyWindowInsetsListener((view, insets) -> {
                blendGestureArea(insets);
                updateSystemBottomClearance(insets);
                return insets;
            });
            host.requestApplyInsets();
            host.attach();
            bar.post(this::sync);
        }
        private static final float MINI_CORNER_RADIUS_DP = 24f;
        private static final float MAX_COMPACT_HEIGHT_DP = 76f;
        private static final float EXPANDED_ARTWORK_HEIGHT_DP = 112f;
        private static final float ARTWORK_SCALE = 0.86f;

        private FrameLayout outerDock;
        private int baseDockPadding;
        private int navigationClearance;
        private int baseNavigationMargin;
        private int systemBottomClearance;
        private final int[] dockPosition = new int[2];
        private final int[] windowPosition = new int[2];
        private LiquidGlassPanel miniPlate;
        private MiniPlayerGlassTransition miniGlassTransition;
        private ViewGroup activeMini;
        private FrameLayout activeContainer;
        private int activeSide, activeBottom;
        private View paddedList;
        private static void clearDockFill(View dock) {
            if (dock != null && dock.getBackground() instanceof android.graphics.drawable.ColorDrawable
                    && ((android.graphics.drawable.ColorDrawable)dock.getBackground()).getColor() != Color.TRANSPARENT)
                dock.setBackground(null);
        }
        private int addedPadding;
        private final int[] listPos = new int[2], miniPos = new int[2];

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
        private static View moreList(View view) {
            if (!view.isShown()) return null;
            for (Class<?> c=view.getClass(); c!=null; c=c.getSuperclass())
                if (c.getName().endsWith(".RecyclerView") || c == android.widget.ListView.class
                        || c == android.widget.ScrollView.class) return view;
            if (view instanceof ViewGroup) {
                ViewGroup g=(ViewGroup)view;
                for (int i=0;i<g.getChildCount();i++) { View child=moreList(g.getChildAt(i)); if(child!=null)return child; }
            }
            return null;
        }
        private void updateMoreClearance(View list, FrameLayout player, int height) {
            if (paddedList != list && paddedList != null) adjustListPadding(paddedList, -addedPadding);
            if (paddedList != list) { paddedList = list; addedPadding = 0; }
            if (list == null) return;
            list.getLocationOnScreen(listPos); player.getLocationOnScreen(miniPos);
            int overlap = Math.max(0, listPos[1]+list.getHeight() - (miniPos[1]+player.getHeight()-height) + Math.round(6*density));
            int base = Math.max(0,list.getPaddingBottom()-addedPadding);
            int extra = Math.max(0,Math.min(overlap,list.getHeight()/2)-base);
            if (extra != addedPadding) { int delta=extra-addedPadding; addedPadding=extra; adjustListPadding(list,delta); }
        }
        private static void adjustListPadding(View list,int delta) {
            if(delta!=0) list.setPadding(list.getPaddingLeft(),list.getPaddingTop(),list.getPaddingRight(),Math.max(0,list.getPaddingBottom()+delta));
        }
        private boolean compact, tracking, fingerDown;
        private boolean scrollCandidate, scrollHidden;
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
        private float downX, downY;
        private int downIndex;
        private final android.graphics.Rect touchBounds = new android.graphics.Rect();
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
            applyPlayerTravel(activeContainer);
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
        private void resetIdle() {
            if (!idleCompact) return;
            host.removeCallbacks(compactAfterIdle);
            setCompact(false);
            if (navigationVisible && !fingerDown) host.postDelayed(compactAfterIdle, 5000);
        }
        private boolean touch(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                fingerDown = true; resetIdle(); tracking = false;
                downX = e.getRawX(); downY = e.getRawY();
                scrollCandidate = scrollHide && desktopPage != null && isDesktopOnTop()
                        && desktopPage.getGlobalVisibleRect(touchBounds) && touchBounds.contains((int)downX,(int)downY)
                        && downY > touchBounds.top+32*density && downY < touchBounds.bottom-96*density;
                if (!halfSwipe || !navigationVisible || desktopPage == null || !isDesktopOnTop()
                        || !desktopPage.getGlobalVisibleRect(touchBounds)) return false;
                downX = e.getRawX(); downY = e.getRawY(); downIndex = TabBarBridge.selectedIndex(row);
                int gutter = Math.round(32 * density);
                tracking = downIndex >= 0 && downX > touchBounds.left + gutter && downX < touchBounds.right - gutter
                        && downY > touchBounds.top + touchBounds.height() * .20f && downY < touchBounds.top + touchBounds.height() * .75f
                        && !conflictingChild(desktopPage, (int)downX, (int)downY);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) { scrollCandidate = false; }
            else if (action == MotionEvent.ACTION_MOVE && scrollCandidate) {
                float dy=e.getRawY()-downY, dx=e.getRawX()-downX;
                if (Math.abs(dx)>32*density && Math.abs(dx)>Math.abs(dy)) scrollCandidate=false;
                else if (Math.abs(dy)>48*density && Math.abs(dy)>1.6f*Math.abs(dx)) {
                    scrollCandidate=false;
                    if (isDesktopOnTop()) { setScrollHidden(dy<0); animateNavigation(!scrollHidden); }
                }
            }
            else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                fingerDown = false; resetIdle(); scrollCandidate = false;
            }
            return false;
        }
        private boolean conflictingChild(View v, int x, int y) {
            android.graphics.Rect bounds = new android.graphics.Rect();
            if (!v.getGlobalVisibleRect(bounds) || !bounds.contains(x,y)) return false;
            if (!v.getClass().getName().endsWith(".MainDeskViewPager") && (v.canScrollHorizontally(-1) || v.canScrollHorizontally(1)
                    || v instanceof android.widget.SeekBar || v instanceof android.widget.EditText || v instanceof android.webkit.WebView)) return true;
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup)v;
                for(int i=group.getChildCount()-1;i>=0;i--) if(conflictingChild(group.getChildAt(i),x,y)) return true;
            }
            return false;
        }
        private void updateAnimatedArtwork() {
            if (activeMini != null && activeMini.isAttachedToWindow())
                alignArtwork(activeMini, activeContainer, activeSide, activeBottom);
        }
        private final int[] platePos = new int[2];
        private final int[] groupPos = new int[2];
        private void alignArtwork(ViewGroup mini, FrameLayout container, int sideInset, int bottomInset) {
            container.getLocationInWindow(platePos);
            platePos[0] += sideInset;
            float height = container.getHeight() - bottomInset;
            if (miniGlassTransition != null && miniGlassTransition.drawnHeight() > 0) {
                float drawn = miniGlassTransition.drawnHeight();
                platePos[1] += Math.round(height - drawn); // both rectangles share the bottom edge
                height = drawn;
            }
            if (height <= 0f) return;
            float compactHeight = Math.min(height, MAX_COMPACT_HEIGHT_DP * density);
            float fraction = (EXPANDED_ARTWORK_HEIGHT_DP * density - height)
                    / ((EXPANDED_ARTWORK_HEIGHT_DP - MAX_COMPACT_HEIGHT_DP) * density);
            fraction = Math.max(0f, Math.min(1f, fraction));
            float compactWeight = fraction * fraction * (3f - 2f * fraction);
            roundArtwork(mini, mini, platePos[0] + compactHeight * 0.5f,
                    platePos[1] + height * 0.5f, compactHeight, compactWeight);
        }
        private java.lang.ref.WeakReference<View> webContent;
        private static View findVisibleWebView(View view) {
            if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0f) return null;
            if (view instanceof android.webkit.WebView || view.getClass().getName().equals("com.tencent.mobileqq.webviewplugin.CustomWebView")) return view;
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
            if (front == null) content = null;
            else if (content == null || !content.isShown() || !within(content, front)) {
                content = findVisibleWebView(front);
                webContent = content == null ? null : new java.lang.ref.WeakReference<>(content);
            }
            boolean skip = content != null;
            navigationGlass.setWebBackdrop(skip);
            if (miniPlate != null) miniPlate.setWebBackdrop(skip);
            drop.setWebBackdrop(skip);
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("webBackdrop", skip ? "flat" : "sampled");
        }
        private static boolean within(View child, View parent) {
            for (View v=child; v!=null; v=v.getParent() instanceof View ? (View)v.getParent() : null)
                if (v==parent) return true;
            return false;
        }
        private void separateMiniPlayer(ViewGroup dock, ViewGroup page){
            if (!dock.getClass().getName().endsWith(".ClipBottomConstraintLayout")) return;
            FrameLayout container=null; ViewGroup mini=null; View decoration=null;
            for(int i=0;i<dock.getChildCount();i++){
                View child=dock.getChildAt(i);
                if(!(child instanceof ViewGroup))continue;
                ViewGroup group=(ViewGroup)child; View first=group.getChildAt(0);
                if(group instanceof FrameLayout){
                    for(int j=0;j<group.getChildCount();j++){
                        View v=group.getChildAt(j);
                        if(v instanceof ViewGroup && v.getClass().getName().endsWith(".MinibarRootLayout")){container=(FrameLayout)group; mini=(ViewGroup)v; break;}
                    }
                }else if(group.getClass().getName().endsWith(".RoundedConstraintLayout") && !group.isClickable() && group.getChildCount()==1 && first instanceof ViewGroup){
                    ViewGroup inner=(ViewGroup)first;
                    if(!inner.isClickable() && inner.getChildCount()==1 && inner.getChildAt(0) instanceof android.widget.ImageView && !inner.getChildAt(0).isClickable())decoration=group;
                }
            }
            if(mini==null)return;
            clearDockFill(outerDock);
            if(decoration!=null && decoration.getAlpha()!=0f)decoration.setAlpha(0f);
            for (int index = 0; index < container.getChildCount(); index++) {
                View child = container.getChildAt(index);
                if (!(child instanceof ViewGroup)) continue;
                View image = ((ViewGroup) child).getChildAt(0);
                if (image instanceof ImageView
                        && image.getClass().getName().endsWith(".MiniBarContentChangeImageView")) {
                    // Keep the expanded card's solid backing and the copied controls out of the glass.
                    if (child.getTransitionAlpha() != 0f) child.setTransitionAlpha(0f);
                    break;
                }
            }
            if (dock.getBackground() != null) dock.setBackground(null);
            if (container.getBackground() != null) container.setBackground(null);
            if (mini.getBackground() != null) mini.setBackground(null);
            View bg = mini.getChildAt(0);
            if (bg instanceof android.widget.ImageView && !bg.isClickable()
                    && bg.getAlpha() != 0f && bg.getWidth() >= dock.getWidth() * .9f) {
                bg.setAlpha(0f);
            }
            int side = Math.round(12 * density);
            int bottom = Math.round(6 * density);
            FrameLayout.LayoutParams controls = mini.getLayoutParams() instanceof FrameLayout.LayoutParams
                    ? (FrameLayout.LayoutParams) mini.getLayoutParams() : null;
            if (controls != null && mini.getTag(R.id.qm_glass_minibar_inset) == null) {
                controls.leftMargin += side;
                controls.rightMargin += side;
                controls.bottomMargin += Math.round(3 * density);
                mini.setTag(R.id.qm_glass_minibar_inset, Boolean.TRUE);
                mini.setLayoutParams(controls);
            }
            activeMini = mini; activeContainer = container; activeSide = side; activeBottom = bottom;
            applyPlayerTravel(container);
            if (miniPlate == null) {
                miniPlate = new LiquidGlassPanel(mini.getContext(), page, density, host.isDarkMode(),
                        MINI_CORNER_RADIUS_DP);
                miniPlate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (page.getParent() instanceof FrameLayout) {
                    FrameLayout root = (FrameLayout) page.getParent();
                    if (ViewGeom.positionIn(container, root, platePos)) {
                        miniGlassTransition = new MiniPlayerGlassTransition(root, page, miniPlate, density, this::updateAnimatedArtwork);
                    }
                }
                if (miniGlassTransition == null) miniPlate.setTranslationZ(-density);
            }
            if (miniGlassTransition != null) {
                View more = visibleMorePage();
                int cap = more == null ? 0 : Math.round(Math.max(44*density, Math.min(54*density, page.getHeight()*.08f)));
                miniGlassTransition.bind(container, side, bottom, cap);
                updateMoreClearance(more == null ? null : moreList(more), container,
                        Math.min(container.getHeight(),cap+bottom));
            } else if (miniPlate.getParent() != container) {
                if (miniPlate.getParent() instanceof ViewGroup) {
                    ((ViewGroup) miniPlate.getParent()).removeView(miniPlate);
                }
                FrameLayout.LayoutParams plate = new FrameLayout.LayoutParams(-1, -1, Gravity.TOP);
                plate.setMargins(side, 0, side, bottom);
                container.addView(miniPlate, plate);
            }
            alignArtwork(mini, container, side, bottom);
        }

        private View roundedProgress;
        private int roundedProgressSize;
        private float roundedProgressRadius;

        private void roundProgress(View progress, int size, float cornerRadius) {
            if (size <= 0 || (progress == roundedProgress && size == roundedProgressSize
                    && cornerRadius == roundedProgressRadius)) return;
            roundedProgress = progress;
            roundedProgressSize = size;
            roundedProgressRadius = cornerRadius;
            try {
                // The native track and progress arc share the cover's corner radius.
                Method setter = progress.getClass().getMethod("setCornerRadius", float.class, int.class);
                setter.invoke(progress, cornerRadius, Math.max(1, Math.round(3f * density)));
            } catch (NoSuchMethodException ignored) {
                // Other host layouts can retain their own progress shape.
            } catch (ReflectiveOperationException error) {
                LiquidGlassModule.logErr("minibar progress radius", error);
            }
        }

        private static final ViewOutlineProvider COVER_OUTLINE = new ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                int size = Math.min(view.getWidth(), view.getHeight());
                int left = (view.getWidth() - size) / 2;
                int top = (view.getHeight() - size) / 2;
                Object tag = view.getTag(R.id.qm_glass_artwork_radius);
                float radius = tag instanceof Float ? Math.min(size * 0.5f, (Float) tag) : 0f;
                outline.setRoundRect(left, top, left + size, top + size, radius);
            }
        };

        private float artworkRadius(int size, float compactHeight, float compactWeight) {
            // Start square; a half-size radius here would show a circular intermediate.
            float expandedRadius = 0f;
            if (compactWeight == 0f) return expandedRadius;
            // Concentric corners: panel radius less the physical inset, back at artwork scale.
            float inset = Math.max(0f, (compactHeight - size * ARTWORK_SCALE) * 0.5f);
            float compactRadius = (Math.min(MINI_CORNER_RADIUS_DP * density, compactHeight * 0.5f) - inset)
                    / ARTWORK_SCALE;
            compactRadius = Math.max(0f, Math.min(size * 0.5f, compactRadius));
            return expandedRadius + (compactRadius - expandedRadius) * compactWeight;
        }
        private void roundArtwork(ViewGroup mini, ViewGroup group, float centerX, float centerY,
                                  float compactHeight, float compactWeight) {
            // The native circular progress view identifies the cover stack.
            for (int index = 0; index < group.getChildCount(); index++) {
                View progress = group.getChildAt(index);
                if (!progress.getClass().getName().endsWith(".MinibarRectProgressView")
                        || progress.getWidth() <= 0) continue;
                group.getLocationInWindow(groupPos);
                int progressSize = Math.min(progress.getWidth(), progress.getHeight());
                roundProgress(progress, progressSize, artworkRadius(progressSize, compactHeight, compactWeight));
                float nativeX = progress.getLeft() + progress.getWidth() * 0.5f;
                float nativeY = progress.getTop() + progress.getHeight() * 0.5f;
                float targetX = centerX - groupPos[0] + group.getScrollX();
                float targetY = centerY - groupPos[1] + group.getScrollY();
                for (int position = 0; position < group.getChildCount(); position++) {
                    View layer = group.getChildAt(position);
                    float middleX = layer.getLeft() + layer.getWidth() * 0.5f;
                    float middleY = layer.getTop() + layer.getHeight() * 0.5f;
                    boolean artwork = layer == progress || (layer instanceof ImageView
                            && Math.abs(middleX - nativeX) <= 7 * density
                            && Math.abs(middleY - nativeY) <= 12 * density);
                    if (artwork) {
                        applyCompactOffset(layer, (targetX - middleX) * compactWeight,
                                (targetY - middleY) * compactWeight);
                        int size = Math.min(layer.getWidth(), layer.getHeight());
                        float radius = artworkRadius(size, compactHeight, compactWeight);
                        Object oldRadius = layer.getTag(R.id.qm_glass_artwork_radius);
                        if (!(oldRadius instanceof Float) || ((Float) oldRadius).floatValue() != radius) {
                            layer.setTag(R.id.qm_glass_artwork_radius, radius);
                            layer.invalidateOutline();
                        }
                        if (layer.getOutlineProvider() != COVER_OUTLINE) {
                            // The compact cover can extend left of the expanded layout's content inset.
                            for (ViewGroup ancestor = group; ; ancestor = (ViewGroup) ancestor.getParent()) {
                                ancestor.setClipChildren(false);
                                ancestor.setClipToPadding(false);
                                if (ancestor == mini) break;
                            }
                            layer.setOutlineProvider(COVER_OUTLINE);
                            layer.setClipToOutline(true);
                            layer.setScaleX(ARTWORK_SCALE);
                            layer.setScaleY(ARTWORK_SCALE);
                        }
                    } else {
                        boolean title = layer instanceof ViewGroup && layer.getWidth() > group.getWidth() / 2;
                        boolean action = layer.getLeft() >= nativeX
                                && Math.abs(middleY - nativeY) <= 6 * density
                                && layer.getHeight() <= 36 * density;
                        if (title || action) {
                            applyCompactOffset(layer, title ? (targetX - nativeX) * compactWeight : 0f,
                                    (targetY - middleY) * compactWeight);
                        }
                    }
                }
                return;
            }
            for (int index = 0; index < group.getChildCount(); index++) {
                View child = group.getChildAt(index);
                if (child instanceof ViewGroup) {
                    roundArtwork(mini, (ViewGroup) child, centerX, centerY, compactHeight, compactWeight);
                }
            }
        }

        /** Adds offsets to the host layout and restores them when the player expands. */
        private static void applyCompactOffset(View view, float x, float y) {
            Object stored = view.getTag(R.id.qm_glass_minibar_alignment);
            CompactOffset offset = stored instanceof CompactOffset ? (CompactOffset) stored : null;
            if (offset == null) {
                if (x == 0f && y == 0f) return;
                offset = new CompactOffset();
                view.setTag(R.id.qm_glass_minibar_alignment, offset);
            }
            float currentX = view.getTranslationX();
            float currentY = view.getTranslationY();
            float nativeX = currentX == offset.appliedX ? currentX - offset.x : currentX;
            float nativeY = currentY == offset.appliedY ? currentY - offset.y : currentY;
            offset.x = x;
            offset.y = y;
            offset.appliedX = nativeX + x;
            offset.appliedY = nativeY + y;
            view.setTranslationX(offset.appliedX);
            view.setTranslationY(offset.appliedY);
            if (x == 0f && y == 0f) {
                view.setTag(R.id.qm_glass_minibar_alignment, null);
            }
        }

        private static final class CompactOffset {
            float x;
            float y;
            float appliedX = Float.NaN;
            float appliedY = Float.NaN;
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
        private void blendGestureArea(WindowInsets insets) {
            if (window == null || insets == null || insets.isVisible(WindowInsets.Type.ime())) return;
            boolean gestureBar = insets.getInsets(WindowInsets.Type.navigationBars()).bottom > 0
                    && insets.getInsets(WindowInsets.Type.tappableElement()).bottom == 0;
            // Show the page stack through the gesture bar; keep the host's status bar and button navigation.
            if (gestureBar && window.getNavigationBarColor() != Color.TRANSPARENT) {
                window.setNavigationBarColor(Color.TRANSPARENT);
            }
        }

        private void updateSystemBottomClearance(WindowInsets insets) {
            if (!navigationVisible || outerDock == null || insets == null || outerDock.getHeight() <= 0) {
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

        private void updateDockClearance(boolean show) {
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

        private void animateNavigation(boolean show) {
            if (navigationVisible == show) return;
            navigationVisible = show;
            resetIdle();
            ModuleDiagnostics.event("page", show ? "show navigation" : "hide navigation");
            setNavigationInteractive(show);
            // The outgoing tabs can slide with the previous backdrop while the new page lays out.
            navigationGlass.setBackdropUpdatesPaused(!show);
            navigationGlass.setSlideReveal(show);
            updateDockClearance(show);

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
                if (idleCompact && label != null) label.setAlpha(classic ? 1f : 1f-idleProgress);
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
            if (!show) setScrollHidden(false);
            show = show && !scrollHidden;
            int width = updateNavigationWidth();
            animateNavigation(show);
            blendGestureArea(host.getRootWindowInsets());
            if (!show) return;
            updateSystemBottomClearance(host.getRootWindowInsets());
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
