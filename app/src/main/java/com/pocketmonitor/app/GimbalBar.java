package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * A read-only gauge for one gimbal motor. The knob shows where the motor is inside its turning
 * range and glides toward each new reading. The bar goes green in the middle of the range,
 * yellow as it nears an end and red at the end, and the faint zones on the track show where
 * those are. It takes no touch, so the joystick stays the only way to move the gimbal.
 */
public class GimbalBar extends View {
    private static final int GREEN = 0xFF4CAF50;
    private static final int YELLOW = 0xFFFFC107;
    private static final int RED = 0xFFFF4D4D;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float min = -180;
    private float max = 180;
    private float value = Float.NaN;    // what is drawn
    private float target = Float.NaN;   // what the camera last reported
    private float doubtful = Float.NaN; // a reading far from the knob, kept until a second one agrees
    private int kind;
    private String low = "";
    private String high = "";

    public GimbalBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(false);
        setFocusable(false);
    }

    /** {@code min} and {@code max} are the degrees at the two ends. */
    public void configure(float min, float max, int kind, String low, String high) {
        this.min = min;
        this.max = max;
        this.kind = kind;
        this.low = low;
        this.high = high;
        invalidate();
    }

    public void setValue(float degrees) {
        if (Float.isNaN(value)) {
            value = target = degrees;
            invalidate();
            return;
        }
        // One reading far from the knob is a glitch or a wrap-around; only follow it if the next one agrees.
        if (Math.abs(degrees - target) > 60 && !(Math.abs(degrees - doubtful) < 10)) {
            doubtful = degrees;
            return;
        }
        doubtful = Float.NaN;
        target = degrees;
        postInvalidateOnAnimation();
    }

    /** How far toward the nearest end the motor is: 0 in the middle of its range, 1 at an end. */
    private float strain(float degrees) {
        float mid = (min + max) / 2;
        return Math.min(1f, Math.abs(degrees - mid) / ((max - min) / 2));
    }

    private static int colourFor(float strain) {
        return strain < 0.70f ? GREEN : strain < 0.90f ? YELLOW : RED;
    }

    /** Arrow icons, drawn rather than spelled: sideways for pan, up and down for tilt, a turn for roll. */
    private void drawIcon(Canvas canvas, float x, float cy, float d) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0xFFFFFFFF);
        float w = 28 * d;
        float c = x + w / 2;
        float a = 4 * d;
        if (kind == 0) { // left-right arrow
            canvas.drawLine(x + 2 * d, cy, x + w - 2 * d, cy, paint);
            canvas.drawLine(x + 2 * d, cy, x + 2 * d + a, cy - a, paint);
            canvas.drawLine(x + 2 * d, cy, x + 2 * d + a, cy + a, paint);
            canvas.drawLine(x + w - 2 * d, cy, x + w - 2 * d - a, cy - a, paint);
            canvas.drawLine(x + w - 2 * d, cy, x + w - 2 * d - a, cy + a, paint);
        } else if (kind == 1) { // up-down arrow
            canvas.drawLine(c, cy - 9 * d, c, cy + 9 * d, paint);
            canvas.drawLine(c, cy - 9 * d, c - a, cy - 9 * d + a, paint);
            canvas.drawLine(c, cy - 9 * d, c + a, cy - 9 * d + a, paint);
            canvas.drawLine(c, cy + 9 * d, c - a, cy + 9 * d - a, paint);
            canvas.drawLine(c, cy + 9 * d, c + a, cy + 9 * d - a, paint);
        } else { // a turn around the lens
            box.set(c - 8 * d, cy - 8 * d, c + 8 * d, cy + 8 * d);
            canvas.drawArc(box, -60, 270, false, paint);
            float ex = c + 8 * d * (float) Math.cos(Math.toRadians(-60));
            float ey = cy + 8 * d * (float) Math.sin(Math.toRadians(-60));
            canvas.drawLine(ex, ey, ex + a, ey + 1 * d, paint);
            canvas.drawLine(ex, ey, ex - 1 * d, ey + a, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!Float.isNaN(value) && Math.abs(target - value) > 0.2f) {
            value += (target - value) * 0.22f; // glide, never jump
            postInvalidateOnAnimation();
        } else if (!Float.isNaN(target)) {
            value = target;
        }
        float d = getResources().getDisplayMetrics().density;
        float h = getHeight();
        float thickness = 9 * d;
        float knob = 8 * d;
        float side = 52 * d;
        float start = side + knob;
        float end = getWidth() - 10 * d - knob;
        float cy = h / 2;
        box.set(start, cy - thickness / 2, end, cy + thickness / 2);
        float r = thickness / 2;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xAA000000);
        canvas.drawRoundRect(start - 3 * d, cy - thickness / 2 - 3 * d, end + 3 * d,
                cy + thickness / 2 + 3 * d, r + 3 * d, r + 3 * d, paint);
        // Danger zones: faint yellow, then red, toward each end of the track.
        float span = end - start;
        paint.setColor(0x55FFC107);
        canvas.drawRect(start, cy - thickness / 2, start + span * 0.15f, cy + thickness / 2, paint);
        canvas.drawRect(end - span * 0.15f, cy - thickness / 2, end, cy + thickness / 2, paint);
        paint.setColor(0x77FF4D4D);
        canvas.drawRect(start, cy - thickness / 2, start + span * 0.05f, cy + thickness / 2, paint);
        canvas.drawRect(end - span * 0.05f, cy - thickness / 2, end, cy + thickness / 2, paint);
        // Rest position tick
        float zero = (0 - min) / (max - min);
        paint.setColor(0xCCFFFFFF);
        canvas.drawRect(start + zero * span - d / 2, cy - 8 * d, start + zero * span + d / 2, cy + 8 * d, paint);

        paint.setTextSize(12 * d);
        paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(0xFFFFFFFF);
        paint.setShadowLayer(3 * d, 0, 0, 0xFF000000);
        paint.clearShadowLayer();
        drawIcon(canvas, 6 * d, cy, d);
        // What each end of the bar means, turning red when the motor is near it
        paint.setTextSize(9 * d);
        paint.setFakeBoldText(true);
        float shown = Float.isNaN(value) ? 0 : strain(value);
        boolean upper = !Float.isNaN(value) && value > (min + max) / 2;
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(shown >= 0.9f && !upper ? RED : 0xCCFFFFFF);
        canvas.drawText(low, start, cy - thickness / 2 - 5 * d, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setColor(shown >= 0.9f && upper ? RED : 0xCCFFFFFF);
        canvas.drawText(high, end, cy - thickness / 2 - 5 * d, paint);
        paint.setTextSize(12 * d);
        paint.setColor(0xFFFFFFFF);
        paint.setShadowLayer(3 * d, 0, 0, 0xFF000000);
        if (!Float.isNaN(value)) {
            float t = (Math.max(min, Math.min(max, value)) - min) / (max - min);
            float pos = start + t * span;
            int colour = colourFor(strain(value));
            paint.clearShadowLayer();
            // Colour fill from the rest position to the knob
            paint.setColor(colour);
            canvas.drawRoundRect(Math.min(pos, start + zero * span), cy - thickness / 2,
                    Math.max(pos, start + zero * span), cy + thickness / 2, r, r, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(pos, cy, knob, paint);
            paint.setColor(colour);
            canvas.drawCircle(pos, cy, knob * 0.5f, paint);
        }
    }
}
