package io.github.liuran001.mmliquidglass;

import android.content.res.Configuration;
import android.util.Log;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import me.kofua.qmhelper.R;

/** QQ Music adapter. Only the native navigation row is wrapped; the mini-player stays in its own host row. */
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
        final ViewGroup pageView;
        final DropletDragController drag; final float density; int index=-1;
        Binding(ViewGroup bar,ViewGroup dock,ViewGroup page) {
            row=bar; pageView=page; density=bar.getResources().getDisplayMetrics().density;
            Boolean text=LiquidGlassHostLayout.detectDarkFromText(bar);
            boolean dark=text!=null?text:(bar.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
            host=new LiquidGlassHostLayout(bar.getContext(),page,bar);
            LiquidGlassPanel glass=new LiquidGlassPanel(bar.getContext(),page,density,dark);
            drop=new DropletPanel(bar.getContext(),page,bar,density,dark);
            drag=new DropletDragController(drop,bar,density,dark); drag.setPill(glass); drag.setHost(host); drop.setPill(glass);
            host.setDragHandler(drag); host.setClipChildren(false); host.setClipToPadding(false);
            host.setGlassTuner(new LiquidGlassHostLayout.GlassTuner(){ public void onSize(int w,int h,float r){glass.invalidate();} public void onTheme(boolean d){glass.setTheme(d);drop.setTheme(d);} });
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
            dock.getViewTreeObserver().addOnGlobalLayoutListener(() -> { separateMiniPlayer(dock,page,dark); sync(); });
            separateMiniPlayer(dock,page,dark);
            slot.setTag(this); bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->sync());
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
                    outerFrame=outer; pillSlotView=pillSlot;
                    frame.setTag(R.id.qm_glass_dock_inset,Boolean.TRUE);
                }
            }
            host.attach(); bar.post(this::sync);
        }
        private View installedMini;
        private View pillSlotView;
        private FrameLayout outerFrame;
        private int basePadBottom;
        private int extraPad;
        private LiquidGlassPanel miniPlate;
        private final int[] platePos=new int[2], groupPos=new int[2];
        private void alignArtwork(ViewGroup mini){
            if(miniPlate==null || miniPlate.getHeight()==0)return;
            miniPlate.getLocationInWindow(platePos);
            roundArtwork(mini,platePos[1]+miniPlate.getHeight()*.5f);
        }
        private void separateMiniPlayer(ViewGroup dock,ViewGroup page,boolean dark){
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
            if(installedMini==mini){alignArtwork(mini);return;}
            installedMini=mini;
            dock.setBackground(null); if(decoration!=null)decoration.setAlpha(0f);
            container.setBackground(null); mini.setBackground(null);
            View bg=mini.getChildAt(0);
            if(bg instanceof android.widget.ImageView && !bg.isClickable() && bg.getWidth()>=dock.getWidth()*.9f)bg.setAlpha(0f);
            int side=Math.round(12*density), gap=Math.round(3*density);
            FrameLayout.LayoutParams controls=(FrameLayout.LayoutParams)mini.getLayoutParams();
            controls.leftMargin+=side; controls.rightMargin+=side; controls.bottomMargin+=gap; mini.setLayoutParams(controls);
            LiquidGlassPanel panel=new LiquidGlassPanel(mini.getContext(),page,density,dark);
            panel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams plate=new FrameLayout.LayoutParams(-1,-1);plate.setMargins(side,0,side,Math.round(6*density));
            plate.gravity=Gravity.TOP; miniPlate=panel;
            panel.setTranslationZ(-density); container.addView(panel,plate);
            alignArtwork(mini);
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
        /**
         * True while the tabs themselves are the page on screen.
         * Reserved for full-page detection; currently the dock keeps the pills.
         */
        private static View findTabsPager(View v){
            if(v==null) return null;
            if(v.getClass().getName().endsWith("MainDeskViewPager")) return v;
            if(v instanceof ViewGroup){
                ViewGroup g=(ViewGroup)v;
                for(int i=0;i<g.getChildCount();i++){
                    View found=findTabsPager(g.getChildAt(i));
                    if(found!=null) return found;
                }
            }
            return null;
        }
        void sync(){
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
