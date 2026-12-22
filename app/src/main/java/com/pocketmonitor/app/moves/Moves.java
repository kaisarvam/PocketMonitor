package com.pocketmonitor.app.moves;

/** The moves in the guide. */
public final class Moves {
    private static final int FOLLOW = 2;
    private static final int TILT_LOCKED = 3;
    private static final int DIRECTION_LOCK = 5;
    private static final int NORMAL = 7;
    private static final int SLOW = 8;
    private static final String EASY = "Easy";
    private static final String PRACTICE = "Needs practice";

    private static final String CLEAR_AHEAD = "Check the ground ahead for steps, cables and obstacles.";
    private static final String CLEAR_BEHIND = "You will walk backwards: check behind you first, or have someone guide you.";

    public static final Move[] ALL = {pushIn(), pullOut(), follow(), lead(), sideTracking(), orbit(), reveal(),
        parallax(), lowMode(), dollyZoom()};

    private Moves() {
    }

    private static Move move(String name, String summary, String level, int follow, int speed, String[] before,
            Move.Step[] steps, Move.Path path) {
        Move move = new Move();
        move.name = name;
        move.summary = summary;
        move.level = level;
        move.follow = follow;
        move.speed = speed;
        move.before = before;
        move.steps = steps;
        move.path = path;
        return move;
    }

    /** Get ready, two halves of the movement, then how to end it. */
    private static Move.Step[] steps(String ready, String first, String second, String end) {
        return new Move.Step[] {new Move.Step(ready, 0, 0, 4), new Move.Step(first, 0, 0.5, 4),
            new Move.Step(second, 0.5, 1, 4), new Move.Step(end, 1, 1, 3.5)};
    }

    private static Move pushIn() {
        return move("Push in", "Move towards the subject to draw the eye and build feeling.", EASY,
                TILT_LOCKED, SLOW, new String[] {CLEAR_AHEAD},
                steps("Stand about 6 m from your subject. Hold the camera at chest height and start recording.",
                        "Walk slowly and straight towards them. Bend your knees and roll from heel to toe.",
                        "Keep their face in the same part of the picture as you get closer.",
                        "Slow to a gentle stop about 2 m away and hold for two seconds."),
                (t, p) -> p.camZ = -6 + 3.6 * t);
    }

    private static Move pullOut() {
        return move("Pull out", "Move away to show where your subject is. A good ending.", EASY,
                TILT_LOCKED, SLOW, new String[] {CLEAR_BEHIND},
                steps("Stand about 2 m from your subject, camera at chest height, and start recording.",
                        "Step backwards slowly and smoothly, keeping the lens level.",
                        "Keep going so more of the place comes into the picture.",
                        "Stop about 6 m away and hold for two seconds."),
                (t, p) -> p.camZ = -2.4 - 4 * t);
    }

    private static Move follow() {
        return move("Follow", "Walk behind your subject and take the viewer along.", EASY,
                TILT_LOCKED, NORMAL, new String[] {CLEAR_AHEAD, "Agree on the route and pace with your subject."},
                steps("Stand about 3 m behind your subject and start recording.",
                        "Start walking when they do, at the same speed.",
                        "Keep the same distance. Watch the screen only in glances, and the ground often.",
                        "Stop and let them walk on out of the picture."),
                (t, p) -> {
                    p.subjectZ = 6 * t;
                    p.facing = 180;
                    p.walked = 6 * t;
                    p.camZ = p.subjectZ - 3;
                    p.aimZ = p.subjectZ;
                });
    }

    private static Move lead() {
        return move("Lead", "Walk backwards in front of your subject. Great for talking while walking.", EASY,
                TILT_LOCKED, NORMAL, new String[] {CLEAR_BEHIND},
                steps("Face your subject from about 3 m and start recording.",
                        "As they walk towards you, step backwards at the same speed.",
                        "Take short, soft steps and keep their head near the top third of the picture.",
                        "Stop first and let them walk up to the camera or past it."),
                (t, p) -> {
                    p.subjectZ = 6 - 6 * t;
                    p.walked = 6 * t;
                    p.camZ = p.subjectZ - 3;
                    p.aimZ = p.subjectZ;
                });
    }

    private static Move sideTracking() {
        return move("Side tracking", "Travel alongside your subject for a sense of energy.", EASY,
                DIRECTION_LOCK, NORMAL, new String[] {"Check the ground along your route: you will be looking sideways."},
                steps("Stand about 3.5 m to the side of your subject, lens facing them, and start recording.",
                        "Walk sideways or with a crossing step, level with them.",
                        "The camera keeps facing the same way, so just stay alongside.",
                        "Slow down and let them leave the picture."),
                (t, p) -> {
                    p.subjectX = -3 + 6 * t;
                    p.facing = 90;
                    p.walked = 6 * t;
                    p.camX = p.subjectX;
                    p.camZ = -3.5;
                    p.aimX = p.subjectX;
                });
    }

    private static Move orbit() {
        return move("Orbit", "Circle your subject to make them the centre of the story.", EASY,
                FOLLOW, NORMAL, new String[] {"Check the whole circle for obstacles before you start.",
                    "Ask your subject to stay still."},
                steps("Stand about 3 m from your subject and start recording.",
                        "Walk a circle around them, turning your body so the lens stays on them.",
                        "Keep the same distance all the way. Cross your feet without bouncing.",
                        "Ease to a stop and hold for two seconds."),
                (t, p) -> {
                    double angle = Math.toRadians(150 * t);
                    p.camX = 3 * Math.sin(angle);
                    p.camZ = -3 * Math.cos(angle);
                });
    }

    private static Move reveal() {
        Move move = move("Reveal", "Slide out from behind something to uncover the scene.", EASY,
                DIRECTION_LOCK, SLOW, new String[] {"Find a wall, door frame, tree or pillar to start behind.",
                    "Check that your sideways path is clear."},
                steps("Stand so the wall hides your subject from the lens, and start recording.",
                        "Slide sideways slowly, keeping the lens pointed forwards.",
                        "Let the wall leave the picture as your subject appears.",
                        "Stop once they are well framed and hold for two seconds."),
                (t, p) -> {
                    p.camX = -3.2 + 3.6 * t;
                    p.camZ = -4.5;
                    p.aimX = p.camX;
                });
        move.blocks = new double[][] {{-1.7, -2.5, 2.2, 2.6}};
        return move;
    }

    private static Move parallax() {
        Move move = move("Parallax", "Slide past something close to give the picture depth.", EASY,
                FOLLOW, SLOW, new String[] {"Pick something to shoot past: a plant, a post or a railing.",
                    "Check that your sideways path is clear."},
                steps("Put the close object between you and your subject. Start recording, then tap Start move.",
                        "Slide slowly to the right without turning your wrist. The gimbal keeps the subject in view.",
                        "The close object sweeps past quickly and the background slowly. That is the depth.",
                        "Stop gently and hold for two seconds."),
                (t, p) -> {
                    p.camX = -1.8 + 3.6 * t;
                    p.camZ = -4;
                });
        move.blocks = new double[][] {{-0.8, -2, 0.16, 1.9}, {0.95, -2.2, 0.16, 1.5}};
        // The angle to the subject, 4 m away, from 1.8 m to each side.
        move.panFrom = 24;
        move.panTo = -24;
        move.seconds = 12;
        move.steps[1] = new Move.Step(move.steps[1].text, 0, 0.5, 6);
        move.steps[2] = new Move.Step(move.steps[2].text, 0.5, 1, 6);
        move.cameraPart = "turns by itself to hold the subject, over 12 seconds, as you slide to the right.";
        return move;
    }

    private static Move lowMode() {
        Move move = move("Low mode", "Skim near the ground. Movement feels faster and bigger.", EASY,
                TILT_LOCKED, NORMAL, new String[] {CLEAR_AHEAD, "Use the wrist strap so the camera cannot drop."},
                steps("Lower the camera to about a hand's height above the ground and start recording.",
                        "Walk forwards with your arm relaxed, looking slightly up at the subject.",
                        "Stay low and level. Do not let the camera swing as you step.",
                        "Stop, hold for two seconds, then lift the camera."),
                (t, p) -> {
                    p.camY = 0.25;
                    p.camZ = -5.5 + 3 * t;
                    p.aimY = 0.8;
                });
        move.sideMap = true;
        move.tilt = 8;
        move.cameraPart = "points slightly upwards and holds there while you walk.";
        return move;
    }

    private static Move dollyZoom() {
        Move move = move("Dolly zoom", "The subject stays the same size while the background closes in.", PRACTICE,
                TILT_LOCKED, SLOW, new String[] {CLEAR_BEHIND,
                    "Use a background with depth, such as a corridor or a row of trees.",
                    "Practise once without recording to match your pace to the zoom."},
                steps("Stand about 2.5 m from your subject. Start recording, then tap Start move.",
                        "Walk back very slowly and evenly, about 5 m in 14 seconds, while the camera zooms in.",
                        "Keep the subject exactly the same size in the picture the whole way.",
                        "Stop at about 7.5 m and 3× zoom, and hold for two seconds."),
                (t, p) -> {
                    p.camY = 1.2;
                    p.camZ = -(2.5 + 5 * t);
                    p.zoom = -p.camZ / 2.5;
                });
        move.zoomTo = 3;
        move.seconds = 14;
        // The animation walks at the same pace as the camera zooms.
        move.steps[1] = new Move.Step(move.steps[1].text, 0, 0.5, 7);
        move.steps[2] = new Move.Step(move.steps[2].text, 0.5, 1, 7);
        move.cameraPart = "zooms from 1× to 3× by itself over 14 seconds while you walk back.";
        return move;
    }
}
