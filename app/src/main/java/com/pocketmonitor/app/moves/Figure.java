package com.pocketmonitor.app.moves;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * The person in the tutorial pictures. The joints live in a small 3D body, one unit tall, which is turned to
 * the camera and flattened: the same figure is seen from the front, the side or behind, and walks.
 */
final class Figure {
    private static final int INK = 0xFF1B1A22;
    private static final int SKIN = 0xFFF2C29B;
    private static final int SKIN_DARK = 0xFFD9A37C;
    private static final int HAIR = 0xFF3E2A20;
    private static final int SHIRT = 0xFFF2B233;
    private static final int SHIRT_DARK = 0xFFC98D1E;
    private static final int TROUSERS = 0xFF46598F;
    private static final int TROUSERS_DARK = 0xFF354470;
    private static final int SHOE = 0xFF2B2A33;

    private static final double HIP = 0.49;
    private static final double THIGH = 0.225;
    private static final double SHIN = 0.215;
    private static final double ANKLE = 0.045;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path other = new Path();

    private float centre;
    private float ground;
    private float tall;
    private double sin;
    private double cos;
    private float ink;

    /**
     * @param x where the feet stand, across the picture
     * @param feet where the ground is, down the picture
     * @param turn how far the person is turned from facing the camera, in radians; positive looks right
     * @param phase where in the walk, in radians: one turn is a step with each foot
     * @param stride 0 standing still to 1 walking
     */
    void draw(Canvas canvas, float x, float feet, float height, double turn, double phase, double stride) {
        centre = x;
        ground = feet;
        tall = height;
        sin = Math.sin(turn);
        cos = Math.cos(turn);
        ink = Math.max(1f, height * 0.006f);

        // Legs: the thigh swings from the hip and the knee bends while its foot travels forward.
        double[][][] legs = new double[2][][];
        double lowest = Double.MAX_VALUE;
        for (int i = 0; i < 2; i++) {
            double side = i == 0 ? -1 : 1;
            double at = phase + i * Math.PI;
            double swing = 0.42 * stride * Math.sin(at);
            double bend = stride * (0.12 + 0.75 * Math.max(0, Math.cos(at)));
            double[] hip = {side * 0.055, HIP, 0};
            double[] knee = {side * 0.062, HIP - THIGH * Math.cos(swing), THIGH * Math.sin(swing)};
            double[] ankle = {side * 0.068, knee[1] - SHIN * Math.cos(swing - bend),
                knee[2] + SHIN * Math.sin(swing - bend)};
            legs[i] = new double[][] {hip, knee, ankle};
            lowest = Math.min(lowest, ankle[1]);
        }
        // The body rides up and down so the lower foot is always on the ground.
        double lift = ANKLE - lowest;

        double[][][] arms = new double[2][][];
        for (int i = 0; i < 2; i++) {
            double side = i == 0 ? -1 : 1;
            double swing = -0.38 * stride * Math.sin(phase + i * Math.PI);
            double[] shoulder = {side * 0.112, 0.775, 0};
            double[] elbow = {side * 0.142, 0.775 - 0.165 * Math.cos(swing), 0.165 * Math.sin(swing)};
            double fore = swing + 0.18 + 0.2 * stride;
            double[] wrist = {side * 0.152, elbow[1] - 0.14 * Math.cos(fore), elbow[2] + 0.14 * Math.sin(fore)};
            arms[i] = new double[][] {shoulder, elbow, wrist};
        }

        shadow(canvas);
        int nearLeg = depth(legs[1][2]) >= depth(legs[0][2]) ? 1 : 0;
        int farArm = depth(arms[0][0]) <= depth(arms[1][0]) ? 0 : 1;
        boolean sideways = Math.abs(sin) > 0.35;
        if (sideways) {
            // Side on, the far limbs go behind and in shade, the near ones in front.
            arm(canvas, arms[farArm], lift, true);
            sleeve(arms[farArm], lift);
            paint(canvas, SHIRT_DARK);
            shoe(canvas, legs[1 - nearLeg], lift);
            leg(legs[1 - nearLeg], lift);
            paint(canvas, TROUSERS_DARK);
            shoe(canvas, legs[nearLeg], lift);
            hips(lift);
            leg(legs[nearLeg], lift);
            paint(canvas, TROUSERS);
            torso(lift);
            shirt(canvas, lift);
            arm(canvas, arms[1 - farArm], lift, false);
            sleeve(arms[1 - farArm], lift);
            paint(canvas, SHIRT);
        } else {
            // Front and back, the trousers are one shape and so are the shirt and its sleeves.
            for (double[][] leg : legs) {
                shoe(canvas, leg, lift);
            }
            hips(lift);
            leg(legs[0], lift);
            leg(legs[1], lift);
            paint(canvas, TROUSERS);
            arm(canvas, arms[0], lift, false);
            arm(canvas, arms[1], lift, false);
            torso(lift);
            sleeve(arms[0], lift);
            sleeve(arms[1], lift);
            shirt(canvas, lift);
        }
        head(canvas, lift);
    }

    private double depth(double[] joint) {
        return joint[2] * cos - joint[0] * sin;
    }

    private float px(double[] joint) {
        return centre + (float) ((joint[0] * cos + joint[2] * sin) * tall);
    }

    private float py(double y, double lift) {
        return ground - (float) ((y + lift) * tall);
    }

    private void shadow(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55000000);
        canvas.drawOval(centre - tall * 0.16f, ground - tall * 0.022f, centre + tall * 0.16f,
                ground + tall * 0.022f, paint);
    }

    /** A limb piece: round at both ends, {@code from} wide at one and {@code to} at the other. */
    private void taper(float x1, float y1, float r1, float x2, float y2, float r2) {
        other.reset();
        other.addCircle(x1, y1, r1, Path.Direction.CW);
        path.op(other, Path.Op.UNION);
        double length = Math.hypot(x2 - x1, y2 - y1);
        if (length > 0.5) {
            float nx = (float) (-(y2 - y1) / length);
            float ny = (float) ((x2 - x1) / length);
            other.reset();
            other.moveTo(x1 - nx * r1, y1 - ny * r1);
            other.lineTo(x2 - nx * r2, y2 - ny * r2);
            other.lineTo(x2 + nx * r2, y2 + ny * r2);
            other.lineTo(x1 + nx * r1, y1 + ny * r1);
            other.close();
            path.op(other, Path.Op.UNION);
        }
        other.reset();
        other.addCircle(x2, y2, r2, Path.Direction.CW);
        path.op(other, Path.Op.UNION);
    }

    /** Fills the shape built so far, outlined only around the outside. */
    private void paint(Canvas canvas, int colour) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ink * 2);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(INK);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        canvas.drawPath(path, paint);
        path.reset();
    }

    private void shoe(Canvas canvas, double[][] leg, double lift) {
        // The shoe points the way the person faces, turned out a little.
        double[] toe = {leg[2][0] * 1.15, leg[2][1], leg[2][2] + 0.075};
        float heelY = py(leg[2][1] - 0.02, lift);
        taper(px(leg[2]), heelY, tall * 0.03f, px(toe), py(toe[1] - 0.025 - 0.012 * Math.max(0, cos), lift),
                tall * 0.025f);
        paint(canvas, SHOE);
    }

    private void leg(double[][] leg, double lift) {
        taper(px(leg[0]), py(leg[0][1], lift), tall * 0.045f, px(leg[1]), py(leg[1][1], lift), tall * 0.035f);
        taper(px(leg[1]), py(leg[1][1], lift), tall * 0.035f, px(leg[2]), py(leg[2][1], lift), tall * 0.025f);
    }

    private void arm(Canvas canvas, double[][] arm, double lift, boolean far) {
        float handX = px(arm[2]);
        taper(px(arm[1]), py(arm[1][1], lift), tall * 0.022f, handX, py(arm[2][1], lift), tall * 0.017f);
        taper(handX, py(arm[2][1], lift), tall * 0.017f, handX, py(arm[2][1] - 0.028, lift), tall * 0.021f);
        paint(canvas, far ? SKIN_DARK : SKIN);
    }

    /** A short sleeve down to the elbow. */
    private void sleeve(double[][] arm, double lift) {
        taper(px(arm[0]), py(arm[0][1] - 0.008, lift), tall * 0.03f, px(arm[1]), py(arm[1][1], lift), tall * 0.026f);
    }

    private float across(double wide, double deep) {
        return (float) (Math.hypot(wide * cos, deep * sin) * tall);
    }

    private void hips(double lift) {
        float hips = across(0.09, 0.058);
        float belt = py(0.53, lift);
        other.reset();
        other.addRoundRect(centre - hips, belt, centre + hips, py(0.45, lift), tall * 0.025f, tall * 0.025f,
                Path.Direction.CW);
        path.op(other, Path.Op.UNION);
    }

    private void torso(double lift) {
        float shoulders = across(0.118, 0.062);
        float waist = across(0.08, 0.05);
        float hips = across(0.09, 0.058);
        float top = py(0.815, lift);
        float chest = py(0.72, lift);
        float middle = py(0.585, lift);
        float belt = py(0.515, lift);
        path.moveTo(centre - shoulders * 0.45f, top);
        path.quadTo(centre - shoulders, top, centre - shoulders, py(0.765, lift));
        path.quadTo(centre - shoulders * 0.92f, chest, centre - waist, middle);
        path.lineTo(centre - hips, belt);
        path.lineTo(centre + hips, belt);
        path.lineTo(centre + waist, middle);
        path.quadTo(centre + shoulders * 0.92f, chest, centre + shoulders, py(0.765, lift));
        path.quadTo(centre + shoulders, top, centre + shoulders * 0.45f, top);
        path.close();
    }

    /** Fills the shirt built so far, then one flat shadow down the side turned from the light. */
    private void shirt(Canvas canvas, double lift) {
        paint(canvas, SHIRT);
        float shoulders = across(0.118, 0.062);
        float waist = across(0.08, 0.05);
        float hips = across(0.09, 0.058);
        float chest = py(0.72, lift);
        float belt = py(0.515, lift);
        path.moveTo(centre + shoulders * 0.55f, py(0.77, lift));
        path.quadTo(centre + shoulders * 0.85f, chest, centre + waist * 0.95f, py(0.585, lift));
        path.lineTo(centre + hips * 0.95f, belt);
        path.lineTo(centre + waist * 0.35f, belt);
        path.quadTo(centre + waist * 0.65f, chest, centre + shoulders * 0.55f, py(0.77, lift));
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SHIRT_DARK);
        canvas.drawPath(path, paint);
        path.reset();
    }

    private void head(Canvas canvas, double lift) {
        float r = tall * 0.072f;
        float x = centre + (float) (0.012 * sin * tall);
        float y = py(0.905, lift);
        path.reset();
        taper(centre, py(0.815, lift), tall * 0.028f, x, y + r * 0.6f, tall * 0.026f);
        paint(canvas, SKIN_DARK);
        path.addOval(x - r * 0.92f, y - r * 1.08f, x + r * 0.92f, y + r * 1.02f, Path.Direction.CW);
        paint(canvas, cos < -0.35 ? HAIR : SKIN);
        if (cos < -0.35) {
            return; // from behind there is only hair
        }
        float turned = (float) sin;
        float front = (float) Math.max(0, cos);
        // The nose breaks the outline when the head is seen from the side.
        if (Math.abs(turned) > 0.55f) {
            float way = Math.signum(turned);
            path.moveTo(x + way * r * 0.82f, y - r * 0.12f);
            path.lineTo(x + way * r * 1.17f, y + r * 0.22f);
            path.lineTo(x + way * r * 0.82f, y + r * 0.34f);
            path.close();
            paint(canvas, SKIN);
        }
        paint.setStyle(Paint.Style.FILL);
        for (double side : new double[] {-0.032, 0.032}) {
            double[] eye = {side, 0.905, 0.062};
            if (depth(eye) > 0.02) {
                paint.setColor(INK);
                canvas.drawCircle(px(eye), y - r * 0.02f, Math.max(1f, r * 0.11f), paint);
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(ink * 1.3f);
        paint.setColor(0xFF9B5A45);
        float mouth = x + turned * r * 0.62f;
        float wide = r * 0.26f * (0.35f + 0.65f * front);
        path.moveTo(mouth - wide, y + r * 0.46f);
        path.quadTo(mouth, y + r * 0.62f, mouth + wide, y + r * 0.46f);
        canvas.drawPath(path, paint);
        path.reset();
        paint.setStrokeCap(Paint.Cap.BUTT);
        // Hair: a cap over the top, reaching further down the back of the head as it turns away.
        path.addOval(x - r * 0.98f, y - r * 1.14f, x + r * 0.98f, y + r * 1.02f, Path.Direction.CW);
        other.reset();
        float face = x + turned * r * 0.75f;
        other.addOval(face - r * 0.93f, y - r * 0.58f, face + r * 0.93f, y + r * 1.9f, Path.Direction.CW);
        path.op(other, Path.Op.DIFFERENCE);
        other.reset();
        other.addRect(x - r * 2, y + r * (0.1f + 0.45f * Math.abs(turned)), x + r * 2, y + r * 2, Path.Direction.CW);
        path.op(other, Path.Op.DIFFERENCE);
        paint(canvas, HAIR);
    }
}
