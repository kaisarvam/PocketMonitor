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
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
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
    private final Button compareButton;
    private final Button compareModeButton;
    private final CompareOverlay compareOverlay;
    private int compareMode;
    private float compareFraction = 0.5f;
    private final Button editButton;
    private final Button exportButton;
    private final ClipEdits edits;
    private ClipEdits.Edit copied;
    private boolean rawPhoto;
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
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService gradeWork = Executors.newSingleThreadExecutor();
    // Thumbnails and the opened file have their own threads, so neither waits for the other.
    private final ExecutorService thumbWork = Executors.newFixedThreadPool(2);
    private final ExecutorService previewWork = Executors.newSingleThreadExecutor();
    private final Media.Assembler assembler = new Media.Assembler();
    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<>(150);
    private final Runnable listed = this::showList;
    /** Everything the camera listed, and the part the filter shows. */
    private List<Media.Item> all = new ArrayList<>();
    private List<Media.Item> items = new ArrayList<>();
    private int filter;
    private final java.util.LinkedHashMap<String, Media.Item> selected = new java.util.LinkedHashMap<>();
    private final Favorites favorites;
    private final Button favoriteButton;
    /** Files asked to be deleted, until a fresh listing shows whether they are gone. */
    private final List<Media.Item> deleting = new ArrayList<>();
    private int deleteCounter = 1;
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
        edits = new ClipEdits(context);
        favorites = new Favorites(context);
        favoriteButton = screen.findViewById(R.id.galleryFavorite);
        favoriteButton.setOnClickListener(v -> {
            if (previewing != null) {
                favorites.set(previewing.name(), !favorites.has(previewing.name()));
                showFavorite();
            }
        });
        screen.findViewById(R.id.galleryDelete).setOnClickListener(v -> {
            if (previewing != null) {
                confirmDelete(java.util.Collections.singletonList(previewing));
            }
        });
        screen.findViewById(R.id.selectionFavorite).setOnClickListener(v -> {
            // Marks them all; if they all are already, unmarks them all.
            boolean on = false;
            for (Media.Item item : selected.values()) {
                on |= !favorites.has(item.name());
            }
            for (Media.Item item : selected.values()) {
                favorites.set(item.name(), on);
            }
            clearSelection();
            applyFilter();
        });
        screen.findViewById(R.id.selectionDelete).setOnClickListener(
                v -> confirmDelete(new ArrayList<>(selected.values())));
        back.setOnClickListener(v -> back());
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (selected.isEmpty()) {
                preview(items.get(position));
            } else {
                select(items.get(position));
            }
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            select(items.get(position));
            return true;
        });
        int[] filters = {R.id.filterAll, R.id.filterVideos, R.id.filterPhotos, R.id.filterFavorites};
        for (int i = 0; i < filters.length; i++) {
            int which = i;
            screen.findViewById(filters[i]).setOnClickListener(v -> {
                filter = which;
                applyFilter();
            });
        }
        screen.findViewById(R.id.selectionSave).setOnClickListener(v -> {
            for (Media.Item item : selected.values()) {
                Transfers.add(context, downloadJob(item, false));
            }
            clearSelection();
        });
        screen.findViewById(R.id.selectionCancel).setOnClickListener(v -> clearSelection());
        screen.findViewById(R.id.transferCancel).setOnClickListener(v -> Transfers.cancel());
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
        editButton = screen.findViewById(R.id.galleryEdit);
        editButton.setOnClickListener(v -> editMenu());
        exportButton = screen.findViewById(R.id.galleryExport);
        exportButton.setOnClickListener(v -> exportMenu());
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
        askForNotifications();
        all = new ArrayList<>();
        items = new ArrayList<>();
        selected.clear();
        showSelection();
        Transfers.watch(this::showTransfer);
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

    /** The connection came back while the gallery was open: carry on where the operator was. */
    void reconnected() {
        camera.browsing(true);
        camera.send(Media.playback(true));
        if (all.isEmpty()) {
            attempts = 0;
            main.postDelayed(this::ask, 1_000);
        } else if (previewing != null) {
            Media.Item item = previewing;
            main.postDelayed(() -> {
                if (open && previewing == item) {
                    preview(item);
                }
            }, 1_000);
        }
    }

    private void askForNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && context instanceof android.app.Activity
                && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            ((android.app.Activity) context).requestPermissions(
                    new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private void showTransfer(String line) {
        screen.findViewById(R.id.galleryTransfer).setVisibility(line == null ? View.GONE : View.VISIBLE);
        ((TextView) screen.findViewById(R.id.transferText)).setText(line);
        // The progress bar gets its own row instead of covering the thumbnails.
        ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) grid.getLayoutParams();
        place.topMargin = Math.round((line == null ? 64 : 126) * context.getResources().getDisplayMetrics().density);
        grid.setLayoutParams(place);
    }

    private void select(Media.Item item) {
        if (selected.remove(item.path) == null) {
            selected.put(item.path, item);
        }
        showSelection();
        adapter.notifyDataSetChanged();
    }

    private void clearSelection() {
        selected.clear();
        showSelection();
        adapter.notifyDataSetChanged();
    }

    private void showSelection() {
        screen.findViewById(R.id.gallerySelection).setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        ((Button) screen.findViewById(R.id.selectionSave)).setText("⬇  Download " + selected.size());
        // The selection buttons take the top row, so the filters step aside.
        screen.findViewById(R.id.galleryFilters).setVisibility(
                selected.isEmpty() && previewing == null ? View.VISIBLE : View.GONE);
    }

    private void applyFilter() {
        items = new ArrayList<>();
        for (Media.Item item : all) {
            if (filter == 0 || (filter == 3 ? favorites.has(item.name())
                    : (filter == 1) == item.isVideo())) {
                items.add(item);
            }
        }
        int[] filters = {R.id.filterAll, R.id.filterVideos, R.id.filterPhotos, R.id.filterFavorites};
        for (int i = 0; i < filters.length; i++) {
            screen.findViewById(filters[i]).setActivated(i == filter);
            screen.findViewById(filters[i]).setAlpha(i == filter ? 1f : 0.55f);
        }
        adapter.notifyDataSetChanged();
        if (!all.isEmpty()) {
            say(!items.isEmpty() ? null : filter == 1 ? "No videos." : filter == 2 ? "No photos."
                    : "No favorites yet. Open a file and tap ☆, or long-press files to mark several.");
        }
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
        lutRequest++;
        Transfers.watch(null);
        deleting.clear();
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

    void back() {
        if (!selected.isEmpty()) {
            clearSelection();
        } else if (grid.getVisibility() == View.VISIBLE) {
            close();
        } else {
            showGrid();
        }
    }

    private void showList() {
        all = assembler.items();
        if (all.isEmpty() && attempts < 4) {
            Log.i(TAG, "empty listing, asking again");
            main.postDelayed(this::ask, 500);
            return;
        }
        Log.i(TAG, "files=" + all.size() + " thumbs=" + all.stream().filter(i -> i.thumb != null).count()
                + " proxies=" + all.stream().filter(i -> i.proxy != null).count()
                + " deletable=" + all.stream().filter(i -> i.handle != 0).count() + "/" + all.size());
        applyFilter();
        if (all.isEmpty()) {
            say("No photos or videos were listed.");
        }
        checkDeleted();
    }

    private void showFavorite() {
        boolean on = previewing != null && favorites.has(previewing.name());
        favoriteButton.setText(on ? "★" : "☆");
        favoriteButton.setTextColor(on ? 0xFFFFB300 : 0xFFFFFFFF);
        favoriteButton.setContentDescription(on ? "Remove from favorites" : "Add to favorites");
    }

    private void confirmDelete(List<Media.Item> chosen) {
        if (chosen.isEmpty()) {
            return;
        }
        List<Media.Item> sure = new ArrayList<>();
        for (Media.Item item : chosen) {
            if (item.handle != 0) {
                sure.add(item);
            }
        }
        if (sure.size() < chosen.size()) {
            CameraControls.present(new android.app.AlertDialog.Builder(context)
                    .setTitle("Delete it on the camera")
                    .setMessage("The camera's number for " + (chosen.size() == 1 ? "this file" : "one of these files")
                            + " could not be checked, so the app will not delete it. Please delete it on the"
                            + " camera's own screen.")
                    .setNegativeButton("Close", null));
            return;
        }
        String what = sure.size() == 1 ? label(sure.get(0).name()) : sure.size() + " files";
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Delete " + what + "?")
                .setMessage("This erases " + (sure.size() == 1 ? "it" : "them")
                        + " from the camera for good. It cannot be undone. Copies already downloaded to this"
                        + " device are kept.")
                .setPositiveButton("Delete", (dialog, which) -> delete(sure))
                .setNegativeButton("Cancel", null));
    }

    private void delete(List<Media.Item> chosen) {
        if (!open) {
            return;
        }
        video.stopPlayback();
        selected.clear();
        showGrid();
        say("Deleting…");
        deleting.clear();
        deleting.addAll(chosen);
        long wait = 0;
        for (Media.Item item : chosen) {
            main.postDelayed(() -> camera.send(Media.delete(item.handle, deleteCounter++)), wait);
            wait += 700;
        }
        // Read the list again: only that shows what the camera really did.
        main.postDelayed(() -> {
            attempts = 0;
            ask();
        }, wait + 1_500);
    }

    private void checkDeleted() {
        if (deleting.isEmpty()) {
            return;
        }
        java.util.Set<String> still = new java.util.HashSet<>();
        for (Media.Item item : all) {
            still.add(item.path);
        }
        int gone = 0;
        for (Media.Item item : deleting) {
            if (!still.contains(item.path)) {
                gone++;
                favorites.set(item.name(), false);
                CameraFiles.previewFile(context, item.path, item.isVideo() ? ".mp4" : ".jpg").delete();
            }
        }
        Log.i(TAG, "deleted " + gone + " of " + deleting.size());
        String result = gone == deleting.size() ? (gone == 1 ? "Deleted" : "Deleted " + gone + " files")
                : "The camera did not delete " + (deleting.size() - gone) + " of " + deleting.size() + " files";
        deleting.clear();
        applyFilter();
        android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show();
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
        showSelection();
        say(null);
        applyFilter();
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
        screen.findViewById(R.id.galleryFilters).setVisibility(View.GONE);
        loadEdit(item);
        clipSource = -1;
        compareMode = 0;
        compareFraction = 0.5f;
        compareOverlay.setMode(0, 0.5f);
        compareModeButton.setText("Compare");
        photoOriginal = null;
        photoSmall = null;
        photoShowsOriginal = false;
        rawPhoto = item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".dng");
        editButton.setVisibility(rawPhoto ? View.GONE : View.VISIBLE);
        showPreviewLutState();
        showFavorite();
        say("Loading " + item.name() + "…");
        if (rawPhoto) {
            say("RAW photos cannot be previewed here.");
            return;
        }
        Network link = camera.network();
        previewWork.execute(() -> {
            if (request != showing) {
                return; // swiped past before its turn
            }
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
                    File kept = CameraFiles.previewFile(context, item.path, ".jpg");
                    if (!kept.exists()) {
                        CameraFiles.trimPreviews(context);
                        keep(link, item, item.path, kept, request);
                    }
                    Bitmap bitmap = CameraFiles.decode(java.nio.file.Files.readAllBytes(kept.toPath()), 2560);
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
        File file = CameraFiles.previewFile(context, item.path, ".mp4");
        if (file.exists()) {
            file.setLastModified(System.currentTimeMillis()); // recently watched clips stay longest
            return file;
        }
        CameraFiles.trimPreviews(context);
        String stem = item.path.substring(0, item.path.lastIndexOf('.'));
        List<String> candidates = new ArrayList<>();
        if (item.proxy != null) {
            candidates.add(item.proxy);
        }
        candidates.add(stem + ".LRF");
        candidates.add(item.path);
        IOException failure = null;
        for (String path : candidates) {
            try {
                keep(link, item, path, file, request);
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

    /** Downloads into the preview cache; the file only takes its name once it is whole. */
    private void keep(Network link, Media.Item item, String path, File file, int request) throws IOException {
        File part = new File(file.getPath() + ".part");
        try (CameraFiles.Stream in = CameraFiles.open(link, path); OutputStream out = new FileOutputStream(part)) {
            CameraFiles.copy(in, out, () -> request != showing, total -> main.post(() -> {
                if (request == showing) {
                    say("Loading " + item.name() + "… " + total / 1_000_000 + " MB");
                }
            }));
        } catch (IOException e) {
            part.delete();
            throw e;
        }
        if (!part.renameTo(file)) {
            throw new IOException("could not keep the preview");
        }
    }

    private void exportMenu() {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(context, exportButton);
        menu.getMenu().add(0, 1, 0, "Download original");
        menu.getMenu().add(0, 2, 0, "Share original");
        if (!rawPhoto) {
            menu.getMenu().add(0, 3, 0, "Save a copy with look and grade…");
        }
        menu.setOnMenuItemClickListener(chosen -> {
            Media.Item item = previewing;
            if (item == null) {
                return true;
            }
            if (chosen.getItemId() == 3) {
                saveWithLut();
            } else {
                Transfers.add(context, downloadJob(item, chosen.getItemId() == 2));
            }
            return true;
        });
        menu.show();
    }

    /** Copies the full-quality original to the phone's Pictures or Movies, and optionally shares it. */
    private Transfers.Job downloadJob(Media.Item item, boolean share) {
        Network link = camera.network();
        android.content.Context app = context.getApplicationContext();
        return new Transfers.Job() {
            @Override public String name() {
                return item.name();
            }

            @Override public String run(Transfers.Progress progress) throws Exception {
                String lower = item.name().toLowerCase(java.util.Locale.ROOT);
                String type = item.isVideo() ? "video/mp4" : lower.endsWith(".dng") ? "image/x-adobe-dng"
                        : "image/jpeg";
                String folder = (item.isVideo() ? "Movies" : "Pictures") + "/PocketMonitor";
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, item.name());
                values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type);
                values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, folder);
                values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
                android.net.Uri collection = item.isVideo()
                        ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                android.content.ContentResolver resolver = app.getContentResolver();
                android.net.Uri uri = resolver.insert(collection, values);
                if (uri == null) {
                    throw new IOException("the phone would not create the file");
                }
                try (CameraFiles.Stream in = CameraFiles.open(link, item.path);
                        OutputStream out = resolver.openOutputStream(uri)) {
                    CameraFiles.copy(in, out, progress::cancelled, total -> progress.report(in.length > 0
                            ? total * 100 / in.length + "% of " + in.length / 1_000_000 + " MB"
                            : total / 1_000_000 + " MB"));
                } catch (IOException e) {
                    resolver.delete(uri, null, null);
                    throw e;
                }
                android.content.ContentValues ready = new android.content.ContentValues();
                ready.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(uri, ready, null, null);
                if (share) {
                    main.post(() -> {
                        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType(type)
                                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        context.startActivity(android.content.Intent.createChooser(send, "Share"));
                    });
                }
                return "Saved " + item.name() + " to " + folder;
            }
        };
    }

    /** Asks which look to use, then queues a download of the original and a copy with the look applied. */
    private void saveWithLut() {
        Media.Item item = previewing;
        if (item == null) {
            return;
        }
        int source = defaultSource();
        withFrame(() -> LutChooser.show(context, lutStore, source, "Save with LUT",
                grade.isNeutral() ? "Makes a new copy with the look applied. The original stays as it is."
                        : "Makes a new copy with the look and your colour grade applied. The original stays as it is.",
                "Save copy", !grade.isNeutral(),
                previewKey != null || !grade.isNeutral() ? previewKey : defaultKey(source), previewStrength,
                !item.isVideo(), (key, percent, chosenSource) -> {
                    lastSource = chosenSource;
                    Transfers.add(context, lutJob(item, key, percent));
                }));
    }

    private Transfers.Job lutJob(Media.Item item, String key, int percent) {
        com.pocketmonitor.app.video.GradeStack exportGrade = grade.copy();
        int exportSource = defaultSource();
        Network link = camera.network();
        android.content.Context app = context.getApplicationContext();
        String name = item.name();
        String outName = name.substring(0, name.lastIndexOf('.')) + "_LUT" + (item.isVideo() ? ".mp4" : ".jpg");
        return new Transfers.Job() {
            @Override public String name() {
                return outName;
            }

            @Override public String run(Transfers.Progress progress) throws Exception {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, exportGrade, exportSource);
                if (lut == null) {
                    throw new IOException("Nothing to apply. Pick a look or move a grade slider.");
                }
                if (app.getCacheDir().getUsableSpace() < 200_000_000L) {
                    throw new IOException("The phone is almost out of space.");
                }
                File source = new File(app.getCacheDir(), "lut_src" + (item.isVideo() ? ".mp4" : ".jpg"));
                try {
                    try (CameraFiles.Stream in = CameraFiles.open(link, item.path);
                            OutputStream out = new FileOutputStream(source)) {
                        CameraFiles.copy(in, out, progress::cancelled, total -> progress.report(
                                "downloading the original, " + total / 1_000_000 + " MB"));
                    }
                    return apply(source, lut, progress);
                } finally {
                    source.delete();
                }
            }

            /** The exporter works from the main thread; this thread waits for it. */
            private String apply(File source, com.pocketmonitor.app.video.CubeLut lut, Transfers.Progress progress)
                    throws Exception {
                java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(1);
                String[] result = new String[2];
                com.pocketmonitor.app.video.LutExporter.Callback callback =
                        new com.pocketmonitor.app.video.LutExporter.Callback() {
                    @Override public void progress(int p) {
                        progress.report("applying the look, " + p + "%");
                    }

                    @Override public void done(String where) {
                        result[0] = "Saved " + where;
                        finished.countDown();
                    }

                    @Override public void failed(String reason) {
                        result[1] = reason;
                        finished.countDown();
                    }
                };
                main.post(() -> {
                    if (progress.cancelled()) {
                        finished.countDown();
                        return;
                    }
                    progress.onCancel(() -> {
                        lutExporter.cancel();
                        finished.countDown();
                    });
                    if (item.isVideo()) {
                        lutExporter.exportVideo(source, lut, outName, callback);
                    } else {
                        lutExporter.exportPhoto(source, lut, outName, callback);
                    }
                });
                finished.await();
                if (result[0] == null) {
                    throw new IOException(result[1] == null ? "cancelled" : result[1]);
                }
                return result[0];
            }
        };
    }

    private void loadEdit(Media.Item item) {
        ClipEdits.Edit edit = edits.load(item.name());
        grade.clear();
        previewKey = null;
        previewStrength = 100;
        lastSource = -1;
        if (edit != null) {
            com.pocketmonitor.app.video.GradeCodec.decode(edit.grade, grade);
            previewKey = edit.key;
            previewStrength = edit.strength;
        }
    }

    private ClipEdits.Edit currentEdit() {
        return ClipEdits.Edit.of(previewKey, previewStrength, grade);
    }

    private void storeEdit() {
        if (previewing != null) {
            edits.save(previewing.name(), currentEdit(), grade.isNeutral());
        }
    }

    private void putEdit(ClipEdits.Edit edit) {
        if (edit == null || previewing == null) {
            return;
        }
        if (com.pocketmonitor.app.video.GradeCodec.decode(edit.grade, grade)) {
            previewKey = edit.key;
            previewStrength = edit.strength;
            if (!previewing.isVideo()) {
                dropLogLook();
            } else {
                fitLookToClip();
            }
            storeEdit();
            showPreviewLutState();
            applyPreviewLut();
        }
    }

    /** Log looks make no sense on a normal photo. */
    private void dropLogLook() {
        if (previewKey != null && (previewKey.startsWith(com.pocketmonitor.app.video.LutStore.DJI)
                || previewKey.startsWith(com.pocketmonitor.app.video.LutStore.BASE) || previewKey.contains("@"))) {
            previewKey = null;
        }
    }

    private void editMenu() {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(context, editButton);
        menu.getMenu().add(0, 1, 0, previewKey == null ? "Look (LUT)…"
                : "Look: " + com.pocketmonitor.app.video.LutStore.label(previewKey) + "…");
        menu.getMenu().add(0, 2, 0, "Colour grade…");
        menu.getMenu().add(0, 3, 0, "Copy edit");
        if (copied != null) {
            menu.getMenu().add(0, 4, 0, "Paste edit");
        }
        menu.getMenu().add(0, 5, 0, "Save as preset…");
        if (!edits.presetNames().isEmpty()) {
            menu.getMenu().add(0, 6, 0, "Presets…");
        }
        menu.getMenu().add(0, 7, 0, "Reset edit");
        menu.setOnMenuItemClickListener(chosen -> {
            switch (chosen.getItemId()) {
                case 1:
                    choosePreviewLut();
                    break;
                case 2:
                    openGrade();
                    break;
                case 3:
                    copied = currentEdit();
                    break;
                case 4:
                    putEdit(copied);
                    break;
                case 5:
                    askPresetName();
                    break;
                case 6:
                    showPresets();
                    break;
                default:
                    grade.clear();
                    previewKey = null;
                    previewStrength = 100;
                    storeEdit();
                    showPreviewLutState();
                    applyPreviewLut();
            }
            return true;
        });
        menu.show();
    }

    private void askPresetName() {
        ClipEdits.Edit edit = currentEdit();
        android.widget.EditText name = new android.widget.EditText(context);
        name.setSingleLine();
        name.setText("Preset " + (edits.presetNames().size() + 1));
        name.selectAll();
        new android.app.AlertDialog.Builder(context)
                .setTitle("Save as preset")
                .setView(name)
                .setPositiveButton("Save", (dialog, which) -> {
                    String text = name.getText().toString().trim();
                    if (!text.isEmpty()) {
                        edits.savePreset(text, edit);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showPresets() {
        String[] names = edits.presetNames().toArray(new String[0]);
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Presets")
                .setItems(names, (dialog, which) -> putEdit(edits.preset(names[which])))
                .setNeutralButton("Delete…", (dialog, which) -> CameraControls.present(
                        new android.app.AlertDialog.Builder(context)
                                .setTitle("Delete a preset")
                                .setItems(names, (d, i) -> edits.deletePreset(names[i]))
                                .setNegativeButton("Cancel", null)))
                .setNegativeButton("Close", null));
    }

    /** Gives the look chooser a small frame of the file, so each look can be shown on it. */
    private void withFrame(Runnable then) {
        Media.Item item = previewing;
        if (item == null) {
            return;
        }
        if (!item.isVideo()) {
            LutChooser.frame = photoSmall;
            then.run();
            return;
        }
        int request = showing;
        int at = video.getCurrentPosition();
        File file = CameraFiles.previewFile(context, item.path, ".mp4");
        previewWork.execute(() -> {
            Bitmap frame = null;
            android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever();
            try {
                reader.setDataSource(file.getAbsolutePath());
                frame = reader.getScaledFrameAtTime(at * 1_000L,
                        android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 192, 108);
            } catch (RuntimeException e) {
                Log.w(TAG, "no frame for the look chooser", e);
            } finally {
                try {
                    reader.release();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
            Bitmap found = frame;
            main.post(() -> {
                if (request == showing) {
                    LutChooser.frame = found;
                    then.run();
                }
            });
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
        withFrame(() -> LutChooser.show(context, lutStore, source, "Preview LUT",
                previewing != null && previewing.isVideo() ? "Plays this clip with the look applied. Nothing is saved."
                        : "Shows this photo with the look applied. Nothing is saved.", "Preview", true, previewKey,
                previewStrength, previewing != null && !previewing.isVideo(), (key, percent, chosenSource) -> {
                    previewKey = key;
                    previewStrength = percent;
                    lastSource = chosenSource;
                    storeEdit();
                    showPreviewLutState();
                    applyPreviewLut();
                }));
    }

    private void showPreviewLutState() {
        boolean graded = (previewKey != null || !grade.isNeutral()) && !rawPhoto;
        editButton.setText(graded ? "Edit • ▾" : "Edit ▾");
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
                storeEdit();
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
    private static Bitmap gradePhoto(com.pocketmonitor.app.video.CubeLut lut, Bitmap small, Bitmap original) {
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
        Bitmap small = photoSmall;
        Bitmap original = photoOriginal;
        gradeWork.execute(() -> {
            if (request != lutRequest) {
                return; // a newer slider position is already waiting
            }
            try {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, snapshot, source);
                Bitmap graded = photo ? lut == null ? original : gradePhoto(lut, small, original) : null;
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
        thumbWork.execute(() -> {
            Bitmap bitmap = null;
            File kept = CameraFiles.thumbFile(context, item.path);
            if (kept.exists()) {
                bitmap = android.graphics.BitmapFactory.decodeFile(kept.getPath());
            }
            for (String source : bitmap == null ? sources : java.util.Collections.<String>emptyList()) {
                try {
                    bitmap = CameraFiles.decode(CameraFiles.fetch(link, source), 480);
                    if (bitmap != null) {
                        CameraFiles.saveThumb(context, item.path, bitmap);
                        break;
                    }
                } catch (IOException e) {
                    Log.i(TAG, "no thumbnail at " + source + ": " + e.getMessage());
                }
            }
            if (bitmap != null) {
                Bitmap found = bitmap;
                main.post(() -> {
                    thumbs.put(item.path, found);
                    done.accept(found);
                });
            }
        });
    }

    /** "DJI_20261222153012_0007_D.MP4" reads better as "22 Dec 15:30  #7". */
    static String label(String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[A-Za-z]{3}_(\\d{4})(\\d\\d)(\\d\\d)(\\d\\d)(\\d\\d)\\d\\d_(\\d+)_").matcher(name);
        if (!m.find()) {
            return name;
        }
        int month = Integer.parseInt(m.group(2));
        if (month < 1 || month > 12) {
            return name;
        }
        String[] months = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        String type = name.substring(name.lastIndexOf('.') + 1);
        return Integer.parseInt(m.group(3)) + " " + months[month - 1] + " " + m.group(4) + ":" + m.group(5)
                + "  #" + Integer.parseInt(m.group(6)) + "  " + type;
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
            ((TextView) cell.getChildAt(1)).setText((selected.containsKey(item.path) ? "✓ " : "")
                    + (favorites.has(item.name()) ? "★ " : "")
                    + (item.isVideo() ? "▶ " : "") + label(item.name()) + (edits.has(item.name()) ? "  · edited" : ""));
            cell.setBackgroundColor(selected.containsKey(item.path) ? 0xFF5A4A10 : 0);
            thumbnail(item, bitmap -> {
                if (item.path.equals(image.getTag())) {
                    image.setImageBitmap(bitmap);
                }
            });
            return cell;
        }
    };
}
