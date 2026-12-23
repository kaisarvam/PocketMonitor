package com.pocketmonitor.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.pocketmonitor.app.video.SuperPlan;

/**
 * The choice of how many photos a super resolution picture takes: a square grid around the view. Only those the
 * gimbal can sweep at the present zoom can be picked.
 */
final class SuperFrame extends View {
    /** The buttons and what to do next, for the layout to place above the view. */
    final LinearLayout bar;
    private final TextView words;
    /** Leaves Manual Super Resolution; set by the screen that holds the camera's controls. */
    private Runnable exit = () -> { };
    /** Takes the picture; the same as the shutter. */
    private Runnable start = () -> { };
    private double[] aim;
    /** The ready grids, photos along each side. */
    private static final int[] SIDES = {2, 3, 5, 6};
    private final Button[] grids = new Button[SIDES.length];
    private int grid;
    private double zoom = 1;
    private boolean square;
    private boolean on;

    SuperFrame(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;

        // What will happen on the first line, the choices on the second.
        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding((int) (10 * density), (int) (8 * density), (int) (10 * density), (int) (8 * density));
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setColor(context.getColor(R.color.surface));
        back.setCornerRadius(24 * density);
        back.setStroke((int) density, context.getColor(R.color.hairline));
        bar.setBackground(back);
        words = new TextView(context);
        words.setTextColor(0xFFFFFFFF);
        words.setTextSize(14);
        words.setMaxWidth((int) (460 * density));
        words.setGravity(Gravity.CENTER);
        words.setPadding((int) (8 * density), 0, (int) (8 * density), (int) (6 * density));
        bar.addView(words);
        bar.addView(row);
        for (int i = 0; i < grids.length; i++) {
            int chosen = i;
            grids[i] = new Button(context, null, 0, R.style.Chip);
            grids[i].setSingleLine();
            grids[i].setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams one = new LinearLayout.LayoutParams((int) (54 * density), (int) (44 * density));
            one.setMarginStart((int) ((i == 0 ? 0 : 4) * density));
            row.addView(grids[i], one);
            grids[i].setOnClickListener(v -> {
                grid = chosen;
                refresh();
            });
        }
        Button go = new Button(context, null, 0, R.style.Primary);
        Icons.set(go, R.drawable.ic_play, "Start");
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, (int) (44 * density));
        place.setMarginStart((int) (12 * density));
        row.addView(go, place);
        go.setOnClickListener(v -> start.run());
        Button leave = new Button(context, null, 0, R.style.Chip);
        Icons.set(leave, R.drawable.ic_close, "Exit");
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(-2, (int) (44 * density));
        last.setMarginStart((int) (8 * density));
        row.addView(leave, last);
        leave.setOnClickListener(v -> {
            exit.run();
        });
        bar.setVisibility(GONE);
        setVisibility(GONE);
    }

    void onStart(Runnable then) {
        start = then;
    }

    void onExit(Runnable then) {
        exit = then;
    }

    /**
     * @param on  whether the mode is chosen and nothing else is going on
     * @param pan where the gimbal points, or NaN
     */
    void show(boolean on, double pan, double tilt, double zoom, boolean square) {
        this.on = on;
        this.aim = Double.isNaN(pan) || Double.isNaN(tilt) ? null : new double[] {pan, tilt};
        this.zoom = zoom;
        this.square = square;
        refresh();
    }

    /** The photos to take, around where the camera points; null while the gimbal has not reported. */
    SuperPlan plan() throws SuperPlan.Refused {
        if (aim == null) {
            return null;
        }
        return SuperPlan.around(aim[0], aim[1], zoom, square, SIDES[grid], SIDES[grid]);
    }

    /** Says so when the picture had to move off the aim to stay in the gimbal's travel. */
    private String moved(SuperPlan plan) {
        long up = Math.round(plan.tilt - aim[1]);
        long right = Math.round(plan.pan - aim[0]);
        String text = "";
        if (up != 0) {
            text = Math.abs(up) + "° " + (up > 0 ? "higher" : "lower");
        }
        if (right != 0) {
            text += (text.isEmpty() ? "" : " and ") + Math.abs(right) + "° " + (right > 0 ? "right" : "left");
        }
        return text.isEmpty() ? "" : "\nCentred " + text + " of your aim, to stay in the gimbal's range.";
    }

    private void refresh() {
        int visible = on ? VISIBLE : GONE;
        bar.setVisibility(visible);
        setVisibility(visible);
        if (!on) {
            return;
        }
        // A grid too big for this zoom cannot be picked, and one already picked gives way to the next that fits.
        while (grid > 0 && !SuperPlan.fits(SIDES[grid], SIDES[grid], zoom, square)) {
            grid--;
        }
        for (int i = 0; i < grids.length; i++) {
            boolean fits = SuperPlan.fits(SIDES[i], SIDES[i], zoom, square);
            grids[i].setText(SIDES[i] + "×" + SIDES[i]);
            grids[i].setContentDescription(SIDES[i] * SIDES[i] + " photos");
            grids[i].setEnabled(fits);
            grids[i].setAlpha(fits ? 1f : 0.35f);
            grids[i].setActivated(i == grid);
        }
        String text = "Tripod. Aim at the middle of your picture.";
        try {
            SuperPlan plan = plan();
            if (plan != null) {
                int[] size = plan.size();
                double view = Math.atan(0.5 / (plan.focal * (square ? 1.25 : 1)));
                text = String.format(java.util.Locale.ROOT, "%d photos · %.1f× wider than this view · ≈%d×%d",
                        plan.shots(), plan.halfW / view, size[0], size[1]) + moved(plan);
            }
        } catch (SuperPlan.Refused e) {
            text = e.getMessage();
        }
        words.setText(text);
    }
}
