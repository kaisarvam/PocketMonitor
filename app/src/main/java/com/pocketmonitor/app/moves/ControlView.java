package com.pocketmonitor.app.moves;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.pocketmonitor.app.R;

/** A drawing of the app's shooting screen with a finger showing which control to touch. */
public final class ControlView extends View {
    private static final int ACCENT = 0xFFFFC233;
    private static final int PANEL = 0xE617181C;
    private static final int CHIP = 0xE61E2025;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Controls.Action action;
    private double share;

    public ControlView(Context context) {
        super(context);
        setClipToOutline(true);
        setBackgroundColor(0xFF101218);
        setContentDescription("Which buttons to press");
    }

    /** @param at how far through the touch the animation is, 0 to 1 */
    void show(Controls.Action next, double at) {
        action = next;
        share = at;
        invalidate();
    }

    /** Keeps the shape of the real screen. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int height = width * 900 / 1440;
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
            int room = MeasureSpec.getSize(heightSpec);
            if (height > room) {
                height = room;
                width = height * 1440 / 900;
            }
        }
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (action == null || getWidth() == 0) {
            return;
        }
        canvas.scale(getWidth() / 1440f, getHeight() / 900f);
        boolean touched = share > 0.45;
        Controls.State s = touched ? action.after : action.before;
        picture(canvas, s);
        topBar(canvas);
        rail(canvas, s);
        floatButtons(canvas);
        zoomBar(canvas, s);
        modeBar(canvas, s);
        boolean held = action.gesture == Controls.Gesture.HOLD && touched;
        stick(canvas, 133, held && action.x < 700 ? action.dx : 0, held && action.x < 700 ? action.dy : 0, false);
        stick(canvas, 1306, held && action.x > 700 ? action.dx : 0, held && action.x > 700 ? action.dy : 0, true);
        record(canvas, s);
        if (s.sheet) {
            sheet(canvas, s);
        }
        finger(canvas);
    }

    private void picture(Canvas canvas, Controls.State s) {
        fill(0xFF31435E);
        canvas.drawRect(0, 0, 1440, 560, paint);
        fill(0xFF3C4A34);
        canvas.drawRect(0, 560, 1440, 900, paint);
        float big = s.zoom == 1 ? 1f : s.zoom == 3 ? 1.35f : 1.6f;
        canvas.save();
        canvas.scale(big, big, 720, 480);
        fill(0xFF5B78C4);
        canvas.drawRoundRect(690, 520, 750, 650, 20, 20, paint);
        fill(ACCENT);
        canvas.drawRoundRect(668, 390, 772, 540, 36, 36, paint);
        fill(0xFFF1C9A5);
        canvas.drawCircle(720, 345, 42, paint);
        canvas.restore();
        if (s.tracking || (action.gesture == Controls.Gesture.DRAG_BOX && share > 0.2)) {
            float grown = s.tracking ? 1f : (float) Math.min(1, (share - 0.2) / 0.5);
            stroke(0xFF35E06A, 6);
            canvas.drawRect(640, 300, 640 + 160 * grown, 300 + 360 * grown, paint);
            if (s.tracking) {
                fill(0xFF35E06A);
                canvas.drawCircle(800, 300, 22, paint);
                text(canvas, "\u00d7", 800, 311, 32, 0xFF000000);
            }
        }
        if (s.recording) {
            fill(0xFFFF4B41);
            canvas.drawCircle(682, 150, 11, paint);
            text(canvas, "REC", 732, 159, 26, 0xFFFFFFFF);
        }
    }

    private void topBar(Canvas canvas) {
        fill(CHIP);
        canvas.drawCircle(44, 65, 26, paint);
        icon(canvas, R.drawable.ic_close, 44, 65, 26, 0xFFFFFFFF);
        chip(canvas, 364, 65, 70, "PRO", false);
        chip(canvas, 475, 65, 104, "Normal", false);
        chip(canvas, 606, 65, 140, "1080p \u00b7 24 fps", false);
        chip(canvas, 825, 65, 260, "ISO \u00b7 shutter \u00b7 battery", false);
        chip(canvas, 1376, 65, 100, "Gallery", false);
        fill(CHIP);
        canvas.drawCircle(1253, 65, 26, paint);
        icon(canvas, R.drawable.ic_eye, 1253, 65, 28, 0xFFFFFFFF);
    }

    private void rail(Canvas canvas, Controls.State s) {
        fill(PANEL);
        canvas.drawRoundRect(21, 106, 108, 582, 28, 28, paint);
        String[] names = {"Exposure", "Tracking", "Glamour", "Gimbal", "Audio", "LUT", "Monitor"};
        int[] icons = {R.drawable.ic_tune, R.drawable.ic_focus, R.drawable.ic_glamour, R.drawable.ic_gimbal,
            R.drawable.ic_audio, R.drawable.ic_lut, R.drawable.ic_monitor};
        float[] ys = {140, 207, 274, 340, 407, 474, 541};
        for (int i = 0; i < names.length; i++) {
            int colour = i == 3 && s.sheet ? ACCENT : 0xFFFFFFFF;
            icon(canvas, icons[i], 64, ys[i] - 6, 30, colour);
            text(canvas, names[i], 64, ys[i] + 30, 19, colour);
        }
    }

    private void floatButtons(Canvas canvas) {
        chip(canvas, 1036, 601, 146, "Draw path", false);
        chip(canvas, 1036, 661, 146, "Special moves", false);
        chip(canvas, 1193, 601, 136, "Center front", false);
        chip(canvas, 1342, 601, 136, "Center back", false);
    }

    private void zoomBar(Canvas canvas, Controls.State s) {
        fill(PANEL);
        canvas.drawRoundRect(441, 746, 998, 801, 27, 27, paint);
        int[] at = {473, 531, 588};
        int[] factor = {1, 3, 6};
        for (int i = 0; i < 3; i++) {
            fill(s.zoom == factor[i] ? ACCENT : 0xFF2A2D33);
            canvas.drawCircle(at[i], 773, 24, paint);
            text(canvas, factor[i] + "\u00d7", at[i], 781, 22, s.zoom == factor[i] ? 0xFF17130A : 0xFFFFFFFF);
        }
        stroke(0x66FFFFFF, 3);
        canvas.drawLine(636, 773, 896, 773, paint);
        text(canvas, s.zoom + ".0\u00d7", 952, 781, 22, 0xFFFFFFFF);
    }

    private void modeBar(Canvas canvas, Controls.State s) {
        fill(PANEL);
        canvas.drawRoundRect(300, 818, 1138, 869, 25, 25, paint);
        for (int i = 0; i < Controls.MODES.length; i++) {
            boolean on = Controls.MODES[i].equals(s.mode);
            if (on) {
                fill(ACCENT);
                float half = Controls.MODES[i].length() * 6f + 18;
                canvas.drawRoundRect(Controls.MODE_X[i] - half, 822, Controls.MODE_X[i] + half, 865, 21, 21, paint);
            }
            text(canvas, Controls.MODES[i], Controls.MODE_X[i], 851, 20, on ? 0xFF17130A : 0xFFFFFFFF);
        }
    }

    private void stick(Canvas canvas, float x, float dx, float dy, boolean right) {
        fill(0xCC17181C);
        canvas.drawCircle(x, 743, 105, paint);
        if (right) {
            text(canvas, "\u25c0", x - 85, 751, 22, 0x99FFFFFF);
            text(canvas, "\u25b6", x + 85, 751, 22, 0x99FFFFFF);
            text(canvas, "\u25b2", x, 665, 22, 0x99FFFFFF);
            text(canvas, "\u25bc", x, 838, 22, 0x99FFFFFF);
        } else {
            text(canvas, "+", x, 672, 34, 0x99FFFFFF);
            text(canvas, "\u2212", x, 838, 34, 0x99FFFFFF);
        }
        fill(dx != 0 || dy != 0 ? ACCENT : 0xFFF2F2F2);
        canvas.drawCircle(x + dx * 0.7f, 743 + dy * 0.7f, 38, paint);
    }

    private void record(Canvas canvas, Controls.State s) {
        boolean photo = s.mode.equals("Photo") || s.mode.equals("Live Photo");
        stroke(0xFFFFFFFF, 5);
        canvas.drawCircle(1337, 455, 50, paint);
        fill(photo ? 0xFFFFFFFF : 0xFFFF4B41);
        if (s.recording) {
            canvas.drawRoundRect(1315, 433, 1359, 477, 8, 8, paint);
        } else {
            canvas.drawCircle(1337, 455, 41, paint);
        }
    }

    private void sheet(Canvas canvas, Controls.State s) {
        fill(0xFF17181C);
        canvas.drawRoundRect(1004, 13, 1426, 866, 28, 28, paint);
        textLeft(canvas, "Gimbal", 1032, 65, 32, 0xFFFFFFFF);
        icon(canvas, R.drawable.ic_close, 1374, 53, 28, 0xFFFFFFFF);
        textLeft(canvas, "Move", 1030, 115, 20, 0xA3F5F5F7);
        chip(canvas, 1073, 156, 90, "Recenter", false);
        chip(canvas, 1228, 156, 196, "Turn to face / away", false);
        textLeft(canvas, "Follow mode", 1030, 216, 20, 0xA3F5F5F7);
        chip(canvas, 1064, 258, 74, "Follow", s.follow == 2);
        chip(canvas, 1163, 258, 104, "Tilt locked", s.follow == 3);
        chip(canvas, 1259, 258, 68, "FPV", s.follow == 4);
        chip(canvas, 1090, 318, 126, "Direction lock", s.follow == 5);
        textLeft(canvas, "Speed", 1030, 378, 20, 0xA3F5F5F7);
        chip(canvas, 1091, 422, 120, "Fast", s.speed == 6);
        chip(canvas, 1214, 422, 120, "Default", s.speed == 7);
        chip(canvas, 1337, 422, 120, "Slow", s.speed == 8);
    }

    private void finger(Canvas canvas) {
        if (action.gesture == Controls.Gesture.WAIT) {
            return;
        }
        // The finger glides in from below, touches, then holds or lets go.
        float in = (float) Math.min(1, share / 0.45);
        in = in * in * (3 - 2 * in);
        float x = action.x;
        float y = action.y;
        float drag = (float) Math.max(0, Math.min(1, (share - 0.2) / 0.5));
        if (action.gesture == Controls.Gesture.DRAG_BOX) {
            x += action.dx * drag;
            y += action.dy * drag;
        } else if (action.gesture == Controls.Gesture.HOLD && share > 0.45) {
            float push = (float) Math.min(1, (share - 0.45) / 0.15);
            x += action.dx * 0.7f * push;
            y += action.dy * 0.7f * push;
        }
        x = 720 + (x - 720) * in;
        y = 620 + (y - 620) * in;
        if (share > 0.45) {
            float ripple = (float) ((share - 0.45) * 3 % 1);
            stroke((int) (255 * (1 - ripple)) << 24 | 0xFFC233, 7);
            canvas.drawCircle(x, y, 40 + 50 * ripple, paint);
        }
        fill(0x66FFFFFF);
        canvas.drawCircle(x, y, 34, paint);
        stroke(ACCENT, 6);
        canvas.drawCircle(x, y, 34, paint);
    }

    private void chip(Canvas canvas, float x, float y, float width, String words, boolean on) {
        fill(on ? ACCENT : CHIP);
        rect.set(x - width / 2, y - 23, x + width / 2, y + 23);
        canvas.drawRoundRect(rect, 23, 23, paint);
        text(canvas, words, x, y + 7, 19, on ? 0xFF17130A : 0xFFFFFFFF);
    }

    private void icon(Canvas canvas, int id, float x, float y, int size, int colour) {
        Drawable symbol = getContext().getDrawable(id).mutate();
        symbol.setTint(colour);
        symbol.setBounds((int) x - size / 2, (int) y - size / 2, (int) x + size / 2, (int) y + size / 2);
        symbol.draw(canvas);
    }

    private void fill(int colour) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
    }

    private void stroke(int colour, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(colour);
    }

    private void text(Canvas canvas, String words, float x, float y, float size, int colour) {
        fill(colour);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(words, x, y, paint);
    }

    private void textLeft(Canvas canvas, String words, float x, float y, float size, int colour) {
        fill(colour);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(words, x, y, paint);
    }
}
