package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/** The camera's battery as its own large badge, with a second green badge while it is charging. */
public final class BatteryBadge extends View {
    private static final int LOW = 15;
    private static final int GETTING_LOW = 30;
    private static final int GREEN = 0xFF4CD964;
    private static final int AMBER = 0xFFFFC233;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final RectF box = new RectF();
    private final Path bolt = new Path();
    private final float dp;
    private int percent = -1;
    private boolean charging;

    public BatteryBadge(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        setVisibility(GONE);
    }

    /** A negative percent means the camera has not said yet, and hides the badge. */
    void set(int percent, boolean charging) {
        if (percent == this.percent && charging == this.charging) {
            return;
        }
        this.percent = percent;
        this.charging = charging;
        setVisibility(percent < 0 ? GONE : VISIBLE);
        setContentDescription("Camera battery " + percent + " percent" + (charging ? ", charging" : ""));
        requestLayout();
        invalidate();
    }

    private float levelWidth() {
        paint.setTypeface(bold);
        paint.setTextSize(18 * dp);
        return 58 * dp + paint.measureText(percent + "%");
    }

    private float chargingWidth() {
        paint.setTypeface(bold);
        paint.setTextSize(14 * dp);
        return 40 * dp + paint.measureText("Charging");
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        float width = levelWidth() + (charging ? 6 * dp + chargingWidth() : 0);
        setMeasuredDimension((int) Math.ceil(width), Math.round(40 * dp));
    }

    @Override protected void onDraw(Canvas canvas) {
        float middle = getHeight() / 2f;
        float level = levelWidth();
        int colour = charging ? GREEN : percent <= LOW ? getContext().getColor(R.color.danger)
                : percent <= GETTING_LOW ? AMBER : getContext().getColor(R.color.text);

        pill(canvas, 0, level, getContext().getColor(R.color.surface));
        // The cell: an outline, the terminal on its end, and a fill as long as the charge left.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * dp);
        paint.setColor(colour);
        box.set(12 * dp, middle - 9 * dp, 44 * dp, middle + 9 * dp);
        canvas.drawRoundRect(box, 4 * dp, 4 * dp, paint);
        paint.setStyle(Paint.Style.FILL);
        box.set(45 * dp, middle - 4 * dp, 48 * dp, middle + 4 * dp);
        canvas.drawRoundRect(box, dp, dp, paint);
        float full = 26 * dp;
        box.set(15 * dp, middle - 6 * dp, 15 * dp + full * Math.max(0.06f, Math.min(100, percent) / 100f),
                middle + 6 * dp);
        canvas.drawRoundRect(box, 2 * dp, 2 * dp, paint);
        text(canvas, percent + "%", 53 * dp, middle, 18 * dp, colour);

        if (charging) {
            float left = level + 6 * dp;
            pill(canvas, left, left + chargingWidth(), GREEN);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF06210D);
            bolt.reset();
            bolt.moveTo(left + 21 * dp, middle - 10 * dp);
            bolt.lineTo(left + 12 * dp, middle + 2 * dp);
            bolt.lineTo(left + 18 * dp, middle + 2 * dp);
            bolt.lineTo(left + 15 * dp, middle + 10 * dp);
            bolt.lineTo(left + 25 * dp, middle - 3 * dp);
            bolt.lineTo(left + 19 * dp, middle - 3 * dp);
            bolt.close();
            canvas.drawPath(bolt, paint);
            text(canvas, "Charging", left + 29 * dp, middle, 14 * dp, 0xFF06210D);
        }
    }

    private void pill(Canvas canvas, float left, float right, int fill) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        box.set(left, 0, right, getHeight());
        canvas.drawRoundRect(box, getHeight() / 2f, getHeight() / 2f, paint);
    }

    private void text(Canvas canvas, String text, float x, float middle, float size, int colour) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        paint.setTypeface(bold);
        paint.setTextSize(size);
        canvas.drawText(text, x, middle - (paint.ascent() + paint.descent()) / 2, paint);
    }
}
