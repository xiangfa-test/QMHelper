package io.github.liuran001.mmliquidglass;

import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import me.kofua.qmhelper.utils.ModuleDiagnostics;

public final class TabBarBridge {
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
