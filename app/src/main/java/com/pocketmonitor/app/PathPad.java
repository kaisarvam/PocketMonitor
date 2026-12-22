package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import java.util.List;

/**
 * A small see-through pad to draw a gimbal path on. The pad is a map of where the camera can look:
 * its middle is where the gimbal was when the pad opened. A white dot shows where the gimbal really is.
 */
public final class PathPad extends View {
    public interface Listener {
        /** Positions are 0..1 across the pad; y grows upward. */
        void onDown(float x, float y);

        void onMove(float x, float y);

        void onUp();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private Listener listener;
    private List<float[]> points;
    private float liveX = Float.NaN;
    private float liveY = Float.NaN;
    private float playX = Float.NaN;
    private float playY = Float.NaN;

    public PathPad(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void setPoints(List<float[]> points) {
        this.points = points;
        invalidate();
    }

    void setLive(float x, float y) {
        liveX = x;
        liveY = y;
        invalidate();
    }

    /** Where the path is asking the gimbal to be right now, while it plays. */
    void setTarget(float x, float y) {
        playX = x;
        playY = y;
        invalidate();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // Drawing near the screen edge must never count as the system Back swipe.
        setSystemGestureExclusionRects(java.util.Collections.singletonList(
                new android.graphics.Rect(0, 0, r - l, b - t)));
    }

    @Override protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x88000000);
        canvas.drawRoundRect(0, 0, w, h, 14 * d, 14 * d, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1 * d);
        paint.setColor(0x44FFFFFF);
        canvas.drawRoundRect(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d, 14 * d, 14 * d, paint);
        // The strip near each mechanical stop cannot be drawn on: the gimbal would press on its stop and stutter.
        float sx0 = PathFollower.safeX0() * w;
        float sx1 = PathFollower.safeX1() * w;
        float sy0 = (1 - PathFollower.safeY1()) * h;
        float sy1 = (1 - PathFollower.safeY0()) * h;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66FF5252);
        canvas.drawRect(0, 0, sx0, h, paint);
        canvas.drawRect(sx1, 0, w, h, paint);
        canvas.drawRect(sx0, 0, sx1, sy0, paint);
        canvas.drawRect(sx0, sy1, sx1, h, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x99FF8A80);
        paint.setStrokeWidth(1 * d);
        canvas.drawRect(sx0, sy0, sx1, sy1, paint);
        paint.setColor(0x33FFFFFF);
        canvas.drawLine(PathFollower.xOf(0) * w, 8 * d, PathFollower.xOf(0) * w, h - 16 * d, paint);
        canvas.drawLine(PathFollower.xOf(180) * w, 8 * d, PathFollower.xOf(180) * w, h - 16 * d, paint);
        canvas.drawLine(8 * d, PathFollower.yOf(0) * 0 + h * (1 - PathFollower.yOf(0)), w - 8 * d,
                h * (1 - PathFollower.yOf(0)), paint);
        // Where "front" (0 degrees) and "back" (180) sit across the gimbal's range.
        paint.setColor(0x44FFFFFF);
        paint.setTextSize(9 * d);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawText("Front", PathFollower.xOf(0) * w, h - 5 * d, paint);
        canvas.drawText("Back", PathFollower.xOf(180) * w, h - 5 * d, paint);
        paint.setStyle(Paint.Style.STROKE);
        if (points != null && !points.isEmpty()) {
            line.reset();
            for (int i = 0; i < points.size(); i++) {
                float[] p = points.get(i);
                float x = p[0] * w;
                float y = (1 - p[1]) * h;
                if (i == 0) {
                    line.moveTo(x, y);
                } else {
                    line.lineTo(x, y);
                }
            }
            paint.setColor(0xFFFFB300);
            paint.setStrokeWidth(3 * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(line, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF4CAF50);
            float[] first = points.get(0);
            canvas.drawCircle(first[0] * w, (1 - first[1]) * h, 5 * d, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        if (!Float.isNaN(playX)) {
            paint.setColor(0xFFFFB300);
            canvas.drawCircle(playX * w, (1 - playY) * h, 6 * d, paint);
        }
        if (!Float.isNaN(liveX)) {
            float x = Math.max(0, Math.min(1, liveX)) * w;
            float y = (1 - Math.max(0, Math.min(1, liveY))) * h;
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 7 * d, paint);
            paint.setColor(0xFF2196F3);
            canvas.drawCircle(x, y, 3.5f * d, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (listener == null) {
            return false;
        }
        float x = Math.max(0, Math.min(1, event.getX() / getWidth()));
        float y = Math.max(0, Math.min(1, 1 - event.getY() / getHeight()));
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                listener.onDown(x, y);
                return true;
            case MotionEvent.ACTION_MOVE:
                listener.onMove(x, y);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                listener.onUp();
                return true;
            default:
                return true;
        }
    }
}
