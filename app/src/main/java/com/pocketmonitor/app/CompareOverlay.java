package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * The divider for before/after viewing. Drag it to move the split, or (in overlay mode) to change how much of
 * the original shows through. Draws only the line, the handle and the labels; the picture does the rest.
 */
public class CompareOverlay extends View {
    public interface Changed {
        void onChange(int mode, float fraction);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mode;
    private float fraction = 0.5f;
    private Changed changed;

    public CompareOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setTextSize(32f);
        paint.setShadowLayer(6f, 0, 0, 0xFF000000);
    }

    void setChanged(Changed changed) {
        this.changed = changed;
    }

    int mode() {
        return mode;
    }

    float fraction() {
        return fraction;
    }

    /** 0 off, 1 original on the left, 2 original on the right, 3 overlay. */
    void setMode(int mode, float fraction) {
        this.mode = mode;
        this.fraction = fraction;
        setVisibility(mode == 0 ? GONE : VISIBLE);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (mode == 0) {
            return;
        }
        float w = getWidth();
        float h = getHeight();
        paint.setColor(0xFFFFFFFF);
        float x = fraction * w;
        paint.setStrokeWidth(4f);
        canvas.drawLine(x, 0, x, h, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, h / 2f, 34f, paint);
        paint.setColor(0xFF222222);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("\u25C0\u25B6", x, h / 2f + 11f, paint);
        paint.setColor(0xFFFFFFFF);
        String left = mode == 1 ? "BEFORE" : "AFTER";
        String right = mode == 1 ? "AFTER" : "BEFORE";
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(left, Math.min(24f, Math.max(8f, x - 200f)), h - 150f, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(right, Math.max(w - 24f, x + 200f > w ? w - 24f : w - 24f), h - 150f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (mode == 0) {
            return false;
        }
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            fraction = Math.max(0.02f, Math.min(0.98f, e.getX() / getWidth()));
            invalidate();
            if (changed != null) {
                changed.onChange(mode, fraction);
            }
        }
        return true;
    }
}
