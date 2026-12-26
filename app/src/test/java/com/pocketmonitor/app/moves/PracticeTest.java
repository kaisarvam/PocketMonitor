package com.pocketmonitor.app.moves;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PracticeTest {
    private static final double FRAME = 1 / 30.0;

    private static void finishCountdown(Practice practice) {
        practice.record();
        while (practice.stage() == Practice.Stage.COUNTDOWN) {
            practice.step(FRAME, new Practice.Input());
        }
    }

    /** A take where the camera is put exactly where the move wants it, then left to be measured. */
    private static Practice.Result perfect(Move move) {
        Practice practice = new Practice(move);
        finishCountdown(practice);
        while (practice.stage() == Practice.Stage.TAKE) {
            practice.follow(FRAME);
        }
        return practice.result();
    }

    private static Practice.Result idle(Move move) {
        Practice practice = new Practice(move);
        finishCountdown(practice);
        while (practice.stage() == Practice.Stage.TAKE) {
            practice.step(FRAME, new Practice.Input());
        }
        return practice.result();
    }

    private static Move named(String name) {
        for (Move move : Moves.ALL) {
            if (move.name.equals(name)) {
                return move;
            }
        }
        throw new AssertionError(name);
    }

    @Test public void everyMoveDoneExactlyScoresFull() {
        for (Move move : Moves.ALL) {
            Practice.Result result = perfect(move);
            assertTrue(move.name + " " + result.score, result.score >= 98);
            assertEquals(move.name, 3, result.stars);
        }
    }

    @Test public void standingStillEarnsNothingWhenTheMoveNeedsWalking() {
        for (String name : new String[] {"Push in", "Pull out", "Follow", "Full 360", "Crane up", "Dolly zoom"}) {
            Practice.Result result = idle(named(name));
            assertEquals(name + " " + result.score, 0, result.stars);
            assertTrue(!result.tips.isEmpty());
        }
    }

    @Test public void reportWhatStandingStillScores() {
        StringBuilder out = new StringBuilder();
        for (Move move : Moves.ALL) {
            out.append(move.name).append('=').append(idle(move).score).append(' ').append(new Practice(move).seconds).append("s; ");
        }
        System.out.println(out);
    }

    @Test public void everyTakeEndsAndStaysFinite() {
        for (Move move : Moves.ALL) {
            Practice practice = new Practice(move);
            assertTrue(move.name, practice.seconds >= 9 && practice.seconds <= 30);
            finishCountdown(practice);
            Practice.Input input = new Practice.Input();
            input.forward = input.side = input.pan = input.tilt = input.lift = input.zoom = input.turn = input.tip = input.twist = 1;
            for (int i = 0; i < 2000 && practice.stage() == Practice.Stage.TAKE; i++) {
                practice.step(FRAME, input);
            }
            assertEquals(move.name, Practice.Stage.DONE, practice.stage());
            Move.Pose view = practice.view();
            assertTrue(move.name, Double.isFinite(view.camX + view.camY + view.camZ + view.aimX + view.aimY + view.aimZ));
            assertTrue(move.name, practice.result().score >= 0 && practice.result().score <= 100);
        }
    }

    @Test public void theSticksMoveTheCameraTheWayTheyArePushed() {
        Practice practice = new Practice(named("Push in"));
        double z = practice.view().camZ;
        Practice.Input input = new Practice.Input();
        input.forward = 1;
        for (int i = 0; i < 30; i++) {
            practice.step(FRAME, input);
        }
        assertTrue(practice.view().camZ > z + 1);
        assertEquals("Step back", practice.hint());
    }

    @Test public void walkingThePushInByHandScoresWell() {
        Practice practice = new Practice(named("Push in"));
        finishCountdown(practice);
        Practice.Input input = new Practice.Input();
        while (practice.stage() == Practice.Stage.TAKE) {
            // A simple walker: push towards where the move is, as a person following the guide would.
            double gap = practice.wanted().camZ - practice.view().camZ;
            input.forward = Math.max(-1, Math.min(1, gap * 2));
            practice.step(FRAME, input);
        }
        assertTrue("" + practice.result().score, practice.result().stars >= 2);
    }

    @Test public void aReplayRunsBackToTheResult() {
        Practice practice = new Practice(named("Push in"));
        finishCountdown(practice);
        while (practice.stage() == Practice.Stage.TAKE) {
            practice.follow(FRAME);
        }
        practice.replay();
        for (int i = 0; i < 2000 && practice.stage() == Practice.Stage.REPLAY; i++) {
            practice.step(FRAME, new Practice.Input());
        }
        assertEquals(Practice.Stage.DONE, practice.stage());
        assertEquals(3, practice.result().stars);
    }

    private static void set(Practice practice, int follow, int top) {
        practice.setup.follow = follow;
        practice.setup.top = top;
        practice.ready();
    }

    private static double turnAfter(Practice practice, Practice.Input input, double seconds) {
        double from = practice.pan();
        for (int i = 0; i < seconds * 30; i++) {
            practice.step(FRAME, input);
        }
        return practice.pan() - from;
    }

    @Test public void theJoystickTopSpeedDecidesHowFastTheGimbalTurns() {
        Practice.Input input = new Practice.Input();
        input.pan = 1;
        Practice slow = new Practice(named("Push in"));
        set(slow, 2, 25);
        Practice fast = new Practice(named("Push in"));
        set(fast, 2, 50);
        double a = turnAfter(slow, input, 2);
        double b = turnAfter(fast, input, 2);
        assertTrue(a + " " + b, a > 40 && b > a * 1.8);
    }

    @Test public void followTurnsTheLensWithTheBodyAndDirectionLockDoesNot() {
        Practice.Input input = new Practice.Input();
        input.turn = 0.6;
        Practice follow = new Practice(named("Push in"));
        set(follow, 2, 25);
        Practice locked = new Practice(named("Push in"));
        set(locked, 5, 25);
        Move.Pose before = locked.view();
        turnAfter(follow, input, 1);
        turnAfter(locked, input, 1);
        assertEquals(before.aimX - before.camX, locked.view().aimX - locked.view().camX, 0.01);
        assertTrue(Math.abs(follow.view().aimX - follow.view().camX) > 0.15);
    }

    @Test public void theGimbalStopsAtTheEndOfItsReach() {
        Practice practice = new Practice(named("Push in"));
        Practice.Input input = new Practice.Input();
        input.pan = -1;
        turnAfter(practice, input, 5);
        assertEquals(Practice.PAN_LOW, practice.pan(), 0.5);
    }

    @Test public void theJoystickBrakesNearTheEndAsTheAppDoes() {
        Practice practice = new Practice(named("Push in"));
        Practice.Input input = new Practice.Input();
        input.pan = -1;
        double free = -turnAfter(practice, input, 0.7);
        double nearEnd = -turnAfter(practice, input, 0.7);
        assertTrue(free + " " + nearEnd, nearEnd < free + 20 && practice.pan() >= Practice.PAN_LOW);
    }

    @Test public void aCenterButtonTakesAMomentToSwingTheHead() {
        Practice practice = new Practice(named("Push in"));
        practice.center(true);
        practice.step(FRAME, new Practice.Input());
        assertTrue(practice.centring() && practice.pan() < 30);
        turnAfter(practice, new Practice.Input(), 2);
        assertEquals(180, practice.pan(), 0.5);
        assertTrue(!practice.centring());
    }

    @Test public void theZoomStickZoomsAndNeverWalks() {
        Practice practice = new Practice(named("Push in"));
        Move.Pose before = practice.view();
        Practice.Input input = new Practice.Input();
        input.zoom = 1;
        turnAfter(practice, input, 3);
        assertTrue(practice.zoomNow() > 1.5);
        assertEquals(before.camZ, practice.view().camZ, 1e-9);
    }

    @Test public void aWrongSettingIsNamedAndTheRightOnesPass() {
        for (Move move : Moves.ALL) {
            Practice.Setup setup = new Practice.Setup();
            setup.mode = move.mode;
            setup.follow = move.follow;
            setup.speed = move.speed;
            setup.top = Practice.topNeeded(move);
            setup.back = move.selfie;
            setup.zoom = move.zoom;
            setup.track = move.track;
            assertTrue(move.name, setup.suits(move));
            setup.follow = move.follow == 2 ? 5 : 2;
            assertTrue(move.name, setup.problem(move, 1) != null);
        }
    }

    @Test public void reportWhatEachStickMoveAsksOfTheGimbal() {
        for (Move move : Moves.ALL) {
            Practice.Rig first = Practice.rig(move.pose(0));
            double low = 0;
            double high = 0;
            double at = 0;
            double last = first.yaw;
            for (int i = 1; i <= 200; i++) {
                double yaw = Practice.rig(move.pose(i / 200.0)).yaw;
                double turn = Practice.wrap(yaw - last);
                at += Math.abs(turn) < 25 ? turn : 0;
                last = yaw;
                low = Math.min(low, at);
                high = Math.max(high, at);
            }
            System.out.println("REACH " + move.name + " " + move.first + "/" + move.second + " track=" + move.track
                    + " " + Math.round(low) + ".." + Math.round(high) + " top=" + Practice.topNeeded(move)
                    + " | " + new Practice(move).needs());
        }
    }

    /** A take done with the controls alone, by someone who sets the camera up right and follows the guide. */
    private static Practice.Result byHand(Move move) {
        Practice practice = new Practice(move);
        practice.setup.follow = move.follow;
        practice.setup.speed = move.speed;
        practice.setup.top = Practice.topNeeded(move);
        practice.tracking = move.track;
        practice.ready();
        finishCountdown(practice);
        Practice.Input input = new Practice.Input();
        while (practice.stage() == Practice.Stage.TAKE) {
            Practice.Rig want = Practice.rig(move.pose(Math.min(1, practice.progress() + 0.02)));
            Move.Pose mine = practice.view();
            double dx = want.x - mine.camX;
            double dz = want.z - mine.camZ;
            double yaw = Math.toRadians(practice.heading());
            input.forward = Math.max(-1, Math.min(1, (dx * Math.sin(yaw) + dz * Math.cos(yaw)) * 2.5));
            input.side = Math.max(-1, Math.min(1, (dx * Math.cos(yaw) - dz * Math.sin(yaw)) * 2.5));
            double looking = Math.toDegrees(Math.atan2(mine.aimX - mine.camX, mine.aimZ - mine.camZ));
            double turn = Practice.wrap(want.yaw - looking);
            input.pan = move.track ? 0 : Math.max(-1, Math.min(1, turn / 12));
            practice.step(FRAME, input);
        }
        return practice.result();
    }

    @Test public void aPanAndAnOrbitCanBeFilmedWithTheControls() {
        for (String name : new String[] {"Slow pan", "Half orbit", "Follow", "Full 360"}) {
            Practice.Result result = byHand(named(name));
            assertTrue(name + " " + result.score + " " + result.place + " " + result.framing, result.stars >= 2);
        }
    }
}
