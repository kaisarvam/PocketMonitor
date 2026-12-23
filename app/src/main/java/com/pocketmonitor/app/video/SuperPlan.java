package com.pocketmonitor.app.video;

import com.pocketmonitor.app.protocol.CameraSettings;

/**
 * Works out which photos cover an area the operator marked: how many columns and rows, where the gimbal points
 * for each, and what the finished picture will take in.
 */
public final class SuperPlan {
    /** Share of a shot that the next one covers again, at the least. */
    private static final double OVERLAP = 0.28;
    /** Degrees added all round for the gimbal not stopping exactly where it was sent. */
    private static final double MARGIN = 1.5;

    public final int columns;
    public final int rows;
    public final double panStep;
    public final double tiltStep;
    /** Where the middle of the grid points, in gimbal degrees. */
    public final double pan;
    public final double tilt;
    /** Half the finished picture's width, as an angle in radians, and half its height on the cylinder. */
    public final double halfW;
    public final double halfH;
    /** The lens at the chosen zoom: focal length as a share of a 16:9 photo's width. */
    public final double focal;
    public SuperPlan(int columns, int rows, double panStep, double tiltStep, double pan, double tilt, double halfW,
            double halfH, double focal) {
        this.columns = columns;
        this.rows = rows;
        this.panStep = panStep;
        this.tiltStep = tiltStep;
        this.pan = pan;
        this.tilt = tilt;
        this.halfW = halfW;
        this.halfH = halfH;
        this.focal = focal;
    }

    /** Why the area cannot be taken; the message is for the operator. */
    public static final class Refused extends Exception {
        Refused(String why) {
            super(why);
        }
    }

    /**
     * The lens at a zoom step, measured from photos: the tele lens, used from 3×, is longer than the 60 mm the
     * camera writes in them. Below 3× it is the wide lens, cropped. The merge corrects what is left.
     */
    public static double focal(double zoom) {
        return zoom >= 2.95 ? 1.74 * zoom / 3 : 0.55 * zoom;
    }

    /** How much of each photo around a view the one beside it covers again. */
    private static final double AROUND_OVERLAP = 0.2;
    /** Photos next to each other are never turned apart by less than this share of one, or they repeat. */
    private static final double LEAST_STEP = 0.6;

    /**
     * A grid of photos around the view at the zoom in use. Joined, two across take in about 1.8 times as much as
     * the view does, three about 2.6 times; the same downwards.
     *
     * @param pan where the gimbal points now; the middle of the picture
     */
    public static SuperPlan around(double pan, double tilt, double zoom, boolean square, int columns, int rows) {
        double focal = focal(zoom);
        double share = square ? focal * 1.25 : focal;
        double shape = square ? 1 : 9.0 / 16;
        double across = 2 * Math.atan(0.5 / share);
        double up = 2 * Math.atan(0.5 * shape / share * Math.cos(across / 2));
        double panStep = across * (1 - AROUND_OVERLAP);
        double tiltStep = up * (1 - AROUND_OVERLAP);
        double halfW = (columns - 1) * panStep / 2 + across / 2 * 0.97;
        double halfH = Math.tan((rows - 1) * tiltStep / 2 + up / 2 * 0.95);
        // Aimed too near the end of the gimbal's travel, the picture moves in just far enough to be taken.
        double panDegrees = Math.toDegrees(panStep);
        double tiltDegrees = Math.toDegrees(tiltStep);
        pan = within(pan, CameraSettings.PAN_LOW, CameraSettings.PAN_HIGH, (columns - 1) / 2.0 * panDegrees);
        tilt = within(tilt, CameraSettings.TILT_LOW, CameraSettings.TILT_HIGH, (rows - 1) / 2.0 * tiltDegrees);
        return new SuperPlan(columns, rows, panDegrees, tiltDegrees, pan, tilt, halfW, halfH, focal);
    }

    /** The centre nearest to the one aimed at from which shots this far either side stay in the gimbal's travel. */
    private static double within(double centre, double low, double high, double side) {
        // A grid wider than the whole travel stays where it was aimed, and is refused as out of reach.
        return low + side > high - side ? centre : Math.max(low + side, Math.min(high - side, centre));
    }

    /**
     * Whether a grid can be taken at a zoom at all: the gimbal's whole travel is wide and high enough for it.
     * Where the camera has to point for it is another matter.
     */
    public static boolean fits(int columns, int rows, double zoom, boolean square) {
        SuperPlan plan = around(0, 0, zoom, square, columns, rows);
        return (columns - 1) * plan.panStep <= CameraSettings.PAN_HIGH - CameraSettings.PAN_LOW
                && (rows - 1) * plan.tiltStep <= CameraSettings.TILT_HIGH - CameraSettings.TILT_LOW;
    }

    public int shots() {
        return columns * rows;
    }

    public SuperStitch.Aim[] aims() {
        return SuperStitch.grid(columns, rows, panStep, tiltStep);
    }

    /** About how many pixels wide and high the finished picture is. */
    public int[] size() {
        double perRadian = focal * 3840;
        perRadian = Math.min(perRadian, Math.sqrt(SuperStitch.MAX_PIXELS / (4 * halfW * halfH)));
        return new int[] {(int) (2 * halfW * perRadian), (int) (2 * halfH * perRadian)};
    }

    /**
     * @param a      one corner of the area: gimbal pan and tilt when the middle of the view was on it
     * @param b      the opposite corner
     * @param square whether the photos are 1:1
     */
    public static SuperPlan plan(double[] a, double[] b, double zoom, boolean square) throws Refused {
        double width = Math.abs(a[0] - b[0]);
        double height = Math.abs(a[1] - b[1]);
        if (width < 4 || height < 3) {
            throw new Refused("The two corners are too close. Turn the gimbal further before the second one.");
        }
        double pan = (a[0] + b[0]) / 2;
        double tilt = (a[1] + b[1]) / 2;
        double focal = focal(zoom);
        // A 1:1 photo has the same pixels per degree as 16:9: it is narrower and taller.
        double share = square ? focal * 1.25 : focal;
        double shape = square ? 1 : 9.0 / 16;
        double across = 2 * Math.atan(0.5 / share);
        // On the cylinder a photo's top and bottom curve inwards towards its sides.
        double up = 2 * Math.atan(0.5 * shape / share * Math.cos(across / 2));
        double acrossDeg = Math.toDegrees(across);
        double upDeg = Math.toDegrees(up);
        double wide = width + 2 * MARGIN;
        double high = height + 2 * MARGIN;
        int columns = wide <= acrossDeg ? 1 : (int) Math.ceil((wide - acrossDeg) / (acrossDeg * (1 - OVERLAP))) + 1;
        int rows = high <= upDeg ? 1 : (int) Math.ceil((high - upDeg) / (upDeg * (1 - OVERLAP))) + 1;
        if (columns * rows < 2) {
            throw new Refused("That area fits in one photo. Zoom in further, or mark a larger area.");
        }
        if (columns * rows > SuperStitch.MAX_SHOTS) {
            throw new Refused("That needs " + columns * rows + " photos; the most is " + SuperStitch.MAX_SHOTS
                    + ". Zoom out a step, or mark a smaller area.");
        }
        double panStep = columns > 1 ? Math.max((wide - acrossDeg) / (columns - 1), LEAST_STEP * acrossDeg) : 0;
        double tiltStep = rows > 1 ? Math.max((high - upDeg) / (rows - 1), LEAST_STEP * upDeg) : 0;
        double top = Math.tan(Math.toRadians(Math.max(a[1], b[1])));
        double bottom = Math.tan(Math.toRadians(Math.min(a[1], b[1])));
        return new SuperPlan(columns, rows, panStep, tiltStep, pan, tilt, Math.toRadians(width / 2),
                (top - bottom) / 2, focal);
    }

    /** The plan as one line, to join the same photos again later. */
    public String save() {
        return columns + "," + rows + "," + panStep + "," + tiltStep + "," + pan + "," + tilt + "," + halfW + ","
                + halfH + "," + focal;
    }

    /** A plan from {@link #save}, or null. */
    public static SuperPlan load(String line) {
        if (line == null) {
            return null;
        }
        String[] p = line.split(",");
        if (p.length != 9) {
            return null;
        }
        try {
            return new SuperPlan(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Double.parseDouble(p[2]),
                    Double.parseDouble(p[3]), Double.parseDouble(p[4]), Double.parseDouble(p[5]),
                    Double.parseDouble(p[6]), Double.parseDouble(p[7]), Double.parseDouble(p[8]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** For 4 or 9 photos taken without a marked area: the fixed 3× grid they were taken as. */
    public static SuperPlan preset(int shots, boolean square, double tilt) throws Refused {
        int side = (int) Math.round(Math.sqrt(shots));
        if (side < 2 || side * side != shots) {
            throw new Refused("These photos were not taken as a set, so how they fit together is not known.");
        }
        double panStep = square ? 19.4 : 24.2;
        double tiltStep = square ? 19.4 : 13.8;
        double focal = focal(3);
        double share = square ? focal * 1.25 : focal;
        double halfW = Math.toRadians((side - 1) * panStep / 2) + Math.atan(0.5 / share) * 0.97;
        double halfH = Math.tan(Math.toRadians((side - 1) * tiltStep / 2)
                + Math.atan(0.5 * (square ? 1 : 9.0 / 16) / share) * 0.95);
        return new SuperPlan(side, side, panStep, tiltStep, 0, tilt, halfW, halfH, focal);
    }
}
