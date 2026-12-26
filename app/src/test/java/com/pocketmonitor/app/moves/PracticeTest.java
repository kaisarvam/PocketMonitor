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
        practice.assist = false;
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
            input.forward = input.side = input.pan = input.tilt = input.lift = input.zoom = input.lean = 1;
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
        practice.assist = false;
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
}
