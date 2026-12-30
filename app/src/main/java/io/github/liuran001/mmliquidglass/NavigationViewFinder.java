package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import java.lang.reflect.Method;

/** Pure view-tree queries used by the navigation binding. */
final class NavigationViewFinder {
    private NavigationViewFinder() {}

    static Window activityWindow(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return ((Activity) context).getWindow();
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return null;
    }

    static View findVisibleWebView(View view) {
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
    static boolean within(View child, View parent) {
            for (View v=child; v!=null; v=v.getParent() instanceof View ? (View)v.getParent() : null)
                if (v==parent) return true;
            return false;
    }
    static Method findStackTop(ViewGroup page) {
            if (!page.getClass().getName().endsWith(".StackLayout")) return null;
            try {
                Method method = page.getClass().getMethod("top");
                return View.class.isAssignableFrom(method.getReturnType()) ? method : null;
            } catch (NoSuchMethodException ignored) {
                return null;
        }
    }

    static View findDesktopPage(ViewGroup stack) {
            for (int i = 0; i < stack.getChildCount(); i++) {
                View page = stack.getChildAt(i);
                if (containsDesktopPager(page)) return page;
        }
            return null;
    }

    static boolean containsDesktopPager(View view) {
            if (view.getClass().getName().endsWith(".MainDeskViewPager")) return true;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (containsDesktopPager(group.getChildAt(i))) return true;
            }
        }
            return false;
    }

}
