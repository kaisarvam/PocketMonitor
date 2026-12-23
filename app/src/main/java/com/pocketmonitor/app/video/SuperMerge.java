package com.pocketmonitor.app.video;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.IOException;
import java.util.function.IntConsumer;

/** Feeds the shots' files to {@link SuperStitch} and collects the finished picture. */
public final class SuperMerge {
    private SuperMerge() {
    }

    public static final class Picture {
        /** Some overlap could not be matched: the source photos are worth keeping. */
        public boolean unsure;
        public Bitmap bitmap;
        /** Share of the overlaps where the shots disagree. */
        public float moved;
    }

    /**
     * @param files the shots in the order they were taken
     * @param plan  how they were aimed
     */
    public static Picture merge(File[] files, SuperPlan plan, boolean forgiving, IntConsumer percent)
            throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(files[0].getPath(), bounds);
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        if (width <= 0 || height <= 0) {
            throw new IOException("a shot could not be read");
        }
        if (files.length != plan.shots()) {
            throw new IOException("this set needs " + plan.shots() + " photos, not " + files.length);
        }
        // A 1:1 photo has the same pixels per degree as 16:9, and is 4/5 as wide.
        double focal = plan.focal * (Math.abs(width - height) < width / 10 ? 1.25 : 1);
        SuperStitch.Shots shots = new SuperStitch.Shots() {
            @Override public int width() {
                return width;
            }

            @Override public int height() {
                return height;
            }

            @Override public int[] read(int index, int w, int h) throws IOException {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = Math.max(1, Integer.highestOneBit(width / w));
                Bitmap part = BitmapFactory.decodeFile(files[index].getPath(), options);
                if (part == null) {
                    throw new IOException("a shot could not be read");
                }
                Bitmap fitted = Bitmap.createScaledBitmap(part, w, h, true);
                int[] pixels = new int[w * h];
                fitted.getPixels(pixels, 0, w, 0, 0, w, h);
                if (fitted != part) {
                    fitted.recycle();
                }
                part.recycle();
                return pixels;
            }
        };
        Picture picture = new Picture();
        SuperStitch.Sink sink = new SuperStitch.Sink() {
            @Override public void size(int w, int h) {
                picture.bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            }

            @Override public void rows(int[] argb, int top, int count) {
                picture.bitmap.setPixels(argb, 0, picture.bitmap.getWidth(), 0, top, picture.bitmap.getWidth(), count);
            }

            @Override public void read(int[] argb, int top, int count) {
                picture.bitmap.getPixels(argb, 0, picture.bitmap.getWidth(), 0, top, picture.bitmap.getWidth(), count);
            }
        };
        try {
            SuperStitch.Result result = SuperStitch.stitch(shots, plan.aims(), focal, plan.tilt, plan.halfW,
                    plan.halfH, forgiving, sink, percent);
            picture.moved = result.moved;
            picture.unsure = result.unsure;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            if (picture.bitmap != null) {
                picture.bitmap.recycle();
            }
            throw e;
        }
        return picture;
    }
}
