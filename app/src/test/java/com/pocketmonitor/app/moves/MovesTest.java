package com.pocketmonitor.app.moves;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MovesTest {
    private static Move named(String name) {
        for (Move move : Moves.ALL) {
            if (move.name.equals(name)) {
                return move;
            }
        }
        throw new AssertionError(name);
    }

    @Test public void everyMoveKeepsItsSubjectInFrontOfTheLens() {
        assertEquals(10, Moves.ALL.length);
        for (Move move : Moves.ALL) {
            assertEquals(move.name, 4, move.steps.length);
            for (int i = 0; i <= 50; i++) {
                Move.Pose pose = move.pose(i / 50.0);
                assertTrue(move.name, new Lens(pose, 1600, 900).view(pose.subjectX, 1.1, pose.subjectZ)[2] > 1);
            }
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

    @Test public void revealStartsHiddenAndEndsInSight() {
        Move move = named("Reveal");
        assertTrue(hidden(move, 0));
        assertTrue(!hidden(move, 1));
    }

    /** Whether the line from the camera to the subject crosses the wall. */
    private static boolean hidden(Move move, double progress) {
        Move.Pose pose = move.pose(progress);
        double[] wall = move.blocks[0];
        double share = (wall[1] - pose.camZ) / (pose.subjectZ - pose.camZ);
        double x = pose.camX + share * (pose.subjectX - pose.camX);
        return Math.abs(x - wall[0]) < wall[2] / 2;
    }

    @Test public void theCameraPartStaysInsideTheGimbalsTravel() {
        for (Move move : Moves.ALL) {
            for (double pan : new double[] {-48, 0, 180, 225}) {
                CameraMove path = new CameraMove(move, pan);
                for (int i = 0; i <= 10; i++) {
                    assertTrue(move.name, path.pan(i / 10.0) >= CameraMove.PAN_LOW);
                    assertTrue(move.name, path.pan(i / 10.0) <= CameraMove.PAN_HIGH);
                }
            }
        }
        CameraMove parallax = new CameraMove(named("Parallax"), 0);
        assertEquals(24, parallax.pan(0), 0.01);
        assertEquals(-24, parallax.pan(1), 0.01);
        assertEquals(3, new CameraMove(named("Dolly zoom"), 0).zoom(1), 0.01);
        assertTrue(!named("Push in").moves());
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
}
