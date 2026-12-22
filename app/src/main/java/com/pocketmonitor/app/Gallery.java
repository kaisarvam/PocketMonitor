package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Network;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.Media;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The camera's photos and videos: a grid, and a full-screen preview of the one tapped. */
final class Gallery {
    interface Camera {
        void send(DumlFrame frame);

        /** Live view stops while the camera is showing its files. */
        void browsing(boolean on);

        Network network();
    }

    private static final String TAG = "PocketMedia";
    private static final long QUIET_MS = 1_500;
    private static final long ANSWER_MS = 4_000;

    private final Context context;
    private final Camera camera;
    private final View screen;
    private final GridView grid;
    private final ImageView picture;
    private final LutPlayer video;
    private final TextView message;
    private final Button back;
    private final View actions;
    private final View pager;
    private final TextView count;
    private Media.Item previewing;
    private final com.pocketmonitor.app.video.LutStore lutStore;
    private final com.pocketmonitor.app.video.LutExporter lutExporter;
    private final Button lutButton;
    private final Button cancelLutButton;
    private final Button previewLutButton;
    private final Button compareButton;
    private final Button compareModeButton;
    private final CompareOverlay compareOverlay;
    private int compareMode;
    private float compareFraction = 0.5f;
    private final Button gradeButton;
    private Bitmap photoOriginal;
    private Bitmap photoSmall;
    private boolean photoShowsOriginal;
    /** The colour grade shared by the preview, Save with LUT and photos. Neutral means no grade. */
    private final com.pocketmonitor.app.video.GradeStack grade = new com.pocketmonitor.app.video.GradeStack();
    /** The look shown on videos in the gallery, kept while moving between clips. Null shows the original. */
    private String previewKey;
    private int previewStrength = 100;
    private int lastSource = -1;
    /** What the clip on screen was recorded in, read from the file itself; -1 when the file does not say. */
    private int clipSource = -1;
    private int lutRequest;
    private int cameraColorMode = -1;
    private boolean savingLut;
    private int lutToken;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService gradeWork = Executors.newSingleThreadExecutor();
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    private final Media.Assembler assembler = new Media.Assembler();
    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<>(150);
    private final Runnable listed = this::showList;
    private List<Media.Item> items = new ArrayList<>();
    private boolean open;
    private int counter = 1;
    private int attempts;
    /** Downloads that finish after the operator has moved on are dropped. */
    private int showing;

    Gallery(Context context, View screen, Camera camera) {
        this.context = context;
        this.screen = screen;
        this.camera = camera;
        grid = screen.findViewById(R.id.galleryGrid);
        picture = screen.findViewById(R.id.galleryPicture);
        video = screen.findViewById(R.id.galleryVideo);
        message = screen.findViewById(R.id.galleryMessage);
        back = screen.findViewById(R.id.galleryBack);
        pager = screen.findViewById(R.id.galleryPager);
        count = screen.findViewById(R.id.galleryCount);
        screen.findViewById(R.id.galleryPrev).setOnClickListener(v -> step(-1));
        screen.findViewById(R.id.galleryNext).setOnClickListener(v -> step(1));
        ((ZoomImageView) picture).setSwipe(next -> step(next ? 1 : -1));
        actions = screen.findViewById(R.id.galleryActions);
        lutStore = new com.pocketmonitor.app.video.LutStore(context);
        lutExporter = new com.pocketmonitor.app.video.LutExporter(context);
        lutButton = screen.findViewById(R.id.galleryLut);
        cancelLutButton = screen.findViewById(R.id.galleryCancelLut);
        lutButton.setOnClickListener(v -> saveWithLut());
        cancelLutButton.setOnClickListener(v -> cancelLut(true));
        screen.findViewById(R.id.gallerySave).setOnClickListener(v -> export(false));
        screen.findViewById(R.id.galleryShare).setOnClickListener(v -> export(true));
        back.setOnClickListener(v -> back());
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> preview(items.get(position)));
        previewLutButton = screen.findViewById(R.id.galleryPreviewLut);
        compareButton = screen.findViewById(R.id.galleryCompare);
        compareModeButton = screen.findViewById(R.id.galleryCompareMode);
        compareOverlay = screen.findViewById(R.id.galleryCompareOverlay);
        compareModeButton.setOnClickListener(v -> {
            compareMode = (compareMode + 1) % 3;
            compareFraction = 0.5f;
            applyCompare();
        });
        compareOverlay.setChanged((mode, fraction) -> {
            compareFraction = fraction;
            applyCompare();
        });
        previewLutButton.setOnClickListener(v -> choosePreviewLut());
        gradeButton = screen.findViewById(R.id.galleryGrade);
        gradeButton.setOnClickListener(v -> openGrade());
        compareButton.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                compareOriginal(true);
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                compareOriginal(false);
            }
            return true;
        });
    }

    /** The camera's current colour mode, used to guess how a clip was recorded. */
    void setColorMode(int mode) {
        cameraColorMode = mode;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        open = true;
        items = new ArrayList<>();
        adapter.notifyDataSetChanged();
        assembler.clear();
        screen.setVisibility(View.VISIBLE);
        showGrid();
        say("Reading the camera's files…");
        camera.browsing(true);
        camera.send(Media.playback(true));
        attempts = 0;
        main.postDelayed(this::ask, 1_000);
    }

    /** The camera sometimes answers an empty listing the first time, so ask again. */
    private void ask() {
        if (!open) {
            return;
        }
        attempts++;
        assembler.clear();
        camera.send(Media.list(counter++ & 0x7F, false));
        camera.send(Media.trigger());
        camera.send(Media.list(counter++ & 0x7F, true));
        main.removeCallbacks(listed);
        main.postDelayed(listed, ANSWER_MS);
    }

    /** Returns to live view. */
    void close() {
        if (!open) {
            return;
        }
        reset();
        camera.send(Media.playback(false));
        camera.browsing(false);
    }

    /** Hides without talking to the camera, for a lost connection. */
    void reset() {
        open = false;
        showing++;
        main.removeCallbacksAndMessages(null);
        video.stopPlayback();
        picture.setImageBitmap(null);
        screen.setVisibility(View.GONE);
    }

    void onFrame(DumlFrame frame) {
        if (open && assembler.add(frame)) {
            main.removeCallbacks(listed);
            main.postDelayed(listed, QUIET_MS);
        }
    }

    private void back() {
        if (savingLut) {
            cancelLut(true);
        }
        if (grid.getVisibility() == View.VISIBLE) {
            close();
        } else {
            showGrid();
        }
    }

    private void showList() {
        items = assembler.items();
        if (items.isEmpty() && attempts < 4) {
            Log.i(TAG, "empty listing, asking again");
            main.postDelayed(this::ask, 500);
            return;
        }
        Log.i(TAG, "files=" + items.size() + " thumbs=" + items.stream().filter(i -> i.thumb != null).count()
                + " proxies=" + items.stream().filter(i -> i.proxy != null).count());
        adapter.notifyDataSetChanged();
        say(items.isEmpty() ? "No photos or videos were listed." : null);
    }

    /** Moves to the neighbouring photo or clip, newest first. */
    private void step(int direction) {
        int index = items.indexOf(previewing) + direction;
        if (previewing != null && index >= 0 && index < items.size()) {
            preview(items.get(index));
        }
    }

    private void showGrid() {
        showing++;
        previewing = null;
        actions.setVisibility(View.GONE);
        pager.setVisibility(View.GONE);
        video.stopPlayback();
        video.setVisibility(View.GONE);
        picture.setVisibility(View.GONE);
        picture.setImageBitmap(null);
        grid.setVisibility(View.VISIBLE);
        compareMode = 0;
        compareFraction = 0.5f;
        compareOverlay.setMode(0, 0.5f);
        compareModeButton.setText("Compare");
        compareModeButton.setVisibility(View.GONE);
        back.setText("Live view");
        say(null);
    }

    private void say(String text) {
        message.setText(text);
        message.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private void preview(Media.Item item) {
        int request = ++showing;
        previewing = item;
        actions.setVisibility(View.VISIBLE);
        pager.setVisibility(View.VISIBLE);
        count.setText((items.indexOf(item) + 1) + " / " + items.size());
        video.stopPlayback();
        video.setVisibility(View.GONE);
        picture.setVisibility(View.GONE);
        grid.setVisibility(View.GONE);
        back.setText("Back");
        clipSource = -1;
        compareMode = 0;
        compareFraction = 0.5f;
        compareOverlay.setMode(0, 0.5f);
        compareModeButton.setText("Compare");
        photoOriginal = null;
        photoSmall = null;
        photoShowsOriginal = false;
        boolean rawPhoto = item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".dng");
        previewLutButton.setVisibility(rawPhoto ? View.GONE : View.VISIBLE);
        gradeButton.setVisibility(rawPhoto ? View.GONE : View.VISIBLE);
        if (!item.isVideo() && previewKey != null && (previewKey.startsWith(com.pocketmonitor.app.video.LutStore.DJI)
                || previewKey.startsWith(com.pocketmonitor.app.video.LutStore.BASE)
                || previewKey.contains("@"))) {
            previewKey = null; // log looks make no sense on a normal photo
        }
        showPreviewLutState();
        say("Loading " + item.name() + "…");
        if (item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".dng")) {
            say("RAW photos cannot be previewed here.");
            return;
        }
        Network link = camera.network();
        network.execute(() -> {
            try {
                if (item.isVideo()) {
                    File file = download(link, item, request);
                    int detected = com.pocketmonitor.app.video.ClipInfo.source(file);
                    main.post(() -> {
                        if (request == showing) {
                            clipSource = detected;
                            fitLookToClip();
                            say(null);
                            video.setVisibility(View.VISIBLE);
                            video.play(file);
                            applyPreviewLut();
                        }
                    });
                } else {
                    Bitmap bitmap = decode(fetch(link, item.path), 2560);
                    main.post(() -> {
                        if (request == showing) {
                            say(bitmap == null ? "This file could not be shown." : null);
                            picture.setImageBitmap(bitmap);
                            picture.setVisibility(View.VISIBLE);
                            photoOriginal = bitmap;
                            if (bitmap != null) {
                                float f = 1000f / Math.max(bitmap.getWidth(), bitmap.getHeight());
                                photoSmall = f >= 1f ? bitmap : Bitmap.createScaledBitmap(bitmap,
                                        Math.round(bitmap.getWidth() * f), Math.round(bitmap.getHeight() * f), true);
                            }
                            applyPreviewLut();
                        }
                    });
                }
            } catch (IOException e) {
                Log.w(TAG, "preview failed", e);
                main.post(() -> {
                    if (request == showing) {
                        say("Could not load it: " + e.getMessage());
                    }
                });
            }
        });
    }

    /** Videos play from a local copy: the small proxy when there is one, else the original. */
    private File download(Network link, Media.Item item, int request) throws IOException {
        String stem = item.path.substring(0, item.path.lastIndexOf('.'));
        List<String> candidates = new ArrayList<>();
        if (item.proxy != null) {
            candidates.add(item.proxy);
        }
        candidates.add(stem + ".LRF");
        candidates.add(item.path);
        IOException failure = null;
        File file = new File(context.getCacheDir(), "preview.mp4");
        for (String path : candidates) {
            try (InputStream in = connect(link, path); OutputStream out = new FileOutputStream(file)) {
                byte[] chunk = new byte[64 * 1024];
                long total = 0;
                long shown = 0;
                for (int n; (n = in.read(chunk)) > 0; ) {
                    if (request != showing) {
                        throw new IOException("cancelled");
                    }
                    out.write(chunk, 0, n);
                    total += n;
                    if (total - shown >= 2_000_000) {
                        shown = total;
                        long megabytes = total / 1_000_000;
                        main.post(() -> {
                            if (request == showing) {
                                say("Loading " + item.name() + "… " + megabytes + " MB");
                            }
                        });
                    }
                }
                return file;
            } catch (IOException e) {
                failure = e;
                if (request != showing) {
                    break;
                }
            }
        }
        throw failure;
    }

    /** The camera serves a file from either store by the same address apart from the number. */
    /** Copies the full-quality original to the phone's Pictures or Movies, and optionally shares it. */
    private void export(boolean share) {
        Media.Item item = previewing;
        if (item == null) {
            return;
        }
        int request = showing;
        Network link = camera.network();
        say("Saving " + item.name() + "…");
        network.execute(() -> {
            try {
                String lower = item.name().toLowerCase(java.util.Locale.ROOT);
                String type = item.isVideo() ? "video/mp4" : lower.endsWith(".dng") ? "image/x-adobe-dng"
                        : "image/jpeg";
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, item.name());
                values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type);
                values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        (item.isVideo() ? "Movies" : "Pictures") + "/PocketMonitor");
                android.net.Uri collection = item.isVideo()
                        ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                android.content.ContentResolver resolver = context.getContentResolver();
                android.net.Uri uri = resolver.insert(collection, values);
                if (uri == null) {
                    throw new IOException("the phone would not create the file");
                }
                try (InputStream in = connect(link, item.path); OutputStream out = resolver.openOutputStream(uri)) {
                    byte[] chunk = new byte[64 * 1024];
                    long total = 0;
                    for (int n; (n = in.read(chunk)) > 0; ) {
                        out.write(chunk, 0, n);
                        total += n;
                        long megabytes = total / 1_000_000;
                        if (total % (4 * 64 * 1024) < 64 * 1024) {
                            main.post(() -> say("Saving " + item.name() + "… " + megabytes + " MB"));
                        }
                    }
                } catch (IOException e) {
                    resolver.delete(uri, null, null);
                    throw e;
                }
                main.post(() -> {
                    say(null);
                    android.widget.Toast.makeText(context, "Saved to " + (item.isVideo() ? "Movies" : "Pictures")
                            + "/PocketMonitor", android.widget.Toast.LENGTH_LONG).show();
                    if (share) {
                        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType(type)
                                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        context.startActivity(android.content.Intent.createChooser(send, "Share")
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                });
            } catch (IOException e) {
                Log.w(TAG, "export failed", e);
                main.post(() -> {
                    if (request == showing) {
                        say("Could not save it: " + e.getMessage());
                    }
                });
            }
        });
    }

    /** Asks which look to use, then downloads the original and saves a copy with it applied. */
    private void saveWithLut() {
        Media.Item item = previewing;
        if (item == null) {
            return;
        }
        if (savingLut) {
            android.widget.Toast.makeText(context, "Already saving a copy", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".dng")) {
            android.widget.Toast.makeText(context, "A LUT can be applied to videos and JPEG photos, not RAW (DNG).",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        int source = defaultSource();
        LutChooser.show(context, lutStore, source, "Save with LUT",
                grade.isNeutral() ? "Makes a new copy with the look applied. The original stays as it is."
                        : "Makes a new copy with the look and your colour grade applied. The original stays as it is.",
                "Save copy", !grade.isNeutral(),
                previewKey != null || !grade.isNeutral() ? previewKey : defaultKey(source), previewStrength,
                !item.isVideo(), (key, percent, chosenSource) -> {
                    lastSource = chosenSource;
                    startLutExport(item, key, percent);
                });
    }

    /** The colour mode the clip was probably recorded in: what was chosen last, else what the camera is set to. */
    private int defaultSource() {
        if (previewing != null && !previewing.isVideo()) {
            return LutChooser.NORMAL;
        }
        if (clipSource >= 0) {
            return clipSource;
        }
        return cameraColorMode == 0x41 ? LutChooser.DLOG2 : cameraColorMode == 0x17 ? LutChooser.DLOG
                : LutChooser.NORMAL;
    }

    /** A look chosen on another clip is re-aimed at this clip's colour mode (or dropped if it cannot apply). */
    private void fitLookToClip() {
        if (previewKey == null || clipSource < 0) {
            return;
        }
        String suffix = clipSource == LutChooser.DLOG2 ? com.pocketmonitor.app.video.LutStore.DLOG2
                : clipSource == LutChooser.DLOG ? com.pocketmonitor.app.video.LutStore.DLOG : "";
        if (previewKey.startsWith(com.pocketmonitor.app.video.LutStore.LOOK)) {
            String name = previewKey.substring(com.pocketmonitor.app.video.LutStore.LOOK.length());
            int at = name.indexOf('@');
            previewKey = com.pocketmonitor.app.video.LutStore.LOOK + (at < 0 ? name : name.substring(0, at)) + suffix;
        } else if (clipSource == LutChooser.NORMAL && (previewKey.startsWith(com.pocketmonitor.app.video.LutStore.DJI)
                || previewKey.startsWith(com.pocketmonitor.app.video.LutStore.BASE))) {
            previewKey = null;
        }
        showPreviewLutState();
    }

    private static String defaultKey(int source) {
        String suffix = source == LutChooser.DLOG2 ? com.pocketmonitor.app.video.LutStore.DLOG2
                : source == LutChooser.DLOG ? com.pocketmonitor.app.video.LutStore.DLOG : "";
        return com.pocketmonitor.app.video.LutStore.LOOK
                + com.pocketmonitor.app.video.Looks.all().get(0).name + suffix;
    }

    /** Picks a look to see on the video that is playing. Nothing is saved. */
    private void choosePreviewLut() {
        int source = defaultSource();
        LutChooser.show(context, lutStore, source, "Preview LUT",
                previewing != null && previewing.isVideo() ? "Plays this clip with the look applied. Nothing is saved."
                        : "Shows this photo with the look applied. Nothing is saved.", "Preview", true, previewKey,
                previewStrength, previewing != null && !previewing.isVideo(), (key, percent, chosenSource) -> {
                    previewKey = key;
                    previewStrength = percent;
                    lastSource = chosenSource;
                    showPreviewLutState();
                    applyPreviewLut();
                });
    }

    private void showPreviewLutState() {
        previewLutButton.setText(previewKey == null ? "Preview LUT"
                : "LUT: " + com.pocketmonitor.app.video.LutStore.label(previewKey));
        gradeButton.setText(grade.isNeutral() ? "Grade" : "Grade \u2022");
        boolean graded = (previewKey != null || !grade.isNeutral()) && previewLutButton.getVisibility() == View.VISIBLE;
        compareButton.setVisibility(graded ? View.VISIBLE : View.GONE);
        compareModeButton.setVisibility(graded ? View.VISIBLE : View.GONE);
        if (!graded && compareMode != 0) {
            compareMode = 0;
            applyCompare();
        }
    }

    /** Opens the grading sliders; every change is shown on the playing video straight away. */
    private void openGrade() {
        String note = previewKey == null ? null
                : "Applied after the look: " + com.pocketmonitor.app.video.LutStore.label(previewKey);
        GradePanel.show(context, grade, defaultSource(), note, previewing != null && !previewing.isVideo(),
                new GradePanel.Listener() {
            @Override public void gradeChanged() {
                showPreviewLutState();
                applyPreviewLut();
            }

            @Override public void sourceChanged(int source) {
                lastSource = source;
                applyPreviewLut();
            }

            @Override public void compare(boolean original) {
                compareOriginal(original);
            }

            @Override public void pickColor(GradePanel.PickResult result) {
                armColorPick(result);
            }

            @Override public void cancelPick() {
                video.cancelPick();
                ((ZoomImageView) picture).setTap(null);
            }
        });
    }

    /**
     * The table to show or export: the chosen look (or, for log footage with only a grade, the log conversion),
     * with the grade on top. Null means the original picture. Runs off the main thread.
     */
    private com.pocketmonitor.app.video.CubeLut buildLut(String key, int percent,
            com.pocketmonitor.app.video.GradeStack snapshot, int source) throws IOException {
        com.pocketmonitor.app.video.CubeLut base = baseLut(key, percent, snapshot, source);
        return snapshot.isNeutral() ? base : snapshot.bake(base);
    }

    /** Before/after: off, split (original left), split (original right), overlay at 50%. */
    private void applyCompare() {
        compareOverlay.setMode(compareMode, compareFraction);
        compareModeButton.setText(compareMode == 0 ? "Compare"
                : compareMode == 1 ? "Before | After"
                : "After | Before");
        video.setCompare(compareMode, compareFraction);
        ((ZoomImageView) picture).setCompare(photoOriginal, compareMode, compareFraction);
    }

    /** Hold to compare: the original picture while held, then the graded one again. */
    private void compareOriginal(boolean original) {
        if (previewing != null && !previewing.isVideo()) {
            photoShowsOriginal = original;
            Bitmap shown = original ? photoOriginal : lastGraded;
            if (shown != null) {
                ((ZoomImageView) picture).showVariant(shown);
            }
        } else {
            video.setBypass(original);
        }
    }

    /** The next tap on the photo picks the colour under the finger, as the grade sees it. */
    private void armPhotoPick(GradePanel.PickResult result) {
        Bitmap source = photoOriginal;
        if (source == null) {
            return;
        }
        String key = previewKey;
        int percent = previewStrength;
        com.pocketmonitor.app.video.GradeStack snapshot = grade.copy();
        ((ZoomImageView) picture).setTap((px, py) -> gradeWork.execute(() -> {
            try {
                com.pocketmonitor.app.video.CubeLut base = baseLut(key, percent, snapshot, LutChooser.NORMAL);
                int cx = Math.max(2, Math.min(source.getWidth() - 3, Math.round(px)));
                int cy = Math.max(2, Math.min(source.getHeight() - 3, Math.round(py)));
                float[] sum = new float[3];
                for (int y = cy - 2; y <= cy + 2; y++) {
                    for (int x = cx - 2; x <= cx + 2; x++) {
                        int c = source.getPixel(x, y);
                        sum[0] += android.graphics.Color.red(c) / 255f;
                        sum[1] += android.graphics.Color.green(c) / 255f;
                        sum[2] += android.graphics.Color.blue(c) / 255f;
                    }
                }
                for (int k = 0; k < 3; k++) {
                    sum[k] /= 25f;
                }
                if (base != null) {
                    base.apply(sum);
                }
                main.post(() -> result.picked(sum));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "photo colour pick failed", e);
            }
        }));
    }

    /** The graded copy of the photo now on screen. */
    private Bitmap lastGraded;

    /** Applies a table to the photo, at a smaller size for speed, and returns a copy the size of the original. */
    private Bitmap gradePhoto(com.pocketmonitor.app.video.CubeLut lut) {
        Bitmap small = photoSmall;
        Bitmap original = photoOriginal;
        int w = small.getWidth();
        int h = small.getHeight();
        int[] pixels = new int[w * h];
        small.getPixels(pixels, 0, w, 0, 0, w, h);
        float[] rgb = new float[3];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            rgb[0] = android.graphics.Color.red(c) / 255f;
            rgb[1] = android.graphics.Color.green(c) / 255f;
            rgb[2] = android.graphics.Color.blue(c) / 255f;
            lut.apply(rgb);
            pixels[i] = 0xFF000000 | Math.round(rgb[0] * 255) << 16 | Math.round(rgb[1] * 255) << 8
                    | Math.round(rgb[2] * 255);
        }
        Bitmap graded = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        graded.setPixels(pixels, 0, w, 0, 0, w, h);
        if (w == original.getWidth() && h == original.getHeight()) {
            return graded;
        }
        Bitmap full = Bitmap.createBitmap(original.getWidth(), original.getHeight(), Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(full);
        canvas.drawBitmap(graded, null, new android.graphics.Rect(0, 0, full.getWidth(), full.getHeight()),
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return full;
    }

    /** The picture before any grade: the chosen look, or the log conversion when only a grade is used. */
    private com.pocketmonitor.app.video.CubeLut baseLut(String key, int percent,
            com.pocketmonitor.app.video.GradeStack snapshot, int source) throws IOException {
        if (key != null) {
            return lutStore.loadAt(key, percent);
        }
        if (!snapshot.isNeutral() && source != LutChooser.NORMAL) {
            return lutStore.conversion(source == LutChooser.DLOG2);
        }
        return null;
    }

    /** The next tap on the picture picks a colour; the picture is read without the grade so it matches. */
    private void armColorPick(GradePanel.PickResult result) {
        if (previewing != null && !previewing.isVideo()) {
            armPhotoPick(result);
            return;
        }
        String key = previewKey;
        int percent = previewStrength;
        com.pocketmonitor.app.video.GradeStack snapshot = grade.copy();
        int source = defaultSource();
        gradeWork.execute(() -> {
            try {
                com.pocketmonitor.app.video.CubeLut base = baseLut(key, percent, snapshot, source);
                main.post(() -> video.armPick(base, rgb -> {
                    applyPreviewLut();
                    result.picked(rgb);
                }));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "colour pick failed", e);
            }
        });
    }

    /** Loads the chosen look off the main thread and hands it to the player. */
    private void applyPreviewLut() {
        String key = previewKey;
        int percent = previewStrength;
        int request = ++lutRequest;
        boolean photo = previewing != null && !previewing.isVideo();
        if (photo && photoOriginal == null) {
            return;
        }
        if (key == null && grade.isNeutral()) {
            if (photo) {
                lastGraded = null;
                ((ZoomImageView) picture).showVariant(photoOriginal);
            } else {
                video.setLut(null);
            }
            return;
        }
        com.pocketmonitor.app.video.GradeStack snapshot = grade.copy();
        int source = defaultSource();
        gradeWork.execute(() -> {
            if (request != lutRequest) {
                return; // a newer slider position is already waiting
            }
            try {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, snapshot, source);
                Bitmap graded = photo ? gradePhoto(lut) : null;
                main.post(() -> {
                    if (request == lutRequest) {
                        if (photo) {
                            lastGraded = graded;
                            if (!photoShowsOriginal) {
                                ((ZoomImageView) picture).showVariant(graded);
                            }
                        } else {
                            video.setLut(lut);
                        }
                    }
                });
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "preview LUT failed", e);
                main.post(() -> android.widget.Toast.makeText(context, "That LUT could not be loaded: "
                        + e.getMessage(), android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    private void startLutExport(Media.Item item, String key, int percent) {
        savingLut = true;
        com.pocketmonitor.app.video.GradeStack exportGrade = grade.copy();
        int exportSource = defaultSource();
        int token = ++lutToken;
        lutButton.setEnabled(false);
        cancelLutButton.setVisibility(View.VISIBLE);
        say("Preparing…");
        Network link = camera.network();
        String name = item.name();
        String stem = name.substring(0, name.lastIndexOf('.'));
        String extension = item.isVideo() ? ".mp4" : ".jpg";
        File source = new File(context.getCacheDir(), "lut_src" + (item.isVideo() ? ".mp4" : ".jpg"));
        network.execute(() -> {
            try {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, exportGrade, exportSource);
                if (lut == null) {
                    throw new IOException("Nothing to apply. Pick a look or move a grade slider.");
                }
                if (context.getCacheDir().getUsableSpace() < 200_000_000L) {
                    throw new IOException("The phone is almost out of space.");
                }
                try (InputStream in = connect(link, item.path); OutputStream out = new FileOutputStream(source)) {
                    byte[] chunk = new byte[64 * 1024];
                    long total = 0;
                    long shown = 0;
                    for (int n; (n = in.read(chunk)) > 0; ) {
                        if (token != lutToken) {
                            throw new IOException("cancelled");
                        }
                        out.write(chunk, 0, n);
                        total += n;
                        if (total - shown >= 2_000_000) {
                            shown = total;
                            long megabytes = total / 1_000_000;
                            main.post(() -> {
                                if (token == lutToken) {
                                    say("Downloading the original… " + megabytes + " MB");
                                }
                            });
                        }
                    }
                }
                if (token != lutToken) {
                    return;
                }
                String outName = stem + "_LUT" + extension;
                com.pocketmonitor.app.video.LutExporter.Callback callback =
                        new com.pocketmonitor.app.video.LutExporter.Callback() {
                    @Override public void progress(int p) {
                        if (token == lutToken) {
                            say("Applying the look… " + p + "%");
                        }
                    }

                    @Override public void done(String where) {
                        finishLut(token, source, "Saved " + where, false);
                    }

                    @Override public void failed(String reason) {
                        finishLut(token, source, "Could not apply the look: " + reason, true);
                    }
                };
                main.post(() -> {
                    if (token != lutToken) {
                        return;
                    }
                    say("Applying the look…");
                    if (item.isVideo()) {
                        lutExporter.exportVideo(source, lut, outName, callback);
                    } else {
                        lutExporter.exportPhoto(source, lut, outName, callback);
                    }
                });
            } catch (IOException | RuntimeException e) {
                if (token == lutToken) {
                    Log.w(TAG, "save with LUT failed", e);
                    main.post(() -> finishLut(token, source, "Could not save the copy: " + e.getMessage(), true));
                }
            }
        });
    }

    private void finishLut(int token, File source, String result, boolean failed) {
        if (token != lutToken) {
            return;
        }
        source.delete();
        savingLut = false;
        lutButton.setEnabled(true);
        cancelLutButton.setVisibility(View.GONE);
        if (failed) {
            say(result);
        } else {
            say(null);
        }
        android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show();
    }

    private void cancelLut(boolean tell) {
        if (!savingLut) {
            return;
        }
        lutToken++;
        lutExporter.cancel();
        new File(context.getCacheDir(), "lut_src.mp4").delete();
        new File(context.getCacheDir(), "lut_src.jpg").delete();
        savingLut = false;
        lutButton.setEnabled(true);
        cancelLutButton.setVisibility(View.GONE);
        say(null);
        if (tell) {
            android.widget.Toast.makeText(context, "Cancelled. Nothing was saved.",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static InputStream connect(Network link, String path) throws IOException {
        if (link == null) {
            throw new IOException("not connected");
        }
        for (int storage : new int[] {1, 0}) {
            URL url = new URL("http://192.168.2.1/v2?storage=" + storage + "&path="
                    + Uri.encode(path, "/"));
            HttpURLConnection connection = (HttpURLConnection) link.openConnection(url);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(8_000);
            int code = connection.getResponseCode();
            if (code / 100 == 2) {
                return connection.getInputStream();
            }
            connection.disconnect();
        }
        throw new IOException("the camera does not have " + path);
    }

    private static byte[] fetch(Network link, String path) throws IOException {
        try (InputStream in = connect(link, path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[64 * 1024];
            for (int n; (n = in.read(chunk)) > 0; ) {
                out.write(chunk, 0, n);
                if (out.size() > 60_000_000) {
                    throw new IOException("the file is too large to show");
                }
            }
            return out.toByteArray();
        }
    }

    private static Bitmap decode(byte[] data, int limit) {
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

    private void thumbnail(Media.Item item, Consumer<Bitmap> done) {
        Bitmap cached = thumbs.get(item.path);
        if (cached != null) {
            done.accept(cached);
            return;
        }
        List<String> sources = new ArrayList<>();
        if (item.thumb != null) {
            sources.add(item.thumb + ".THM");
            sources.add(item.thumb + ".JPG");
        }
        if (!item.isVideo()) {
            sources.add(item.path);
        }
        Network link = camera.network();
        network.execute(() -> {
            Bitmap bitmap = null;
            for (String source : sources) {
                try {
                    bitmap = decode(fetch(link, source), 480);
                    if (bitmap != null) {
                        Log.i(TAG, "thumbnail from " + source);
                        break;
                    }
                } catch (IOException e) {
                    Log.i(TAG, "no thumbnail at " + source + ": " + e.getMessage());
                }
            }
            try {
                if (bitmap != null) {
                    Bitmap found = bitmap;
                    main.post(() -> {
                        thumbs.put(item.path, found);
                        done.accept(found);
                    });
                }
            } finally {
            }
        });
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() {
            return items.size();
        }

        @Override public Object getItem(int position) {
            return items.get(position);
        }

        @Override public long getItemId(int position) {
            return position;
        }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout cell = (LinearLayout) recycled;
            if (cell == null) {
                cell = new LinearLayout(context);
                cell.setOrientation(LinearLayout.VERTICAL);
                ImageView image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(0xFF222222);
                float density = context.getResources().getDisplayMetrics().density;
                cell.addView(image, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, (int) (130 * density)));
                TextView name = new TextView(context);
                name.setTextColor(0xFFFFFFFF);
                name.setSingleLine();
                cell.addView(name);
            }
            Media.Item item = items.get(position);
            ImageView image = (ImageView) cell.getChildAt(0);
            image.setImageBitmap(null);
            image.setTag(item.path);
            ((TextView) cell.getChildAt(1)).setText((item.isVideo() ? "▶ " : "") + item.name());
            thumbnail(item, bitmap -> {
                if (item.path.equals(image.getTag())) {
                    image.setImageBitmap(bitmap);
                }
            });
            return cell;
        }
    };
}
