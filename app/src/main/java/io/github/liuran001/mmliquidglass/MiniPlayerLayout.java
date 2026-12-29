package io.github.liuran001.mmliquidglass;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import androidx.annotation.RequiresApi;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Supplier;
import me.kofua.qmhelper.R;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** 管理迷你播放器、封面与提示条的布局，跟随宿主切换播放器容器。 */
@RequiresApi(Build.VERSION_CODES.S)
final class MiniPlayerLayout {
    static int tipBottomMargin(int original, int playerHeight, int gap) {
        return playerHeight > 0 ? Math.max(original, playerHeight + gap) : original;
    }

    private final LiquidGlassHostLayout host;
    private final float density;
    private final Consumer<View> applyTravel;
    private final Supplier<View> morePage;

    MiniPlayerLayout(LiquidGlassHostLayout host, float density, Consumer<View> applyTravel, Supplier<View> morePage) {
        this.host = host;
        this.density = density;
        this.applyTravel = applyTravel;
        this.morePage = morePage;
    }

    FrameLayout container() { return activeContainer; }
    boolean isShown() { return miniPlate != null && miniPlate.isShown(); }
    void setTheme(boolean dark) { if (miniPlate != null) miniPlate.setTheme(dark); }
    LiquidGlassPanel webPlate() { return miniPlate; }
    void setWebBackdrop(boolean skip) { if (miniPlate != null) miniPlate.setWebBackdrop(skip); }

    private static final float MINI_CORNER_RADIUS_DP = 24f;
    private static final float MAX_COMPACT_HEIGHT_DP = 76f;
    private static final float EXPANDED_ARTWORK_HEIGHT_DP = 112f;
    private static final float ARTWORK_SCALE = 0.86f;

    private LiquidGlassPanel miniPlate;
    private MiniPlayerGlassTransition miniGlassTransition;
    private ViewGroup activeMini;
    private FrameLayout activeContainer;
    private int activeSide, activeBottom;
    private View paddedList;
    static void clearDockFill(View dock) {
        if (dock == null) return;
        Drawable background = dock.getBackground();
        if (background == null) return;
        // QQ Music uses both a solid ColorDrawable and a GradientDrawable on the
        // collection/more pages. Both are backing fills, not interactive content.
        boolean opaque = background.getOpacity() == PixelFormat.OPAQUE;
        boolean knownFill = background instanceof android.graphics.drawable.ColorDrawable
                || background instanceof android.graphics.drawable.GradientDrawable;
        if (opaque || knownFill) {
            dock.setBackground(null);
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("playerLayout",
                    "clearBackground=" + dock.getClass().getName() + ":" + background.getClass().getName());
        }
    }

    private static void clearDockAncestorFills(View dock, FrameLayout outerDock) {
        if (dock == null || outerDock == null) return;
        for (View current = dock; current != null && current != outerDock; ) {
            ViewParent parent = current.getParent();
            if (!(parent instanceof View)) break;
            View ancestor = (View) parent;
            if (!ancestor.isClickable() && ancestor.getWidth() >= dock.getWidth() * .85f) {
                clearDockFill(ancestor);
                if (ancestor.getForeground() != null) ancestor.setForeground(null);
            }
            current = ancestor;
        }
    }
    private int addedPadding;
    private final int[] listPos = new int[2], miniPos = new int[2];

    private View currentMoreList(View page) {
        // Reuse only the visible list still belonging to this page. Recycler roots can be replaced.
        for (View child = paddedList; child != null && child.getVisibility() == View.VISIBLE;
             child = child.getParent() instanceof View ? (View) child.getParent() : null) {
            if (child == page) return paddedList;
        }
        return moreList(page);
    }

    private static View moreList(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        for (Class<?> c=view.getClass(); c!=null; c=c.getSuperclass())
            if (c.getName().endsWith(".RecyclerView") || c == android.widget.ListView.class
                    || c == android.widget.ScrollView.class) return view;
        if (view instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)view;
            for (int i=0;i<g.getChildCount();i++) { View child=moreList(g.getChildAt(i)); if(child!=null)return child; }
        }
        return null;
    }

    private static boolean containsMiniPlayer(ViewGroup dock) {
        for (int i = 0; i < dock.getChildCount(); i++) {
            View child = dock.getChildAt(i);
            if (child instanceof ViewGroup && child.getClass().getName().endsWith(".MinibarRootLayout")) return true;
        }
        return false;
    }
    // 只有收起态能压缩到设置页的小条高度，展开态保留宿主的整张卡片。
    static int settingsHeightCap(int height, int bottom, int pageHeight, float density) {
        if (height <= bottom || height - bottom > MAX_COMPACT_HEIGHT_DP * density) return 0;
        return Math.round(Math.max(44 * density, Math.min(54 * density, pageHeight * .08f)));
    }

    static int occupiedHeight(int height, int bottom, int cap) {
        return cap > 0 ? Math.min(height, cap + bottom) : height;
    }

    private void updateMoreClearance(View list, FrameLayout player, int height) {
        if (paddedList != list && paddedList != null) adjustListPadding(paddedList, -addedPadding);
        if (paddedList != list) { paddedList = list; addedPadding = 0; }
        if (list == null) return;
        list.getLocationOnScreen(listPos); player.getLocationOnScreen(miniPos);
        int overlap = Math.max(0, listPos[1]+list.getHeight() - (miniPos[1]+player.getHeight()-height) + Math.round(6*density));
        int base = Math.max(0,list.getPaddingBottom()-addedPadding);
        int extra = Math.max(0,Math.min(overlap,list.getHeight()/2)-base);
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("moreClearance",
                "overlap=" + overlap + " base=" + base + " extra=" + extra + " listHeight=" + list.getHeight());
        if (extra != addedPadding) { int delta=extra-addedPadding; addedPadding=extra; adjustListPadding(list,delta); }
    }
    private static void adjustListPadding(View list,int delta) {
        if(delta!=0) list.setPadding(list.getPaddingLeft(),list.getPaddingTop(),list.getPaddingRight(),Math.max(0,list.getPaddingBottom()+delta));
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

    // 宿主把两种顶栏提示的底边约束到播放器底边。保留原约束和点击区域。
    private final java.util.ArrayList<View> playerTips = new java.util.ArrayList<>(2);

    private void spacePlayerTip(View tip, int playerHeight) {
        if (!(tip.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) {
            ModuleDiagnostics.changed("playerTip", "UNSUPPORTED_PARAMS");
            return;
        }
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) tip.getLayoutParams();
        int[] margins = (int[]) tip.getTag(R.id.qm_glass_tip_margins);
        // 记录宿主原值和上次写入值，宿主重新布局或收起展开卡片时可恢复。
        if (margins == null || lp.bottomMargin != margins[1]) {
            margins = new int[]{lp.bottomMargin, lp.bottomMargin};
            tip.setTag(R.id.qm_glass_tip_margins, margins);
        }
        int target = tipBottomMargin(margins[0], playerHeight, Math.round(4 * density));
        if (ModuleDiagnostics.isRecording()) {
            tip.getLocationInWindow(listPos);
            int tipBottom = listPos[1] + tip.getHeight();
            String type = tip.getClass().getSimpleName();
            ModuleDiagnostics.changed("playerTip:" + type,
                    "top=" + listPos[1] + " bottom=" + tipBottom + " margin=" + margins[0] + "/"
                    + lp.bottomMargin + " target=" + target + " pending=" + (lp.bottomMargin != target)
                    + " playerTop=" + miniPos[1] + " overlap=" +
                    (playerHeight > 0 && tip.getHeight() > 0 ? Math.max(0, tipBottom - miniPos[1]) : -1));
        }
        if (lp.bottomMargin == target) return;
        margins[1] = lp.bottomMargin = target;
        tip.setLayoutParams(lp);
        if (ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.changed("playerTip", tip.getClass().getName() + " height=" + playerHeight
                    + " margin=" + margins[0] + "->" + target);
        }
    }

    void update(ViewGroup dock, ViewGroup page, FrameLayout outerDock) {
        boolean nativeDock = dock.getClass().getName().endsWith(".ClipBottomConstraintLayout");
        if (!nativeDock && !containsMiniPlayer(dock)) {
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("playerLayout", "NO_DOCK " + dock.getClass().getName());
            return;
        }
        FrameLayout container = activeContainer;
        ViewGroup mini = activeMini;
        if (container == null || container.getParent() != dock || mini == null || mini.getParent() != container) {
            activeMini = mini = null;
            activeContainer = container = null;
        }
        playerTips.clear();
        View decoration=null;
        for(int i=0;i<dock.getChildCount();i++){
            View child=dock.getChildAt(i);
            if(!(child instanceof ViewGroup))continue;
            ViewGroup group=(ViewGroup)child; View first=group.getChildAt(0);
            if (child.getVisibility() == View.VISIBLE) {
                String type = child.getClass().getName();
                if (type.endsWith(".MinibarTopTipView") || type.endsWith(".MinibarTopVipCommTipView"))
                    playerTips.add(child);
            }
            if(group instanceof FrameLayout){
                if (mini != null) continue;
                for(int j=0;j<group.getChildCount();j++){
                    View v=group.getChildAt(j);
                    if(v instanceof ViewGroup && v.getClass().getName().endsWith(".MinibarRootLayout")){container=(FrameLayout)group; mini=(ViewGroup)v; break;}
                }
            }else if(group.getClass().getName().endsWith(".RoundedConstraintLayout") && !group.isClickable() && group.getChildCount()==1 && first instanceof ViewGroup){
                ViewGroup inner=(ViewGroup)first;
                if(!inner.isClickable() && inner.getChildCount()==1 && inner.getChildAt(0) instanceof android.widget.ImageView && !inner.getChildAt(0).isClickable())decoration=group;
            }
        }
        int playerHeight = container != null && container.getVisibility() == View.VISIBLE ? container.getHeight() : 0;
        if (ModuleDiagnostics.isRecording()) {
            if (playerHeight > 0) container.getLocationInWindow(miniPos);
            else miniPos[1] = -1;
            String state = mini == null ? "NO_PLAYER" : container.getVisibility() != View.VISIBLE
                    ? "HIDDEN" : playerHeight == 0 ? "UNMEASURED" : "READY";
            ModuleDiagnostics.changed("playerLayout", state + " top=" + miniPos[1] + " height=" + playerHeight
                    + " dock=" + dock.getWidth() + "x" + dock.getHeight() + " tips=" + playerTips.size());
        }
        for (int i = 0; i < playerTips.size(); i++) spacePlayerTip(playerTips.get(i), playerHeight);
        playerTips.clear();
        if(mini==null)return;
        clearDockFill(outerDock);
        clearDockAncestorFills(dock, outerDock);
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
        applyTravel.accept(container);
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
            View more = morePage.get();
            int cap = more == null ? 0 : settingsHeightCap(playerHeight, bottom, page.getHeight(), density);
            miniGlassTransition.bind(container, side, bottom, cap);
            View list = more == null ? null : currentMoreList(more);
            if (ModuleDiagnostics.isRecording()) {
                mini.getLocationInWindow(groupPos);
                ModuleDiagnostics.changed("playerBinding", "compactPage=" + (more != null)
                        + " list=" + (list != null) + " cap=" + cap + " controlsTop=" + groupPos[1]
                        + " controlsHeight=" + mini.getHeight() + " children=" + mini.getChildCount());
            }
            updateMoreClearance(playerHeight > 0 ? list : null, container, occupiedHeight(playerHeight, bottom, cap));
        } else if (miniPlate.getParent() != container) {
            ModuleDiagnostics.changed("playerBinding", "fallback=direct");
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
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.changed("playerCover",
                    "size=" + progressSize + " compactHeight=" + Math.round(compactHeight)
                    + " offset=" + Math.round((targetX - nativeX) * compactWeight) + ","
                    + Math.round((targetY - nativeY) * compactWeight) + " plateTop=" + platePos[1]);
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
}
