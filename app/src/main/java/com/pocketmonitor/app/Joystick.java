package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** An on-screen stick. Reports while held, and reports the centre once it is let go. */
public final class Joystick extends View {
    public interface Listener {
        /** Both in -1..1; x is right, y is up. */
        void onStick(float x, float y);
    }

    private static final long REPEAT_MS = 50;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable repeat = this::report;
    private Listener listener;
    private float x;
    private float y;
    private boolean held;
    private boolean vertical;

    public Joystick(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Puts the knob where a demonstration would hold it; a finger on the stick wins. */
    public void show(float toX, float toY) {
        if (!held && (x != toX || y != toY)) {
            x = toX;
            y = toY;
            invalidate();
        }
    }

    /** Only up and down, marked + and −. */
    public void setVertical() {
        vertical = true;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float centre = getWidth() / 2f;
        float knob = centre * 0.35f;
        paint.setColor(getContext().getColor(R.color.surface)); // nearly solid, so it never gets lost
        canvas.drawCircle(centre, centre, centre, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(centre * 0.014f);
        paint.setColor(0x33FFFFFF);
        canvas.drawCircle(centre, centre, centre * 0.99f, paint);
        canvas.drawCircle(centre, centre, knob * 1.45f, paint); // where the stick rests
        paint.setStyle(Paint.Style.FILL);
        if (!vertical) {
            // Small arrows: the four ways it moves the camera.
            android.graphics.Path arrow = new android.graphics.Path();
            float tip = centre * 0.86f;
            float base = centre * 0.77f;
            float half = centre * 0.075f;
            arrow.moveTo(centre, centre - tip);
            arrow.lineTo(centre + half, centre - base);
            arrow.lineTo(centre - half, centre - base);
            arrow.close();
            paint.setColor(0x8CFFFFFF);
            for (int turn = 0; turn < 4; turn++) {
                canvas.save();
                canvas.rotate(turn * 90, centre, centre);
                canvas.drawPath(arrow, paint);
                canvas.restore();
            }
        }
        if (vertical) {
            paint.setColor(0xFFFFFFFF);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(centre * 0.28f);
            canvas.drawText("+", centre, centre * 0.32f, paint);
            canvas.drawText("−", centre, centre * 1.88f, paint);
        }
        paint.setColor(held ? getContext().getColor(R.color.accent) : 0xF2FFFFFF);
        canvas.drawCircle(centre + x * (centre - knob), centre - y * (centre - knob), knob, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                float radius = getWidth() / 2f;
                float dx = (event.getX() - radius) / radius;
                float dy = (radius - event.getY()) / radius;
                float length = (float) Math.hypot(dx, dy);
                if (length > 1) {
                    dx /= length;
                    dy /= length;
                }
                x = vertical ? 0 : dx;
                y = dy;
                if (!held) {
                    held = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    report();
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;
            default:
                return true;
        }
    }

    /** Losing the screen must never leave the gimbal moving. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) {
            release();
        }
    }

    @Override protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    private void release() {
        if (!held) {
            return;
        }
        held = false;
        x = 0;
        y = 0;
        handler.removeCallbacks(repeat);
        if (listener != null) {
            listener.onStick(0, 0);
        }
        invalidate();
    }

    private void report() {
        if (!held) {
            return;
        }
        if (listener != null) {
            listener.onStick(x, y);
        }
        handler.postDelayed(repeat, REPEAT_MS);
    }
}
