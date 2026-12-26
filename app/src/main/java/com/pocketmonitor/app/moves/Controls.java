package com.pocketmonitor.app.moves;

import java.util.ArrayList;
import java.util.List;

/**
 * What the hands do in the app to film a move, one touch at a time. Positions are on a 1440 × 900 drawing of
 * the shooting screen, laid out like the real one.
 */
public final class Controls {
    public enum Gesture {
        TAP, HOLD, DRAG_BOX, WAIT
    }

    /** What is on the drawn screen after a touch. */
    public static final class State {
        public String mode = "Video";
        public boolean sheet;
        public int follow = 2;
        public int speed = 7;
        /** The joystick's top speed in percent. */
        public int top = 25;
        public int zoom = 1;
        public boolean tracking;
        public boolean recording;

        State copy() {
            State s = new State();
            s.mode = mode;
            s.sheet = sheet;
            s.follow = follow;
            s.speed = speed;
            s.top = top;
            s.zoom = zoom;
            s.tracking = tracking;
            s.recording = recording;
            return s;
        }
    }

    public static final class Action {
        public final Gesture gesture;
        public final float x;
        public final float y;
        /** For a held stick: which way it is pushed. */
        public final float dx;
        public final float dy;
        public final String text;
        /** The screen while the finger is on its way, and once it has touched. */
        public final State before;
        public final State after;

        Action(Gesture gesture, float x, float y, float dx, float dy, String text, State before, State after) {
            this.gesture = gesture;
            this.x = x;
            this.y = y;
            this.dx = dx;
            this.dy = dy;
            this.text = text;
            this.before = before;
            this.after = after;
        }

        public double seconds() {
            return gesture == Gesture.HOLD || gesture == Gesture.WAIT ? 3.6 : 2.4;
        }
    }

    static final String[] MODES = {"Video", "Photo", "Live Photo", "Low-Light", "Slow Motion", "Timelapse",
        "Hyperlapse"};
    static final float[] MODE_X = {355, 450, 559, 683, 813, 942, 1067};

    private final List<Action> list = new ArrayList<>();
    private State state = new State();

    private Controls() {
    }

    private interface Change {
        void apply(State state);
    }

    private void add(Gesture gesture, float x, float y, float dx, float dy, String text, Change change) {
        State before = state;
        state = before.copy();
        if (change != null) {
            change.apply(state);
        }
        list.add(new Action(gesture, x, y, dx, dy, text, before, state));
    }

    private void tap(float x, float y, String text, Change change) {
        add(Gesture.TAP, x, y, 0, 0, text, change);
    }

    private static String followName(int follow) {
        return follow == 3 ? "Tilt locked" : follow == 4 ? "FPV" : follow == 5 ? "Direction lock" : "Follow";
    }

    private static String speedName(int speed) {
        return speed == 6 ? "Fast" : speed == 8 ? "Slow" : "Default";
    }

    /** The touches that film {@code move}, from choosing the mode to stopping the recording. */
    public static List<Action> of(Move move) {
        Controls c = new Controls();
        int at = java.util.Arrays.asList(MODES).indexOf(move.mode);
        c.tap(MODE_X[at], 843, "Choose " + move.mode + " on the mode bar at the bottom.", s -> s.mode = move.mode);
        c.tap(64, 340, "Open Gimbal on the left.", s -> s.sheet = true);
        if (move.aim != Move.Key.NONE || byStick(move.first) || byStick(move.second)) {
            int top = Practice.topNeeded(move);
            c.tap(1337, 258, "Set Joystick top speed to " + top + "% with \u2212 and +. It decides how fast the"
                    + " gimbal stick turns the camera.", s -> s.top = top);
        }
        float fx = move.follow == 3 ? 1163 : move.follow == 4 ? 1259 : move.follow == 5 ? 1090 : 1064;
        float fy = move.follow == 5 ? 430 : 372;
        c.tap(fx, fy, "Set Follow mode to " + followName(move.follow) + ".", s -> s.follow = move.follow);
        float sx = move.speed == 6 ? 1091 : move.speed == 8 ? 1337 : 1214;
        c.tap(sx, 542, "Set Speed to " + speedName(move.speed) + ".", s -> s.speed = move.speed);
        c.tap(1374, 53, "Close the panel.", s -> s.sheet = false);
        if (move.selfie) {
            c.tap(1342, 601, "Tap Center back, so the camera turns to you.", null);
        } else {
            c.tap(1193, 601, "Tap Center front, so the lens starts straight ahead.", null);
        }
        float zx = move.zoom == 3 ? 531 : move.zoom == 6 ? 588 : 473;
        c.tap(zx, 773, "Tap " + move.zoom + "\u00d7 zoom.", s -> s.zoom = move.zoom);
        if (move.track) {
            c.add(Gesture.DRAG_BOX, 640, 300, 160, 360,
                    "Drag a box around your subject. The camera now follows them.", s -> s.tracking = true);
        }
        if (move.aim != Move.Key.NONE) {
            float push = move.aim == Move.Key.TILT_UP ? -70 : 70;
            c.add(Gesture.HOLD, 1306, 743, 0, push, "Before recording, " + (push < 0 ? "push" : "pull")
                    + " the right stick " + (push < 0 ? "up" : "down") + " until " + move.aimFor + ".", null);
        }
        c.tap(1337, 455, "Tap the red button to start recording.", s -> s.recording = true);
        c.key(move.first, "First half: ");
        if (move.cut == 1) {
            c.cut();
        }
        c.key(move.second, "Second half: ");
        c.tap(1337, 455, "Tap the button again to stop.", s -> s.recording = false);
        if (move.cut == 2) {
            c.add(Gesture.WAIT, 720, 450, 0, 0, "Go to the next place and begin the same way this clip ended.", null);
            c.tap(1337, 455, "Tap the red button to start the second clip.", s -> s.recording = true);
            c.add(Gesture.WAIT, 720, 450, 0, 0, "Let the view clear, then carry on filming.", null);
            c.tap(1337, 455, "Tap the button again to stop.", s -> s.recording = false);
        }
        if (move.track) {
            c.tap(800, 300, "Tap the \u00d7 on the box to stop tracking.", s -> s.tracking = false);
        }
        return c.list;
    }

    private static boolean byStick(Move.Key key) {
        return key == Move.Key.PAN_LEFT || key == Move.Key.PAN_RIGHT || key == Move.Key.FLICK_RIGHT
                || key == Move.Key.TILT_UP || key == Move.Key.TILT_DOWN;
    }

    private void cut() {
        tap(1337, 455, "Tap the button to stop the first clip.", s -> s.recording = false);
        add(Gesture.WAIT, 720, 450, 0, 0, "Go to the next place and frame it as the guide says.", null);
        tap(1337, 455, "Tap the red button to start the second clip.", s -> s.recording = true);
    }

    private void key(Move.Key key, String when) {
        String words = when + keyText(key);
        switch (key) {
            case PAN_LEFT:
                add(Gesture.HOLD, 1306, 743, -70, 0, words, null);
                break;
            case PAN_RIGHT:
                add(Gesture.HOLD, 1306, 743, 70, 0, words, null);
                break;
            case FLICK_RIGHT:
                add(Gesture.HOLD, 1306, 743, 80, 0, words, null);
                break;
            case TILT_UP:
                add(Gesture.HOLD, 1306, 743, 0, -70, words, null);
                break;
            case TILT_DOWN:
                add(Gesture.HOLD, 1306, 743, 0, 70, words, null);
                break;
            case ZOOM_IN:
                add(Gesture.HOLD, 133, 743, 0, -70, words, null);
                break;
            case ZOOM_OUT:
                add(Gesture.HOLD, 133, 743, 0, 70, words, null);
                break;
            case SNAP_ZOOM:
                tap(531, 773, words, s -> s.zoom = 3);
                break;
            default:
                add(Gesture.WAIT, 720, 450, 0, 0, words, null);
        }
    }

    /** The key used in a step, in a few words. */
    public static String keyText(Move.Key key) {
        switch (key) {
            case PAN_LEFT:
                return "hold the right stick to the left, gently.";
            case PAN_RIGHT:
                return "hold the right stick to the right, gently.";
            case FLICK_RIGHT:
                return "flick the right stick hard to the right.";
            case TILT_UP:
                return "push the right stick up, gently.";
            case TILT_DOWN:
                return "pull the right stick down, gently.";
            case ZOOM_IN:
                return "push the left stick up to zoom in.";
            case ZOOM_OUT:
                return "pull the left stick down to zoom out.";
            case SNAP_ZOOM:
                return "tap 3\u00d7 once, at the moment you want.";
            default:
                return "leave the screen alone and move as the guide says.";
        }
    }
}
