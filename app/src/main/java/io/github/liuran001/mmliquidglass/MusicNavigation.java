package io.github.liuran001.mmliquidglass;

import android.util.Log;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import java.lang.reflect.Method;
import me.kofua.qmhelper.R;

import androidx.annotation.RequiresApi;

/** QQ Music adapter. Only the native navigation row is wrapped; the mini-player stays in its own host row. */
@RequiresApi(Build.VERSION_CODES.S)
public final class MusicNavigation {
    private MusicNavigation() {}
    public static void refresh(ViewGroup bar) {
        if (!bar.isAttachedToWindow() || bar.getWidth()==0) return;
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
        if(page==null) return;
        new Binding(bar,dock,page);
    }
    private static final class Binding {
        final ViewGroup row; final LiquidGlassHostLayout host; final DropletPanel drop;
        private final ViewGroup pageStack;
        private final Method topPage;
        private static final long PAGE_TRANSITION_MS = 200L;
        private static final PathInterpolator PAGE_TRANSITION =
                new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        private final View desktopPage;
        private final View navigationContainer;
        private boolean navigationVisible;
        final DropletDragController drag; final float density; int index=-1;
        Binding(ViewGroup bar,ViewGroup dock,ViewGroup page) {
            row=bar; density=bar.getResources().getDisplayMetrics().density;
            pageStack=page;
            topPage=findStackTop(page);
            desktopPage=topPage == null ? null : findDesktopPage(page);
            host=new LiquidGlassHostLayout(bar.getContext(),page,bar);
            boolean dark = host.isDarkMode();
            LiquidGlassPanel glass=new LiquidGlassPanel(bar.getContext(),page,density,dark);
            drop=new DropletPanel(bar.getContext(),page,bar,density,dark);
            drag=new DropletDragController(drop,bar,density,dark); drag.setPill(glass); drag.setHost(host); drop.setPill(glass);
            host.setDragHandler(drag); host.setClipChildren(false); host.setClipToPadding(false);
            host.setGlassTuner(new LiquidGlassHostLayout.GlassTuner() {
                @Override public void onSize(int w, int h, float radius) {
                    glass.invalidate();
                }

                @Override public void onTheme(boolean darkMode) {
                    glass.setTheme(darkMode);
                    drop.setTheme(darkMode);
                    if (miniPlate != null) miniPlate.setTheme(darkMode);
                }

                @Override public boolean isCompanionVisible() {
                    return miniPlate != null && miniPlate.isShown();
                }
            });
            FrameLayout slot=new FrameLayout(bar.getContext()); slot.setClipChildren(false); slot.setClipToPadding(false);
            int id=bar.getId(), pos=dock.indexOfChild(bar), available=bar.getWidth(); ViewGroup.LayoutParams original=bar.getLayoutParams();
            int height=bar.getHeight(); if(original.height==-2) original.height=height;
            // Reserve the player lift as layout space above the bottom-anchored tabs.
            // A negative translation on the first child instead paints outside the dock.
            int lift=Math.round(4*density);
            if(original instanceof ViewGroup.MarginLayoutParams){
                ((ViewGroup.MarginLayoutParams)original).topMargin+=lift;
            }
            dock.removeViewAt(pos); slot.setId(id); dock.addView(slot,pos,original);
            int count=Math.max(1,TabBarBridge.tabCount(bar)); int width=Math.min(available-Math.round(20*density), Math.round((count*86+16)*density));
            // Fill the native row rather than extending below the clipped dock.
            FrameLayout.LayoutParams pillParams=new FrameLayout.LayoutParams(Math.max(1,width),Math.max(1,height),Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            slot.addView(host,pillParams);
            host.addView(glass,new FrameLayout.LayoutParams(-1,-1));
            bar.setBackground(null); host.addView(bar,new FrameLayout.LayoutParams(-1,-1));
            host.addView(drop,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT)); drop.setVisibility(View.INVISIBLE);
            View container = slot;
            separateMiniPlayer(dock, page);
            slot.setTag(this);
            // Reserve space below the whole dock instead of squeezing the player or tabs.
            if(dock.getClass().getName().endsWith(".ClipBottomConstraintLayout") && dock.getParent() instanceof FrameLayout){
                View frame=(View)dock.getParent();
                if(frame.getTag(R.id.qm_glass_dock_inset)==null && frame.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
                    ViewGroup.MarginLayoutParams margins=(ViewGroup.MarginLayoutParams)frame.getLayoutParams();
                    // The frame is bottom-anchored. Grow its measured footprint upward,
                    // rather than letting the tab slot extend past the clipping edge.
                    // Reserve space in the outer FrameLayout's measurement. Leave the
                    // music host in charge of its own (sometimes changing) dock height.
                    basePadBottom=frame.getPaddingBottom(); extraPad=lift+Math.round(8*density);
                    frame.setPadding(frame.getPaddingLeft(),frame.getPaddingTop(),frame.getPaddingRight(),basePadBottom+extraPad);
                    // Draw the pill in the outer frame: the host dock clips at its own
                    // measured height even when its parent has room below that edge.
                    FrameLayout outer=(FrameLayout)frame;
                    slot.removeView(host);
                    FrameLayout pillSlot=new FrameLayout(bar.getContext());
                    pillSlot.setTag(this); pillSlot.setClipChildren(false); pillSlot.setClipToPadding(false);
                    // The pressed lens scales to 78/56 and the spring can overshoot.
                    // Give it a real drawing gutter; keep the native row at its resting size.
                    int bleed=Math.round(16*density);
                    FrameLayout.LayoutParams position=new FrameLayout.LayoutParams(width+2*bleed,height+2*bleed,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
                    position.bottomMargin=-lift-bleed;
                    outer.setClipChildren(false); outer.setClipToPadding(false); outer.addView(pillSlot,position);
                    pillSlot.addView(host,new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
                    container = pillSlot;
                    frame.setTag(R.id.qm_glass_dock_inset,Boolean.TRUE);
                }
            }
            navigationContainer = container;
            navigationVisible = isDesktopOnTop();
            if (!navigationVisible) {
                setNavigationInteractive(false);
                navigationContainer.setVisibility(View.INVISIBLE);
            }
            dock.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                separateMiniPlayer(dock, page);
                sync();
            });
            bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sync());
            host.attach();
            bar.post(this::sync);
        }
        private static final float MINI_CORNER_RADIUS_DP = 24f;

        private int basePadBottom;
        private int extraPad;
        private LiquidGlassPanel miniPlate;
        private final int[] platePos=new int[2], groupPos=new int[2];
        private void alignArtwork(ViewGroup mini){
            if(miniPlate==null || miniPlate.getHeight()==0)return;
            miniPlate.getLocationInWindow(platePos);
            roundArtwork(mini,platePos[1]+miniPlate.getHeight()*.5f);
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
            if(decoration!=null && decoration.getAlpha()!=0f)decoration.setAlpha(0f);
            for(int j=0;j<container.getChildCount();j++){
                View child=container.getChildAt(j);
                if(child instanceof ViewGroup && !child.isClickable() && ((ViewGroup)child).getChildAt(0) instanceof android.widget.ImageView && ((ViewGroup)child).getChildAt(0).getClass().getName().endsWith(".MiniBarContentChangeImageView"))child.setAlpha(0f);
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
            if (mini.getTag(R.id.qm_glass_minibar_inset) == null
                    && mini.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams controls = (FrameLayout.LayoutParams) mini.getLayoutParams();
                controls.leftMargin += side;
                controls.rightMargin += side;
                controls.bottomMargin += Math.round(3 * density);
                mini.setTag(R.id.qm_glass_minibar_inset, Boolean.TRUE);
                mini.setLayoutParams(controls);
            }
            if (miniPlate == null) {
                miniPlate = new LiquidGlassPanel(mini.getContext(), page, density, host.isDarkMode(),
                        MINI_CORNER_RADIUS_DP);
                miniPlate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                miniPlate.setTranslationZ(-density);
            }
            if (miniPlate.getParent() != container) {
                if (miniPlate.getParent() instanceof ViewGroup) {
                    ((ViewGroup) miniPlate.getParent()).removeView(miniPlate);
                }
                FrameLayout.LayoutParams plate = new FrameLayout.LayoutParams(-1, -1, Gravity.TOP);
                plate.setMargins(side, 0, side, Math.round(6 * density));
                container.addView(miniPlate, plate);
            }
            alignArtwork(mini);
        }
        private View roundedProgress;
        private int roundedProgressSize;

        private void roundProgress(View progress) {
            int size = Math.min(progress.getWidth(), progress.getHeight());
            if (size <= 0 || (progress == roundedProgress && size == roundedProgressSize)) return;
            roundedProgress = progress;
            roundedProgressSize = size;
            try {
                // The native track and progress arc share this radius. Keep its 3 dp stroke.
                Method setter = progress.getClass().getMethod("setCornerRadius", float.class, int.class);
                setter.invoke(progress, size * 0.5f, Math.max(1, Math.round(3f * density)));
            } catch (NoSuchMethodException ignored) {
                // Other host layouts can retain their own progress shape.
            } catch (ReflectiveOperationException error) {
                LiquidGlassModule.logErr("minibar progress radius", error);
            }
        }

        private static final ViewOutlineProvider DISC = new ViewOutlineProvider(){
            @Override public void getOutline(View v,android.graphics.Outline outline){
                int size=Math.min(v.getWidth(),v.getHeight()); int x=(v.getWidth()-size)/2,y=(v.getHeight()-size)/2;
                outline.setOval(x,y,x+size,y+size);
            }
        };
        private void roundArtwork(ViewGroup group,float centerY){
            group.getLocationInWindow(groupPos);
            // The square progress frame identifies the cover stack (not playback buttons).
            for(int j=0;j<group.getChildCount();j++){
                View child=group.getChildAt(j);
                if(child.getClass().getName().endsWith(".MinibarRectProgressView") && child.getWidth()>0){
                    roundProgress(child);
                    int cx=child.getLeft()+child.getWidth()/2, cy=child.getTop()+child.getHeight()/2;
                    for(int k=0;k<group.getChildCount();k++){
                        View layer=group.getChildAt(k);
                        if(layer!=child && !(layer instanceof android.widget.ImageView))continue;
                        if(Math.abs(layer.getLeft()+layer.getWidth()/2-cx)>density*7 || Math.abs(layer.getTop()+layer.getHeight()/2-cy)>density*12)continue;
                        layer.setTranslationY(centerY-groupPos[1]+group.getScrollY()-layer.getTop()-layer.getHeight()*.5f);
                        if(layer.getOutlineProvider()!=DISC){layer.setOutlineProvider(DISC);layer.setClipToOutline(true);layer.setScaleX(.86f);layer.setScaleY(.86f);}
                    }
                    return;
                }
            }
            for(int j=0;j<group.getChildCount();j++)if(group.getChildAt(j) instanceof ViewGroup)roundArtwork((ViewGroup)group.getChildAt(j),centerY);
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

        private void animateNavigation(boolean show) {
            if (navigationVisible == show) return;
            navigationVisible = show;
            setNavigationInteractive(show);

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
                        if (!navigationVisible) navigationContainer.setVisibility(View.INVISIBLE);
                    })
                    .start();
        }

        void sync(){
            // The lifted navigation follows the desktop stack independently of the mini-player.
            boolean show = isDesktopOnTop();
            animateNavigation(show);
            if (!show) return;
            int selected=TabBarBridge.selectedIndex(row); if(selected<0) selected=index<0?0:index;
            View tab=TabBarBridge.tabAt(row,selected); if(tab==null || tab.getWidth()==0)return;
            if(host.getHeight()<=0)return;
            // Native row may insist on a greater height than the pill. Centre its
            // entire icon+label group and the lens on the same visual midline.
            row.setTranslationY((host.getHeight()-row.getHeight())*.5f-row.getTop());
            ViewGroup.LayoutParams lp=drop.getLayoutParams();
            // QQ-style resting lens: a narrow, even rim around the active slot.
            int inset=Math.round(4*density);
            int w=Math.max(1,tab.getWidth()-2*inset);
            int h=Math.max(1,host.getHeight()-2*inset);
            boolean resized=lp.width!=w || lp.height!=h;
            if(resized){lp.width=w;lp.height=h;drop.setLayoutParams(lp);}
            drop.setTranslationY((host.getHeight()-h)*.5f);
            if(resized && selected==index)drag.animateToIndex(selected,true);
            drop.setVisibility(View.VISIBLE); drag.animateToIndex(selected,index<0);index=selected;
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
    static int selectedIndex(ViewGroup row){View active=readers.computeIfAbsent(row.getClass(),TabBarBridge::reader).apply(row);
        while(active!=null && active.getParent()!=row)active=active.getParent() instanceof View?(View)active.getParent():null;
        if(active!=null)for(int i=0;i<tabCount(row);i++)if(tabAt(row,i)==active)return i;
        for(int i=0;i<tabCount(row);i++){View v=tabAt(row,i);if(v.isSelected())return i;}for(int i=0;i<tabCount(row);i++){View v=tabAt(row,i);AccessibilityNodeInfo n=v.createAccessibilityNodeInfo();if(n!=null){boolean s=n.isSelected();n.recycle();if(s)return i;}}return -1;}
}
enum HostApp { QQ; final boolean preferTextColorProbe=true; boolean isTabIconClass(String n){return n.endsWith("ImageView");} }
final class LiquidGlassModule {static HostApp app(){return HostApp.QQ;} static void log(int p,String s){Log.println(p,"QMHelperGlass",s);} static void logErr(String s,Throwable t){Log.w("QMHelperGlass",s,t);} }
