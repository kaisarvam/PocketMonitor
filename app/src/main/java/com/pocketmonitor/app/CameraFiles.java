package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Network;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Reads files from the camera and keeps recent thumbnails and previews on the device. */
final class CameraFiles {
    private static final long PREVIEW_LIMIT = 600_000_000L;
    private static final long THUMB_LIMIT = 40_000_000L;

    private CameraFiles() {}

    /** A download and how long the camera says it is (-1 when it does not say). */
    static final class Stream implements AutoCloseable {
        final InputStream in;
        final long length;

        Stream(InputStream in, long length) {
            this.in = in;
            this.length = length;
        }

        @Override public void close() throws IOException {
            in.close();
        }
    }

    /** The camera serves a file from either store by the same address apart from the number. */
    static Stream open(Network link, String path) throws IOException {
        if (link == null) {
            throw new IOException("not connected");
        }
        for (int storage : new int[] {1, 0}) {
            URL url = new URL("http://192.168.2.1/v2?storage=" + storage + "&path=" + Uri.encode(path, "/"));
            HttpURLConnection connection = (HttpURLConnection) link.openConnection(url);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(8_000);
            if (connection.getResponseCode() / 100 == 2) {
                return new Stream(connection.getInputStream(), connection.getContentLengthLong());
            }
            connection.disconnect();
        }
        throw new IOException("the camera does not have " + path);
    }

    /** Copies everything, reporting the running total; a short or cancelled copy is an error. */
    static void copy(Stream from, OutputStream to, BooleanSupplier cancelled, LongConsumer total) throws IOException {
        byte[] chunk = new byte[64 * 1024];
        long done = 0;
        long told = 0;
        for (int n; (n = from.in.read(chunk)) > 0; ) {
            if (cancelled.getAsBoolean()) {
                throw new IOException("cancelled");
            }
            to.write(chunk, 0, n);
            done += n;
            if (done - told >= 500_000) {
                told = done;
                total.accept(done);
            }
        }
        if (from.length > 0 && done < from.length) {
            throw new IOException("the download stopped early");
        }
    }

    static byte[] fetch(Network link, String path) throws IOException {
        try (Stream from = open(link, path)) {
            if (from.length > 60_000_000L) {
                throw new IOException("the file is too large to show");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(from, out, () -> out.size() > 60_000_000, n -> {});
            return out.toByteArray();
        }
    }

    /**
     * A slice of a file: {@code range} is an HTTP byte range such as "0-99" or "-100" for the end.
     * Null when the camera would send the whole file instead.
     */
    static byte[] slice(Network link, String path, String range) throws IOException {
        if (link == null) {
            throw new IOException("not connected");
        }
        for (int storage : new int[] {1, 0}) {
            URL url = new URL("http://192.168.2.1/v2?storage=" + storage + "&path=" + Uri.encode(path, "/"));
            HttpURLConnection connection = (HttpURLConnection) link.openConnection(url);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(8_000);
            connection.setRequestProperty("Range", "bytes=" + range);
            int code = connection.getResponseCode();
            try {
                if (code == 206) {
                    try (InputStream in = connection.getInputStream()) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] chunk = new byte[64 * 1024];
                        for (int n; out.size() < 1_000_000 && (n = in.read(chunk)) > 0; ) {
                            out.write(chunk, 0, n);
                        }
                        return out.toByteArray();
                    }
                }
                if (code == 200) {
                    return null;
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("the camera does not have " + path);
    }

    /** Like {@link #decode(byte[], int)}, without holding a large file in memory as well. */
    static Bitmap decode(File file, int limit) {
        // Android would hand back only the small preview inside a RAW, so it is developed here.
        com.pocketmonitor.app.video.Dng raw = file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dng")
                ? com.pocketmonitor.app.video.Dng.read(file) : null;
        if (raw != null) {
            int step = 1;
            while (Math.max(raw.width, raw.height) / step > limit) {
                step *= 2;
            }
            try {
                return raw.bitmap(file, step);
            } catch (IOException e) {
                return null;
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getPath(), options);
    }

    static Bitmap decode(byte[] data, int limit) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private static File folder(Context context, String name) {
        File folder = new File(context.getCacheDir(), name);
        folder.mkdirs();
        return folder;
    }

    private static String flat(String path) {
        return path.replace('/', '_');
    }

    static File thumbFile(Context context, String path) {
        return new File(folder(context, "thumbs"), flat(path) + ".jpg");
    }

    static void saveThumb(Context context, String path, Bitmap bitmap) {
        trim(folder(context, "thumbs"), THUMB_LIMIT);
        try (OutputStream out = new FileOutputStream(thumbFile(context, path))) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
        } catch (IOException ignored) {
            // the thumbnail is fetched again next time
        }
    }

    /** Where a finished preview of this camera file is kept. It exists only when complete. */
    static File previewFile(Context context, String path, String extension) {
        return new File(folder(context, "previews"), flat(path) + extension);
    }

    /** Makes room before a new preview is written; the oldest go first. */
    static void trimPreviews(Context context) {
        new File(context.getCacheDir(), "preview.mp4").delete(); // left by 0.1
        trim(folder(context, "previews"), PREVIEW_LIMIT);
    }

    private static void trim(File folder, long limit) {
        File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        long total = 0;
        for (File file : files) {
            total += file.length();
            if (total > limit) {
                file.delete();
            }
        }
    }
}
