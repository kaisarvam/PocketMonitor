package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A small looping animation that shows what a camera setting does to the picture. */
final class Demo extends View {
    static boolean supports(String kind) {
        switch (kind) {
            case "ISO": case "Shutter": case "Exposure compensation": case "White balance":
            case "Exposure": case "Focus": case "Priority": case "Tracking": case "Glamour effects":
            case "Gimbal": case "Audio": case "Color": case "Format": case "Mode": case "Faces": case "Zoom": case "PRO": case "HDR":
                return true;
            default:
                return false;
        }
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final float d;
    private final long start = System.nanoTime();
    private String kind = "";
    private String label = "";
    private int index;
    private int count = 1;
    private int heightDp = 170;

    void compact(int dp) {
        heightDp = dp;
        requestLayout();
    }

    Demo(Context context) {
        super(context);
        d = context.getResources().getDisplayMetrics().density;
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    void show(String kind, String label, int index, int count) {
        this.kind = kind;
        this.label = label == null ? "" : label.split("\n")[0];
        this.index = index;
        this.count = Math.max(1, count);
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (heightDp * d));
    }

    // ---- helpers
    private float t() {
        return (System.nanoTime() - start) / 1e9f;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float wave(float t, float period) {
        return 0.5f + 0.5f * (float) Math.sin(2 * Math.PI * t / period);
    }

    private static float number(String s, float fallback) {
        Matcher m = Pattern.compile("(\\d+(\\.\\d+)?)").matcher(s);
        return m.find() ? Float.parseFloat(m.group(1)) : fallback;
    }

    private static int shade(int color, float k, float sat) {
        float r = (color >> 16 & 255) * k, g = (color >> 8 & 255) * k, b = (color & 255) * k;
        float grey = (r + g + b) / 3;
        r = grey + (r - grey) * sat;
        g = grey + (g - grey) * sat;
        b = grey + (b - grey) * sat;
        return 0xFF000000 | ((int) clamp(r, 0, 255) << 16) | ((int) clamp(g, 0, 255) << 8)
                | (int) clamp(b, 0, 255);
    }

    private void scene(Canvas c, RectF r, float bright, float sat, float grain, int tint) {
        int save = c.save();
        c.clipRect(r);
        p.setStyle(Paint.Style.FILL);
        p.setColor(shade(0x6FB3E8, bright, sat));
        c.drawRect(r, p);
        p.setColor(shade(0x4E8B3A, bright, sat));
        c.drawRect(r.left, r.top + r.height() * 0.68f, r.right, r.bottom, p);
        p.setColor(shade(0xFFD84A, bright, sat));
        c.drawCircle(r.left + r.width() * 0.8f, r.top + r.height() * 0.25f, r.height() * 0.11f, p);
        p.setColor(shade(0xC8553D, bright, sat));
        c.drawRect(r.left + r.width() * 0.2f, r.top + r.height() * 0.42f,
                r.left + r.width() * 0.5f, r.top + r.height() * 0.7f, p);
        Path roof = new Path();
        roof.moveTo(r.left + r.width() * 0.17f, r.top + r.height() * 0.43f);
        roof.lineTo(r.left + r.width() * 0.35f, r.top + r.height() * 0.24f);
        roof.lineTo(r.left + r.width() * 0.53f, r.top + r.height() * 0.43f);
        roof.close();
        p.setColor(shade(0x7A3B2E, bright, sat));
        c.drawPath(roof, p);
        if (tint != 0) {
            p.setColor(tint);
            c.drawRect(r, p);
        }
        if (grain > 0.02f) {
            int n = (int) (grain * 420);
            for (int i = 0; i < n; i++) {
                p.setColor(random.nextBoolean() ? 0x88FFFFFF : 0x88000000);
                float x = r.left + random.nextFloat() * r.width();
                float y = r.top + random.nextFloat() * r.height();
                c.drawRect(x, y, x + 1.6f * d, y + 1.6f * d, p);
            }
        }
        c.restoreToCount(save);
    }

    private void caption(Canvas c, String line) {
        text.setTextSize(13 * d);
        text.setAlpha(255);
        while (text.measureText(line) > getWidth() - 16 * d && text.getTextSize() > 9 * d) {
            text.setTextSize(text.getTextSize() - d);
        }
        float y = getHeight() - 8 * d;
        float half = text.measureText(line) / 2f + 8 * d;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC15151B);
        c.drawRoundRect(getWidth() / 2f - half, y - 15 * d, getWidth() / 2f + half, y + 6 * d,
                10 * d, 10 * d, p);
        c.drawText(line, getWidth() / 2f, y, text);
    }

    private void tag(Canvas c, String s, float x, float y, int color) {
        text.setTextSize(12 * d);
        float w = text.measureText(s) + 14 * d;
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(x - w / 2, y - 14 * d, x + w / 2, y + 6 * d, 10 * d, 10 * d, p);
        text.setColor(0xFF000000);
        c.drawText(s, x, y, text);
        text.setColor(0xFFFFFFFF);
    }

    private void person(Canvas c, float x, float base, float s, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(x, base - s * 0.82f, s * 0.17f, p);
        RectF body = new RectF(x - s * 0.22f, base - s * 0.62f, x + s * 0.22f, base);
        c.drawRoundRect(body, s * 0.18f, s * 0.18f, p);
    }

    private void box(Canvas c, float x, float y, float w, float h, int color, boolean close) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * d);
        p.setColor(color);
        c.drawRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, p);
        p.setStyle(Paint.Style.FILL);
        if (close) {
            p.setColor(color);
            c.drawCircle(x + w / 2, y - h / 2, 8 * d, p);
            p.setColor(0xFF000000);
            p.setStrokeWidth(2 * d);
            c.drawLine(x + w / 2 - 3 * d, y - h / 2 - 3 * d, x + w / 2 + 3 * d, y - h / 2 + 3 * d, p);
            c.drawLine(x + w / 2 - 3 * d, y - h / 2 + 3 * d, x + w / 2 + 3 * d, y - h / 2 - 3 * d, p);
        }
    }

    private float levelByIndex() {
        return count <= 1 ? 0.5f : index / (float) (count - 1);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), t = t();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x33000000);
        c.drawRoundRect(0, 0, w, h, 14 * d, 14 * d, p);
        RectF area = new RectF(10 * d, 10 * d, w - 10 * d, h - 30 * d);
        String lab = label.toLowerCase(Locale.ROOT);
        boolean auto = lab.contains("auto") || label.isEmpty();
        switch (kind) {
            case "ISO": {
                float lvl;
                if (!auto) {
                    float n = number(label, 400);
                    lvl = clamp((float) ((Math.log(n) - Math.log(100)) / (Math.log(6400) - Math.log(100))), 0, 1);
                } else {
                    lvl = wave(t, 5);
                }
                scene(c, area, 0.25f + 0.95f * lvl, 1f, lvl * lvl, 0);
                tag(c, auto ? "Auto ISO" : "ISO " + (int) number(label, 400), w / 2, area.top + 24 * d, 0xCCFFFFFF);
                caption(c, lvl < 0.35f ? "Low ISO: darker, but a clean picture"
                        : lvl < 0.7f ? "Medium ISO: balanced" : "High ISO: brighter, but grainy");
                break;
            }
            case "Shutter": {
                float speed;
                if (!auto) {
                    float n = number(label.contains("/") ? label.substring(label.indexOf('/') + 1) : label, 100);
                    speed = clamp((float) ((Math.log(n) - Math.log(30)) / (Math.log(8000) - Math.log(30))), 0, 1);
                } else {
                    speed = 0.5f;
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float x = area.left + 30 * d + (area.width() - 60 * d) * ((t % 2.2f) / 2.2f);
                float y = area.centerY();
                int trail = (int) ((1 - speed) * 16);
                for (int i = trail; i >= 0; i--) {
                    p.setColor(0xFFFFB300);
                    p.setAlpha(i == 0 ? 255 : (int) (110 * (1 - i / (float) (trail + 1))));
                    c.drawCircle(x - i * 5 * d, y, 14 * d, p);
                }
                p.setAlpha(255);
                tag(c, auto ? "Auto shutter" : label, w / 2, area.top + 22 * d, 0xCCFFFFFF);
                caption(c, speed > 0.6f ? "Fast shutter: freezes movement sharply"
                        : speed > 0.3f ? "Medium shutter" : "Slow shutter: moving things blur, more light");
                break;
            }
            case "Exposure compensation": {
                float v;
                String s = label.replace('−', '-');
                Matcher frac = Pattern.compile("([-+]?)(\\d+)/(\\d+)").matcher(s);
                Matcher dec = Pattern.compile("([-+]?\\d+(\\.\\d+)?)").matcher(s);
                if (frac.find()) {
                    v = Float.parseFloat(frac.group(2)) / Float.parseFloat(frac.group(3));
                    if (frac.group(1).equals("-")) {
                        v = -v;
                    }
                } else if (dec.find()) {
                    v = Float.parseFloat(dec.group(1));
                } else {
                    v = (levelByIndex() * 2 - 1) * 3;
                }
                float lvl = clamp(v / 3f, -1, 1);
                scene(c, area, 1f + 0.55f * lvl, 1f, 0, 0);
                tag(c, "EV " + String.format(Locale.US, "%+.1f", v), w / 2, area.top + 24 * d, 0xCCFFFFFF);
                caption(c, lvl > 0.15f ? "Plus: the picture gets brighter"
                        : lvl < -0.15f ? "Minus: the picture gets darker" : "Zero: normal brightness");
                break;
            }
            case "White balance": {
                float k = auto ? 3000 + 4000 * wave(t, 6) : number(label, 5500);
                if (k < 1500) {
                    k = 5500;
                }
                float f = clamp((k - 2500) / 6000f, 0, 1);
                int lamp = shade(0xFFA040, 1f, 1f);
                int lampC = 0xFF000000 | ((int) (255 - 120 * f) << 16) | ((int) (170 + 40 * f) << 8) | (int) (60 + 195 * f);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float cy = area.centerY();
                p.setColor(lampC);
                c.drawCircle(area.left + area.width() * 0.16f, cy - 4 * d, 16 * d, p);
                text.setTextSize(11 * d);
                c.drawText("Light", area.left + area.width() * 0.16f, cy + 30 * d, text);
                p.setColor(lampC);
                c.drawRoundRect(area.left + area.width() * 0.36f, cy - 24 * d, area.left + area.width() * 0.56f, cy + 20 * d, 6 * d, 6 * d, p);
                c.drawText("White paper", area.left + area.width() * 0.46f, cy + 38 * d, text);
                p.setColor(0xFFFFFFFF);
                c.drawRoundRect(area.left + area.width() * 0.68f, cy - 24 * d, area.left + area.width() * 0.88f, cy + 20 * d, 6 * d, 6 * d, p);
                c.drawText("After fix", area.left + area.width() * 0.78f, cy + 38 * d, text);
                text.setTextSize(20 * d);
                c.drawText("→", area.left + area.width() * 0.62f, cy, text);
                tag(c, auto ? "Auto" : (int) k + " K", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                caption(c, "Match this to your light so whites look white");
                break;
            }
            case "Exposure": {
                boolean manual = lab.contains("manual");
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                for (int i = 0; i < 2; i++) {
                    float cx = area.left + area.width() * (i == 0 ? 0.3f : 0.7f);
                    float cy = area.centerY() + 8 * d;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * d);
                    p.setColor(0xFF7B8794);
                    c.drawCircle(cx, cy, 30 * d, p);
                    float a = manual ? (i == 0 ? -0.6f : 0.5f) : (float) Math.sin(t * (i == 0 ? 1.7 : 1.1)) * 1.0f;
                    p.setColor(manual ? 0xFFFFB300 : 0xFF35E06A);
                    c.drawLine(cx, cy, cx + (float) Math.sin(a) * 26 * d, cy - (float) Math.cos(a) * 26 * d, p);
                    text.setTextSize(11 * d);
                    c.drawText(i == 0 ? "ISO" : "SHUTTER", cx, cy + 46 * d, text);
                }
                tag(c, manual ? "Manual: you turn the dials" : "Auto: the dials move by themselves",
                        w / 2, area.top + 22 * d, manual ? 0xFFFFB300 : 0xFF35E06A);
                caption(c, manual ? "You choose ISO and shutter yourself" : "The camera picks for every scene");
                break;
            }
            case "Focus": {
                boolean cont = lab.contains("continuous");
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float travel = area.width() * 0.6f;
                float ph = wave(t, 4);
                float x = area.left + area.width() * 0.2f + travel * ph;
                float base = area.bottom - 6 * d;
                float lock = area.left + area.width() * 0.2f;
                float off = cont ? 0 : Math.abs(x - lock) / travel;
                if (off > 0.2f) {
                    p.setColor(0x33FFFFFF);
                    c.drawCircle(x, base - 40 * d, 30 * d * off + 18 * d, p);
                }
                person(c, x, base, 80 * d, off > 0.2f ? 0xFF9AA5B1 : 0xFFFFFFFF);
                box(c, cont ? x : lock, base - 40 * d, 52 * d, 80 * d, off > 0.2f ? 0xFFFF5C5C : 0xFF35E06A, false);
                tag(c, cont ? "Follows the subject" : (off > 0.2f ? "Moved: blurry" : "Locked here"),
                        w / 2, area.top + 22 * d, 0xCCFFFFFF);
                caption(c, cont ? "Continuous: focus keeps up as people move"
                        : "Single: focus stays where you tapped");
                break;
            }
            case "Tracking": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float x = area.left + area.width() * (0.2f + 0.6f * wave(t, 5));
                person(c, x, area.bottom - 6 * d, 84 * d, 0xFFFFFFFF);
                box(c, x, area.bottom - 44 * d, 56 * d, 88 * d, 0xFF35E06A, true);
                tag(c, "Tracking", w / 2, area.top + 22 * d, 0xFF35E06A);
                caption(c, "Tap a face or draw a box: the camera follows it. ✕ stops");
                break;
            }
            case "Priority": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float base = area.bottom - 6 * d;
                float L = area.left, W = area.width();
                float ph = wave(t, 5);
                String cap;
                if (index == 1) {
                    float grow = clamp((t % 4f) / 2f - 0.2f, 0, 1);
                    person(c, L + W * 0.3f, base, 80 * d, 0xFFFFFFFF);
                    float bx = L + W * 0.65f, bs = (26 + 40 * grow) * d;
                    p.setColor(0xFFFFB300);
                    c.drawRoundRect(bx - bs * 0.3f, base - bs * 1.3f, bx + bs * 0.3f, base - 4 * d, 6 * d, 6 * d, p);
                    if (grow > 0.5f) {
                        box(c, bx, base - bs * 0.65f, bs * 0.8f, bs * 1.5f, 0xFF35E06A, false);
                    } else {
                        box(c, L + W * 0.3f, base - 40 * d, 52 * d, 80 * d, 0xFF35E06A, false);
                    }
                    cap = "Product showcase: jumps to what you hold up";
                } else if (index == 2 || index == 3) {
                    float ax = L + W * (0.25f + 0.1f * ph);
                    float bx = L + W * (0.2f + 0.6f * wave(t, 3.5f));
                    person(c, ax, base, 80 * d, 0xFFFFFFFF);
                    person(c, bx, base, 70 * d, 0xFF9AA5B1);
                    box(c, ax, base - 40 * d, 52 * d, 80 * d, 0xFF35E06A, false);
                    if (index == 3) {
                        p.setColor(0xFFFFB300);
                        c.drawCircle(ax, base - 92 * d, 8 * d, p);
                        tag(c, "★ registered", ax, base - 100 * d, 0xFFFFB300);
                    }
                    cap = index == 2 ? "Subject lock: stays with your choice when others pass"
                            : "Registered priority: favours people you saved";
                } else {
                    person(c, L + W * 0.35f, base, 90 * d, 0xFFFFFFFF);
                    person(c, L + W * 0.7f, base, 60 * d, 0xFF9AA5B1);
                    box(c, L + W * 0.35f, base - 45 * d, 58 * d, 90 * d, 0xFF35E06A, false);
                    cap = "Default: picks the main person for you";
                }
                caption(c, cap);
                break;
            }
            case "Glamour effects": {
                boolean on = lab.contains("on") || label.isEmpty();
                float k = on ? clamp(wave(t, 4) * 1.6f - 0.3f, 0, 1) : 0;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float cx = area.centerX(), cy = area.centerY() + 10 * d, r = area.height() * 0.33f;
                p.setColor(shade(0xE8B79A, 1f + 0.12f * k, 1f));
                c.drawCircle(cx, cy, r, p);
                p.setColor(0xFF3A2A25);
                c.drawCircle(cx - r * 0.35f, cy - r * 0.15f, r * 0.08f, p);
                c.drawCircle(cx + r * 0.35f, cy - r * 0.15f, r * 0.08f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f * d);
                c.drawArc(cx - r * 0.35f, cy + r * 0.05f, cx + r * 0.35f, cy + r * 0.5f, 20, 140, false, p);
                p.setStyle(Paint.Style.FILL);
                Random spots = new Random(7);
                for (int i = 0; i < 14; i++) {
                    float a = spots.nextFloat() * 6.28f, rr = spots.nextFloat() * r * 0.85f;
                    p.setColor(0xFFB8765A);
                    p.setAlpha((int) (200 * (1 - k)));
                    c.drawCircle(cx + (float) Math.cos(a) * rr, cy + (float) Math.sin(a) * rr + r * 0.1f, 2.4f * d, p);
                }
                p.setAlpha(255);
                if (k > 0.6f) {
                    p.setColor(0xFFFFFFFF);
                    c.drawCircle(cx + r * 0.7f, cy - r * 0.7f, 3 * d, p);
                    c.drawCircle(cx - r * 0.8f, cy - r * 0.5f, 2 * d, p);
                }
                tag(c, on ? (k > 0.5f ? "Effect on" : "Before") : "Effect off", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                caption(c, on ? "Smooths skin and brightens faces" : "Faces look exactly as they are");
                break;
            }
            case "Gimbal": {
                float speed = 3f, comp = 1f;
                String what = "Steady picture";
                String cap = "The motorised head cancels your hand movement";
                if (lab.contains("recenter")) {
                    what = "Recenter"; cap = "Swings the camera back to point straight ahead";
                } else if (lab.contains("turn")) {
                    what = "Turn around"; cap = "Spins the camera 180° toward you or away";
                } else if (lab.contains("follow")) {
                    what = "Follow"; comp = 0.45f; cap = "The camera turns along with your hand";
                } else if (lab.contains("tilt")) {
                    what = "Tilt locked"; cap = "The angle stays fixed while you turn";
                } else if (lab.contains("fpv")) {
                    what = "FPV"; comp = 0f; cap = "The camera tilts and rolls with your hand, like flying";
                } else if (lab.contains("direction")) {
                    what = "Direction lock"; cap = "Keeps pointing the same way as you turn";
                } else if (lab.contains("fast")) {
                    speed = 6f; what = "Fast"; cap = "Quick response: the camera snaps to your moves";
                } else if (lab.contains("slow")) {
                    speed = 1.4f; what = "Slow"; cap = "Slow, smooth, cinematic camera movement";
                } else if (lab.contains("flip")) {
                    what = "Selfie flip"; cap = lab.contains("on") ? "Picture is mirrored, like a selfie camera"
                            : "Picture shows as others see it";
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float sway = (float) Math.sin(t * speed) * 0.35f;
                if (lab.contains("recenter")) {
                    sway = 0.5f * (1 - (t % 3f) / 2f);
                    sway = Math.max(0, sway);
                }
                float cx = area.left + area.width() * 0.3f, cy = area.bottom - 10 * d;
                boolean turn = lab.contains("turn");
                c.save();
                c.rotate((float) Math.toDegrees(sway), cx, cy);
                p.setColor(0xFF7B8794);
                c.drawRoundRect(cx - 9 * d, cy - 62 * d, cx + 9 * d, cy, 6 * d, 6 * d, p);
                c.save();
                c.rotate((float) -Math.toDegrees(sway * comp), cx, cy - 62 * d);
                float sx = turn ? (float) Math.cos((t % 3f) / 3f * 2 * Math.PI) : 1f;
                p.setColor(0xFFFFB300);
                c.drawRoundRect(cx - 20 * d * Math.abs(sx), cy - 90 * d, cx + 20 * d * Math.abs(sx), cy - 62 * d, 8 * d, 8 * d, p);
                p.setColor(sx >= 0 ? 0xFF000000 : 0xFFFFFFFF);
                c.drawCircle(cx + (turn ? 10 * d * sx : 0), cy - 76 * d, 7 * d, p);
                c.restore();
                c.restore();
                RectF view = new RectF(area.left + area.width() * 0.55f, area.top + 14 * d, area.right - 14 * d, area.bottom - 14 * d);
                scene(c, view, 1f, 1f, 0, 0);
                if (lab.contains("flip")) {
                    c.save();
                    boolean on = lab.contains("on");
                    if (on) {
                        c.scale(-1, 1, view.centerX(), view.centerY());
                    }
                    text.setTextSize(34 * d);
                    text.setColor(0xFF000000);
                    c.drawText("R", view.centerX(), view.centerY() + 12 * d, text);
                    text.setColor(0xFFFFFFFF);
                    c.restore();
                }
                tag(c, what, w / 2, area.top + 18 * d, 0xCCFFFFFF);
                caption(c, cap);
                break;
            }
            case "Audio": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float cx = area.centerX(), cy = area.centerY() + 10 * d;
                if (lab.contains("channel") || lab.contains("stereo") || lab.contains("mono") || lab.contains("spatial")) {
                    boolean mono = lab.contains("mono"), spatial = lab.contains("spatial");
                    p.setColor(0xFFFFFFFF);
                    if (mono) {
                        c.drawRoundRect(cx - 6 * d, cy - 12 * d, cx + 6 * d, cy + 12 * d, 6 * d, 6 * d, p);
                        tag(c, "One channel", cx, area.top + 22 * d, 0xCCFFFFFF);
                    } else {
                        c.drawRoundRect(cx - 50 * d, cy - 12 * d, cx - 38 * d, cy + 12 * d, 6 * d, 6 * d, p);
                        c.drawRoundRect(cx + 38 * d, cy - 12 * d, cx + 50 * d, cy + 12 * d, 6 * d, 6 * d, p);
                        text.setTextSize(13 * d);
                        c.drawText("L", cx - 44 * d, cy + 32 * d, text);
                        c.drawText("R", cx + 44 * d, cy + 32 * d, text);
                        tag(c, spatial ? "Surround feel" : "Left + right", cx, area.top + 22 * d, 0xCCFFFFFF);
                    }
                    for (int i = 0; i < 3; i++) {
                        float ph = ((t * 0.7f) + i / 3f) % 1f;
                        float r = (10 + 46 * ph) * d;
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(3 * d);
                        p.setColor(0xFF35E06A);
                        p.setAlpha((int) (200 * (1 - ph)));
                        if (mono) {
                            c.drawCircle(cx, cy, r, p);
                        } else {
                            c.drawCircle(cx - 44 * d, cy, r * (spatial ? 1.5f : 1f), p);
                            c.drawCircle(cx + 44 * d, cy, r * (spatial ? 1.5f : 1f), p);
                        }
                    }
                    p.setAlpha(255);
                    caption(c, mono ? "Mono: one blended sound" : spatial ? "Spatial: wide, surround-like sound"
                            : "Stereo: separate left and right sound");
                    break;
                }
                if (lab.contains("wind") || lab.contains("vocal")) {
                    boolean on = lab.contains("on");
                    boolean wind = lab.contains("wind");
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * d);
                    for (int row = 0; row < 2; row++) {
                        float y = area.top + area.height() * (row == 0 ? 0.38f : 0.72f);
                        Path path = new Path();
                        float amp = row == 0 ? (wind ? (on ? 3 : 16) : (on ? 9 : 16)) : (wind ? 12 : (on ? 18 : 8));
                        for (int i = 0; i <= 60; i++) {
                            float x = area.left + 30 * d + (area.width() - 60 * d) * i / 60f;
                            float yy = y + (float) Math.sin(i * (row == 0 ? 0.9 : 0.6) + t * 6) * amp * d
                                    * (row == 0 ? 1 : 1);
                            if (i == 0) {
                                path.moveTo(x, yy);
                            } else {
                                path.lineTo(x, yy);
                            }
                        }
                        p.setColor(row == 0 ? 0xFF9AA5B1 : 0xFF35E06A);
                        c.drawPath(path, p);
                    }
                    text.setTextSize(11 * d);
                    text.setTextAlign(Paint.Align.LEFT);
                    c.drawText(wind ? "Wind rumble" : "Background noise", area.left + 8 * d, area.top + area.height() * 0.38f - 20 * d, text);
                    c.drawText(wind ? "Your voice" : "Your voice", area.left + 8 * d, area.top + area.height() * 0.72f - 28 * d, text);
                    text.setTextAlign(Paint.Align.CENTER);
                    caption(c, wind ? (on ? "Wind reduction: rumble shrinks, voice stays" : "Off: wind rumble is recorded")
                            : (on ? "Vocal boost: speech louder than the background" : "Off: voice and background equal"));
                    break;
                }
                boolean front = lab.contains("front") && !lab.contains("back");
                boolean both = lab.contains("front and back");
                for (int i = 0; i < 3; i++) {
                    float ph = ((t * 0.7f) + i / 3f) % 1f;
                    float r = (14 + 52 * ph) * d;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * d);
                    p.setColor(0xFF35E06A);
                    p.setAlpha((int) (220 * (1 - ph)));
                    RectF o = new RectF(cx - r, cy - r, cx + r, cy + r);
                    if (both) {
                        c.drawArc(o, -135, 90, false, p);
                        c.drawArc(o, 45, 90, false, p);
                    } else if (front) {
                        c.drawArc(o, -135, 90, false, p);
                    } else {
                        c.drawOval(o, p);
                    }
                }
                p.setAlpha(255);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                c.drawRoundRect(cx - 6 * d, cy - 12 * d, cx + 6 * d, cy + 12 * d, 6 * d, 6 * d, p);
                tag(c, "Mic", cx, cy + 40 * d, 0xCCFFFFFF);
                caption(c, both ? "Hears you and your subject, not the sides"
                        : front ? "Hears what the camera faces, less of the rest" : "Hears sound from every direction");
                break;
            }
            case "Mode": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float ph = (t % 3f) / 3f;
                String cap = "Choose what the camera records";
                if (lab.contains("slow")) {
                    for (int row = 0; row < 2; row++) {
                        float y = area.top + area.height() * (row == 0 ? 0.35f : 0.72f);
                        float pr = row == 0 ? (t % 1f) : (t % 3f) / 3f;
                        p.setColor(row == 0 ? 0xFF9AA5B1 : 0xFFFFB300);
                        c.drawCircle(area.left + 40 * d + (area.width() - 80 * d) * pr, y, 10 * d, p);
                        text.setTextSize(11 * d);
                        text.setTextAlign(Paint.Align.LEFT);
                        c.drawText(row == 0 ? "Real life: 1 second" : "Your video: 3 seconds", area.left + 8 * d, y - 16 * d, text);
                        text.setTextAlign(Paint.Align.CENTER);
                    }
                    cap = "Slow motion: fast moments played back slowly";
                } else if (lab.contains("time") && !lab.contains("hyper")) {
                    float sunX = area.left + 20 * d + (area.width() - 40 * d) * ph;
                    p.setColor(0xFFFFD84A);
                    c.drawCircle(sunX, area.centerY() - 20 * d - 20 * d * (float) Math.sin(ph * Math.PI), 14 * d, p);
                    p.setColor(0xFF4E8B3A);
                    c.drawRect(area.left, area.bottom - 28 * d, area.right, area.bottom, p);
                    tag(c, "Hours → seconds", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                    cap = "Timelapse: a long scene squeezed into a short clip";
                } else if (lab.contains("hyper")) {
                    c.save();
                    c.clipRect(area);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(2 * d);
                    p.setColor(0xFF7B8794);
                    for (int i = 0; i < 6; i++) {
                        float z = ((t * 0.5f) + i / 6f) % 1f;
                        float rw = (20 + 150 * z * z) * d, rh = (12 + 80 * z * z) * d;
                        c.drawRect(area.centerX() - rw, area.centerY() - rh, area.centerX() + rw, area.centerY() + rh, p);
                    }
                    c.restore();
                    tag(c, "Moving forward", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                    cap = "Hyperlapse: a timelapse while you walk, kept steady";
                } else if (lab.contains("low")) {
                    float k = (t % 4f) < 2 ? 0 : 1;
                    scene(c, area, k == 0 ? 0.3f : 0.9f, 1f, k == 0 ? 0.7f : 0.05f, 0);
                    tag(c, k == 0 ? "Normal in the dark" : "Low-Light", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                    cap = "Low-Light: brighter, cleaner video in dim places";
                } else if (lab.contains("live")) {
                    scene(c, area, 1f, 1f, 0, 0);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(5 * d);
                    p.setColor(0xFFFFB300);
                    c.drawArc(w / 2 - 20 * d, area.centerY() - 20 * d, w / 2 + 20 * d, area.centerY() + 20 * d, -90, 360 * ph, false, p);
                    tag(c, "Photo + a few seconds of motion", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                    cap = "Live Photo: a still picture that moves when you play it";
                } else if (lab.contains("photo")) {
                    scene(c, area, 1f, 1f, 0, 0);
                    float flash = clamp(1 - (t % 2.5f) * 4, 0, 1);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFFFFFFF);
                    p.setAlpha((int) (200 * flash));
                    c.drawRect(area, p);
                    p.setAlpha(255);
                    tag(c, "Click!", w / 2, area.top + 22 * d, 0xCCFFFFFF);
                    cap = "Photo: one sharp still picture";
                } else {
                    scene(c, area, 1f, 1f, 0, 0);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor((t % 1f) < 0.5f ? 0xFFFF3B30 : 0x66FF3B30);
                    c.drawCircle(area.left + 24 * d, area.top + 24 * d, 7 * d, p);
                    text.setTextSize(12 * d);
                    text.setTextAlign(Paint.Align.LEFT);
                    c.drawText("REC", area.left + 38 * d, area.top + 29 * d, text);
                    text.setTextAlign(Paint.Align.CENTER);
                    cap = "Video: records a movie until you stop";
                }
                caption(c, cap);
                break;
            }
            case "HDR": {
                boolean on = lab.contains("on") || (label.isEmpty() && (t % 4f) > 2f);
                scene(c, area, on ? 1f : 1.5f, on ? 1f : 0.8f, 0, 0);
                if (!on) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xCCFFFFFF);
                    c.drawCircle(area.left + area.width() * 0.8f, area.top + area.height() * 0.25f, area.height() * 0.17f, p);
                }
                tag(c, on ? "HDR On" : "HDR Off", w / 2, area.top + 22 * d, on ? 0xFFFFB300 : 0xCCFFFFFF);
                caption(c, on ? "HDR: the bright sky and dark walls both keep detail"
                        : "Off: bright areas wash out to plain white");
                break;
            }
            case "Zoom": {
                float z = 1f + 5f * wave(t, 6);
                RectF view = new RectF(area);
                int save = c.save();
                c.clipRect(view);
                c.scale(z, z, view.left + view.width() * 0.4f, view.top + view.height() * 0.6f);
                scene(c, view, 1f, 1f, 0, 0);
                c.restoreToCount(save);
                tag(c, String.format(Locale.US, "%.1f×", z), w / 2, area.top + 22 * d, 0xCCFFFFFF);
                caption(c, "Zoom brings far things closer (1× wide, up to 18×)");
                break;
            }
            case "PRO": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                boolean pro = (t % 4f) > 2f;
                String[] names = {"ISO", "Shutter", "WB"};
                for (int i = 0; i < 3; i++) {
                    float x = area.left + area.width() * (0.2f + 0.3f * i);
                    float y = area.centerY() + 4 * d;
                    p.setColor(pro ? 0xFFFFB300 : 0xFF4B5563);
                    c.drawRoundRect(x - 36 * d, y - 22 * d, x + 36 * d, y + 22 * d, 10 * d, 10 * d, p);
                    text.setTextSize(11 * d);
                    text.setColor(pro ? 0xFF000000 : 0xFFAAAAAA);
                    c.drawText(names[i], x, y + 4 * d, text);
                    text.setColor(0xFFFFFFFF);
                }
                tag(c, pro ? "PRO on: you can change these" : "PRO off: camera decides", w / 2, area.top + 22 * d,
                        pro ? 0xFFFFB300 : 0xCCFFFFFF);
                caption(c, "PRO unlocks manual ISO, shutter and white balance");
                break;
            }
            case "Faces": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                float ph = (t % 4f);
                for (int i = 0; i < 3; i++) {
                    float x = area.left + area.width() * (0.22f + 0.28f * i);
                    float y = area.centerY() + 6 * d;
                    boolean picked = ph > 2f && i == 1;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFE8B79A);
                    c.drawCircle(x, y, 22 * d, p);
                    box(c, x, y, 58 * d, 62 * d, picked ? 0xFF35E06A : 0xAAFFFFFF, picked);
                }
                if (ph > 1f && ph < 2f) {
                    float x = area.left + area.width() * 0.5f;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * d);
                    p.setColor(0xFFFFB300);
                    c.drawCircle(x, area.centerY() + 6 * d, (10 + 20 * (ph - 1)) * d, p);
                }
                tag(c, ph > 2f ? "Tracking" : "Tap a face", w / 2, area.top + 22 * d, ph > 2f ? 0xFF35E06A : 0xCCFFFFFF);
                caption(c, "White boxes mark faces. Tap one and the camera follows it");
                break;
            }
            case "Color": {
                boolean flat = lab.contains("log") || lab.contains("flat");
                float half = (area.width() - 10 * d) / 2;
                RectF a = new RectF(area.left, area.top, area.left + half, area.bottom);
                RectF b = new RectF(area.right - half, area.top, area.right, area.bottom);
                scene(c, a, 1f, 1.15f, 0, 0);
                scene(c, b, 1.15f, 0.25f, 0, 0);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * d);
                p.setColor(0xFFFFB300);
                c.drawRect(flat ? b : a, p);
                tag(c, "Normal", a.centerX(), a.top + 22 * d, 0xCCFFFFFF);
                tag(c, "Flat (edit later)", b.centerX(), b.top + 22 * d, 0xCCFFFFFF);
                caption(c, flat ? "Flat: looks dull, but keeps detail for editing"
                        : "Normal: vivid and ready to share");
                break;
            }
            case "Format": {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF2A3340);
                c.drawRoundRect(area, 10 * d, 10 * d, p);
                text.setTextSize(11 * d);
                float labelWidth = text.measureText("Many frames/s: smooth") + 14 * d;
                for (int row = 0; row < 2; row++) {
                    float y = area.top + area.height() * (row == 0 ? 0.26f : 0.58f);
                    float ph = (t % 2f) / 2f;
                    float from = area.left + 16 * d;
                    float to = Math.max(from + 20 * d, area.right - labelWidth - 12 * d);
                    float x = from + (to - from) * (row == 0 ? (float) (Math.floor(ph * 6) / 6.0) : ph);
                    p.setColor(row == 0 ? 0xFF9AA5B1 : 0xFFFFB300);
                    c.drawCircle(x, y, 7 * d, p);
                    text.setTextAlign(Paint.Align.RIGHT);
                    c.drawText(row == 0 ? "Few frames/s: choppy" : "Many frames/s: smooth",
                            area.right - 8 * d, y + 4 * d, text);
                    text.setTextAlign(Paint.Align.CENTER);
                }
                caption(c, "More frames = smoother. More pixels (4K) = sharper");
                break;
            }
            default:
                break;
        }
        postInvalidateOnAnimation();
    }
}
