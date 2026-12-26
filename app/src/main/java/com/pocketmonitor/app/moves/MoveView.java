package com.pocketmonitor.app.moves;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Draws one moment of a move, either as the camera sees it or as a map of where to walk. */
public final class MoveView extends View {
    private static final int ACCENT = 0xFFFFC83D;

    private final boolean map;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Path puff = new Path();
    private final Figure figure = new Figure();
    private final float density;
    private Move move;
    private double progress;
    /** In practice, the operator's own camera, and the one the move asks for. */
    private Move.Pose mine;
    private Move.Pose wanted;
    private boolean guide;

    public MoveView(Context context, boolean map) {
        super(context);
        this.map = map;
        density = context.getResources().getDisplayMetrics().density;
        setClipToOutline(true);
        setBackgroundColor(0xFF101218);
    }

    void show(Move next, double at) {
        move = next;
        progress = at;
        mine = wanted = null;
        invalidate();
    }

    /** A practice moment: draws what {@code camera} sees, with {@code target} as the guide. */
    void live(Move next, double at, Move.Pose camera, Move.Pose target, boolean guided) {
        move = next;
        progress = at;
        mine = camera;
        wanted = target;
        guide = guided;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (move == null || getWidth() == 0) {
            return;
        }
        canvas.clipRect(0, 0, getWidth(), getHeight());
        if (map) {
            drawMap(canvas);
        } else {
            drawPicture(canvas);
        }
    }

    // What the camera sees.

    private void drawPicture(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        Move.Pose pose = mine != null ? mine : move.pose(progress);
        Lens lens = new Lens(pose, width, height);
        float horizon = lens.horizon();

        // Sky and ground reach past the edges, so a leaning picture has no empty corners.
        canvas.save();
        canvas.rotate((float) pose.roll, width / 2, height / 2);
        float edge = Math.max(-2 * height, Math.min(3 * height, horizon));
        // A shader takes its strength from the colour last used, so that is made solid again.
        paint.setColor(0xFFFFFFFF);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, 0, Math.max(1, edge), 0xFF27406B, 0xFF9CB7D8,
                Shader.TileMode.CLAMP));
        canvas.drawRect(-width, -2 * height, 2 * width, edge, paint);
        paint.setShader(null);
        clouds(canvas, lens);
        hills(canvas, lens, edge, 70, 9, 3, 0xFF6C86A8);
        hills(canvas, lens, edge, 45, 3.5, 7, 0xFF4F6B6A);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, edge, 0, Math.max(edge + 1, height), 0xFF5A6B4C, 0xFF2C3626,
                Shader.TileMode.CLAMP));
        canvas.drawRect(-width, edge, 2 * width, 3 * height, paint);
        paint.setShader(null);

        // Drawn in short pieces, so each can fade with its distance and the horizon stays clean.
        for (int i = -16; i <= 16; i += 2) {
            for (int j = -16; j < 16; j += 2) {
                line(canvas, lens, i, j + 8, i, j + 10);
                line(canvas, lens, j, i + 8, j + 2, i + 8);
            }
        }

        // Far things first, so near ones cover them.
        double[][] trees = {{-9, 16}, {-5.5, 12}, {-2.8, 15}, {0.6, 18}, {3.2, 13}, {6, 10}, {9.5, 15},
            {-8, 7}, {8.5, 5}, {-11, 2}, {11, 0}};
        java.util.List<double[]> things = new java.util.ArrayList<>();
        for (double[] tree : trees) {
            things.add(new double[] {tree[0], tree[1], 0, 0});
        }
        things.add(new double[] {pose.subjectX, pose.subjectZ, 1, 0});
        for (int i = 0; i < move.blocks.length; i++) {
            things.add(new double[] {move.blocks[i][0], move.blocks[i][1], 2, i});
        }
        things.sort((a, b) -> Double.compare(lens.view(b[0], 1, b[1])[2], lens.view(a[0], 1, a[1])[2]));
        for (double[] thing : things) {
            if (thing[2] == 0) {
                tree(canvas, lens, pose, thing[0], thing[1]);
            } else if (thing[2] == 1) {
                person(canvas, lens, pose);
            } else {
                block(canvas, lens, move.blocks[(int) thing[3]]);
            }
        }
        canvas.restore();
        if (pose.blur > 0) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 26; i++) {
                paint.setColor((int) (0x50 * pose.blur) << 24 | (i % 2 == 0 ? 0xFFFFFF : 0x203040));
                canvas.drawRect(0, height * i / 26f, width, height * (i + 0.7f) / 26f, paint);
            }
        }
        if (pose.cover > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((int) (255 * Math.min(1, pose.cover)) << 24 | 0x1A1210);
            canvas.drawRect(0, 0, width, height, paint);
        }
        if (guide && wanted != null) {
            outline(canvas, width, height);
        }
        thirds(canvas, width, height);
        if (mine == null && width > 180 * density) {
            readout(canvas, pose, width, height);
        } else if (mine != null && progress > 0) {
            // How much of the take is done, along the top where no control covers it.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ACCENT);
            canvas.drawRect(0, 0, (float) (width * progress), 4 * density, paint);
        }
    }

    /** Where the subject would sit in the picture if the camera were exactly on the move. */
    private void outline(Canvas canvas, float width, float height) {
        Lens lens = new Lens(wanted, width, height);
        double[] foot = lens.view(wanted.subjectX, 0, wanted.subjectZ);
        double[] head = lens.view(wanted.subjectX, 1.7 * wanted.size, wanted.subjectZ);
        if (foot[2] < Lens.NEAR || head[2] < Lens.NEAR) {
            return;
        }
        float[] low = lens.screen(foot);
        float[] top = lens.screen(head);
        float tall = Math.abs(low[1] - top[1]);
        float middle = (low[0] + top[0]) / 2;
        float half = Math.max(tall * 0.19f, 8 * density);
        canvas.save();
        canvas.rotate((float) wanted.roll, width / 2, height / 2);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f * density);
        paint.setColor(0xE6FFFFFF);
        paint.setPathEffect(new DashPathEffect(new float[] {10 * density, 7 * density}, 0));
        canvas.drawRoundRect(middle - half, Math.min(top[1], low[1]), middle + half, Math.max(top[1], low[1]),
                12 * density, 12 * density, paint);
        paint.setPathEffect(null);
        canvas.restore();
    }

    /** Puffs far off, so they slide across as the camera turns. */
    private void clouds(Canvas canvas, Lens lens) {
        double[][] clouds = {{-60, 26, 80, 1}, {-18, 34, 90, 0.7}, {24, 22, 80, 0.9}, {70, 30, 60, 0.8},
            {-80, 18, -10, 1}, {75, 24, -20, 0.8}, {10, 30, -80, 1}};
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x38FFFFFF);
        for (double[] cloud : clouds) {
            double[] seen = lens.view(cloud[0], cloud[1], cloud[2]);
            if (seen[2] < 10) {
                continue;
            }
            float[] at = lens.screen(seen);
            float size = (float) (lens.screen(new double[] {seen[0] + 7 * cloud[3], seen[1], seen[2]})[0] - at[0]);
            if (Math.abs(at[0]) > 3 * getWidth()) {
                continue;
            }
            // One outline, so the puffs do not show through each other.
            shape.reset();
            shape.addOval(at[0] - size, at[1] - size * 0.18f, at[0] + size, at[1] + size * 0.22f, Path.Direction.CW);
            puff.reset();
            puff.addCircle(at[0] - size * 0.22f, at[1] - size * 0.14f, size * 0.36f, Path.Direction.CW);
            shape.op(puff, Path.Op.UNION);
            puff.reset();
            puff.addCircle(at[0] + size * 0.3f, at[1] - size * 0.06f, size * 0.26f, Path.Direction.CW);
            shape.op(puff, Path.Op.UNION);
            canvas.drawPath(shape, paint);
        }
    }

    /** A ridge all the way round, {@code far} metres off, standing on the horizon. */
    private void hills(Canvas canvas, Lens lens, float horizon, double far, double high, int waves, int colour) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        float[] last = null;
        for (int i = 0; i <= 120; i++) {
            double round = Math.PI * 2 * i / 120;
            double top = high * (0.55 + 0.3 * Math.sin(round * waves) + 0.15 * Math.sin(round * (waves * 2 + 3)));
            double[] seen = lens.view(Math.sin(round) * far, top, Math.cos(round) * far);
            float[] at = seen[2] > far * 0.2 ? lens.screen(seen) : null;
            if (at != null && last != null) {
                shape.reset();
                shape.moveTo(last[0], last[1]);
                shape.lineTo(at[0], at[1]);
                shape.lineTo(at[0], horizon + 1);
                shape.lineTo(last[0], horizon + 1);
                shape.close();
                canvas.drawPath(shape, paint);
            }
            last = at;
        }
    }

    /** How far away the subject is and the zoom, plus how much of the move is done. */
    private void readout(Canvas canvas, Move.Pose pose, float width, float height) {
        double away = Math.hypot(pose.subjectX - pose.camX, pose.subjectZ - pose.camZ);
        String text = String.format(java.util.Locale.ROOT, "%.1f m away   %.1f\u00d7", away, pose.zoom);
        paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        float wide = paint.measureText(text);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB0000000);
        canvas.drawRoundRect(8 * density, 8 * density, 24 * density + wide, 30 * density, 11 * density,
                11 * density, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawText(text, 16 * density, 23 * density, paint);
        paint.setColor(0x80000000);
        canvas.drawRect(0, height - 4 * density, width, height, paint);
        paint.setColor(ACCENT);
        canvas.drawRect(0, height - 4 * density, (float) (width * progress), height, paint);
    }

    private void line(Canvas canvas, Lens lens, double x1, double z1, double x2, double z2) {
        double[] a = lens.view(x1, 0, z1);
        double[] b = lens.view(x2, 0, z2);
        if (a[2] < Lens.NEAR && b[2] < Lens.NEAR) {
            return;
        }
        if (a[2] < Lens.NEAR) {
            a = cut(a, b);
        } else if (b[2] < Lens.NEAR) {
            b = cut(b, a);
        }
        float[] from = lens.screen(a);
        float[] to = lens.screen(b);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        int alpha = (int) (0x34 * Math.max(0, Math.min(1, (13 - (a[2] + b[2]) / 2) / 9)));
        if (alpha == 0) {
            return;
        }
        paint.setColor(alpha << 24 | 0xFFFFFF);
        canvas.drawLine(from[0], from[1], to[0], to[1], paint);
    }

    /** Where the line from a point behind the camera to one in front crosses the near limit. */
    private static double[] cut(double[] behind, double[] ahead) {
        double t = (Lens.NEAR - behind[2]) / (ahead[2] - behind[2]);
        return new double[] {behind[0] + t * (ahead[0] - behind[0]), behind[1] + t * (ahead[1] - behind[1]), Lens.NEAR};
    }

    /** An upright rectangle facing the camera, from {@code low} to {@code high} metres. */
    private float[] upright(Lens lens, Move.Pose pose, double x, double z, double low, double high) {
        double[] foot = lens.view(x, low, z);
        double[] head = lens.view(x, high, z);
        if (foot[2] < Lens.NEAR || head[2] < Lens.NEAR) {
            return null;
        }
        float[] bottom = lens.screen(foot);
        float[] top = lens.screen(head);
        return new float[] {(bottom[0] + top[0]) / 2, top[1], bottom[1]};
    }

    private void tree(Canvas canvas, Lens lens, Move.Pose pose, double x, double z) {
        float[] at = upright(lens, pose, x, z, 0, 3.2);
        if (at == null) {
            return;
        }
        float tall = at[2] - at[1];
        float x0 = at[0];
        float top = at[1];
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40000000);
        canvas.drawOval(x0 - tall * 0.24f, at[2] - tall * 0.03f, x0 + tall * 0.24f, at[2] + tall * 0.03f, paint);
        shape.reset();
        shape.moveTo(x0 - tall * 0.045f, at[2]);
        shape.lineTo(x0 - tall * 0.022f, top + tall * 0.45f);
        shape.lineTo(x0 + tall * 0.022f, top + tall * 0.45f);
        shape.lineTo(x0 + tall * 0.045f, at[2]);
        shape.close();
        paint.setColor(0xFF52402F);
        canvas.drawPath(shape, paint);
        float[][] leaves = {{-0.17f, 0.46f, 0.17f}, {0.17f, 0.45f, 0.17f}, {0, 0.37f, 0.23f}, {-0.08f, 0.23f, 0.17f},
            {0.09f, 0.22f, 0.16f}};
        paint.setColor(0xFF27573F);
        for (float[] leaf : leaves) {
            canvas.drawCircle(x0 + leaf[0] * tall, top + leaf[1] * tall, leaf[2] * tall, paint);
        }
        paint.setColor(0xFF347354);
        for (float[] leaf : leaves) {
            canvas.drawCircle(x0 + (leaf[0] - 0.03f) * tall, top + (leaf[1] - 0.035f) * tall, leaf[2] * tall * 0.72f,
                    paint);
        }
    }

    private void person(Canvas canvas, Lens lens, Move.Pose pose) {
        double toCamera = Math.atan2(pose.camX - pose.subjectX, pose.subjectZ - pose.camZ);
        double turn = Math.toRadians(pose.facing) - toCamera;
        // Seen from nearly straight above: shoulders with the head on top.
        double away = Math.hypot(pose.subjectX - pose.camX, pose.subjectZ - pose.camZ);
        if (pose.camY - 1.5 > away * 1.6) {
            double[] head = lens.view(pose.subjectX, 1.6, pose.subjectZ);
            if (head[2] >= Lens.NEAR) {
                float[] at = lens.screen(head);
                float size = (float) (0.24 * 0.7 * getWidth() * pose.zoom / head[2]);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFF2B233);
                canvas.drawOval(at[0] - size * 1.7f, at[1] - size, at[0] + size * 1.7f, at[1] + size, paint);
                paint.setColor(0xFF3E2A20);
                canvas.drawCircle(at[0], at[1], size * 0.75f, paint);
            }
            return;
        }
        float[] at = upright(lens, pose, pose.subjectX, pose.subjectZ, 0, 1.7 * pose.size);
        if (at == null) {
            return;
        }
        // Legs move only while the subject is actually covering ground.
        double pace = Math.abs(move.pose(progress + 0.02).walked - move.pose(progress - 0.02).walked);
        figure.draw(canvas, at[0], at[2], at[2] - at[1], turn, pose.walked * Math.PI / 0.7,
                Math.min(1, pace / 0.12));
    }

    private void block(Canvas canvas, Lens lens, double[] block) {
        double left = block[0] - block[2] / 2;
        double right = block[0] + block[2] / 2;
        double[][] corners = {lens.view(left, 0, block[1]), lens.view(right, 0, block[1]),
            lens.view(right, block[3], block[1]), lens.view(left, block[3], block[1])};
        shape.reset();
        boolean started = false;
        // Clipped against the near limit, one edge at a time.
        for (int i = 0; i < 4; i++) {
            double[] a = corners[i];
            double[] b = corners[(i + 1) % 4];
            if (a[2] >= Lens.NEAR) {
                started = add(lens.screen(a), started);
            }
            if ((a[2] >= Lens.NEAR) != (b[2] >= Lens.NEAR)) {
                started = add(lens.screen(a[2] < Lens.NEAR ? cut(a, b) : cut(b, a)), started);
            }
        }
        if (!started) {
            return;
        }
        shape.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, 0, 0, Math.max(1, getHeight()), 0xFFA88873, 0xFF6E5546,
                Shader.TileMode.CLAMP));
        canvas.drawPath(shape, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(3 * density);
        paint.setColor(0xFF3F3028);
        canvas.drawPath(shape, paint);
        // A raised panel, so it reads as a door frame or furniture rather than a flat card.
        if (corners[0][2] >= Lens.NEAR && corners[1][2] >= Lens.NEAR && corners[2][2] >= Lens.NEAR
                && corners[3][2] >= Lens.NEAR) {
            shape.reset();
            double[][] inner = {{0.18, 0.08}, {0.82, 0.08}, {0.82, 0.92}, {0.18, 0.92}};
            for (int i = 0; i < 4; i++) {
                add(lens.screen(lens.view(left + (right - left) * inner[i][0], block[3] * inner[i][1], block[1])), i > 0);
            }
            shape.close();
            paint.setStrokeWidth(density * 1.5f);
            paint.setColor(0x70E8CDB8);
            canvas.drawPath(shape, paint);
        }
    }

    private boolean add(float[] point, boolean started) {
        if (started) {
            shape.lineTo(point[0], point[1]);
        } else {
            shape.moveTo(point[0], point[1]);
        }
        return true;
    }

    private void thirds(Canvas canvas, float width, float height) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(0x30FFFFFF);
        for (int i = 1; i < 3; i++) {
            canvas.drawLine(width * i / 3, 0, width * i / 3, height, paint);
            canvas.drawLine(0, height * i / 3, width, height * i / 3, paint);
        }
    }

    // Where to walk.

    /** Map coordinates of a pose: {across, along} for the camera and for the subject. */
    private double[] flat(Move.Pose pose) {
        return move.sideMap ? new double[] {pose.camZ, pose.camY, pose.subjectZ, pose.aimY}
                : new double[] {pose.camX, pose.camZ, pose.subjectX, pose.subjectZ};
    }

    private void drawMap(Canvas canvas) {
        // Fit everything the move visits, so the map holds still while it plays.
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = move.sideMap ? 0 : Double.MAX_VALUE;
        double maxY = move.sideMap ? 1.8 : -Double.MAX_VALUE;
        for (int i = 0; i <= 20; i++) {
            double[] at = flat(move.pose(i / 20.0));
            minX = Math.min(minX, Math.min(at[0], at[2]));
            maxX = Math.max(maxX, Math.max(at[0], at[2]));
            if (move.sideMap) {
                // A crane goes well above the subject, and must stay on the map.
                minY = Math.min(minY, at[1]);
                maxY = Math.max(maxY, at[1]);
            } else {
                minY = Math.min(minY, Math.min(at[1], at[3]));
                maxY = Math.max(maxY, Math.max(at[1], at[3]));
            }
        }
        for (double[] block : move.blocks) {
            minX = Math.min(minX, block[0] - block[2] / 2);
            maxX = Math.max(maxX, block[0] + block[2] / 2);
        }
        // Room for the caption above and for the names to the right of each dot.
        boolean compact = mine != null;
        float left = (compact ? 14 : 28) * density;
        float right = (compact ? 44 : 76) * density;
        float top = (compact ? 16 : 40) * density;
        float bottom = (compact ? 16 : 22) * density;
        double scale = Math.min((getWidth() - left - right) / Math.max(3, maxX - minX),
                (getHeight() - top - bottom) / Math.max(2, maxY - minY));
        double centreX = left + (getWidth() - left - right) / 2.0;
        double centreY = top + (getHeight() - top - bottom) / 2.0;
        double midX = (minX + maxX) / 2;
        double midY = (minY + maxY) / 2;
        java.util.function.BiFunction<Double, Double, float[]> place = (x, y) -> new float[] {
            (float) (centreX + (x - midX) * scale), (float) (centreY - (y - midY) * scale)};

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(0x22FFFFFF);
        float grid = (float) scale;
        for (float x = place.apply(0.0, 0.0)[0] % grid; x < getWidth(); x += grid) {
            canvas.drawLine(x, 0, x, getHeight(), paint);
        }
        for (float y = place.apply(0.0, 0.0)[1] % grid; y < getHeight(); y += grid) {
            canvas.drawLine(0, y, getWidth(), y, paint);
        }
        if (move.sideMap) {
            float ground = place.apply(0.0, 0.0)[1];
            paint.setStrokeWidth(3 * density);
            paint.setColor(0xFF5A6B4C);
            canvas.drawLine(0, ground, getWidth(), ground, paint);
        }

        for (double[] block : move.blocks) {
            float[] a = place.apply(block[0] - block[2] / 2, block[1]);
            float[] b = place.apply(block[0] + block[2] / 2, block[1]);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(8 * density);
            paint.setColor(0xFF8B6F5C);
            canvas.drawLine(a[0], a[1], b[0], b[1], paint);
        }

        // The whole route, dashed, and the part already walked, solid.
        route(canvas, place, 1, 0x80FFC83D, new DashPathEffect(new float[] {6 * density, 6 * density}, 0));
        route(canvas, place, progress, ACCENT, null);

        if (!compact) {
            arrows(canvas, place);
        }

        Move.Pose pose = compact ? mine : move.pose(progress);
        if (compact && guide) {
            double[] there = flat(wanted);
            float[] spot = place.apply(there[0], there[1]);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * density);
            paint.setColor(0xFF4CD964);
            canvas.drawCircle(spot[0], spot[1], 11 * density, paint);
        }
        double[] now = flat(pose);
        float[] camera = place.apply(now[0], now[1]);
        float[] subject = place.apply(now[2], move.sideMap ? 0.0 : now[3]);
        float[] aim = move.sideMap ? place.apply(now[2], now[3]) : subject;
        // The way the lens points, as a wedge that narrows as it zooms.
        float[] toward = move.sideMap ? compact ? place.apply(pose.aimZ, pose.aimY) : aim
                : place.apply(pose.aimX, pose.aimZ);
        double angle = Math.atan2(toward[1] - camera[1], toward[0] - camera[0]);
        double half = Math.atan(0.5 / (0.7 * pose.zoom));
        float reach = (float) Math.max(40 * density, Math.hypot(toward[0] - camera[0], toward[1] - camera[1]));
        shape.reset();
        shape.moveTo(camera[0], camera[1]);
        shape.lineTo(camera[0] + (float) Math.cos(angle - half) * reach, camera[1] + (float) Math.sin(angle - half) * reach);
        shape.lineTo(camera[0] + (float) Math.cos(angle + half) * reach, camera[1] + (float) Math.sin(angle + half) * reach);
        shape.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x2EFFFFFF);
        canvas.drawPath(shape, paint);

        paint.setColor(0xFFF1C9A5);
        if (move.sideMap) {
            float[] head = place.apply(now[2], 1.7);
            paint.setStrokeWidth(5 * density);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(ACCENT);
            canvas.drawLine(subject[0], subject[1], head[0], head[1] + 8 * density, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFF1C9A5);
            canvas.drawCircle(head[0], head[1], 8 * density, paint);
        } else {
            canvas.drawCircle(subject[0], subject[1], 10 * density, paint);
        }
        canvas.save();
        canvas.rotate((float) Math.toDegrees(angle), camera[0], camera[1]);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(camera[0] - 10 * density, camera[1] - 7 * density, camera[0] + 6 * density,
                camera[1] + 7 * density, 3 * density, 3 * density, paint);
        canvas.drawRect(camera[0] + 6 * density, camera[1] - 4 * density, camera[0] + 11 * density,
                camera[1] + 4 * density, paint);
        canvas.restore();

        paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        paint.setColor(0xB3FFFFFF);
        if (!compact) {
            canvas.drawText(move.sideMap ? "From the side · squares are 1 m" : "From above · squares are 1 m",
                    10 * density, 18 * density, paint);
        }
        paint.setColor(0xFFFFFFFF);
        float[] named = move.sideMap ? place.apply(now[2], 1.7) : subject;
        canvas.drawText("Subject", named[0] + 14 * density, named[1] + 4 * density, paint);
        // From the side the route runs level through the camera, so the name goes above it.
        double[] from = flat(move.pose(0));
        double[] to = flat(move.pose(1));
        boolean above = move.sideMap || Math.abs(to[0] - from[0]) > Math.abs(to[1] - from[1]);
        canvas.drawText("You", camera[0] + (above ? -10 : 16) * density, camera[1] + (above ? -17 : 4) * density,
                paint);
    }

    private void arrows(Canvas canvas, java.util.function.BiFunction<Double, Double, float[]> place) {
        double[] first = flat(move.pose(0));
        double[] last = flat(move.pose(1));
        float[] start = place.apply(first[0], first[1]);
        float[] end = place.apply(last[0], last[1]);
        for (double t : new double[] {0.3, 0.55, 0.8}) {
            double[] a = flat(move.pose(t - 0.03));
            double[] b = flat(move.pose(t + 0.03));
            float[] from = place.apply(a[0], a[1]);
            float[] to = place.apply(b[0], b[1]);
            if (Math.hypot(to[0] - from[0], to[1] - from[1]) < 2 * density
                    || Math.hypot(to[0] - start[0], to[1] - start[1]) < 22 * density
                    || Math.hypot(to[0] - end[0], to[1] - end[1]) < 22 * density) {
                continue;
            }
            canvas.save();
            canvas.translate(to[0], to[1]);
            canvas.rotate((float) Math.toDegrees(Math.atan2(to[1] - from[1], to[0] - from[0])));
            shape.reset();
            shape.moveTo(6 * density, 0);
            shape.lineTo(-4 * density, -6 * density);
            shape.lineTo(-4 * density, 6 * density);
            shape.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ACCENT);
            canvas.drawPath(shape, paint);
            canvas.restore();
        }
        if (Math.hypot(end[0] - start[0], end[1] - start[1]) > 30 * density) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(0xFF4CD964);
            canvas.drawCircle(start[0], start[1], 14 * density, paint);
            paint.setColor(0xFFFF6B6B);
            canvas.drawCircle(end[0], end[1], 14 * density, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
            // Named on the left of each ring: the subject and "You" are named on the right.
            boolean level = Math.abs(end[0] - start[0]) > Math.abs(end[1] - start[1]);
            // Below the rings on a route that runs across, so the name never sits on the route itself.
            paint.setTextAlign(level ? Paint.Align.CENTER : Paint.Align.RIGHT);
            float aside = level ? 0 : -19 * density;
            float below = (level ? 27 : 4) * density;
            paint.setColor(0xFF4CD964);
            canvas.drawText("Start", start[0] + aside, start[1] + below, paint);
            paint.setColor(0xFFFF6B6B);
            canvas.drawText("Stop", end[0] + aside, end[1] + below, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void route(Canvas canvas, java.util.function.BiFunction<Double, Double, float[]> place, double until,
            int colour, DashPathEffect dashes) {
        shape.reset();
        for (int i = 0; i <= 40; i++) {
            double[] at = flat(move.pose(until * i / 40.0));
            float[] point = place.apply(at[0], at[1]);
            add(point, i > 0);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3 * density);
        paint.setColor(colour);
        paint.setPathEffect(dashes);
        canvas.drawPath(shape, paint);
        paint.setPathEffect(null);
    }
}
