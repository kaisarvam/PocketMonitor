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
        float next = Math.max(fitScale, Math.min(fitScale * MAX, current() * factor));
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
        invalidate();
    }

    @Override protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);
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
