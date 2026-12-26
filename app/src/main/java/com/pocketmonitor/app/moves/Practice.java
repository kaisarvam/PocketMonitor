package com.pocketmonitor.app.moves;

import com.pocketmonitor.app.SoftStick;
import com.pocketmonitor.app.protocol.CameraSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * A move rehearsed on a pretend camera: the operator walks, raises, aims and zooms it while the demo subject
 * acts its part, and is measured against the move as the tutorial shows it. Nothing here touches the real
 * camera or the screen, so all of it runs in tests.
 */
public final class Practice {
    public enum Stage { TRY, COUNTDOWN, TAKE, DEMO, REPLAY, DONE }

    /**
     * What the hands and feet are doing, each from -1 to 1. Zoom, pan and tilt are the two sticks of the app's
     * shooting screen; the rest is the operator's own body, which only practice needs a control for.
     */
    public static final class Input {
        public double zoom;
        public double pan;
        public double tilt;
        public double forward;
        public double side;
        public double lift;
        /** Turning on the spot, to the right. */
        public double turn;
        /** Tipping the whole camera up in the hand. */
        public double tip;
        /** Leaning the whole camera to the right. */
        public double twist;
    }

    /** The camera's settings as the operator has made them, which decide how it behaves. */
    public static final class Setup {
        public String mode = "Video";
        /** Numbered as in {@code CameraSettings.GIMBAL_ACTIONS}: follow, tilt locked, FPV, direction lock. */
        public int follow = 2;
        /** Fast, default or slow: 6, 7, 8. */
        public int speed = 7;
        /** The joystick's top speed in percent, as in the Gimbal panel. */
        public int top = 25;
        /** True after "Center back": the lens faces the operator. */
        public boolean back;
        public int zoom = 1;
        public boolean track;

        /** True if every setting is what the move asks for. */
        public boolean suits(Move move) {
            for (int row = 0; row < ROWS; row++) {
                if (problem(move, row) != null) {
                    return false;
                }
            }
            return true;
        }

        /** Why the setting in {@code row} would spoil {@code move}, or null if it is right. */
        public String problem(Move move, int row) {
            switch (row) {
                case 0:
                    return mode.equals(move.mode) ? null : "This move is filmed in " + move.mode + ".";
                case 1:
                    if (follow == move.follow) {
                        return null;
                    }
                    String wrong = follow == 5 ? "The lens would not turn when you do."
                            : follow == 4 ? "Every lean and shake of your hand would show."
                            : follow == 3 ? "Tipping the camera would not tip the lens."
                            : "The lens would drift with your hand.";
                    return wrong + " Use " + followName(move.follow) + ".";
                case 2:
                    return speed == move.speed ? null : (speed == 6 ? "The head would rush to follow you."
                            : speed == 8 ? "The head would lag too far behind you."
                            : move.speed == 8 ? "The head would follow too briskly." : "The head would lag behind you.")
                            + " Use " + speedName(move.speed) + ".";
                case 3:
                    int needed = topNeeded(move);
                    return top < needed ? "The stick would be too slow for this move: use at least " + needed + "%."
                            : top > needed + 25 ? "So fast a stick is hard to keep smooth: use about " + needed + "%."
                            : null;
                case 4:
                    return back == move.selfie ? null : move.selfie ? "The lens must face you: tap Center back."
                            : "The lens would be facing you: tap Center front.";
                case 5:
                    return zoom == move.zoom ? null : "The move starts on " + move.zoom + "\u00d7.";
                default:
                    return track == move.track ? null : move.track
                            ? "Without tracking you would have to aim by hand while you move."
                            : "Tracking would fight the way this move aims: leave it off.";
            }
        }
    }

    public static final int ROWS = 7;

    static String followName(int follow) {
        return follow == 3 ? "Tilt locked" : follow == 4 ? "FPV" : follow == 5 ? "Direction lock" : "Follow";
    }

    static String speedName(int speed) {
        return speed == 6 ? "Fast" : speed == 8 ? "Slow" : "Default";
    }

    /** How long the head takes to catch up with most of a turn of the handle. */
    static double catchUp(int speed) {
        return speed == 6 ? 0.2 : speed == 8 ? 1.1 : 0.55;
    }

    /** Degrees a second with the stick pushed to its edge, at {@code top} percent. */
    public static double stickRate(int top) {
        return FULL_PAN * top / 100.0;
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
    private static final double TURN = 75;
    private static final double TIP = 45;
    private static final double LEAN = 60;
    /** The camera's full stick speed, roughly; the app's joystick top speed is a share of it. */
    private static final double FULL_PAN = 180;
    /** The reach of the gimbal either way from the handle: the travel the app itself allows. */
    static final double PAN_LOW = CameraSettings.PAN_LOW;
    static final double PAN_HIGH = CameraSettings.PAN_HIGH;
    static final double TILT_LOW = CameraSettings.TILT_LOW;
    static final double TILT_HIGH = CameraSettings.TILT_HIGH;
    /** How fast the Center buttons swing the head, in degrees a second. */
    private static final double CENTRE_RATE = 140;
    static final double MAX_ZOOM = 18;
    /** The app's zoom: seconds for the stick pushed fully to cover 1-18x, and for a button per tripling. */
    private static final double STICK_SECONDS = 14;
    private static final double BUTTON_SECONDS = 4;
    private static final double SOFTNESS = 0.45;
    private static final double PITCH_LIMIT = 85;
    /** Width and height of the picture the framing is judged on. */
    private static final double WIDE = 1600;
    private static final double HIGH = 900;

    public final Move move;
    /** How long a take of this move lasts, long enough to do it at an unhurried pace. */
    public final double seconds;
    public final Setup setup = new Setup();
    /** True once the camera has been told to follow the subject. */
    public boolean tracking;
    /** True to have the operator's body turn to keep facing the subject, as people do when circling. */
    public boolean faceSubject;
    private Stage stage = Stage.TRY;
    private double clock;
    private Rig rig;
    /** The handle in the operator's hand: heading, tip and lean. */
    private double bodyYaw;
    private double bodyPitch;
    private double bodyRoll;
    /** How much of the handle's turning the head has still to follow. */
    private double oweYaw;
    private double owePitch;
    private final Input eased = new Input();
    /** The app's own joystick: its top speed, soft start and braking near the ends. */
    private final SoftStick gimbal = new SoftStick();
    private boolean centring;
    private double stickZoom;
    /** Where the zoom is being taken by a button or the slider, 0 for nowhere. */
    private double glideTo;
    private double glideFrom;
    private double glideTime;
    private double glideLasts;
    private double slideTo;
    private boolean cut;
    private Result result;
    private final Input shownByDemo = new Input();

    private final List<double[]> taken = new ArrayList<>();
    private final Marks marks;

    public Practice(Move move) {
        this.move = move;
        seconds = duration(move);
        faceSubject = !move.selfie && move.category.toLowerCase(java.util.Locale.ROOT).contains("orbit");
        marks = new Marks();
        ready();
    }

    /** Stands the operator on the first mark with the camera as set up: centred, on the chosen zoom. */
    public void ready() {
        stage = Stage.TRY;
        clock = 0;
        Move.Pose start = move.pose(0);
        rig = rig(start);
        bodyYaw = bodyYaw(rig);
        bodyPitch = 0;
        bodyRoll = 0;
        rig.yaw = wrap(bodyYaw + (setup.back ? 180 : 0));
        rig.pitch = 0;
        rig.roll = 0;
        rig.zoom = setup.zoom;
        tracking &= setup.track; // the box is drawn by hand, as on the real screen
        still();
    }

    private void still() {
        oweYaw = owePitch = 0;
        glideTo = slideTo = stickZoom = 0;
        cut = false;
        centring = false;
        gimbal.stop();
        eased.zoom = eased.pan = eased.tilt = eased.forward = eased.side = 0;
        eased.lift = eased.turn = eased.tip = eased.twist = 0;
    }

    /** Which way the operator faces for a camera aimed like {@code aimed}. */
    private double bodyYaw(Rig aimed) {
        return wrap(aimed.yaw - (move.selfie ? 180 : 0));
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

    /** Puts the operator back on the first mark, keeping the aim and zoom made, and counts down to a take. */
    public void record() {
        if (stage != Stage.TRY) {
            ready();
        }
        double pan = pan();
        double tilt = tilt();
        Move.Pose start = move.pose(0);
        Rig mark = rig(start);
        rig.x = mark.x;
        rig.y = mark.y;
        rig.z = mark.z;
        bodyYaw = bodyYaw(mark);
        rig.yaw = wrap(bodyYaw + pan);
        rig.pitch = clamp(bodyPitch + tilt, -PITCH_LIMIT, PITCH_LIMIT);
        still();
        stage = Stage.COUNTDOWN;
        clock = 0;
        marks.clear();
        taken.clear();
        result = null;
    }

    /** Plays the move done properly, showing what the sticks and feet would be doing. */
    public void demo() {
        ready();
        stage = Stage.DEMO;
    }

    public void replay() {
        if (!taken.isEmpty()) {
            stage = Stage.REPLAY;
            clock = 0;
            still();
        }
    }

    /** Back to trying the controls freely, from the start of the move. */
    public void reset() {
        ready();
    }

    /** One of the zoom buttons, which as in the app takes four seconds for each tripling. */
    public void zoomTo(double times) {
        glideFrom = rig.zoom;
        glideTo = times;
        glideTime = 0;
        glideLasts = Math.max(0.8, Math.abs(Math.log(times / rig.zoom)) / Math.log(3) * BUTTON_SECONDS);
        slideTo = 0;
    }

    /** The zoom bar, which follows the finger almost at once. */
    public void slideTo(double times) {
        slideTo = clamp(times, 1, MAX_ZOOM);
        glideTo = 0;
    }

    /** "Center front" or "Center back": the head swings to face away from or towards the operator. */
    public void center(boolean back) {
        setup.back = back;
        centring = true;
        gimbal.stop();
        oweYaw = owePitch = 0;
    }

    /** True while the head is still on its way after a Center button. */
    public boolean centring() {
        return centring;
    }

    /** Where the head is turned and tipped compared with the handle, as the app's range bars show. */
    public double pan() {
        double pan = wrap(rig.yaw - bodyYaw);
        return pan < -145 ? pan + 360 : pan;
    }

    public double tilt() {
        return rig.pitch - bodyPitch;
    }

    /** Which way the person holding the camera faces. */
    double heading() {
        return bodyYaw;
    }

    /** The demo's sticks and feet at this moment. */
    public Input demonstrated() {
        return shownByDemo;
    }

    public double zoomNow() {
        return rig.zoom;
    }

    public void step(double dt, Input input) {
        double time = Math.max(0, Math.min(0.1, dt));
        if (stage == Stage.COUNTDOWN) {
            clock += time;
            drive(time, input, move.pose(0)); // the last moment to frame the shot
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
            show(rig(move.pose(before)), rig(target), time);
            rig = rig(target);
            if (!aimsByStick(move.first) && !aimsByStick(move.second)) {
                bodyYaw = bodyYaw(rig); // otherwise the person stands still and the head turns, as the bars show
            }
            bodyPitch = rig.pitch - clamp(rig.pitch, TILT_LOW, TILT_HIGH);
            if (clock >= seconds + 1) {
                ready();
            }
        } else if (stage == Stage.REPLAY) {
            rig = recorded(clock);
            if (clock >= seconds) {
                stage = Stage.DONE;
            }
        } else {
            drive(time, input, target);
            if (jumped) {
                place(rig(target)); // a new shot starts from the new place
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

    /** For the tests: one frame of a take with the camera exactly where the move wants it. */
    void follow(double dt) {
        if (stage != Stage.TAKE) {
            return;
        }
        double before = progress();
        clock += dt;
        Move.Pose target = move.pose(progress());
        boolean jumped = jumps(move.pose(before), target);
        cut |= jumped;
        place(rig(target));
        taken.add(snapshot());
        marks.measure(jumped);
        if (clock >= seconds) {
            result = marks.result();
            stage = Stage.DONE;
        }
    }

    /**
     * Where the subject's head and feet are on a picture {@code wide} by {@code high}, as {x, top, x, bottom},
     * or null when they are behind the lens.
     */
    float[] subjectBox(double wide, double high) {
        Move.Pose pose = view();
        Lens lens = new Lens(pose, wide, high);
        double[] head = lens.view(pose.subjectX, 1.75 * pose.size, pose.subjectZ);
        double[] feet = lens.view(pose.subjectX, 0, pose.subjectZ);
        if (head[2] < Lens.NEAR || feet[2] < Lens.NEAR) {
            return null;
        }
        float[] a = lens.screen(head);
        float[] b = lens.screen(feet);
        return new float[] {a[0], a[1], b[0], b[1]};
    }

    private void place(Rig at) {
        rig = at;
        bodyYaw = bodyYaw(at);
        bodyPitch = at.pitch - clamp(at.pitch, TILT_LOW, TILT_HIGH);
        oweYaw = owePitch = 0;
    }

    /** What the sticks would show for the change from {@code a} to {@code b}. */
    private void show(Rig a, Rig b, double dt) {
        double span = Math.max(1e-3, dt);
        boolean pans = aimsByStick(move.first) || aimsByStick(move.second);
        double turn = wrap(b.yaw - a.yaw) / span;
        double tilt = (b.pitch - a.pitch) / span;
        shownByDemo.pan = pans ? push(turn, stickRate(setup.top)) : 0;
        shownByDemo.tilt = push(tilt, stickRate(setup.top));
        shownByDemo.turn = pans || move.track ? 0 : push(turn, TURN);
        shownByDemo.zoom = push(Math.log(b.zoom / a.zoom) / span, Math.log(MAX_ZOOM) / STICK_SECONDS);
        double yaw = Math.toRadians(bodyYaw(a));
        double vx = (b.x - a.x) / span;
        double vz = (b.z - a.z) / span;
        shownByDemo.forward = push(vx * Math.sin(yaw) + vz * Math.cos(yaw), WALK);
        shownByDemo.side = push(vx * Math.cos(yaw) - vz * Math.sin(yaw), WALK);
        shownByDemo.lift = push((b.y - a.y) / span, RISE);
    }

    private static boolean aimsByStick(Move.Key key) {
        return key == Move.Key.PAN_LEFT || key == Move.Key.PAN_RIGHT || key == Move.Key.FLICK_RIGHT;
    }

    /** How far a stick is pushed to move at {@code rate}, where its edge gives {@code most}. */
    private static double push(double rate, double most) {
        return Math.signum(rate) * Math.sqrt(Math.min(1, Math.abs(rate) / most));
    }

    private void drive(double dt, Input in, Move.Pose target) {
        // Feet and hand: a person starts and stops quickly, but not instantly.
        double ease = Math.min(1, dt * 8);
        eased.forward += (in.forward - eased.forward) * ease;
        eased.side += (in.side - eased.side) * ease;
        eased.lift += (in.lift - eased.lift) * ease;
        eased.turn += (in.turn - eased.turn) * ease;
        eased.tip += (in.tip - eased.tip) * ease;
        eased.twist += (in.twist - eased.twist) * ease;
        // The gimbal stick goes through the app's own code, then is squared as the camera squares it.
        gimbal.speed(setup.top);
        gimbal.push(tracking || centring ? 0 : in.pan, tracking || centring ? 0 : in.tilt);
        boolean steering = gimbal.step(dt, (float) pan(), (float) tilt());

        double yaw = Math.toRadians(bodyYaw);
        double forward = body(eased.forward) * WALK * dt;
        double side = body(eased.side) * WALK * dt;
        rig.x = clamp(rig.x + Math.sin(yaw) * forward + Math.cos(yaw) * side, -14, 14);
        rig.z = clamp(rig.z + Math.cos(yaw) * forward - Math.sin(yaw) * side, -14, 14);
        rig.y = clamp(rig.y + body(eased.lift) * RISE * dt, 0.1, 5);

        double turned = body(eased.turn) * TURN * dt;
        if (faceSubject && in.turn == 0) {
            double aside = wrap(heading(rig, target) - bodyYaw);
            turned = clamp(aside, -TURN * dt, TURN * dt);
        }
        double tipped = clamp(bodyPitch + body(eased.tip) * TIP * dt, -80, 80) - bodyPitch;
        bodyYaw = wrap(bodyYaw + turned);
        bodyPitch += tipped;
        bodyRoll = clamp(bodyRoll + body(eased.twist) * LEAN * dt, -180, 180);

        // What the head does about the handle moving is the whole difference between the follow modes.
        int follow = setup.follow;
        if (follow != 5) {
            oweYaw += turned;
        }
        if (follow == 2 || follow == 4) {
            owePitch += tipped;
        }
        double caught = 1 - Math.exp(-dt / catchUp(setup.speed));
        rig.yaw += oweYaw * caught;
        rig.pitch += owePitch * caught;
        oweYaw -= oweYaw * caught;
        owePitch -= owePitch * caught;
        rig.roll += ((follow == 4 ? bodyRoll : 0) - rig.roll) * caught;

        if (centring) {
            double most = CENTRE_RATE * dt;
            double across = (setup.back ? 180 : 0) - pan();
            double up = -tilt();
            rig.yaw += clamp(across, -most, most);
            rig.pitch += clamp(up, -most, most);
            centring = Math.abs(across) > most || Math.abs(up) > most;
        } else if (tracking) {
            // The move's own composition, held on the subject from wherever the operator stands.
            Rig wanted = rig(target);
            double turn = wrap(wanted.yaw - heading(wanted, target));
            double lift = wanted.pitch - elevation(wanted, target);
            double pull = Math.min(1, dt * 5);
            rig.yaw += wrap(heading(rig, target) + turn - rig.yaw) * pull;
            rig.pitch += (elevation(rig, target) + lift - rig.pitch) * pull;
        } else if (steering) {
            double most = FULL_PAN * dt;
            rig.yaw += gimbal.x * Math.abs(gimbal.x) * most;
            rig.pitch += gimbal.y * Math.abs(gimbal.y) * most;
        }

        // The head cannot go past the ends of its reach from the handle.
        double pan = clamp(pan(), PAN_LOW, PAN_HIGH);
        rig.yaw = wrap(bodyYaw + pan);
        rig.pitch = clamp(clamp(rig.pitch, bodyPitch + TILT_LOW, bodyPitch + TILT_HIGH), -PITCH_LIMIT, PITCH_LIMIT);

        zoom(dt, in.zoom);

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

    /** The app's zoom, with its own pace for the stick, the buttons and the bar. */
    private void zoom(double dt, double stick) {
        if (stick != 0) {
            glideTo = slideTo = 0;
        }
        double wanted = Math.log(MAX_ZOOM) / STICK_SECONDS * stick * Math.abs(stick);
        stickZoom += (wanted - stickZoom) * Math.min(1, dt / SOFTNESS);
        if (glideTo > 0) {
            glideTime += dt;
            double t = Math.min(1, glideTime / glideLasts);
            rig.zoom = glideFrom * Math.pow(glideTo / glideFrom, t * t * (3 - 2 * t));
            glideTo = t >= 1 ? 0 : glideTo;
        } else if (slideTo > 0) {
            rig.zoom *= Math.exp(Math.log(slideTo / rig.zoom) * Math.min(1, dt / SOFTNESS));
        } else {
            rig.zoom = clamp(rig.zoom * Math.exp(stickZoom * dt), 1, MAX_ZOOM);
        }
    }

    private static double body(double v) {
        return Math.signum(v) * Math.pow(Math.min(1, Math.abs(v)), 1.5);
    }

    private static double heading(Rig from, Move.Pose subject) {
        return Math.toDegrees(Math.atan2(subject.subjectX - from.x, subject.subjectZ - from.z));
    }

    private static double elevation(Rig from, Move.Pose subject) {
        double away = Math.hypot(subject.subjectX - from.x, subject.subjectZ - from.z);
        return Math.toDegrees(Math.atan2(1.1 * subject.size - from.y, away));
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
        double zoom = 0;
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
                double closer = Math.abs(Math.log(now.zoom / last.zoom));
                if (closer < 0.05) { // a sudden snap is the zoom bar's job
                    zoom = Math.max(zoom, closer * count);
                }
            }
            last = now;
            before = pose;
        }
        double needed = Math.max(Math.max(walk / 1.1, rise / 0.55),
                Math.max(Math.max(pan / 35, tilt / 25), zoom / 0.17));
        return Math.min(30, Math.max(9, Math.ceil(needed)));
    }

    /** The joystick top speed this move calls for, in the steps of the Gimbal panel. */
    public static int topNeeded(Move move) {
        if (!aimsByStick(move.first) && !aimsByStick(move.second)) {
            return 25;
        }
        double seconds = duration(move);
        double peak = 0;
        for (int i = 1; i <= 200; i++) {
            double turn = Math.abs(wrap(rig(move.pose(i / 200.0)).yaw - rig(move.pose((i - 1) / 200.0)).yaw));
            if (turn < 3.5) {
                peak = Math.max(peak, turn * 200 / seconds);
            }
        }
        // Reached with the stick at about four fifths, leaving a little in hand.
        double percent = peak / 0.64 / FULL_PAN * 100;
        return (int) Math.max(25, Math.min(60, Math.ceil(percent / 5) * 5));
    }

    /** How much movement the move needs, in words. */
    public String needs() {
        double walked = 0;
        double low = 9;
        double high = 0;
        double near = 99;
        double far = 0;
        double turned = 0;
        double up = -90;
        double down = 90;
        Rig last = rig(move.pose(0));
        for (int i = 0; i <= 100; i++) {
            Rig now = rig(move.pose(i / 100.0));
            double step = Math.hypot(now.x - last.x, now.z - last.z);
            double swing = Math.abs(wrap(now.yaw - last.yaw));
            walked += step < 1 ? step : 0;
            turned += swing < 25 ? swing : 0;
            low = Math.min(low, now.y);
            high = Math.max(high, now.y);
            near = Math.min(near, now.zoom);
            far = Math.max(far, now.zoom);
            up = Math.max(up, now.pitch);
            down = Math.min(down, now.pitch);
            last = now;
        }
        List<String> parts = new ArrayList<>();
        java.util.Locale us = java.util.Locale.ROOT;
        if (walked > 0.3) {
            parts.add(String.format(us, "walk %.1f m", walked));
        }
        if (high - low > 0.2) {
            parts.add(String.format(us, "move the camera between %.1f and %.1f m high", low, high));
        }
        if (turned > 5) {
            parts.add(String.format(us, "turn the lens %.0f\u00b0", turned));
        }
        if (up - down > 5) {
            parts.add(String.format(us, "tilt it %.0f\u00b0", up - down));
        }
        if (far / near > 1.15) {
            parts.add(String.format(us, "zoom between %.0f and %.0f\u00d7", near, far));
        }
        String words = parts.isEmpty() ? "hold the camera steady" : String.join(", ", parts);
        String text = "In " + (int) seconds + " seconds: " + words + ".";
        if (up > TILT_HIGH || down < TILT_LOW) {
            text += " The head alone tilts only " + (int) -TILT_LOW + "\u00b0 down and " + (int) TILT_HIGH
                    + "\u00b0 up, so tip the whole camera too.";
        }
        if (aimsByStick(move.first) || aimsByStick(move.second)) {
            double rate = turned * 1.3 / seconds;
            int push = (int) Math.round(100 * push(rate, stickRate(Math.max(setup.top, topNeeded(move)))));
            text += " Push the gimbal stick about " + Math.max(20, Math.min(100, push)) + "% of the way.";
        }
        return text;
    }

    /** The one thing to do now to get back to the move, or that all is well. */
    public String hint() {
        if (setup.back != move.selfie) {
            return move.selfie ? "Tap Center back" : "Tap Center front";
        }
        Move.Pose scene = move.pose(progress());
        Rig want = rig(scene);
        double yaw = Math.toRadians(bodyYaw);
        double dx = want.x - rig.x;
        double dz = want.z - rig.z;
        double ahead = dx * Math.sin(yaw) + dz * Math.cos(yaw);
        double right = dx * Math.cos(yaw) - dz * Math.sin(yaw);
        double up = want.y - rig.y;
        double turn = wrap(want.yaw - rig.yaw);
        double tip = want.pitch - rig.pitch;
        double zoom = Math.log(want.zoom / rig.zoom);
        double lean = wrap(want.roll - rig.roll);
        boolean stick = aimsByStick(move.first) || aimsByStick(move.second);
        boolean reach = want.pitch - bodyPitch > TILT_HIGH || want.pitch - bodyPitch < TILT_LOW;
        // Each error as a share of what is forgiven; the worst one is named.
        double[] size = {Math.abs(ahead) / 0.35, Math.abs(right) / 0.35, Math.abs(up) / 0.25,
            tracking ? 0 : Math.abs(turn) / 7, tracking ? 0 : Math.abs(tip) / 6, Math.abs(zoom) / 0.18,
            Math.abs(lean) / 9};
        String[] say = {ahead > 0 ? "Walk forward" : "Step back", right > 0 ? "Step right" : "Step left",
            up > 0 ? "Raise the camera" : "Lower the camera",
            (stick ? "Gimbal stick " : "Turn your body ") + (turn > 0 ? "right" : "left"),
            (reach ? "Tip the camera " : "Gimbal stick ") + (tip > 0 ? "up" : "down"),
            "Zoom stick " + (zoom > 0 ? "up" : "down"), "Lean " + (lean > 0 ? "right" : "left")};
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
