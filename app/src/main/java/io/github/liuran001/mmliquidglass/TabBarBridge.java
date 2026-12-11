package io.github.liuran001.mmliquidglass;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import me.kofua.qmhelper.R;

/** Reads the selected tab using native host state before trying view fallbacks. */
final class TabBarBridge {
    private TabBarBridge() {}

    static int tabCount(ViewGroup row) {
        int count = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i).getVisibility() == View.VISIBLE) count++;
        }
        return count;
    }

    static View tabAt(ViewGroup row, int slot) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && slot-- == 0) return child;
        }
        return null;
    }

    static int selectedIndex(ViewGroup row) {
        View active = reader(row).read(row);
        while (active != null && active.getParent() != row) {
            ViewParent parent = active.getParent();
            active = parent instanceof View ? (View) parent : null;
        }

        int selected = -1;
        int visibleIndex = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child == active) return visibleIndex;
            if (selected < 0 && child.isSelected()) selected = visibleIndex;
            visibleIndex++;
        }
        if (selected >= 0) return selected;

        visibleIndex = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            AccessibilityNodeInfo node = child.createAccessibilityNodeInfo();
            if (node != null) {
                boolean isSelected = node.isSelected();
                node.recycle();
                if (isSelected) return visibleIndex;
            }
            visibleIndex++;
        }
        return -1;
    }

    private interface SelectionReader {
        View read(ViewGroup row);
    }

    private static SelectionReader reader(ViewGroup row) {
        Object cached = row.getTag(R.id.qm_glass_tab_selection_reader);
        if (cached instanceof SelectionReader) return (SelectionReader) cached;
        SelectionReader resolved = findReader(row.getClass());
        row.setTag(R.id.qm_glass_tab_selection_reader, resolved);
        return resolved;
    }

    private static SelectionReader findReader(Class<?> type) {
        try {
            Method getter = type.getMethod("getSelectedItem");
            Class<?> model = getter.getReturnType();
            for (Field holder : model.getDeclaredFields()) {
                if (holder.getType().getDeclaringClass() != model || Modifier.isStatic(holder.getModifiers())) continue;
                for (Field root : holder.getType().getDeclaredFields()) {
                    if (root.getType() != View.class || Modifier.isStatic(root.getModifiers())) continue;
                    getter.setAccessible(true);
                    holder.setAccessible(true);
                    root.setAccessible(true);
                    return row -> {
                        try {
                            Object item = getter.invoke(row);
                            Object viewHolder = item == null ? null : holder.get(item);
                            return viewHolder == null ? null : (View) root.get(viewHolder);
                        } catch (ReflectiveOperationException ignored) {
                            return null;
                        }
                    };
                }
            }
        } catch (ReflectiveOperationException | SecurityException ignored) {
            // Host versions without the known selection model retain their view-level fallbacks.
        }
        return row -> null;
    }
}
