package io.github.liuran001.mmliquidglass;

import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import me.kofua.qmhelper.utils.ModuleDiagnostics;

/** Samples the measured bottom bar after the host and module have both laid it out. */
final class BottomNavigationInspector {
    private static final long SAMPLE_INTERVAL_MS = 250;
    private static final int MAX_TAB_CHILDREN = 12;
    private static final int MAX_NESTED_CHILDREN = 16;
    private long session;
    private long nextSample;
    private final int[] position = new int[2];
    private final Rect visible = new Rect();

    void sample(ViewGroup row, ViewGroup host, View dock, View outer, View slot, View selection,
                int selectedIndex, boolean dark, boolean hasLens) {
        long activeSession = ModuleDiagnostics.sessionId();
        if (activeSession == 0) return;
        long now = SystemClock.elapsedRealtime();
        if (session == activeSession && now < nextSample) return;
        session = activeSession;
        nextSample = now + SAMPLE_INTERVAL_MS;

        StringBuilder layout = new StringBuilder("theme=").append(dark ? "dark" : "light")
                .append(" lens=").append(hasLens)
                .append(" visibleTabs=").append(TabBarBridge.tabCount(row))
                .append(" selected=").append(selectedIndex);
        layout.append("\n  glass=").append(viewInfo(host));
        layout.append("\n  hostRow=").append(viewInfo(row));
        layout.append("\n  dock=").append(viewInfo(dock));
        layout.append("\n  slot=").append(viewInfo(slot));
        if (outer != null) layout.append("\n  outerDock=").append(viewInfo(outer));
        layout.append("\n  indicator=").append(viewInfo(selection));
        View tab = TabBarBridge.tabAt(row, selectedIndex);
        if (selectedIndex >= 0 && tab != null) {
            tab.getLocationInWindow(position);
            int tabX = position[0];
            selection.getLocationInWindow(position);
            float centerError = position[0] + selection.getWidth() * selection.getScaleX() / 2f
                    - tabX - tab.getWidth() / 2f;
            layout.append(" centerDeltaPx=").append(round(centerError));
        }
        ModuleDiagnostics.changed("layout", layout.toString());
        tabs(row, "tabs");
    }

    void tabs(ViewGroup row, String stage) {
        int visibleIndex = 0;
        for (int childIndex = 0; childIndex < row.getChildCount() && childIndex < MAX_TAB_CHILDREN; childIndex++) {
            View child = row.getChildAt(childIndex);
            String index = child.getVisibility() == View.VISIBLE ? Integer.toString(visibleIndex++) : "-";
            StringBuilder info = new StringBuilder("visibleIndex=").append(index).append(' ');
            appendTree(info, child, 0, new int[] {24});
            ModuleDiagnostics.changed(stage + "[" + childIndex + "]", info.toString());
        }
    }

    private void appendTree(StringBuilder out, View view, int depth, int[] remaining) {
        if (remaining[0]-- <= 0) return;
        out.append(viewInfo(view));
        if (view instanceof ImageView) {
            ImageView image = (ImageView) view;
            out.append(" scaleType=").append(image.getScaleType())
                    .append(" imageAlpha=").append(image.getImageAlpha())
                    .append(" tint=").append(color(image.getImageTintList(), view))
                    .append(" filtered=").append(image.getColorFilter() != null);
            Drawable drawable = image.getDrawable();
            if (drawable != null) {
                out.append(" drawable=").append(drawable.getClass().getSimpleName())
                        .append(" intrinsic=").append(drawable.getIntrinsicWidth()).append('x')
                        .append(drawable.getIntrinsicHeight())
                        .append(" bounds=").append(drawable.getBounds().toShortString())
                        .append(" matrix=").append(image.getImageMatrix().toShortString());
            }
        }
        if (view instanceof TextView) {
            TextView label = (TextView) view;
            out.append(" textPx=").append(round(label.getTextSize()))
                    .append(" baseline=").append(label.getBaseline())
                    .append(" color=0x").append(Integer.toHexString(label.getCurrentTextColor()));
            if (label.getTypeface() != null) out.append(" fontStyle=").append(label.getTypeface().getStyle());
        }
        if (depth >= 3 || !(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        int count = Math.min(group.getChildCount(), MAX_NESTED_CHILDREN);
        for (int i = 0; i < count && remaining[0] > 0; i++) {
            out.append("\n  ");
            for (int level = 0; level < depth; level++) out.append("  ");
            appendTree(out, group.getChildAt(i), depth + 1, remaining);
        }
    }

    private String viewInfo(View view) {
        view.getLocationInWindow(position);
        visible.setEmpty();
        boolean shown = view.getGlobalVisibleRect(visible);
        StringBuilder info = new StringBuilder(view.getClass().getSimpleName())
                .append(" id=0x").append(Integer.toHexString(view.getId()))
                .append(" visibility=").append(view.getVisibility())
                .append(" selected=").append(view.isSelected())
                .append(" alpha=").append(round(view.getAlpha()))
                .append(" frame=").append(view.getLeft()).append(',').append(view.getTop())
                .append(' ').append(view.getWidth()).append('x').append(view.getHeight())
                .append(" measured=").append(view.getMeasuredWidth()).append('x').append(view.getMeasuredHeight())
                .append(" dp=").append(round(view.getWidth() / view.getResources().getDisplayMetrics().density))
                .append('x').append(round(view.getHeight() / view.getResources().getDisplayMetrics().density))
                .append(" window=").append(position[0]).append(',').append(position[1])
                .append(" visibleRect=").append(shown ? visible.toShortString() : "none")
                .append(" translate=").append(round(view.getTranslationX())).append(',')
                .append(round(view.getTranslationY()))
                .append(" scale=").append(round(view.getScaleX())).append(',').append(round(view.getScaleY()))
                .append(" padding=").append(view.getPaddingLeft()).append(',').append(view.getPaddingTop())
                .append(',').append(view.getPaddingRight()).append(',').append(view.getPaddingBottom());
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) info.append(" requested=").append(params.width).append('x').append(params.height);
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margin = (ViewGroup.MarginLayoutParams) params;
            info.append(" margins=").append(margin.leftMargin).append(',').append(margin.topMargin)
                    .append(',').append(margin.rightMargin).append(',').append(margin.bottomMargin);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            info.append(" clip=").append(group.getClipChildren()).append('/').append(group.getClipToPadding());
        }
        return info.toString();
    }

    private static String color(ColorStateList tint, View view) {
        return tint == null ? "none"
                : "0x" + Integer.toHexString(tint.getColorForState(view.getDrawableState(), tint.getDefaultColor()));
    }

    private static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
