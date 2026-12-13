package io.github.liuran001.mmliquidglass;

import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.Objects;
import java.util.WeakHashMap;
import me.kofua.qmhelper.R;

final class GlassTextColor {
    private final WeakHashMap<TextView, Boolean> labels = new WeakHashMap<>();
    private Integer color;
    private ColorStateList tint;

    void update(Integer next) {
        if (Objects.equals(color, next)) return;
        for (TextView label : labels.keySet()) {
            Object tag = label.getTag(R.id.qm_glass_native_text_color);
            if (tag instanceof AppliedColor) {
                AppliedColor applied = (AppliedColor) tag;
                if (label.getTextColors() == applied.tint) label.setTextColor(applied.original);
                label.setTag(R.id.qm_glass_native_text_color, null);
            }
        }
        labels.clear();
        color = next;
        tint = next == null ? null : ColorStateList.valueOf(next);
    }

    void apply(TextView label) {
        if (tint == null || label == null || label.getTextColors() == tint) return;
        label.setTag(R.id.qm_glass_native_text_color, new AppliedColor(label.getTextColors(), tint));
        labels.put(label, true);
        label.setTextColor(tint);
    }

    void applyToTitle(View view) {
        if (tint == null || view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) {
            apply((TextView) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) applyToTitle(group.getChildAt(i));
        }
    }

    static ColorStateList nativeColors(TextView label) {
        ColorStateList current = label.getTextColors();
        Object tag = label.getTag(R.id.qm_glass_native_text_color);
        if (tag instanceof AppliedColor && current == ((AppliedColor) tag).tint) {
            return ((AppliedColor) tag).original;
        }
        return current;
    }

    private static final class AppliedColor {
        final ColorStateList original;
        final ColorStateList tint;

        AppliedColor(ColorStateList original, ColorStateList tint) {
            this.original = original;
            this.tint = tint;
        }
    }
}
