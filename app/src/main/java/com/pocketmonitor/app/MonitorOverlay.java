package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Drawn over the live picture and takes no touches: thirds grid, horizon level and histogram. */
public final class MonitorOverlay extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float density;
    private boolean grid;
    private boolean level;
    private float roll = Float.NaN;
    private int[] bins;

    public MonitorOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
    }

    void show(boolean grid, boolean level) {
        this.grid = grid;
        this.level = level;
        invalidate();
    }

    /** Degrees the camera leans, from the gimbal's own report. */
    void setRoll(float degrees) {
        if (level && Math.abs(degrees - (Float.isNaN(roll) ? 1_000 : roll)) >= 0.2f) {
            invalidate();
        }
        roll = degrees;
    }

    /** Brightness bins, dark to bright, or null to hide the histogram. */
    void setHistogram(int[] bins) {
        this.bins = bins;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        paint.setStyle(Paint.Style.STROKE);
        if (grid) {
            paint.setStrokeWidth(density);
            paint.setColor(0x80FFFFFF);
            for (int i = 1; i < 3; i++) {
                canvas.drawLine(w * i / 3, 0, w * i / 3, h, paint);
                canvas.drawLine(0, h * i / 3, w, h * i / 3, paint);
            }
        }
        if (level && !Float.isNaN(roll)) {
            boolean flat = Math.abs(roll) < 0.8f;
            float half = 90 * density;
            canvas.save();
            canvas.rotate(-roll, w / 2, h / 2);
            paint.setStrokeWidth(2 * density);
            paint.setColor(flat ? 0xFF35E06A : 0xFFFFC83D);
            canvas.drawLine(w / 2 - half, h / 2, w / 2 - 16 * density, h / 2, paint);
            canvas.drawLine(w / 2 + 16 * density, h / 2, w / 2 + half, h / 2, paint);
            canvas.restore();
        }
        if (bins != null) {
            float width = 160 * density;
            float height = 70 * density;
            // The picture may overhang the screen: keep this inside what is visible.
            float left = w - Math.max(0, -getLeft()) - width - 160 * density;
            float top = Math.max(0, -getTop()) + 64 * density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            canvas.drawRect(left, top, left + width, top + height, paint);
            int most = 1;
            for (int count : bins) {
                most = Math.max(most, count);
            }
            shape.rewind();
            shape.moveTo(left, top + height);
            for (int i = 0; i < bins.length; i++) {
                // Square root, so small but important areas (highlights) still show.
                float tall = (float) Math.sqrt(bins[i] / (float) most) * (height - 4 * density);
                shape.lineTo(left + width * i / bins.length, top + height - tall);
                shape.lineTo(left + width * (i + 1) / bins.length, top + height - tall);
            }
            shape.lineTo(left + width, top + height);
            shape.close();
            paint.setColor(0xFFEEEEEE);
            canvas.drawPath(shape, paint);
        }
    }
}
