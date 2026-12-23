package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** A picture that can be pinched, double-tapped to zoom, dragged, and swiped to the next one. */
@android.annotation.SuppressLint("AppCompatCustomView")
public class ZoomImageView extends ImageView {
    public interface Swipe {
        void onSwipe(boolean next);
    }

    private static final float MAX = 6f;
    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;
    private float fitScale = 1f;
    private Swipe swipe;

    public ZoomImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        scaler = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (tap != null) {
                    Matrix inverse = new Matrix();
                    matrix.invert(inverse);
                    float[] point = {e.getX(), e.getY()};
                    inverse.mapPoints(point);
                    Tap t = tap;
                    tap = null;
                    t.onTap(point[0], point[1]);
                    return true;
                }
                return false;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                float target = current() > fitScale * 1.05f ? fitScale : fitScale * 3f;
                zoomBy(target / current(), e.getX(), e.getY());
                return true;
            }

            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (current() > fitScale * 1.02f) {
                    matrix.postTranslate(-dx, -dy);
                    fix();
                    setImageMatrix(matrix);
                }
                return true;
            }

            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (current() <= fitScale * 1.02f && swipe != null && Math.abs(vx) > 900
                        && Math.abs(vx) > Math.abs(vy)) {
                    swipe.onSwipe(vx < 0);
                    return true;
                }
                return false;
            }
        });
    }

    void setSwipe(Swipe swipe) {
        this.swipe = swipe;
    }

    public interface Tap {
        /** A tap, in picture pixels. */
        void onTap(float pictureX, float pictureY);
    }

    private Tap tap;

    /** While set, a single tap reports where on the picture it landed. */
    void setTap(Tap tap) {
        this.tap = tap;
    }

    /** Where the file's own pixels come from when the copy on screen has fewer. */
    interface Detail {
        /** The file's pixels for each pixel of the copy on screen. */
        float scale();

        /** Whether this copy, magnified this much, lacks detail the file has. */
        boolean wanted(android.graphics.Bitmap shown, float magnification);

        /** The given part, measured in the file's pixels, made the way the copy was; null when it cannot be. */
        android.graphics.Bitmap read(android.graphics.Bitmap shown, RectF part, int sample)
                throws java.io.IOException;

        void close();
    }

    /** A part of one copy at full detail, and where on the copy it lies. */
    private static final class Patch {
        final android.graphics.Bitmap of;
        final android.graphics.Bitmap pixels;
        final RectF at;

        Patch(android.graphics.Bitmap of, android.graphics.Bitmap pixels, RectF at) {
            this.of = of;
            this.pixels = pixels;
            this.at = at;
        }
    }

    private final java.util.concurrent.ExecutorService reader =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.graphics.Paint sharp = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final Runnable sharpen = this::sharpen;
    private Detail detail;
    private Patch patch;
    private Patch originalPatch;
    private volatile int wanted;

    /** The full file behind the pictures shown from now on; null for none. */
    void setDetail(Detail next) {
        removeCallbacks(sharpen);
        wanted++;
        Detail old = detail;
        if (old != null && old != next) {
            reader.execute(old::close);
        }
        detail = next;
        patch = null;
        originalPatch = null;
        postDelayed(sharpen, 60);
    }

    /** Reads the part in view again, after what made it has changed. */
    void refreshDetail() {
        removeCallbacks(sharpen);
        postDelayed(sharpen, 120);
    }

    private android.graphics.Bitmap shown() {
        Drawable d = getDrawable();
        return d instanceof android.graphics.drawable.BitmapDrawable
                ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null;
    }

    private void sharpen() {
        Detail from = detail;
        android.graphics.Bitmap picture = shown();
        if (from == null || picture == null || getWidth() == 0) {
            return;
        }
        float magnification = current();
        android.graphics.Bitmap original = compareMode != 0 ? compareOriginal : null;
        boolean main = from.wanted(picture, magnification);
        boolean under = original != null && from.wanted(original, magnification);
        if (!main && !under) {
            return;
        }
        Matrix back = new Matrix();
        matrix.invert(back);
        RectF seen = new RectF(0, 0, getWidth(), getHeight());
        back.mapRect(seen);
        if (!seen.intersect(0, 0, picture.getWidth(), picture.getHeight())) {
            return;
        }
        float scale = from.scale();
        RectF part = new RectF((float) Math.floor(seen.left * scale), (float) Math.floor(seen.top * scale),
                (float) Math.ceil(seen.right * scale), (float) Math.ceil(seen.bottom * scale));
        RectF at = new RectF(part.left / scale, part.top / scale, part.right / scale, part.bottom / scale);
        // No finer than the screen can show, which also bounds the memory it takes.
        int sample = 1;
        while (part.width() / sample > getWidth() * 1.4f || part.height() / sample > getHeight() * 1.4f) {
            sample *= 2;
        }
        int step = sample;
        int request = ++wanted;
        reader.execute(() -> {
            if (request != wanted) {
                return;
            }
            try {
                Patch first = main ? new Patch(picture, from.read(picture, part, step), at) : null;
                Patch second = under ? new Patch(original, from.read(original, part, step), at) : null;
                post(() -> {
                    if (request == wanted) {
                        if (first != null && first.pixels != null) {
                            patch = first;
                        }
                        if (second != null && second.pixels != null) {
                            originalPatch = second;
                        }
                        invalidate();
                    }
                });
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("ZoomImageView", "no full detail", e);
            }
        });
    }

    @Override public void setImageMatrix(Matrix m) {
        super.setImageMatrix(m);
        // Read once the fingers rest, not on every step of a pinch.
        if (sharpen != null) {
            refreshDetail();
        }
    }

    /** Swaps in another picture of the same size (a graded copy) without losing the zoom. */
    void showVariant(android.graphics.Bitmap bitmap) {
        super.setImageDrawable(new android.graphics.drawable.BitmapDrawable(getResources(), bitmap));
        setImageMatrix(matrix);
    }

    @Override public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        fit();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fit();
    }

    private void fit() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0) {
            return;
        }
        float scale = Math.min((float) getWidth() / d.getIntrinsicWidth(),
                (float) getHeight() / d.getIntrinsicHeight());
        fitScale = scale;
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postTranslate((getWidth() - d.getIntrinsicWidth() * scale) / 2f,
                (getHeight() - d.getIntrinsicHeight() * scale) / 2f);
        setImageMatrix(matrix);
    }

    private float current() {
        matrix.getValues(values);
        return values[Matrix.MSCALE_X];
    }

    private void zoomBy(float factor, float x, float y) {
        // Far enough to look at the file's own pixels, however large it is.
        float most = Math.max(fitScale * MAX, detail == null ? 0 : detail.scale() * 2);
        float next = Math.max(fitScale, Math.min(most, current() * factor));
        factor = next / current();
        matrix.postScale(factor, factor, x, y);
        fix();
        setImageMatrix(matrix);
    }

    /** Keeps the picture from being dragged away from the edges. */
    private void fix() {
        Drawable d = getDrawable();
        if (d == null) {
            return;
        }
        RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        matrix.mapRect(r);
        float dx = 0;
        float dy = 0;
        if (r.width() <= getWidth()) {
            dx = (getWidth() - r.width()) / 2f - r.left;
        } else if (r.left > 0) {
            dx = -r.left;
        } else if (r.right < getWidth()) {
            dx = getWidth() - r.right;
        }
        if (r.height() <= getHeight()) {
            dy = (getHeight() - r.height()) / 2f - r.top;
        } else if (r.top > 0) {
            dy = -r.top;
        } else if (r.bottom < getHeight()) {
            dy = getHeight() - r.bottom;
        }
        matrix.postTranslate(dx, dy);
    }

    private android.graphics.Bitmap compareOriginal;
    private int compareMode;
    private float compareFraction = 0.5f;
    private final android.graphics.Paint comparePaint = new android.graphics.Paint(
            android.graphics.Paint.FILTER_BITMAP_FLAG);

    /** Before/after on the photo: 0 off, 1 original left of the divider, 2 original right, 3 overlay. */
    void setCompare(android.graphics.Bitmap original, int mode, float fraction) {
        compareOriginal = original;
        compareMode = mode;
        compareFraction = fraction;
        refreshDetail();
        invalidate();
    }

    @Override protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);
        if (patch != null && patch.of == shown()) {
            canvas.save();
            canvas.concat(getImageMatrix());
            canvas.drawBitmap(patch.pixels, null, patch.at, sharp);
            canvas.restore();
        }
        if (compareMode == 0 || compareOriginal == null) {
            return;
        }
        canvas.save();
        float edge = compareFraction * getWidth();
        if (compareMode == 1) {
            canvas.clipRect(0, 0, edge, getHeight());
            comparePaint.setAlpha(255);
        } else if (compareMode == 2) {
            canvas.clipRect(edge, 0, getWidth(), getHeight());
            comparePaint.setAlpha(255);
        } else {
            comparePaint.setAlpha(Math.round(compareFraction * 255));
        }
        canvas.concat(getImageMatrix());
        canvas.drawBitmap(compareOriginal, 0, 0, comparePaint);
        if (originalPatch != null && originalPatch.of == compareOriginal) {
            canvas.drawBitmap(originalPatch.pixels, null, originalPatch.at, comparePaint);
        }
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaler.onTouchEvent(event);
        if (!scaler.isInProgress()) {
            gestures.onTouchEvent(event);
        }
        return true;
    }
}
