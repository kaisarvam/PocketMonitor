package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.Tracking;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Lies exactly over the picture: a tap focuses, a drag asks the camera to track what is inside,
 * and the boxes and hints show what the camera reports.
 */
public final class TrackingOverlay extends View {
    private static final int IDLE = 0;
    private static final int SEARCHING = 1;
    private static final int TRACKING = 2;
    private static final long POLL_MS = 500;
    private static final long SEARCH_MS = 4_000;
    private static final long SILENCE_MS = 2_000;
    private static final float MIN_BOX = 0.05f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final int slop;
    private final Runnable poll = this::poll;
    private final Runnable fade = () -> {
        hint = null;
        focus = null;
        invalidate();
    };

    private Consumer<DumlFrame> send;
    private List<float[]> faces = new ArrayList<>();
    private boolean suggesting = true;
    /** No face boxes for now: a mode that only takes pictures of a scene wants a clean view. */
    private boolean quiet;
    private long facesSeenAt;
    private int state = IDLE;
    private float[] box; // centre x, centre y, width, height
    private float[] focus;
    private String hint;
    private float downX;
    private float downY;
    private float[] dragging;
    private long startedAt;
    private long heardAt;
    private long ignoreUntil;
    private int nextId = 1;

    public TrackingOverlay(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = context.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setSender(Consumer<DumlFrame> send) {
        this.send = send;
    }

    /** Faces in the picture; a tap on one tracks it. A brief miss keeps the last ones. */
    void faces(List<float[]> found) {
        if (!suggesting || quiet) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (!found.isEmpty()) {
            facesSeenAt = now;
        } else if (now - facesSeenAt < 1_000) {
            return;
        }
        faces = found;
        invalidate();
    }

    void report(Tracking.Report report) {
        long now = SystemClock.elapsedRealtime();
        if (now < ignoreUntil) {
            return; // still talking about the subject that was just dropped
        }
        if (report.locked) {
            heardAt = now;
            if (report.box != null) {
                box = report.box;
            }
            if (state != TRACKING) {
                setState(TRACKING); // includes a subject chosen on the camera's own screen
                handler.removeCallbacks(fade);
                focus = null;
                hint = null;
                handler.removeCallbacks(poll);
                handler.postDelayed(poll, POLL_MS);
            }
        } else if (state == TRACKING) {
            lose("Subject lost");
        }
        invalidate();
    }

    /** Drops the subject at the operator's request. */
    boolean isTracking() {
        return box != null && state == TRACKING;
    }

    /** Whether detected faces are offered for tapping. */
    void suggest(boolean on) {
        suggesting = on;
        if (!on) {
            faces = new ArrayList<>();
            invalidate();
        }
    }

    void quiet(boolean on) {
        if (quiet != on) {
            quiet = on;
            faces = new ArrayList<>();
            invalidate();
        }
    }

    boolean suggesting() {
        return suggesting;
    }

    void stopTracking() {
        send(Tracking.stop());
        ignoreUntil = SystemClock.elapsedRealtime() + 1_000;
        reset();
    }

    /** Forgets everything, for a lost connection. */
    void reset() {
        handler.removeCallbacks(poll);
        handler.removeCallbacks(fade);
        box = null;
        focus = null;
        hint = null;
        dragging = null;
        faces = new ArrayList<>();
        setState(IDLE);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (getWidth() == 0 || getHeight() == 0) {
            return false;
        }
        float x = clamp(event.getX() / getWidth());
        float y = clamp(event.getY() / getHeight());
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                dragging = null;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging != null
                        || Math.hypot(event.getX() - downX, event.getY() - downY) > slop * 2) {
                    float startX = clamp(downX / getWidth());
                    float startY = clamp(downY / getHeight());
                    dragging = new float[] {(startX + x) / 2, (startY + y) / 2,
                        Math.abs(x - startX), Math.abs(y - startY)};
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging == null) {
                    float[] face = faceAt(x, y);
                    if (onClose(event.getX(), event.getY())) {
                        stopTracking();
                    } else if (face != null) {
                        track(face);
                    } else {
                        tap(x, y);
                    }
                } else {
                    track(dragging);
                }
                dragging = null;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = null;
                invalidate();
                return true;
            default:
                return true; // other fingers are on the sticks
        }
    }

    private float[] faceAt(float x, float y) {
        for (float[] f : faces) {
            if (!underControls(f) && Math.abs(x - f[0]) <= f[2] / 2 && Math.abs(y - f[1]) <= f[3] / 2) {
                return f;
            }
        }
        return null;
    }

    /** Where the close mark sits: the box's top right corner, kept on the picture. */
    private float[] closeAt() {
        float r = 18 * density;
        return new float[] {
            Math.max(r, Math.min(getWidth() - r, (box[0] + box[2] / 2) * getWidth())),
            Math.max(r, Math.min(getHeight() - r, (box[1] - box[3] / 2) * getHeight()))};
    }

    private boolean onClose(float px, float py) {
        if (box == null || state == IDLE) {
            return false;
        }
        float[] at = closeAt();
        return Math.hypot(px - at[0], py - at[1]) <= 32 * density;
    }

    private void tap(float x, float y) {
        if (state != IDLE) {
            stopTracking();
        }
        for (DumlFrame frame : Tracking.tapFocus(x, y)) {
            send(frame);
        }
        focus = new float[] {x, y};
        say("Focus", 1_500);
    }

    private void track(float[] wanted) {
        if (wanted[2] < MIN_BOX || wanted[3] < MIN_BOX) {
            say("Box too small — drag a larger area", 2_000);
            return;
        }
        handler.removeCallbacks(fade);
        handler.removeCallbacks(poll);
        focus = null;
        hint = null;
        box = wanted;
        ignoreUntil = 0;
        startedAt = SystemClock.elapsedRealtime();
        send(Tracking.start(nextId, wanted[0], wanted[1], wanted[2], wanted[3]));
        nextId = nextId == 0xFFFF ? 1 : nextId + 1;
        setState(SEARCHING);
        handler.postDelayed(poll, POLL_MS);
    }

    private void poll() {
        long now = SystemClock.elapsedRealtime();
        if (state == SEARCHING && now - startedAt > SEARCH_MS) {
            stopTracking();
            say("No subject found — try another area", 2_500);
        } else if (state == TRACKING && now - heardAt > SILENCE_MS) {
            lose("Subject lost");
        } else if (state != IDLE) {
            send(Tracking.poll());
            handler.postDelayed(poll, POLL_MS);
        }
    }

    private void lose(String why) {
        handler.removeCallbacks(poll);
        box = null;
        setState(IDLE);
        say(why, 2_000);
    }

    private void say(String text, long millis) {
        hint = text;
        handler.removeCallbacks(fade);
        handler.postDelayed(fade, millis);
        invalidate();
    }

    private void send(DumlFrame frame) {
        if (send != null) {
            send.accept(frame);
        }
    }

    private void setState(int next) {
        state = next;
    }

    @Override protected void onDraw(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        if (dragging != null) {
            paint.setColor(0xFFFFFFFF);
            draw(canvas, dragging);
        } else if (box != null) {
            paint.setColor(state == TRACKING ? 0xFF35E06A : 0xFFFFC83D);
            draw(canvas, box);
        }
        paint.setColor(0xFFFFFFFF);
        for (float[] face : faces) {
            // The subject already being followed needs no second box.
            if ((box == null || Math.hypot(face[0] - box[0], face[1] - box[1]) > face[2])
                    && !underControls(face)) {
                draw(canvas, face);
            }
        }
        if (box != null && state != IDLE && dragging == null) {
            float[] at = closeAt();
            float arm = 7 * density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCC000000);
            canvas.drawCircle(at[0], at[1], 18 * density, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFFFFFFFF);
            canvas.drawLine(at[0] - arm, at[1] - arm, at[0] + arm, at[1] + arm, paint);
            canvas.drawLine(at[0] - arm, at[1] + arm, at[0] + arm, at[1] - arm, paint);
        }
        if (focus != null) {
            paint.setColor(0xFFFFC83D);
            canvas.drawCircle(focus[0] * getWidth(), focus[1] * getHeight(), 28 * density, paint);
        }
        String text = hint != null ? hint
                : state == TRACKING ? "Tracking · tap ✕ to stop"
                : state == SEARCHING ? "Looking for the subject…"
                : offerHint() ? "Tap a face to track it" : null;
        if (text != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(16 * density);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setShadowLayer(4 * density, 0, 0, 0xFF000000);
            paint.setColor(0xFFFFFFFF);
            canvas.drawText(text, getWidth() / 2f, Math.max(0, -getTop()) + 58 * density, paint);
            paint.clearShadowLayer();
        }
    }

    private long facesSince;

    /** The "tap a face" line shows for a few seconds when faces appear, then stays out of the way. */
    private boolean offerHint() {
        long now = SystemClock.elapsedRealtime();
        boolean offered = false;
        for (float[] face : faces) {
            offered |= !underControls(face);
        }
        if (!offered) {
            if (now - facesSince > 10_000) {
                facesSince = 0;
            }
            return false;
        }
        if (facesSince == 0) {
            facesSince = now;
        }
        return now - facesSince < 3_000;
    }

    /**
     * A face hidden behind a button or panel would look like part of it, so it is not offered. Only its
     * middle counts: on a phone a face near the camera almost always brushes one of the bars.
     */
    private boolean underControls(float[] face) {
        if (!(getParent() instanceof android.view.ViewGroup)) {
            return false;
        }
        android.view.ViewGroup parent = (android.view.ViewGroup) getParent();
        android.graphics.RectF mine = new android.graphics.RectF(
                getLeft() + (face[0] - face[2] / 2) * getWidth(), getTop() + (face[1] - face[3] / 2) * getHeight(),
                getLeft() + (face[0] + face[2] / 2) * getWidth(), getTop() + (face[1] + face[3] / 2) * getHeight());
        for (int i = parent.indexOfChild(this) + 1; i < parent.getChildCount(); i++) {
            View control = parent.getChildAt(i);
            // Layers as wide as the picture are not controls. A wide phone shows it narrower than the screen.
            boolean fullScreen = control.getWidth() > Math.min(getWidth(), parent.getWidth()) * 0.9f
                    && control.getHeight() > parent.getHeight() * 0.25f;
            if (control.getVisibility() == VISIBLE && control.getId() != R.id.bottomShade && !fullScreen
                    && mine.centerX() >= control.getLeft() && mine.centerX() < control.getRight()
                    && mine.centerY() >= control.getTop() && mine.centerY() < control.getBottom()) {
                return true;
            }
        }
        return false;
    }

    private void draw(Canvas canvas, float[] b) {
        canvas.drawRect((b[0] - b[2] / 2) * getWidth(), (b[1] - b[3] / 2) * getHeight(),
                (b[0] + b[2] / 2) * getWidth(), (b[1] + b[3] / 2) * getHeight(), paint);
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }
}
