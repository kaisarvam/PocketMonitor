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
    private static final float[] PHONE_MODE_X = {345, 432, 524, 622, 730, 838, 942};
    /** On a phone the scene is the tablet's, shrunk and moved up; the side panel is moved across. */
    private static final float PICTURE = 1216 / 1440f;
    private static final float PICTURE_DOWN = -87;
    private static final float SHEET_X = -222;
    private static final float SHEET_Y = 0.93f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Controls.Action action;
    private double share;
    /** A phone places the controls differently, so it gets its own drawing of the screen. */
    private final boolean phone;
    /** The drawing's own size: a tablet's screen, or a phone's with controls of the same size. */
    private final int wide;
    private final int tall;

    public ControlView(Context context) {
        super(context);
        phone = context.getResources().getConfiguration().smallestScreenWidthDp < 600;
        wide = phone ? 1216 : 1440;
        tall = phone ? 585 : 900;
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
        int height = width * tall / wide;
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
            int room = MeasureSpec.getSize(heightSpec);
            if (height > room) {
                height = room;
                width = height * wide / tall;
            }
        }
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (action == null || getWidth() == 0) {
            return;
        }
        canvas.scale(getWidth() / (float) wide, getHeight() / (float) tall);
        boolean touched = share > 0.45;
        Controls.State s = touched ? action.after : action.before;
        picture(canvas, s);
        topBar(canvas);
        rail(canvas, s);
        floatButtons(canvas);
        zoomBar(canvas, s);
        modeBar(canvas, s);
        boolean held = action.gesture == Controls.Gesture.HOLD && touched;
        stick(canvas, held && action.x < 700 ? action.dx : 0, held && action.x < 700 ? action.dy : 0, false);
        stick(canvas, held && action.x > 700 ? action.dx : 0, held && action.x > 700 ? action.dy : 0, true);
        record(canvas, s);
        if (s.sheet) {
            sheet(canvas, s);
        }
        finger(canvas);
    }

    private final Figure figure = new Figure();

    private void picture(Canvas canvas, Controls.State s) {
        fill(0xFF31435E);
        canvas.drawRect(0, 0, wide, tall, paint);
        canvas.save();
        if (phone) {
            canvas.translate(0, PICTURE_DOWN);
            canvas.scale(PICTURE, PICTURE);
        }
        fill(0xFF3C4A34);
        canvas.drawRect(0, 560, 1440, 900, paint);
        float big = s.zoom == 1 ? 1f : s.zoom == 3 ? 1.35f : 1.6f;
        canvas.save();
        canvas.scale(big, big, 720, 480);
        figure.draw(canvas, 720, 652, 352, 0, 0, 0); // the same person as in the shot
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
        canvas.restore();
        if (s.recording) {
            float x = phone ? 578 : 682;
            float y = phone ? 110 : 150;
            fill(0xFFFF4B41);
            canvas.drawCircle(x, y, 11, paint);
            text(canvas, "REC", x + 50, y + 9, 26, 0xFFFFFFFF);
        }
    }

    private void topBar(Canvas canvas) {
        float y = phone ? 33 : 65;
        fill(CHIP);
        canvas.drawCircle(phone ? 41 : 44, y, 26, paint);
        icon(canvas, R.drawable.ic_close, phone ? 41 : 44, y, 26, 0xFFFFFFFF);
        chip(canvas, phone ? 273 : 364, y, 70, "PRO", false);
        chip(canvas, phone ? 372 : 475, y, 104, "Normal", false);
        chip(canvas, phone ? 505 : 606, y, 140, "1080p \u00b7 24 fps", false);
        chip(canvas, phone ? 716 : 825, y, 260, "ISO \u00b7 shutter \u00b7 battery", false);
        chip(canvas, phone ? 1145 : 1376, y, 100, "Gallery", false);
        fill(CHIP);
        canvas.drawCircle(phone ? 1040 : 1253, y, 26, paint);
        icon(canvas, R.drawable.ic_eye, phone ? 1040 : 1253, y, 28, 0xFFFFFFFF);
    }

    private void rail(Canvas canvas, Controls.State s) {
        fill(PANEL);
        if (phone) {
            canvas.drawRoundRect(9, 66, 91, 540, 28, 28, paint);
        } else {
            canvas.drawRoundRect(21, 106, 108, 582, 28, 28, paint);
        }
        String[] names = {"Exposure", "Tracking", "Glamour", "Gimbal", "Audio", "LUT", "Monitor"};
        int[] icons = {R.drawable.ic_tune, R.drawable.ic_focus, R.drawable.ic_glamour, R.drawable.ic_gimbal,
            R.drawable.ic_audio, R.drawable.ic_lut, R.drawable.ic_monitor};
        float[] ys = phone ? new float[] {97, 160, 222, 285, 348, 410, 473}
                : new float[] {140, 207, 274, 340, 407, 474, 541};
        float x = phone ? 50 : 64;
        for (int i = 0; i < names.length; i++) {
            int colour = i == 3 && s.sheet ? ACCENT : 0xFFFFFFFF;
            icon(canvas, icons[i], x, ys[i] - 6, 30, colour);
            text(canvas, names[i], x, ys[i] + 30, 19, colour);
        }
    }

    private void floatButtons(Canvas canvas) {
        if (phone) {
            // One column down the right edge, as on the phone's screen.
            chip(canvas, 1126, 238, 146, "Draw path", false);
            chip(canvas, 1126, 284, 146, "Special moves", false);
            chip(canvas, 1126, 331, 146, "Center front", false);
            chip(canvas, 1126, 378, 146, "Center back", false);
            return;
        }
        chip(canvas, 1036, 601, 146, "Draw path", false);
        chip(canvas, 1036, 661, 146, "Special moves", false);
        chip(canvas, 1193, 601, 136, "Center front", false);
        chip(canvas, 1342, 601, 136, "Center back", false);
    }

    private void zoomBar(Canvas canvas, Controls.State s) {
        fill(PANEL);
        float y = phone ? 460 : 773;
        canvas.drawRoundRect(phone ? 432 : 441, y - 27, phone ? 950 : 998, y + 28, 27, 27, paint);
        int[] at = phone ? new int[] {462, 515, 570} : new int[] {473, 531, 588};
        int[] factor = {1, 3, 6};
        for (int i = 0; i < 3; i++) {
            fill(s.zoom == factor[i] ? ACCENT : 0xFF2A2D33);
            canvas.drawCircle(at[i], y, 24, paint);
            text(canvas, factor[i] + "\u00d7", at[i], y + 8, 22, s.zoom == factor[i] ? 0xFF17130A : 0xFFFFFFFF);
        }
        stroke(0x66FFFFFF, 3);
        canvas.drawLine(phone ? 610 : 636, y, phone ? 855 : 896, y, paint);
        text(canvas, s.zoom + ".0\u00d7", phone ? 910 : 952, y + 8, 22, 0xFFFFFFFF);
    }

    private void modeBar(Canvas canvas, Controls.State s) {
        fill(PANEL);
        float y = phone ? 526 : 843;
        canvas.drawRoundRect(phone ? 302 : 300, y - 25, phone ? 990 : 1138, y + 26, 25, 25, paint);
        float[] at = phone ? PHONE_MODE_X : Controls.MODE_X;
        for (int i = 0; i < Controls.MODES.length; i++) {
            boolean on = Controls.MODES[i].equals(s.mode);
            if (on) {
                fill(ACCENT);
                float half = Controls.MODES[i].length() * 5f + 18;
                canvas.drawRoundRect(at[i] - half, y - 21, at[i] + half, y + 22, 21, 21, paint);
            }
            text(canvas, Controls.MODES[i], at[i], y + 8, phone ? 18 : 20, on ? 0xFF17130A : 0xFFFFFFFF);
        }
    }

    private void stick(Canvas canvas, float dx, float dy, boolean right) {
        float x = right ? (phone ? 1126 : 1306) : (phone ? 174 : 133);
        float y = phone ? 497 : 743;
        float r = phone ? 76 : 105;
        float mark = r - 20;
        fill(0xCC17181C);
        canvas.drawCircle(x, y, r, paint);
        if (right) {
            text(canvas, "\u25c0", x - mark, y + 8, 22, 0x99FFFFFF);
            text(canvas, "\u25b6", x + mark, y + 8, 22, 0x99FFFFFF);
            text(canvas, "\u25b2", x, y - mark + 7, 22, 0x99FFFFFF);
            text(canvas, "\u25bc", x, y + mark + 10, 22, 0x99FFFFFF);
        } else {
            text(canvas, "+", x, y - mark + 14, 34, 0x99FFFFFF);
            text(canvas, "\u2212", x, y + mark + 10, 34, 0x99FFFFFF);
        }
        fill(dx != 0 || dy != 0 ? ACCENT : 0xFFF2F2F2);
        canvas.drawCircle(x + dx * 0.55f, y + dy * 0.55f, r * 0.36f, paint);
    }

    private void record(Canvas canvas, Controls.State s) {
        boolean photo = s.mode.equals("Photo") || s.mode.equals("Live Photo");
        float x = phone ? 1134 : 1337;
        float y = phone ? 117 : 455;
        stroke(0xFFFFFFFF, 5);
        canvas.drawCircle(x, y, 50, paint);
        fill(photo ? 0xFFFFFFFF : 0xFFFF4B41);
        if (s.recording) {
            canvas.drawRoundRect(x - 22, y - 22, x + 22, y + 22, 8, 8, paint);
        } else {
            canvas.drawCircle(x, y, 41, paint);
        }
        if (photo) {
            icon(canvas, R.drawable.ic_photo, x, y, 46, 0xFF17181C);
        }
    }

    /** Where a touch written for the tablet's screen is on the screen being drawn. */
    private float[] place(float x, float y) {
        if (!phone) {
            return new float[] {x, y};
        }
        if (action.gesture == Controls.Gesture.DRAG_BOX || y == 300) {
            return new float[] {x * PICTURE, y * PICTURE + PICTURE_DOWN};
        }
        if (action.before.sheet && x >= 1004) {
            return new float[] {x + SHEET_X, y * SHEET_Y};
        }
        for (int i = 0; i < Controls.MODE_X.length; i++) {
            if (y == 843 && x == Controls.MODE_X[i]) {
                return new float[] {PHONE_MODE_X[i], 526};
            }
        }
        float[][] moved = {{64, 340, 50, 285}, {1342, 601, 1126, 378}, {1193, 601, 1126, 331}, {473, 773, 462, 460},
            {531, 773, 515, 460}, {588, 773, 570, 460}, {1306, 743, 1126, 497}, {133, 743, 174, 497},
            {1337, 455, 1134, 117}};
        for (float[] spot : moved) {
            if (spot[0] == x && spot[1] == y) {
                return new float[] {spot[2], spot[3]};
            }
        }
        return new float[] {x * wide / 1440f, y * tall / 900f};
    }

    private void sheet(Canvas canvas, Controls.State s) {
        fill(0xFF17181C);
        if (phone) {
            canvas.drawRoundRect(1004 + SHEET_X, 8, 1426 + SHEET_X, tall - 8, 28, 28, paint);
        } else {
            canvas.drawRoundRect(1004, 13, 1426, 866, 28, 28, paint);
        }
        textLeft(canvas, "Gimbal", at(1032), ay(65), 32, 0xFFFFFFFF);
        icon(canvas, R.drawable.ic_close, at(1374), ay(53), 28, 0xFFFFFFFF);
        textLeft(canvas, "Move", at(1030), ay(115), 20, 0xA3F5F5F7);
        chip(canvas, at(1073), ay(156), 90, "Recenter", false);
        chip(canvas, at(1228), ay(156), 196, "Turn to face / away", false);
        textLeft(canvas, "Joystick top speed", at(1030), ay(216), 20, 0xA3F5F5F7);
        chip(canvas, at(1091), ay(258), 120, "\u2212", false);
        text(canvas, s.top + "%", at(1214), ay(266), 24, 0xFFFFFFFF);
        chip(canvas, at(1337), ay(258), 120, "+", false);
        textLeft(canvas, "Follow mode", at(1030), ay(330), 20, 0xA3F5F5F7);
        chip(canvas, at(1064), ay(372), 74, "Follow", s.follow == 2);
        chip(canvas, at(1163), ay(372), 104, "Tilt locked", s.follow == 3);
        chip(canvas, at(1259), ay(372), 68, "FPV", s.follow == 4);
        chip(canvas, at(1090), ay(430), 126, "Direction lock", s.follow == 5);
        textLeft(canvas, "Speed", at(1030), ay(498), 20, 0xA3F5F5F7);
        chip(canvas, at(1091), ay(542), 120, "Fast", s.speed == 6);
        chip(canvas, at(1214), ay(542), 120, "Default", s.speed == 7);
        chip(canvas, at(1337), ay(542), 120, "Slow", s.speed == 8);
    }

    private float at(float x) {
        return phone ? x + SHEET_X : x;
    }

    private float ay(float y) {
        return phone ? y * SHEET_Y : y;
    }

    private void finger(Canvas canvas) {
        if (action.gesture == Controls.Gesture.WAIT) {
            return;
        }
        // The finger glides in from below, touches, then holds or lets go.
        float in = (float) Math.min(1, share / 0.45);
        in = in * in * (3 - 2 * in);
        float[] spot = place(action.x, action.y);
        float x = spot[0];
        float y = spot[1];
        float drag = (float) Math.max(0, Math.min(1, (share - 0.2) / 0.5));
        if (action.gesture == Controls.Gesture.DRAG_BOX) {
            x += action.dx * drag * (phone ? PICTURE : 1);
            y += action.dy * drag * (phone ? PICTURE : 1);
        } else if (action.gesture == Controls.Gesture.HOLD && share > 0.45) {
            float push = (float) Math.min(1, (share - 0.45) / 0.15);
            x += action.dx * 0.7f * push;
            y += action.dy * 0.7f * push;
        }
        float fromX = wide / 2f;
        float fromY = tall * 0.69f;
        x = fromX + (x - fromX) * in;
        y = fromY + (y - fromY) * in;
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
