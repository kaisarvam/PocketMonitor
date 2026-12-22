package com.pocketmonitor.app;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import android.view.SurfaceView;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Looks for faces in the live picture several times a second with ML Kit, on the tablet. */
final class FaceFinder {
    private static final long INTERVAL_MS = 150;
    private static final int WIDTH = 1280;

    private final SurfaceView surface;
    private final Consumer<List<float[]>> found;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable look = this::look;
    private final FaceDetector detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.03f) // people a few steps from a wide lens are small
            .build());
    private boolean stopped;
    private List<float[]> last = new ArrayList<>();
    private static final int MOST = 4;

    /** @param found receives each face as centre x, centre y, width, height, all 0..1. */
    FaceFinder(SurfaceView surface, Consumer<List<float[]>> found) {
        this.surface = surface;
        this.found = found;
        main.postDelayed(look, INTERVAL_MS);
    }

    void stop() {
        stopped = true;
        main.removeCallbacks(look);
        detector.close();
    }

    private void look() {
        if (stopped) {
            return;
        }
        if (!surface.isShown() || !surface.getHolder().getSurface().isValid()
                || surface.getWidth() == 0 || surface.getHeight() == 0) {
            again();
            return;
        }
        Bitmap frame = Bitmap.createBitmap(WIDTH,
                Math.max(2, WIDTH * surface.getHeight() / surface.getWidth()),
                Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, frame, result -> {
                if (stopped) {
                    return;
                }
                if (result != PixelCopy.SUCCESS) {
                    again();
                    return;
                }
                detector.process(InputImage.fromBitmap(frame, 0))
                        .addOnSuccessListener(faces -> report(faces, frame))
                        .addOnFailureListener(e -> Log.w("PocketFaces", "detection failed", e))
                        .addOnCompleteListener(done -> again());
            }, main);
        } catch (IllegalArgumentException surfaceGone) {
            again();
        }
    }

    private void again() {
        if (!stopped) {
            main.postDelayed(look, INTERVAL_MS);
        }
    }

    private void report(List<Face> faces, Bitmap frame) {
        if (stopped) {
            return;
        }
        List<float[]> out = new ArrayList<>();
        for (Face face : faces) {
            Rect box = face.getBoundingBox();
            // At least big enough to see, tap and track.
            out.add(new float[] {
                box.exactCenterX() / frame.getWidth(),
                box.exactCenterY() / frame.getHeight(),
                Math.max(0.07f, Math.min(1, box.width() / (float) frame.getWidth())),
                Math.max(0.12f, Math.min(1, box.height() / (float) frame.getHeight()))});
        }
        // A face must be seen twice in a row, which drops most false finds; keep only the largest few.
        List<float[]> steady = new ArrayList<>();
        for (float[] face : out) {
            for (float[] before : last) {
                if (Math.hypot(face[0] - before[0], face[1] - before[1]) < Math.max(face[2], 0.08f)) {
                    steady.add(face);
                    break;
                }
            }
        }
        last = out;
        steady.sort((a, b) -> Float.compare(b[2] * b[3], a[2] * a[3]));
        found.accept(steady.size() > MOST ? new ArrayList<>(steady.subList(0, MOST)) : steady);
    }
}
