package com.pocketmonitor.app;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Puts its children side by side and starts a new line when the next one does not fit. */
final class WrapLayout extends ViewGroup {
    private final int gap;

    WrapLayout(Context context, int gap) {
        super(context);
        this.gap = gap;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        measureChildren(widthSpec, heightSpec);
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, place(width, false));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        place(right - left, true);
    }

    /** Walks the children line by line and returns the height they take; moves them only if asked to. */
    private int place(int width, boolean move) {
        int x = 0;
        int y = 0;
        int line = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int w = child.getMeasuredWidth();
            int h = child.getMeasuredHeight();
            if (x > 0 && x + w > width) {
                x = 0;
                y += line + gap;
                line = 0;
            }
            if (move) {
                child.layout(x, y, x + w, y + h);
            }
            x += w + gap;
            line = Math.max(line, h);
        }
        return y + line;
    }
}
