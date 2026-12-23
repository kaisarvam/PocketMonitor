package com.pocketmonitor.app;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.pocketmonitor.app.protocol.CameraSettings;

import java.util.function.IntConsumer;

/**
 * The shooting modes in one row under the picture. A highlight slides to the chosen mode; a swipe along the row
 * steps to the next one, and a tap on the mode already in use opens all of them with what each is for.
 */
final class ModeBar extends LinearLayout {
    private static final int[] ICONS = {R.drawable.ic_video, R.drawable.ic_photo, R.drawable.ic_live,
        R.drawable.ic_moon, R.drawable.ic_slowmo, R.drawable.ic_timelapse, R.drawable.ic_hyperlapse};
    private static final String[] ABOUT = {"Record movies", "Still pictures, HDR and super resolution",
        "A photo with a short moving clip", "Brighter video in dim places", "Record fast, play back slowly",
        "A long scene as a short clip", "Timelapse while you walk"};
    /** How long a tapped mode stays shown while the camera has not yet said it switched. */
    private static final long CONFIRM_MS = 2_500;

    private final TextView[] labels = new TextView[CameraSettings.MODES.length];
    private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final IntConsumer chosen;
    private final float slop;
    private ValueAnimator slide;
    private int reported = -1;
    private final Runnable revert = () -> mark(this.reported, true);
    private int marked = -1;
    private float pillLeft = -1;
    private float pillRight = -1;
    private float downX;
    private boolean swiping;

    ModeBar(Context context, FrameLayout holder, IntConsumer chosen) {
        super(context);
        this.chosen = chosen;
        slop = ViewConfiguration.get(context).getScaledTouchSlop() * 2;
        setBackgroundResource(R.drawable.bg_float);
        setPadding(dp(4), dp(4), dp(4), dp(4));
        setWillNotDraw(false);
        pill.setColor(context.getColor(R.color.accent));
        for (int i = 0; i < labels.length; i++) {
            int mode = CameraSettings.MODES[i];
            TextView label = new TextView(context);
            label.setTextSize(13);
            Icons.set(label, ICONS[i], CameraSettings.modeLabel(mode));
            label.setSingleLine();
            label.setGravity(Gravity.CENTER);
            label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            label.setPadding(dp(13), 0, dp(13), 0);
            label.setTextColor(context.getColor(R.color.text));
            label.setOnClickListener(v -> tapped(mode));
            addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)));
            labels[i] = label;
        }
        holder.addView(this, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
    }

    /** Highlights the camera's mode. */
    void show(int mode, boolean enabled) {
        setAlpha(enabled ? 1f : 0.45f);
        for (TextView label : labels) {
            label.setEnabled(enabled);
        }
        setEnabled(enabled);
        int now = mode == 0x05 ? CameraSettings.MODE_PHOTO : mode;
        if (now != reported) {
            reported = now;
            removeCallbacks(revert);
            mark(now, marked >= 0);
        }
    }

    private void tapped(int mode) {
        if (mode == marked) {
            openAll();
        } else {
            choose(mode);
        }
    }

    private void choose(int mode) {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        mark(mode, true);
        removeCallbacks(revert);
        postDelayed(revert, CONFIRM_MS);
        chosen.accept(mode);
    }

    private static int index(int mode) {
        for (int i = 0; i < CameraSettings.MODES.length; i++) {
            if (CameraSettings.MODES[i] == mode) {
                return i;
            }
        }
        return -1;
    }

    private void mark(int mode, boolean animate) {
        marked = mode;
        int at = index(mode);
        for (int i = 0; i < labels.length; i++) {
            labels[i].setTextColor(getContext().getColor(i == at ? R.color.on_accent : R.color.text));
            labels[i].setSelected(i == at);
        }
        if (slide != null) {
            slide.cancel();
        }
        if (at < 0 || labels[at].getWidth() == 0) {
            pillLeft = -1;
            invalidate();
            return;
        }
        float left = labels[at].getLeft();
        float right = labels[at].getRight();
        if (!animate || pillLeft < 0) {
            pillLeft = left;
            pillRight = right;
            invalidate();
            return;
        }
        float fromLeft = pillLeft;
        float fromRight = pillRight;
        slide = ValueAnimator.ofFloat(0f, 1f);
        slide.setDuration(220);
        slide.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        slide.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            pillLeft = fromLeft + (left - fromLeft) * t;
            pillRight = fromRight + (right - fromRight) * t;
            invalidate();
        });
        slide.start();
    }

    /** On a narrow screen the labels draw closer together, so that all the modes stay in view. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int room = MeasureSpec.getSize(widthSpec);
        for (int[] size : new int[][] {{13, 13}, {13, 7}, {11, 5}, {9, 3}}) {
            for (TextView label : labels) {
                label.setTextSize(size[0]);
                label.setPadding(dp(size[1]), 0, dp(size[1]), 0);
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), heightSpec);
            if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || getMeasuredWidth() <= room) {
                return;
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (changed || pillLeft < 0) {
            post(() -> mark(marked, false));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pillLeft >= 0) {
            float top = getPaddingTop();
            float bottom = getHeight() - getPaddingBottom();
            canvas.drawRoundRect(pillLeft, top, pillRight, bottom, (bottom - top) / 2, (bottom - top) / 2, pill);
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            swiping = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && Math.abs(event.getX() - downX) > slop) {
            swiping = true;
        }
        return swiping;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // every mode is also a button
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP && swiping && isEnabled()) {
            // Like a camera dial: dragging the row left brings the mode on the right.
            int next = index(marked) + (event.getX() < downX ? 1 : -1);
            if (next >= 0 && next < labels.length) {
                choose(CameraSettings.MODES[next]);
            }
        }
        return true;
    }

    /** Every mode with its symbol and purpose, to pick from at a glance. */
    private void openAll() {
        Context context = getContext();
        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(VERTICAL);
        sheet.setGravity(Gravity.CENTER_HORIZONTAL);
        sheet.setBackgroundResource(R.drawable.bg_sheet);
        sheet.setPadding(dp(16), dp(12), dp(16), dp(16));
        TextView title = new TextView(context);
        title.setText("Shooting mode");
        title.setTextSize(18);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setTextColor(context.getColor(R.color.text));
        title.setPadding(dp(4), 0, 0, dp(10));
        sheet.addView(title, new LayoutParams(dp(696), LayoutParams.WRAP_CONTENT));
        Dialog dialog = new Dialog(context, R.style.Sheet);
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(context);
                sheet.addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            }
            int mode = CameraSettings.MODES[i];
            boolean on = mode == marked;
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(VERTICAL);
            card.setBackgroundResource(on ? R.drawable.bg_card_on : R.drawable.bg_card);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            ImageView symbol = new ImageView(context);
            symbol.setImageResource(ICONS[i]);
            symbol.setColorFilter(context.getColor(on ? R.color.accent : R.color.text));
            card.addView(symbol, new LayoutParams(dp(26), dp(26)));
            TextView name = new TextView(context);
            name.setText(CameraSettings.modeLabel(mode));
            name.setTextSize(15);
            name.setTypeface(title.getTypeface());
            name.setTextColor(context.getColor(on ? R.color.accent : R.color.text));
            name.setPadding(0, dp(8), 0, dp(2));
            card.addView(name);
            TextView about = new TextView(context);
            about.setText(ABOUT[i]);
            about.setTextSize(12);
            about.setTextColor(context.getColor(R.color.muted));
            card.addView(about);
            card.setContentDescription(CameraSettings.modeLabel(mode) + ". " + ABOUT[i]);
            card.setOnClickListener(v -> {
                dialog.dismiss();
                if (mode != marked) {
                    choose(mode);
                }
            });
            card.setOnLongClickListener(v -> {
                Demo demo = new Demo(context);
                demo.show("Mode", CameraSettings.modeLabel(mode), 0, 1);
                CameraControls.present(new android.app.AlertDialog.Builder(context)
                        .setTitle(CameraSettings.modeLabel(mode))
                        .setView(demo)
                        .setPositiveButton("Close", null));
                return true;
            });
            LayoutParams place = new LayoutParams(dp(166), dp(124));
            place.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(card, place);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(context); // for short screens
        scroll.addView(sheet);
        dialog.setContentView(scroll);
        setVisibility(INVISIBLE); // the sheet stands where the row is
        dialog.setOnDismissListener(d -> setVisibility(VISIBLE));
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.getAttributes().y = dp(12);
            window.setAttributes(window.getAttributes());
            window.setDimAmount(0.35f);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
