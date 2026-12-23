package com.pocketmonitor.app.video;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;

import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.SingleColorLut;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import com.google.common.collect.ImmutableList;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Makes a new copy of a clip or photo with a colour lookup table baked in. The original is never touched. */
@UnstableApi
public final class LutExporter {
    public interface Callback {
        /** 0..100, on the main thread. */
        void progress(int percent);

        /** Where the copy was saved, e.g. "Movies/PocketMonitor/CLIP_LUT.mp4". */
        void done(String where);

        void failed(String reason);
    }

    private static final String TAG = "PocketLut";

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Transformer transformer;
    private volatile boolean cancelled;
    private File temporary;

    public LutExporter(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean busy() {
        return transformer != null || temporary != null;
    }

    public void cancel() {
        cancelled = true;
        Transformer running = transformer;
        if (running != null) {
            running.cancel();
        }
        transformer = null;
        clean();
    }

    /** Must be called on the main thread. */
    public void exportVideo(File source, CubeLut lut, String outName, Callback callback) {
        cancelled = false;
        File out = new File(context.getCacheDir(), "lut_out.mp4");
        out.delete();
        temporary = out;
        try {
            EditedMediaItem edited = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                    .setEffects(new Effects(ImmutableList.of(),
                            ImmutableList.of(SingleColorLut.createFromCube(lut.toColorCube()))))
                    .build();
            Transformer next = new Transformer.Builder(context)
                    .addListener(new Transformer.Listener() {
                        @Override public void onCompleted(Composition composition, ExportResult result) {
                            transformer = null;
                            if (cancelled) {
                                return;
                            }
                            publish(out, outName, true, callback);
                        }

                        @Override public void onError(Composition composition, ExportResult result,
                                ExportException error) {
                            transformer = null;
                            clean();
                            if (!cancelled) {
                                Log.w(TAG, "video export failed", error);
                                callback.failed(error.getErrorCodeName() + ": " + error.getMessage());
                            }
                        }
                    })
                    .build();
            transformer = next;
            next.start(edited, out.getAbsolutePath());
            poll(next, callback);
        } catch (RuntimeException e) {
            transformer = null;
            clean();
            Log.w(TAG, "video export could not start", e);
            callback.failed(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private void poll(Transformer watched, Callback callback) {
        main.postDelayed(() -> {
            if (transformer != watched) {
                return;
            }
            ProgressHolder holder = new ProgressHolder();
            if (watched.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                callback.progress(holder.progress);
            }
            poll(watched, callback);
        }, 500);
    }

    /** Runs off the main thread; reports on the main thread. */
    public void exportPhoto(File source, CubeLut lut, PhotoFix fix, String outName, Callback callback) {
        cancelled = false;
        File out = new File(context.getCacheDir(), "lut_out.jpg");
        out.delete();
        temporary = out;
        worker.execute(() -> render(source, lut, fix, out, outName, 1, callback));
    }

    /** @param reduce 1 for every pixel of the photo; doubled each time the device runs out of memory */
    private void render(File source, CubeLut lut, PhotoFix fix, File out, String outName, int reduce,
            Callback callback) {
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            Dng raw = source.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dng") ? Dng.read(source) : null;
            if (raw == null) {
                BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
            }
            if (raw == null && bounds.outWidth <= 0) {
                throw new IOException("This photo could not be read.");
            }
            int sample = reduce;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inMutable = true;
            bitmap = raw != null ? raw.bitmap(source, reduce)
                    : BitmapFactory.decodeFile(source.getAbsolutePath(), options);
            if (bitmap == null) {
                throw new IOException("This photo could not be decoded.");
            }
            if (!fix.strokes.isEmpty()) {
                Brush.paint(bitmap, fix.strokes);
            }
            Bitmap shaped = fix.reshape(bitmap);
            if (shaped != bitmap) {
                bitmap.recycle();
                bitmap = shaped.isMutable() ? shaped : shaped.copy(Bitmap.Config.ARGB_8888, true);
            }
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] row = new int[width];
            float[] rgb = new float[3];
            for (int y = 0; lut != null && y < height; y++) {
                if (cancelled) {
                    return;
                }
                bitmap.getPixels(row, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    int p = row[x];
                    rgb[0] = ((p >> 16) & 255) / 255f;
                    rgb[1] = ((p >> 8) & 255) / 255f;
                    rgb[2] = (p & 255) / 255f;
                    lut.apply(rgb);
                    row[x] = (p & 0xFF000000)
                            | Math.round(rgb[0] * 255f) << 16
                            | Math.round(rgb[1] * 255f) << 8
                            | Math.round(rgb[2] * 255f);
                }
                bitmap.setPixels(row, 0, width, 0, y, width, 1);
                if (y % 64 == 0) {
                    int percent = y * 100 / height;
                    main.post(() -> callback.progress(percent));
                }
            }
            fix.retouch(bitmap);
            try (OutputStream stream = new FileOutputStream(out)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream);
            }
            // Keep the photo upright: the pixels were not rotated, so carry the orientation over.
            try {
                int orientation = new ExifInterface(source.getAbsolutePath())
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                ExifInterface copy = new ExifInterface(out.getAbsolutePath());
                copy.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(orientation));
                copy.saveAttributes();
            } catch (IOException ignored) {
                // the photo is still saved, just without the rotation flag
            }
            bitmap.recycle();
            bitmap = null;
            publish(out, outName, false, reduce == 1 ? callback : noted(callback,
                    " at " + width + "×" + height + ": the full size did not fit in memory"));
        } catch (OutOfMemoryError e) {
            if (bitmap != null) {
                bitmap.recycle();
                bitmap = null;
            }
            if (reduce < 4) {
                render(source, lut, fix, out, outName, reduce * 2, callback);
            } else {
                clean();
                main.post(() -> callback.failed("There is not enough memory for this photo."));
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "photo export failed", e);
            clean();
            if (!cancelled) {
                main.post(() -> callback.failed(e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        } finally {
            if (bitmap != null) {
                bitmap.recycle();
            }
        }
    }

    private static Callback noted(Callback to, String note) {
        return new Callback() {
            @Override public void progress(int percent) {
                to.progress(percent);
            }

            @Override public void done(String where) {
                to.done(where + note);
            }

            @Override public void failed(String reason) {
                to.failed(reason);
            }
        };
    }

    /** Copies the finished file into the phone's gallery folders on a worker, then reports. */
    private void publish(File file, String name, boolean video, Callback callback) {
        worker.execute(() -> {
            ContentResolver resolver = context.getContentResolver();
            Uri uri = null;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, video ? "video/mp4" : "image/jpeg");
                String folder = (video ? "Movies" : "Pictures") + "/PocketMonitor";
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
                uri = resolver.insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    throw new IOException("The phone would not create the file.");
                }
                try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri)) {
                    byte[] chunk = new byte[256 * 1024];
                    for (int n; (n = in.read(chunk)) > 0; ) {
                        out.write(chunk, 0, n);
                    }
                }
                clean();
                String where = folder + "/" + name;
                main.post(() -> callback.done(where));
            } catch (IOException e) {
                if (uri != null) {
                    resolver.delete(uri, null, null);
                }
                clean();
                main.post(() -> callback.failed(e.getMessage()));
            }
        });
    }

    private void clean() {
        File file = temporary;
        temporary = null;
        if (file != null) {
            file.delete();
        }
    }
}
