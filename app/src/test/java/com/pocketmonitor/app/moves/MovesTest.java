package com.pocketmonitor.app.moves;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MovesTest {
    private static Move named(String name) {
        for (Move move : Moves.ALL) {
            if (move.name.equals(name)) {
                return move;
            }
        }
        throw new AssertionError(name);
    }

    @Test public void thereAreSixtyDifferentTutorials() {
        assertEquals(60, Moves.ALL.length);
        Set<String> names = new HashSet<>();
        Set<String> firstSteps = new HashSet<>();
        for (Move move : Moves.ALL) {
            assertTrue(move.name, names.add(move.name));
            assertTrue(move.name, firstSteps.add(move.steps[0].text + move.steps[1].text));
            assertEquals(move.name, 4, move.steps.length);
        }
    }

    @Test public void everyAnimationHasFinitePosesAndShowsItsSubjectAtSomePoint() {
        for (Move move : Moves.ALL) {
            boolean seen = false;
            for (int i = 0; i <= 50; i++) {
                Move.Pose pose = move.pose(i / 50.0);
                double[] view = new Lens(pose, 1600, 900).view(pose.subjectX, 1.1, pose.subjectZ);
                assertTrue(move.name, Double.isFinite(view[0] + view[1] + view[2] + pose.zoom + pose.roll));
                seen |= view[2] > 0.5;
            }
            assertTrue(move.name, seen);
        }
    }

    @Test public void theAppWalkthroughStartsAndStopsARecording() {
        for (Move move : Moves.ALL) {
            List<Controls.Action> actions = Controls.of(move);
            int recordTaps = 0;
            for (Controls.Action action : actions) {
                if (action.before.recording != action.after.recording) {
                    recordTaps++;
                }
                assertTrue(move.name, action.x >= 0 && action.x <= 1440 && action.y >= 0 && action.y <= 900);
            }
            assertEquals(move.name, move.cut == 0 ? 2 : 4, recordTaps);
            Controls.State last = actions.get(actions.size() - 1).after;
            assertEquals(move.name, move.mode, last.mode);
            assertEquals(move.name, move.follow, last.follow);
            assertEquals(move.name, move.speed, last.speed);
            assertTrue(move.name, !last.recording && !last.tracking && !last.sheet);
        }
    }

    /** A move that follows the subject never also asks for the gimbal stick, which would end the following. */
    @Test public void trackedMovesLeaveTheGimbalStickAlone() {
        for (Move move : Moves.ALL) {
            for (Move.Key key : new Move.Key[] {move.aim, move.first, move.second}) {
                boolean stick = key == Move.Key.PAN_LEFT || key == Move.Key.PAN_RIGHT || key == Move.Key.TILT_UP
                        || key == Move.Key.TILT_DOWN || key == Move.Key.FLICK_RIGHT;
                assertTrue(move.name, !move.track || !stick);
            }
        }
    }

    @Test public void theSelfieSpinShowsTheFaceAllTheWayRound() {
        Move move = named("Selfie spin");
        for (int i = 0; i <= 10; i++) {
            Move.Pose pose = move.pose(i / 10.0);
            double toCamera = Math.atan2(pose.camX - pose.subjectX, pose.subjectZ - pose.camZ);
            assertEquals(1, Math.cos(Math.toRadians(pose.facing) - toCamera), 0.001);
        }
    }

    @Test public void dollyZoomKeepsTheSubjectTheSameSize() {
        Move move = named("Dolly zoom");
        double first = height(move.pose(0));
        for (int i = 1; i <= 10; i++) {
            assertEquals(first, height(move.pose(i / 10.0)), first * 0.02);
        }
        assertEquals(3, move.pose(1).zoom, 0.01);
    }

    private static double height(Move.Pose pose) {
        Lens lens = new Lens(pose, 1600, 900);
        return lens.screen(lens.view(0, 0, 0))[1] - lens.screen(lens.view(0, 1.7, 0))[1];
    }

    @Test public void timelineTypesEachStepAndFinishesTheMove() {
        for (Move move : Moves.ALL) {
            for (int i = 0; i < move.steps.length; i++) {
                assertEquals(i, Timeline.at(move, Timeline.startOf(move, i)).step);
            }
            Timeline end = Timeline.at(move, Timeline.startOf(move, 3) + 3_000);
            assertEquals(move.steps[3].text.length(), end.letters);
            assertEquals(1, end.progress, 0.001);
        }
    }

    @Test public void draggingLandsOnTheSamePlaceInTheMove() {
        for (Move move : Moves.ALL) {
            for (double share = 0; share <= 1; share += 0.05) {
                Timeline at = Timeline.at(move, Timeline.timeAt(move, share));
                assertEquals(share < 0.5 ? 1 : 2, at.step);
                assertEquals(share, at.progress, 0.002);
            }
        }
    }
}
