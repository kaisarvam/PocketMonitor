package com.pocketmonitor.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.pocketmonitor.app.video.Brush;
import com.pocketmonitor.app.video.CubeLut;
import com.pocketmonitor.app.video.Dng;
import com.pocketmonitor.app.video.PhotoFix;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Full detail behind the preview of one photo. The preview shows a lighter copy; where that is magnified, the part
 * in view is read again from the file and given the same crop, look, retouching and brush work.
 */
final class PhotoDetail implements ZoomImageView.Detail {
    /** How one of the copies on screen was made. */
    private static final class Recipe {
        final PhotoFix fix;
        final CubeLut lut;
        final boolean edited;
        final float softAbove;

        Recipe(PhotoFix fix, CubeLut lut, boolean edited, float softAbove) {
            this.fix = fix;
            this.lut = lut;
            this.edited = edited;
            this.softAbove = softAbove;
        }
    }

    private final File file;
    private final int width;
    private final int height;
    private final int shownWidth;
    private final int shownHeight;
    private final Map<Bitmap, Recipe> recipes = new WeakHashMap<>();
    // Only the reading thread touches these.
    private BitmapRegionDecoder decoder;
    private Bitmap whole;

    private PhotoDetail(File file, int width, int height, Bitmap decoded) {
        this.file = file;
        this.width = width;
        this.height = height;
        this.shownWidth = decoded.getWidth();
        this.shownHeight = decoded.getHeight();
    }

    /** @param decoded the copy of the whole file the preview works from; null when the file cannot be read */
    static PhotoDetail open(File file, Bitmap decoded) {
        if (decoded == null) {
            return null;
        }
        Dng raw = file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dng") ? Dng.read(file) : null;
        if (raw != null) {
            return new PhotoDetail(file, raw.width, raw.height, decoded);
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        return bounds.outWidth <= 0 ? null : new PhotoDetail(file, bounds.outWidth, bounds.outHeight, decoded);
    }

    /**
     * Says how a copy shown on screen was made.
     *
     * @param softAbove the magnification of the copy beyond which it lacks the file's detail
     */
    synchronized void made(Bitmap shown, PhotoFix fix, CubeLut lut, boolean edited, float softAbove) {
        recipes.put(shown, new Recipe(fix.copy(), lut, edited, softAbove));
    }

    private synchronized Recipe recipe(Bitmap shown) {
        return recipes.get(shown);
    }

    @Override public float scale() {
        return width / (float) shownWidth;
    }

    @Override public boolean wanted(Bitmap shown, float magnification) {
        Recipe made = recipe(shown);
        // A copy that already holds every pixel of the file only needs help if it was graded from a smaller one.
        return made != null && magnification > made.softAbove * 1.05f
                && (scale() > 1.01f || made.softAbove < 1f);
    }

    @Override public Bitmap read(Bitmap shown, RectF part, int sample) throws IOException {
        Recipe made = recipe(shown);
        if (made == null) {
            return null;
        }
        float scale = scale();
        // Where a point of the edited picture comes from in the file, at full size.
        Matrix toFile = made.fix.toSource(width, height);
        RectF from = new RectF(part);
        toFile.mapRect(from);
        Rect region = new Rect((int) Math.floor(from.left), (int) Math.floor(from.top),
                (int) Math.ceil(from.right), (int) Math.ceil(from.bottom));
        // A margin, so filters and the brush have their neighbours at the edges.
        int margin = 8 * sample;
        if (made.edited) {
            margin = Math.max(margin, width / 100);
            for (Brush.Stroke stroke : made.fix.strokes) {
                if (stroke.effect == Brush.HEAL && !stroke.erase) {
                    margin = Math.max(margin, Math.min(width / 4, stroke.size * width / 200));
                }
            }
        }
        region.inset(-margin, -margin);
        if (!region.intersect(0, 0, width, height)) {
            return null;
        }
        Bitmap source = region(region, sample);
        if (source == null) {
            return null;
        }
        if (made.edited && !made.fix.strokes.isEmpty()) {
            source = source.copy(Bitmap.Config.ARGB_8888, true);
            Brush.paint(source, within(made.fix.strokes, region), width / sample);
        }
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(part.width() / sample)),
                Math.max(1, Math.round(part.height() / sample)), Bitmap.Config.ARGB_8888);
        Matrix place = new Matrix();
        place.setScale(region.width() / (float) source.getWidth(), region.height() / (float) source.getHeight());
        place.postTranslate(region.left, region.top);
        Matrix back = new Matrix();
        toFile.invert(back);
        place.postConcat(back);
        place.postTranslate(-part.left, -part.top);
        place.postScale(out.getWidth() / part.width(), out.getHeight() / part.height());
        new Canvas(out).drawBitmap(source, place, new Paint(Paint.FILTER_BITMAP_FLAG));
        if (made.lut != null) {
            grade(out, made.lut);
        }
        if (made.edited && made.fix.retouches()) {
            made.fix.retouch(out, Math.round(part.left / sample), Math.round(part.top / sample),
                    Math.round(shown.getWidth() * scale / sample), Math.round(shown.getHeight() * scale / sample));
        }
        return out;
    }

    @SuppressWarnings("deprecation")
    private Bitmap region(Rect region, int sample) throws IOException {
        boolean raw = file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dng");
        if (!raw) {
            if (decoder == null) {
                decoder = BitmapRegionDecoder.newInstance(file.getPath(), false);
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return decoder.decodeRegion(region, options);
        }
        // A RAW can only be developed whole.
        if (whole == null) {
            whole = CameraFiles.decode(file, Integer.MAX_VALUE);
        }
        if (whole == null) {
            return null;
        }
        Bitmap cut = Bitmap.createBitmap(whole, region.left, region.top,
                Math.min(region.width(), whole.getWidth() - region.left),
                Math.min(region.height(), whole.getHeight() - region.top));
        return sample == 1 ? cut : Bitmap.createScaledBitmap(cut, Math.max(1, cut.getWidth() / sample),
                Math.max(1, cut.getHeight() / sample), true);
    }

    /** The same strokes, measured against a part of the picture. */
    private List<Brush.Stroke> within(List<Brush.Stroke> strokes, Rect region) {
        List<Brush.Stroke> out = new ArrayList<>();
        for (Brush.Stroke stroke : strokes) {
            Brush.Stroke moved = new Brush.Stroke();
            moved.effect = stroke.effect;
            moved.erase = stroke.erase;
            moved.size = Math.round(stroke.size * (float) width / region.width());
            moved.feather = stroke.feather;
            moved.strength = stroke.strength;
            for (int[] point : stroke.points) {
                moved.points.add(new int[] {
                    Math.round((point[0] / 10_000f * width - region.left) / region.width() * 10_000f),
                    Math.round((point[1] / 10_000f * height - region.top) / region.height() * 10_000f)});
            }
            out.add(moved);
        }
        return out;
    }

    private static void grade(Bitmap picture, CubeLut lut) {
        int w = picture.getWidth();
        int h = picture.getHeight();
        int[] pixels = new int[w * h];
        picture.getPixels(pixels, 0, w, 0, 0, w, h);
        java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
            float[] rgb = new float[3];
            for (int i = y * w; i < (y + 1) * w; i++) {
                int c = pixels[i];
                rgb[0] = ((c >> 16) & 255) / 255f;
                rgb[1] = ((c >> 8) & 255) / 255f;
                rgb[2] = (c & 255) / 255f;
                lut.apply(rgb);
                pixels[i] = (c & 0xFF000000) | Math.round(rgb[0] * 255) << 16 | Math.round(rgb[1] * 255) << 8
                        | Math.round(rgb[2] * 255);
            }
        });
        picture.setPixels(pixels, 0, w, 0, 0, w, h);
    }

    /** Called on the reading thread once the preview has moved on. */
    @Override public void close() {
        if (decoder != null) {
            decoder.recycle();
            decoder = null;
        }
        whole = null;
    }
}
