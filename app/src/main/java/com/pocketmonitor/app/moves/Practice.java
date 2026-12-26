package com.pocketmonitor.app.moves;

import java.util.ArrayList;
import java.util.List;

/**
 * A move rehearsed on a pretend camera: the operator walks, raises, aims and zooms it while the demo subject
 * acts its part, and is measured against the move as the tutorial shows it. Nothing here touches the real
 * camera or the screen, so all of it runs in tests.
 */
public final class Practice {
    public enum Stage { TRY, COUNTDOWN, TAKE, DEMO, REPLAY, DONE }

    /** What the thumbs are doing, each from -1 to 1. */
    public static final class Input {
        public double forward;
        public double side;
        public double lift;
        public double pan;
        public double tilt;
        public double zoom;
        public double lean;
    }

    /** The pretend camera. Angles in degrees: yaw to the right of straight ahead, pitch upwards. */
    static final class Rig {
        double x;
        double y;
        double z;
        double yaw;
        double pitch;
        double zoom = 1;
        double roll;

        Rig copy() {
            Rig r = new Rig();
            r.x = x;
            r.y = y;
            r.z = z;
            r.yaw = yaw;
            r.pitch = pitch;
            r.zoom = zoom;
            r.roll = roll;
            return r;
        }
    }

    /** How a finished take went, every part out of 100. */
    public static final class Result {
        public int score;
        public int stars;
        public int place;
        public int framing;
        public int zoom;
        public int smooth;
        /** -1 where the move does not lean. */
        public int level = -1;
        public final List<String> tips = new ArrayList<>();
    }

    static final double COUNTDOWN_SECONDS = 3;
    private static final double SAMPLE_SECONDS = 0.1;
    private static final double WALK = 2.0;
    private static final double RISE = 1.0;
    private static final double PAN = 70;
    private static final double TILT = 50;
    private static final double ZOOM = 0.75;
    private static final double LEAN = 60;
    private static final double PITCH_LIMIT = 85;
    /** Width and height of the picture the framing is judged on. */
    private static final double WIDE = 1600;
    private static final double HIGH = 900;

    public final Move move;
    /** How long a take of this move lasts, long enough to do it at an unhurried pace. */
    public final double seconds;
    /** True to have the lens keep the subject framed as the move wants, so only the feet need attention. */
    public boolean assist;
    private Stage stage = Stage.TRY;
    private double clock;
    private Rig rig;
    private final Input eased = new Input();
    private double zoomWanted;
    private boolean cut;
    private Result result;

    private final List<double[]> taken = new ArrayList<>();
    private final Marks marks;

    public Practice(Move move) {
        this.move = move;
        seconds = duration(move);
        assist = move.track || move.category.toLowerCase(java.util.Locale.ROOT).contains("orbit");
        rig = rig(move.pose(0));
        marks = new Marks();
    }

    public Stage stage() {
        return stage;
    }

    /** How far through the move the subject is, 0 to 1. */
    public double progress() {
        return stage == Stage.TAKE || stage == Stage.DEMO || stage == Stage.REPLAY ? Math.min(1, clock / seconds)
                : stage == Stage.DONE ? 1 : 0;
    }

    public int countdown() {
        return (int) Math.ceil(COUNTDOWN_SECONDS - clock);
    }

    /** True once after the move cut from one shot to another. */
    public boolean takeCut() {
        boolean was = cut;
        cut = false;
        return was;
    }

    public Result result() {
        return result;
    }

    /** Puts the camera where the move starts and counts down to a take. */
    public void record() {
        begin(Stage.COUNTDOWN);
        marks.clear();
        taken.clear();
        result = null;
    }

    /** Plays the move done properly, through the same camera. */
    public void demo() {
        begin(Stage.DEMO);
    }

    public void replay() {
        if (!taken.isEmpty()) {
            begin(Stage.REPLAY);
        }
    }

    /** Back to trying the controls freely, from the start of the move. */
    public void reset() {
        begin(Stage.TRY);
    }

    private void begin(Stage next) {
        stage = next;
        clock = 0;
        rig = rig(move.pose(0));
        zoomWanted = 0;
        cut = false;
        eased.forward = eased.side = eased.lift = eased.pan = eased.tilt = eased.zoom = eased.lean = 0;
    }

    /** One of the zoom buttons: the lens travels there quickly, as the real one does. */
    public void zoomTo(double times) {
        zoomWanted = times;
    }

    public double zoomNow() {
        return rig.zoom;
    }

    public void step(double dt, Input input) {
        double time = Math.max(0, Math.min(0.1, dt));
        if (stage == Stage.COUNTDOWN) {
            clock += time;
            if (clock >= COUNTDOWN_SECONDS) {
                stage = Stage.TAKE;
                clock = 0;
                taken.add(snapshot());
            }
            return;
        }
        if (stage == Stage.DONE) {
            return;
        }
        double before = progress();
        if (stage != Stage.TRY) {
            clock += time;
        }
        Move.Pose target = move.pose(progress());
        boolean jumped = stage != Stage.TRY && jumps(move.pose(before), target);
        cut |= jumped;
        if (stage == Stage.DEMO) {
            rig = rig(target);
            if (clock >= seconds + 1) {
                reset();
            }
        } else if (stage == Stage.REPLAY) {
            rig = recorded(clock);
            if (clock >= seconds) {
                stage = Stage.DONE;
            }
        } else {
            drive(time, input, target);
            if (jumped) {
                rig = rig(target); // a new shot starts from the new place
            }
            if (stage == Stage.TAKE) {
                taken.add(snapshot());
                marks.measure(jumped);
                if (clock >= seconds) {
                    result = marks.result();
                    stage = Stage.DONE;
                }
            }
        }
    }

    /** For the tests: one frame of a take with the camera held exactly on the move. */
    void follow(double dt) {
        double before = progress();
        clock += dt;
        Move.Pose target = move.pose(progress());
        boolean jumped = jumps(move.pose(before), target);
        rig = rig(target);
        taken.add(snapshot());
        marks.measure(jumped);
        if (clock >= seconds) {
            result = marks.result();
            stage = Stage.DONE;
        }
    }

    private void drive(double dt, Input in, Move.Pose target) {
        double ease = Math.min(1, dt * 8);
        eased.forward += (in.forward - eased.forward) * ease;
        eased.side += (in.side - eased.side) * ease;
        eased.lift += (in.lift - eased.lift) * ease;
        eased.pan += (in.pan - eased.pan) * ease;
        eased.tilt += (in.tilt - eased.tilt) * ease;
        eased.zoom += (in.zoom - eased.zoom) * ease;
        eased.lean += (in.lean - eased.lean) * ease;

        double yaw = Math.toRadians(rig.yaw);
        double forward = curve(eased.forward) * WALK * dt;
        double side = curve(eased.side) * WALK * dt;
        rig.x = clamp(rig.x + Math.sin(yaw) * forward + Math.cos(yaw) * side, -14, 14);
        rig.z = clamp(rig.z + Math.cos(yaw) * forward - Math.sin(yaw) * side, -14, 14);
        rig.y = clamp(rig.y + curve(eased.lift) * RISE * dt, 0.1, 5);

        if (in.zoom != 0) {
            zoomWanted = 0;
        }
        if (zoomWanted > 0) {
            double gap = Math.log(zoomWanted / rig.zoom);
            double most = 5 * dt;
            rig.zoom *= Math.exp(clamp(gap, -most, most));
            if (Math.abs(gap) <= most) {
                zoomWanted = 0;
            }
        } else {
            rig.zoom = clamp(rig.zoom * Math.exp(curve(eased.zoom) * ZOOM * dt), 1, 6);
        }
        rig.roll = clamp(rig.roll + curve(eased.lean) * LEAN * dt, -180, 180);

        if (assist) {
            // The move's own composition, kept on the subject from wherever the operator stands.
            Rig wanted = rig(target);
            double turn = wrap(wanted.yaw - heading(wanted, target));
            double lift = wanted.pitch - elevation(wanted, target);
            double follow = Math.min(1, dt * 6);
            rig.yaw = wrap(rig.yaw + wrap(heading(rig, target) + turn - rig.yaw) * follow);
            rig.pitch = clamp(rig.pitch + (elevation(rig, target) + lift - rig.pitch) * follow, -PITCH_LIMIT,
                    PITCH_LIMIT);
        } else {
            // A long lens turns more gently, so it stays as easy to aim as a wide one.
            double gentle = 1 / Math.sqrt(rig.zoom);
            rig.yaw = wrap(rig.yaw + curve(eased.pan) * PAN * gentle * dt);
            rig.pitch = clamp(rig.pitch + curve(eased.tilt) * TILT * gentle * dt, -PITCH_LIMIT, PITCH_LIMIT);
        }

        // Nobody walks through the subject.
        if (rig.y > 0.3 && rig.y < 1.9 * target.size) {
            double dx = rig.x - target.subjectX;
            double dz = rig.z - target.subjectZ;
            double away = Math.hypot(dx, dz);
            if (away < 0.45 && away > 1e-6) {
                rig.x = target.subjectX + dx / away * 0.45;
                rig.z = target.subjectZ + dz / away * 0.45;
            }
        }
    }

    private static double heading(Rig from, Move.Pose subject) {
        return Math.toDegrees(Math.atan2(subject.subjectX - from.x, subject.subjectZ - from.z));
    }

    private static double elevation(Rig from, Move.Pose subject) {
        double away = Math.hypot(subject.subjectX - from.x, subject.subjectZ - from.z);
        return Math.toDegrees(Math.atan2(1.1 * subject.size - from.y, away));
    }

    private static double curve(double v) {
        return Math.signum(v) * Math.pow(Math.min(1, Math.abs(v)), 1.5);
    }

    private static double clamp(double v, double low, double high) {
        return Math.max(low, Math.min(high, v));
    }

    static double wrap(double degrees) {
        double d = degrees % 360;
        return d > 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** The camera as the move wants it. */
    static Rig rig(Move.Pose pose) {
        Rig r = new Rig();
        r.x = pose.camX;
        r.y = pose.camY;
        r.z = pose.camZ;
        double dx = pose.aimX - pose.camX;
        double dy = pose.aimY - pose.camY;
        double dz = pose.aimZ - pose.camZ;
        double flat = Math.hypot(dx, dz);
        r.yaw = flat < 1e-3 ? 0 : Math.toDegrees(Math.atan2(dx, dz));
        r.pitch = clamp(Math.toDegrees(Math.atan2(dy, flat)), -PITCH_LIMIT, PITCH_LIMIT);
        r.zoom = pose.zoom;
        r.roll = pose.roll;
        return r;
    }

    /** The scene at this moment as seen through {@code camera}. */
    private static Move.Pose through(Move.Pose scene, Rig camera) {
        Move.Pose pose = new Move.Pose();
        pose.subjectX = scene.subjectX;
        pose.subjectZ = scene.subjectZ;
        pose.size = scene.size;
        pose.facing = scene.facing;
        pose.walked = scene.walked;
        pose.cover = scene.cover;
        pose.blur = scene.blur;
        pose.camX = camera.x;
        pose.camY = camera.y;
        pose.camZ = camera.z;
        double yaw = Math.toRadians(camera.yaw);
        double pitch = Math.toRadians(camera.pitch);
        pose.aimX = camera.x + Math.sin(yaw) * Math.cos(pitch);
        pose.aimY = camera.y + Math.sin(pitch);
        pose.aimZ = camera.z + Math.cos(yaw) * Math.cos(pitch);
        pose.zoom = camera.zoom;
        pose.roll = camera.roll;
        return pose;
    }

    /** What the operator's camera sees now. */
    public Move.Pose view() {
        return through(move.pose(progress()), rig);
    }

    /** What it should be seeing now, through the same kind of lens. */
    public Move.Pose wanted() {
        Move.Pose scene = move.pose(progress());
        return through(scene, rig(scene));
    }

    private double[] snapshot() {
        return new double[] {clock, rig.x, rig.y, rig.z, rig.yaw, rig.pitch, rig.zoom, rig.roll};
    }

    private Rig recorded(double at) {
        int low = 0;
        while (low < taken.size() - 1 && taken.get(low + 1)[0] <= at) {
            low++;
        }
        double[] a = taken.get(low);
        Rig r = new Rig();
        r.x = a[1];
        r.y = a[2];
        r.z = a[3];
        r.yaw = a[4];
        r.pitch = a[5];
        r.zoom = a[6];
        r.roll = a[7];
        return r;
    }

    private static boolean jumps(Move.Pose a, Move.Pose b) {
        Rig from = rig(a);
        Rig to = rig(b);
        return Math.hypot(to.x - from.x, to.z - from.z) > 0.5 || Math.abs(wrap(to.yaw - from.yaw)) > 25
                || Math.abs(to.pitch - from.pitch) > 20;
    }

    private static double duration(Move move) {
        int count = 200;
        double walk = 0;
        double rise = 0;
        double pan = 0;
        double tilt = 0;
        Rig last = rig(move.pose(0));
        Move.Pose before = move.pose(0);
        for (int i = 1; i <= count; i++) {
            Move.Pose pose = move.pose(i / (double) count);
            Rig now = rig(pose);
            // A sudden snap, such as the crash zoom's reframe, is not something to pace the take by.
            if (!jumps(before, pose) && Math.abs(now.pitch - last.pitch) < 3.5
                    && Math.abs(wrap(now.yaw - last.yaw)) < 3.5) {
                walk = Math.max(walk, Math.hypot(now.x - last.x, now.z - last.z) * count);
                rise = Math.max(rise, Math.abs(now.y - last.y) * count);
                pan = Math.max(pan, Math.abs(wrap(now.yaw - last.yaw)) * count);
                tilt = Math.max(tilt, Math.abs(now.pitch - last.pitch) * count);
            }
            last = now;
            before = pose;
        }
        double needed = Math.max(Math.max(walk / 1.1, rise / 0.55), Math.max(pan / 35, tilt / 25));
        return Math.min(30, Math.max(9, Math.ceil(needed)));
    }

    /** The one thing to do now to get back to the move, or that all is well. */
    public String hint() {
        Move.Pose scene = move.pose(progress());
        Rig want = rig(scene);
        double yaw = Math.toRadians(rig.yaw);
        double dx = want.x - rig.x;
        double dz = want.z - rig.z;
        double ahead = dx * Math.sin(yaw) + dz * Math.cos(yaw);
        double right = dx * Math.cos(yaw) - dz * Math.sin(yaw);
        double up = want.y - rig.y;
        double turn = wrap(want.yaw - rig.yaw);
        double tip = want.pitch - rig.pitch;
        double zoom = Math.log(want.zoom / rig.zoom);
        double lean = wrap(want.roll - rig.roll);
        // Each error as a share of what is forgiven; the worst one is named.
        double[] size = {Math.abs(ahead) / 0.35, Math.abs(right) / 0.35, Math.abs(up) / 0.25,
            assist ? 0 : Math.abs(turn) / 7, assist ? 0 : Math.abs(tip) / 6, Math.abs(zoom) / 0.18,
            Math.abs(lean) / 9};
        String[] say = {ahead > 0 ? "Walk forward" : "Step back", right > 0 ? "Step right" : "Step left",
            up > 0 ? "Raise the camera" : "Lower the camera", turn > 0 ? "Aim right" : "Aim left",
            tip > 0 ? "Aim up" : "Aim down", zoom > 0 ? "Zoom in" : "Zoom out",
            lean > 0 ? "Lean right" : "Lean left"};
        int worst = 0;
        for (int i = 1; i < size.length; i++) {
            if (size[i] > size[worst]) {
                worst = i;
            }
        }
        return size[worst] <= 1 ? "On target \u2713" : say[worst];
    }

    /**
     * Measures a take against the move, and also against doing nothing at all: what a still camera already
     * gets right counts for little, so only doing the move earns the score.
     */
    private final class Marks {
        private final double[] got = new double[5];
        private final double[] idle = new double[5];
        private int count;
        private double next;
        private Rig previous;
        private Rig previousWant;
        private double[] speed;
        private double[] wantSpeed;
        private double rough;
        private int roughCount;
        private boolean leans;
        private double ahead;
        private double aside;
        private double high;
        private double turned;
        private double tipped;
        private double zoomed;

        void clear() {
            for (int i = 0; i < 5; i++) {
                got[i] = idle[i] = 0;
            }
            count = roughCount = 0;
            next = 0.3;
            previous = previousWant = null;
            speed = wantSpeed = null;
            rough = ahead = aside = high = turned = tipped = zoomed = 0;
            leans = false;
        }

        void measure(boolean jumped) {
            if (jumped) {
                previous = null;
                speed = null;
                next = clock + 0.3;
                return;
            }
            if (clock < next) {
                return;
            }
            double span = previous == null ? SAMPLE_SECONDS : SAMPLE_SECONDS + Math.max(0, clock - next);
            next = clock + SAMPLE_SECONDS;
            Move.Pose scene = move.pose(progress());
            Rig want = rig(scene);
            Rig start = rig(move.pose(0));
            count++;
            score(rig, want, scene, got);
            score(start, want, scene, idle);
            leans |= Math.abs(want.roll) > 1;

            // Jerkiness: changes of speed beyond those the move itself asks for.
            if (previous != null) {
                double[] mine = velocity(previous, rig, span);
                double[] theirs = velocity(previousWant, want, span);
                if (speed != null) {
                    rough += Math.max(0, change(mine, speed) - change(theirs, wantSpeed) - 0.35);
                    roughCount++;
                }
                speed = mine;
                wantSpeed = theirs;
            }
            previous = rig.copy();
            previousWant = want;

            double dx = rig.x - want.x;
            double dz = rig.z - want.z;
            Rig soon = rig(move.pose(Math.min(1, progress() + 0.03)));
            double mx = soon.x - want.x;
            double mz = soon.z - want.z;
            double moving = Math.hypot(mx, mz);
            if (moving > 0.01) {
                ahead += (dx * mx + dz * mz) / moving;
            }
            double yaw = Math.toRadians(want.yaw);
            aside += dx * Math.cos(yaw) - dz * Math.sin(yaw);
            high += rig.y - want.y;
            turned += wrap(rig.yaw - want.yaw);
            tipped += rig.pitch - want.pitch;
            zoomed += Math.log(rig.zoom / want.zoom);
        }

        private double[] velocity(Rig a, Rig b, double span) {
            return new double[] {(b.x - a.x) / span, (b.y - a.y) / span, (b.z - a.z) / span,
                wrap(b.yaw - a.yaw) / span, (b.pitch - a.pitch) / span};
        }

        private double change(double[] a, double[] b) {
            double moved = Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
            return moved / 1.5 + Math.hypot(a[3] - b[3], a[4] - b[4]) / 60;
        }

        /** Adds this moment's {place, framing, zoom, level} marks for {@code camera} to {@code sum}. */
        private void score(Rig camera, Rig want, Move.Pose scene, double[] sum) {
            double off = Math.sqrt(Math.pow(camera.x - want.x, 2) + Math.pow(camera.y - want.y, 2)
                    + Math.pow(camera.z - want.z, 2));
            sum[0] += mark(off, 0.3, 1.5);
            sum[1] += framing(camera, want, scene);
            sum[2] += mark(Math.abs(Math.log(camera.zoom / want.zoom)), 0.12, 0.6);
            sum[3] += mark(Math.abs(wrap(camera.roll - want.roll)), 5, 30);
        }

        private double framing(Rig camera, Rig want, Move.Pose scene) {
            float[] should = seen(through(scene, want), scene);
            if (should != null && should[0] > 0 && should[0] < WIDE && should[1] > 0 && should[1] < HIGH) {
                float[] is = seen(through(scene, camera), scene);
                return is == null ? 0 : mark(Math.hypot(is[0] - should[0], is[1] - should[1]) / WIDE, 0.07, 0.35);
            }
            // The subject is not the point of this moment: judge the direction of the lens.
            return mark(Math.hypot(wrap(camera.yaw - want.yaw), camera.pitch - want.pitch), 5, 25);
        }

        private float[] seen(Move.Pose pose, Move.Pose scene) {
            Lens lens = new Lens(pose, WIDE, HIGH);
            double[] point = lens.view(scene.subjectX, 1.1 * scene.size, scene.subjectZ);
            return point[2] < Lens.NEAR ? null : lens.screen(point);
        }

        private double mark(double error, double free, double span) {
            return clamp(1 - (error - free) / span, 0, 1);
        }

        Result result() {
            Result r = new Result();
            int n = Math.max(1, count);
            double smooth = clamp(1 - rough / Math.max(1, roughCount) / 0.5, 0, 1);
            double[] part = {got[0] / n, got[1] / n, got[2] / n, leans ? got[3] / n : 1, smooth};
            double[] base = {0.4, 0.35, 0.2, leans ? 0.3 : 0};
            double total = 0;
            double weights = 0;
            int weakest = 0;
            double lost = 0;
            for (int i = 0; i < 4; i++) {
                // What standing still already achieves is not to the operator's credit.
                double demand = 0.12 + (1 - idle[i] / n);
                double weight = base[i] * demand;
                total += weight * part[i];
                weights += weight;
                if (weight * (1 - part[i]) > lost) {
                    lost = weight * (1 - part[i]);
                    weakest = i;
                }
            }
            double share = total / weights;
            if (idle[0] / n < 0.6) {
                share *= 0.5 + 0.5 * part[0]; // a move that is walked has to be walked
            }
            share *= 0.8 + 0.2 * smooth;
            r.score = (int) Math.round(100 * share);
            r.stars = r.score >= 88 ? 3 : r.score >= 72 ? 2 : r.score >= 55 ? 1 : 0;
            r.place = (int) Math.round(100 * part[0]);
            r.framing = (int) Math.round(100 * part[1]);
            r.zoom = (int) Math.round(100 * part[2]);
            r.level = leans ? (int) Math.round(100 * part[3]) : -1;
            r.smooth = (int) Math.round(100 * part[4]);
            if (smooth < 0.75 && lost < 0.05) {
                weakest = 4;
            }
            if (r.stars == 3) {
                r.tips.add("Lovely take. Now try it with the real camera.");
            } else {
                r.tips.add(tip(weakest, n));
            }
            if (weakest != 4 && part[4] < 0.75) {
                r.tips.add(tip(4, n));
            }
            return r;
        }

        private String tip(int weakest, int n) {
            switch (weakest) {
                case 0:
                    double along = ahead / n;
                    double across = aside / n;
                    double height = high / n;
                    if (Math.abs(height) > Math.max(Math.abs(along), Math.abs(across))) {
                        return height > 0 ? "Hold the camera lower." : "Hold the camera higher.";
                    }
                    if (Math.abs(along) >= Math.abs(across)) {
                        return along < 0 ? "You fell behind the move: set off sooner and keep pace."
                                : "You ran ahead of the move: take it more slowly.";
                    }
                    return across > 0 ? "You drifted to the right of the route." : "You drifted to the left of the route.";
                case 1:
                    if (Math.abs(turned) >= Math.abs(tipped)) {
                        return turned > 0 ? "The lens pointed too far right." : "The lens pointed too far left.";
                    }
                    return tipped > 0 ? "The lens pointed too high." : "The lens pointed too low.";
                case 2:
                    return zoomed > 0 ? "You zoomed in too far or too early." : "Zoom in more, and in time with the move.";
                case 3:
                    return "Lean the picture as much as the move does, and no more.";
                default:
                    return "Ease the sticks in and out: the take was jerky.";
            }
        }
    }
}
