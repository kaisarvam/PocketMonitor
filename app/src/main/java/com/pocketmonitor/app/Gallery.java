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
    private Bitmap photoOriginal;
    private Bitmap photoSmall;
    /** The photo as loaded, before any turning or cropping. */
    private Bitmap photoDecoded;
    /** The full file behind the photo on screen. */
    private PhotoDetail photoDetail;
    private com.pocketmonitor.app.video.PhotoFix fix = new com.pocketmonitor.app.video.PhotoFix();
    private final android.content.SharedPreferences fixes;
    private final PhotoEditor editor;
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
    private final ExecutorService colourWork = Executors.newSingleThreadExecutor();
    /** Colour modes already read off clips, and those being read. */
    private final android.content.SharedPreferences colours;
    private final java.util.Set<String> asked = new java.util.HashSet<>();
    private final Media.Assembler assembler = new Media.Assembler();
    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<>(150);
    private final Runnable listed = this::showList;
    /** Everything the camera listed, and the part the filter shows. */
    private List<Media.Item> all = new ArrayList<>();
    private List<Media.Item> items = new ArrayList<>();
    private int filter;
    private final java.util.LinkedHashMap<String, Media.Item> selected = new java.util.LinkedHashMap<>();
    /** Choosing files: a tap marks them instead of opening them, even while none are marked. */
    private boolean selecting;
    private final HdrSets hdrSets;
    /** The files of the HDR set that is open, or null while the whole list shows. */
    private List<String> group;
    /** Originals already asked to be deleted since the gallery opened, so a refusal is not repeated. */
    private final java.util.Set<String> removing = new java.util.HashSet<>();
    private final LinearLayout groupHead;
    private final Button makeSelected;
    private final Button superSelected;
    private final Favorites favorites;
    private final Button favoriteButton;
    /** Files asked to be deleted, until a fresh listing shows whether they are gone. */
    private final List<Media.Item> deleting = new ArrayList<>();
    private int deleteCounter = 1;
    private boolean open;
    /** Listing the files kept on this device, not the camera's. */
    private boolean local;
    private boolean clearing;
    /** A file was downloaded to be edited: show the edit menu once it is on screen. */
    private boolean editWhenShown;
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
        screen.findViewById(R.id.gallerySource).setOnClickListener(v -> {
            if (!local) {
                camera.send(Media.playback(false));
                camera.browsing(false);
                openSaved();
            } else if (camera.network() != null) {
                open();
            }
        });
        screen.findViewById(R.id.galleryPrev).setOnClickListener(v -> step(-1));
        screen.findViewById(R.id.galleryNext).setOnClickListener(v -> step(1));
        ((ZoomImageView) picture).setSwipe(next -> step(next ? 1 : -1));
        actions = screen.findViewById(R.id.galleryActions);
        lutStore = new com.pocketmonitor.app.video.LutStore(context);
        lutExporter = new com.pocketmonitor.app.video.LutExporter(context);
        edits = new ClipEdits(context);
        editor = new PhotoEditor(context, (android.widget.FrameLayout) screen, editorHost());
        fixes = context.getSharedPreferences("photo_fixes", Context.MODE_PRIVATE);
        colours = context.getSharedPreferences("clip_colours", Context.MODE_PRIVATE);
        favorites = new Favorites(context);
        hdrSets = new HdrSets(context);
        float scale = context.getResources().getDisplayMetrics().density;
        groupHead = new LinearLayout(context);
        groupHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        groupHead.setVisibility(View.GONE);
        TextView groupTitle = new TextView(context);
        groupTitle.setTextColor(0xFFFFFFFF);
        groupTitle.setTextSize(15);
        groupHead.addView(groupTitle);
        Button make = new Button(context, null, 0, R.style.Chip);
        Icons.set(make, R.drawable.ic_merge, "Merge to HDR");
        // The same height as the other top-bar buttons.
        LinearLayout.LayoutParams makePlace = new LinearLayout.LayoutParams(
                (LinearLayout.LayoutParams) screen.findViewById(R.id.selectionSave).getLayoutParams());
        makePlace.setMarginStart((int) (12 * scale));
        make.setLayoutParams(makePlace);
        make.setOnClickListener(v -> makeSet(members(group)));
        groupHead.addView(make);
        android.widget.FrameLayout.LayoutParams head = new android.widget.FrameLayout.LayoutParams(-2,
                -2, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        head.topMargin = (int) (16 * scale);
        ((android.widget.FrameLayout) screen).addView(groupHead, head);
        // Any few photos can be merged, such as shots taken before sets were remembered.
        makeSelected = new Button(context, null, 0, R.style.Chip);
        Icons.set(makeSelected, R.drawable.ic_merge, "Merge to HDR");
        // Exactly the size and spacing of the buttons it joins.
        makeSelected.setLayoutParams(new LinearLayout.LayoutParams(
                (LinearLayout.LayoutParams) screen.findViewById(R.id.selectionSave).getLayoutParams()));
        makeSelected.setOnClickListener(v -> {
            List<Media.Item> chosen = new ArrayList<>(selected.values());
            clearSelection();
            makeHdr(chosen);
        });
        ((LinearLayout) screen.findViewById(R.id.gallerySelection)).addView(makeSelected, 0);
        // Offered at the foot of the screen: the top bar has no room for another button.
        superSelected = new Button(context, null, 0, R.style.Chip);
        Icons.set(superSelected, R.drawable.ic_merge, "Merge to Super Resolution");
        superSelected.setVisibility(View.GONE);
        superSelected.setOnClickListener(v -> {
            List<Media.Item> chosen = new ArrayList<>(selected.values());
            clearSelection();
            makeSuper(chosen);
        });
        android.widget.FrameLayout.LayoutParams foot = new android.widget.FrameLayout.LayoutParams(-2,
                (int) (44 * scale), android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        foot.bottomMargin = (int) (16 * scale);
        ((android.widget.FrameLayout) screen).addView(superSelected, foot);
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
            if (!selecting && group == null && set(items.get(position)) != null) {
                group = hdrSets.of(items.get(position).name());
                applyFilter();
            } else if (!selecting) {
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
                if (!item.saved) {
                    Transfers.add(context, downloadJob(item, false));
                }
            }
            clearSelection();
        });
        screen.findViewById(R.id.galleryClear).setOnClickListener(v -> {
            if (deleting.isEmpty() && !local) {
                confirmClear();
            }
        });
        screen.findViewById(R.id.gallerySelect).setOnClickListener(v -> {
            selecting = true;
            showSelection();
            adapter.notifyDataSetChanged();
        });
        screen.findViewById(R.id.selectionAll).setOnClickListener(v -> {
            if (allSelected()) {
                selected.clear();
            } else {
                for (Media.Item item : items) {
                    for (Media.Item file : behind(item)) {
                        selected.put(file.path, file);
                    }
                }
            }
            showSelection();
            adapter.notifyDataSetChanged();
        });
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
        editButton.setOnClickListener(v -> editTapped());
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
        local = false;
        group = null;
        removing.clear();
        askForNotifications();
        all = new ArrayList<>();
        items = new ArrayList<>();
        selected.clear();
        selecting = false;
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

    /** The files downloaded or saved by this app. Works with no camera. */
    void openSaved() {
        open = true;
        local = true;
        group = null;
        selected.clear();
        selecting = false;
        Transfers.watch(this::showTransfer);
        screen.setVisibility(View.VISIBLE);
        all = savedFiles(null);
        items = new ArrayList<>(all);
        applyFilter();
        showGrid();
        if (all.isEmpty()) {
            say("Nothing saved on this device yet. Files you download or export appear here.");
        }
    }

    /** Newest first; all of them, or the one with this name. */
    private List<Media.Item> savedFiles(String name) {
        List<Media.Item> found = new ArrayList<>();
        android.net.Uri files = android.provider.MediaStore.Files.getContentUri("external");
        String where = "(relative_path LIKE 'Pictures/PocketMonitor%' OR relative_path LIKE 'Movies/PocketMonitor%')"
                + (name == null ? "" : " AND _display_name = ?");
        try (android.database.Cursor c = context.getContentResolver().query(files,
                new String[] {"_id", "_data"}, where, name == null ? null : new String[] {name},
                "date_added DESC, _id DESC")) {
            while (c != null && c.moveToNext()) {
                String path = c.getString(1);
                if (path != null && new File(path).exists()) {
                    found.add(Media.Item.saved(path,
                            android.content.ContentUris.withAppendedId(files, c.getLong(0)).toString()));
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "saved files not listed", e);
        }
        return found;
    }

    /** Editing works on the full file, so a camera file is downloaded first. */
    private void editTapped() {
        Media.Item item = previewing;
        if (item == null) {
            return;
        }
        if (item.saved) {
            edit();
            return;
        }
        if (!savedFiles(item.name()).isEmpty()) {
            editSaved(item);
            return;
        }
        File seen = CameraFiles.previewFile(context, item.path, item.isVideo() ? ".mp4" : isRaw(item) ? ".dng" : ".jpg");
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Download to edit")
                .setMessage("Editing needs the full file on this device. " + label(item.name())
                        + (seen.exists() && item.proxy == null
                                ? " is " + (seen.length() + 500_000) / 1_000_000 + " MB." : " will be downloaded."))
                .setPositiveButton("Download", (dialog, which) -> {
                    Transfers.Job download = downloadJob(item, false);
                    Transfers.add(context, new Transfers.Job() {
                        @Override public String name() {
                            return download.name();
                        }

                        @Override public String run(Transfers.Progress progress) throws Exception {
                            String done = download.run(progress);
                            main.post(() -> {
                                if (open && previewing == item) {
                                    editSaved(item);
                                }
                            });
                            return done;
                        }
                    });
                })
                .setNegativeButton("Cancel", null));
    }

    /** Swaps the camera's copy on screen for the downloaded one and opens its edit menu. */
    private void editSaved(Media.Item item) {
        List<Media.Item> copy = savedFiles(item.name());
        int at = items.indexOf(item);
        if (copy.isEmpty() || at < 0) {
            return;
        }
        items.set(at, copy.get(0));
        preview(copy.get(0));
        editWhenShown = true;
    }

    private void shown() {
        if (editWhenShown) {
            editWhenShown = false;
            editButton.post(this::edit);
        }
    }

    private void deleteSaved(List<Media.Item> chosen) {
        String what = chosen.size() == 1 ? label(chosen.get(0).name()) : chosen.size() + " files";
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Delete " + what + " from this device?")
                .setMessage("This removes the saved " + (chosen.size() == 1 ? "file" : "files")
                        + " here. Nothing on the camera is touched.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    video.stopPlayback();
                    removeSaved(chosen);
                })
                .setNegativeButton("Cancel", null));
    }

    private void removeSaved(List<Media.Item> chosen) {
        List<Media.Item> files = new ArrayList<>(chosen);
        if (!local) {
            // The camera's list shows the newest merge of a set only; earlier ones would take its place.
            java.util.Set<String> merged = new java.util.HashSet<>();
            java.util.Set<String> picked = new java.util.HashSet<>();
            for (Media.Item item : chosen) {
                picked.add(item.uri);
                if (isMerged(item.name())) {
                    merged.add(item.name().replaceFirst(" \\(\\d+\\)", ""));
                }
            }
            for (Media.Item item : savedFiles(null)) {
                if (!picked.contains(item.uri) && merged.contains(item.name().replaceFirst(" \\(\\d+\\)", ""))) {
                    files.add(item);
                }
            }
        }
        int failed = 0;
        for (Media.Item item : files) {
            try {
                context.getContentResolver().delete(Uri.parse(item.uri), null, null);
            } catch (RuntimeException e) {
                // Saved by an earlier install: Android will not let this one remove it.
                Log.w(TAG, "not deleted", e);
                failed++;
            }
        }
        if (local) {
            openSaved();
        } else {
            selected.clear();
            selecting = false;
            addMerged();
            showGrid();
            applyFilter();
        }
        if (failed > 0) {
            android.widget.Toast.makeText(context, failed + " could not be deleted here. Use the"
                    + " device's own gallery.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void share(Media.Item item) {
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType(item.isVideo() ? "video/mp4" : isRaw(item) ? "image/x-adobe-dng" : "image/jpeg")
                .putExtra(android.content.Intent.EXTRA_STREAM, Uri.parse(item.uri))
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(android.content.Intent.createChooser(send, "Share"));
    }

    /** "45% of 17 MB", or the megabytes so far when the length is not told. */
    private static String amount(long done, long length) {
        return length > 0 ? done * 100 / length + "% of " + Math.max(1, length / 1_000_000) + " MB"
                : done / 1_000_000 + " MB";
    }

    /** The connection came back while the gallery was open: carry on where the operator was. */
    void reconnected() {
        if (local) {
            showSelection();
            return;
        }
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
        android.widget.ProgressBar bar = screen.findViewById(R.id.transferBar);
        java.util.regex.Matcher percent = java.util.regex.Pattern.compile("(\\d+)%")
                .matcher(line == null ? "" : line.substring(Math.max(0, line.lastIndexOf('·'))));
        boolean known = percent.find();
        bar.setIndeterminate(!known);
        if (known) {
            bar.setProgress(Integer.parseInt(percent.group(1)));
        }
        // The progress bar gets its own row instead of covering the thumbnails.
        ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) grid.getLayoutParams();
        place.topMargin = Math.round((line == null ? 64 : 126) * context.getResources().getDisplayMetrics().density);
        grid.setLayoutParams(place);
    }

    private void select(Media.Item item) {
        selecting = true;
        // A set's tile stands for all its shots, so they are chosen, and deleted, together.
        boolean on = !selected.containsKey(item.path);
        for (Media.Item file : behind(item)) {
            if (on) {
                selected.put(file.path, file);
            } else {
                selected.remove(file.path);
            }
        }
        showSelection();
        adapter.notifyDataSetChanged();
    }

    private boolean allSelected() {
        for (Media.Item item : items) {
            if (!selected.containsKey(item.path)) {
                return false;
            }
        }
        return !items.isEmpty();
    }

    /** The listed files of a set, in the order they were taken. */
    private List<Media.Item> members(List<String> names) {
        List<Media.Item> found = new ArrayList<>();
        if (names == null) {
            return found;
        }
        for (String name : names) {
            for (Media.Item item : all) {
                if (item.name().equals(name)) {
                    found.add(item);
                    break;
                }
            }
        }
        return found;
    }

    /** The set this file belongs to, when at least two of its shots are listed; else null. */
    private List<Media.Item> set(Media.Item item) {
        List<Media.Item> found = members(hdrSets.of(item.name()));
        return found.size() > 1 ? found : null;
    }

    /** What a tile stands for. */
    private List<Media.Item> behind(Media.Item item) {
        List<Media.Item> found = group == null ? set(item) : null;
        return found != null ? found : java.util.Collections.singletonList(item);
    }

    private static boolean mergeable(List<Media.Item> shots) {
        if (shots.size() < 2 || shots.size() > 8) {
            return false;
        }
        for (Media.Item item : shots) {
            if (isMerged(item.name()) || !item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".jpg")) {
                return false;
            }
        }
        return true;
    }

    /** A set taken for super resolution, or 4 or 9 JPEG photos that can be a grid for it. */
    private boolean joinable(List<Media.Item> shots) {
        if (!isSuperSet(shots) && shots.size() != 4 && shots.size() != 9) {
            return false;
        }
        for (Media.Item item : shots) {
            String name = item.name().toLowerCase(java.util.Locale.ROOT);
            if (!name.endsWith(".jpg") || name.contains("_hdr") || name.contains("_sr")) {
                return false;
            }
        }
        return true;
    }

    /** Joins a grid again, such as after a merge that was cancelled. */
    private void makeSuper(List<Media.Item> chosen) {
        chosen.sort(java.util.Comparator.comparing((Media.Item item) -> item.name()));
        if (!joinable(chosen)) {
            android.widget.Toast.makeText(context, "Super resolution needs all the JPEG photos of one set.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        // Photos chosen by hand become a set too, so they show as one tile from now on.
        if (!isSuperSet(chosen)) {
            List<String> names = new ArrayList<>();
            for (Media.Item item : chosen) {
                names.add(item.name());
            }
            SuperCapture.remember(context, names, null);
            applyFilter();
        }
        Network link = camera.network();
        android.content.Context app = context.getApplicationContext();
        List<String> names = new ArrayList<>();
        for (Media.Item item : chosen) {
            names.add(item.name());
        }
        Transfers.add(context, new Transfers.Job() {
            @Override public String name() {
                return "Super resolution";
            }

            @Override public String run(Transfers.Progress progress) throws Exception {
                SuperCapture.Joined done =
                        SuperCapture.make(app, link, chosen, progress::cancelled, progress::report);
                // Only now that the picture is saved, with every join checked, do its source photos go.
                if (done.sure) {
                    main.post(() -> removeSources(app, chosen, names));
                }
                return done.sure ? done.message : done.message + " The source photos are kept.";
            }
        });
    }

    /** Downloads what is needed and merges, in the transfer queue with its progress bar. */
    private void makeHdr(List<Media.Item> chosen) {
        if (!mergeable(chosen)) {
            android.widget.Toast.makeText(context, "HDR needs 2 to 8 JPEG photos of the same scene.", android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        // Oldest first: that is the normal exposure, which becomes the set's picture.
        chosen = new ArrayList<>(chosen);
        chosen.sort(java.util.Comparator.comparing((Media.Item item) -> item.name()));
        List<String> names = new ArrayList<>();
        for (Media.Item item : chosen) {
            names.add(item.name());
        }
        // A set already known keeps its order, with the normal exposure first.
        List<String> known = hdrSets.of(names.get(0));
        if (known == null || !new java.util.HashSet<>(known).equals(new java.util.HashSet<>(names))) {
            hdrSets.add(names);
            applyFilter();
        }
        Network link = camera.network();
        android.content.Context app = context.getApplicationContext();
        List<Media.Item> shots = new ArrayList<>(chosen);
        Transfers.add(context, new Transfers.Job() {
            @Override public String name() {
                return "HDR photo";
            }

            @Override public String run(Transfers.Progress progress) throws Exception {
                String saved = HdrCapture.make(app, link, shots, progress::cancelled, progress::report);
                // Only now that the merged picture is saved do the originals go.
                main.post(() -> removeSources(app, shots, names));
                return "Saved " + saved + " to Pictures/PocketMonitor";
            }
        });
    }

    /** After a merge: deletes what it was made from, on the camera or on this device. */
    private void removeSources(android.content.Context app, List<Media.Item> shots, List<String> names) {
        if (!shots.get(0).saved) {
            hdrSets.markRemove(names);
            if (open && !local) {
                addMerged();
                applyFilter();
            }
            removeMerged();
            return;
        }
        for (Media.Item item : shots) {
            try {
                app.getContentResolver().delete(Uri.parse(item.uri), null, null);
            } catch (RuntimeException e) {
                Log.w(TAG, "original not deleted", e);
            }
        }
        if (open && local) {
            openSaved();
        }
    }

    private void clearSelection() {
        selecting = false;
        selected.clear();
        showSelection();
        adapter.notifyDataSetChanged();
    }

    private void showSelection() {
        boolean choosing = selecting && previewing == null;
        screen.findViewById(R.id.gallerySelection).setVisibility(choosing ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.selectionHead).setVisibility(choosing ? View.VISIBLE : View.GONE);
        // The count and "Select all" take the filters' place while choosing.
        screen.findViewById(R.id.galleryFilters).setVisibility(
                !selecting && previewing == null && group == null ? View.VISIBLE : View.GONE);
        boolean inSet = group != null && !selecting && previewing == null;
        groupHead.setVisibility(inSet ? View.VISIBLE : View.GONE);
        if (inSet) {
            boolean superSet = isSuperSet(items);
            ((TextView) groupHead.getChildAt(0)).setText((superSet ? "Super resolution · " : "HDR set · ")
                    + items.size() + " shots");
            Icons.set((Button) groupHead.getChildAt(1), R.drawable.ic_merge,
                    superSet ? "Merge to Super Resolution" : "Merge to HDR");
        }
        screen.findViewById(R.id.gallerySelect).setVisibility(
                !selecting && previewing == null && !items.isEmpty() ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.galleryClear).setVisibility(!local && !selecting && previewing == null
                && group == null && !items.isEmpty() ? View.VISIBLE : View.GONE);
        boolean connected = camera.network() != null;
        if (previewing == null) {
            backLabel(selecting ? "Cancel" : group != null ? "All files" : connected ? "Live view" : "Back",
                    selecting ? R.drawable.ic_close : R.drawable.ic_back);
        }
        Button source = screen.findViewById(R.id.gallerySource);
        Icons.set(source, local ? R.drawable.ic_folder : R.drawable.ic_swap,
                !local ? "Camera" : "On device");
        source.setVisibility(!selecting && previewing == null && group == null ? View.VISIBLE : View.GONE);
        makeSelected.setVisibility(mergeable(new ArrayList<>(selected.values()))
                && !isSuperSet(new ArrayList<>(selected.values())) ? View.VISIBLE : View.GONE);
        superSelected.setVisibility(choosing && joinable(new ArrayList<>(selected.values()))
                ? View.VISIBLE : View.GONE);
        // What is already here needs no download.
        screen.findViewById(R.id.selectionSave).setVisibility(local ? View.GONE : View.VISIBLE);
        int shown = 0;
        for (Media.Item item : items) {
            shown += behind(item).size();
        }
        ((TextView) screen.findViewById(R.id.selectionCount)).setText(selected.size() + " of " + shown + " selected");
        Icons.set((Button) screen.findViewById(R.id.selectionAll), R.drawable.ic_select,
                allSelected() ? "Deselect all" : "Select all");
        for (int id : new int[] {R.id.selectionSave, R.id.selectionFavorite, R.id.selectionDelete}) {
            View action = screen.findViewById(id);
            action.setEnabled(!selected.isEmpty());
            action.setAlpha(selected.isEmpty() ? 0.4f : 1f);
        }
        Icons.set((Button) screen.findViewById(R.id.selectionSave), R.drawable.ic_download, "Download");
    }

    private void applyFilter() {
        items = new ArrayList<>();
        for (Media.Item item : all) {
            if (filter == 0 || (filter == 3 ? favorites.has(item.name())
                    : (filter == 1) == item.isVideo())) {
                items.add(item);
            }
        }
        if (group != null && members(group).size() > 1) {
            items = members(group);
        } else {
            group = null;
            // Each set shows as one tile: its first listed shot.
            java.util.Set<Media.Item> hidden = new java.util.HashSet<>();
            List<Media.Item> tiles = new ArrayList<>();
            for (Media.Item item : items) {
                List<Media.Item> shots = set(item);
                if (shots == null) {
                    tiles.add(item);
                } else if (!hidden.contains(shots.get(0))) {
                    hidden.add(shots.get(0));
                    tiles.add(shots.get(0));
                }
            }
            items = tiles;
        }
        int[] filters = {R.id.filterAll, R.id.filterVideos, R.id.filterPhotos, R.id.filterFavorites};
        String[] names = {"All", "Videos", "Photos", "Favorites"};
        int[] symbols = {R.drawable.ic_gallery, R.drawable.ic_video, R.drawable.ic_photo, R.drawable.ic_star};
        int[] counts = new int[filters.length];
        for (Media.Item item : all) {
            counts[0]++;
            counts[item.isVideo() ? 1 : 2]++;
            if (favorites.has(item.name())) {
                counts[3]++;
            }
        }
        for (int i = 0; i < filters.length; i++) {
            Button chip = screen.findViewById(filters[i]);
            Icons.set(chip, symbols[i], names[i] + "  " + counts[i]);
            chip.setActivated(i == filter);
            chip.setAlpha(i == filter ? 1f : 0.55f);
        }
        adapter.notifyDataSetChanged();
        showSelection();
        if (!all.isEmpty()) {
            say(!items.isEmpty() ? null : filter == 1 ? "No videos." : filter == 2 ? "No photos."
                    : "No favorites yet. Open a file and tap ☆, or long-press files to mark several.");
        }
    }

    /** The camera sometimes answers an empty listing the first time, so ask again. */
    private void ask() {
        if (!open || local) {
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
        boolean wasLocal = local;
        local = false;
        reset();
        if (wasLocal) {
            return;
        }
        camera.send(Media.playback(false));
        camera.browsing(false);
    }

    /** Hides without talking to the camera, for a lost connection. */
    void reset() {
        if (local) {
            return; // nothing here came from the camera
        }
        open = false;
        showing++;
        lutRequest++;
        Transfers.watch(null);
        deleting.clear();
        clearing = false;
        main.removeCallbacksAndMessages(null);
        video.stopPlayback();
        picture.setImageBitmap(null);
        screen.setVisibility(View.GONE);
    }

    void onFrame(DumlFrame frame) {
        if (open && !local && assembler.add(frame)) {
            main.removeCallbacks(listed);
            main.postDelayed(listed, QUIET_MS);
        }
    }

    void back() {
        if (editor.isOpen()) {
            editor.close();
        } else if (selecting && previewing == null) {
            clearSelection();
        } else if (grid.getVisibility() == View.VISIBLE && group != null) {
            group = null;
            applyFilter();
        } else if (grid.getVisibility() == View.VISIBLE) {
            close();
        } else {
            showGrid();
        }
    }

    /** A picture this app merged from a set. */
    static boolean isMerged(String name) {
        return name.matches(".*_(HDR|SR)( \\(\\d+\\))?\\.jpg");
    }

    private boolean isSuperSet(List<Media.Item> shots) {
        return !shots.isEmpty() && hdrSets.isSuper(shots.get(0).name());
    }

    /** Merges a set the way it was taken. */
    private void makeSet(List<Media.Item> shots) {
        if (isSuperSet(shots)) {
            makeSuper(new ArrayList<>(shots));
        } else {
            makeHdr(shots);
        }
    }

    /** Merged HDR pictures live on this device; the camera's list shows them where their shots were. */
    private void addMerged() {
        all.removeIf(item -> item.saved);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Media.Item merged : savedFiles(null)) {
            // Newest first, so a set merged twice shows its latest picture only.
            if (!isMerged(merged.name()) || !seen.add(merged.name().replaceFirst(" \\(\\d+\\)", ""))) {
                continue;
            }
            int at = 0;
            while (at < all.size() && all.get(at).name().compareTo(merged.name()) > 0) {
                at++;
            }
            all.add(at, merged);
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
        addMerged();
        applyFilter();
        if (all.isEmpty()) {
            say("No photos or videos were listed.");
        }
        checkDeleted();
        removeMerged();
    }

    /** Deletes camera originals whose merged picture is saved, when nothing else is in the way. */
    private void removeMerged() {
        if (!open || local || previewing != null || selecting || editor.isOpen() || !deleting.isEmpty()
                || grid.getVisibility() != View.VISIBLE) {
            return;
        }
        java.util.Set<String> marked = hdrSets.toRemove();
        List<Media.Item> originals = new ArrayList<>();
        for (Media.Item item : all) {
            if (marked.contains(item.name()) && item.handle != 0 && removing.add(item.name())) {
                originals.add(item);
            }
        }
        if (!originals.isEmpty()) {
            delete(originals);
        }
    }

    private void showFavorite() {
        boolean on = previewing != null && favorites.has(previewing.name());
        Icons.set(favoriteButton, on ? R.drawable.ic_star : R.drawable.ic_star_border, "Favorite");
        favoriteButton.setTextColor(on ? 0xFFFFB300 : 0xFFFFFFFF);
        favoriteButton.setContentDescription(on ? "Remove from favorites" : "Add to favorites");
    }

    private void confirmDelete(List<Media.Item> chosen) {
        if (chosen.isEmpty()) {
            return;
        }
        // Merged HDR pictures are on this device and everything else on the camera; one selection may hold both.
        List<Media.Item> here = new ArrayList<>();
        List<Media.Item> there = new ArrayList<>();
        for (Media.Item item : chosen) {
            (item.saved ? here : there).add(item);
        }
        if (there.isEmpty()) {
            deleteSaved(here);
            return;
        }
        List<Media.Item> sure = new ArrayList<>();
        for (Media.Item item : there) {
            if (item.handle != 0) {
                sure.add(item);
            }
        }
        int unsure = there.size() - sure.size();
        if (sure.isEmpty() && here.isEmpty()) {
            CameraControls.present(new android.app.AlertDialog.Builder(context)
                    .setTitle("Delete it on the camera")
                    .setMessage("The camera's number for " + (there.size() == 1 ? "this file" : "these files")
                            + " could not be checked, so the app will not delete "
                            + (there.size() == 1 ? "it. Please delete it" : "them. Please delete them")
                            + " on the camera's own screen.")
                    .setNegativeButton("Close", null));
            return;
        }
        String left = unsure == 0 ? "" : "\n\n" + unsure + (unsure == 1 ? " file" : " files")
                + " will stay: the camera's number for " + (unsure == 1 ? "it" : "them") + " could not be checked.";
        int count = sure.size() + here.size();
        String what = count == 1 ? label((sure.isEmpty() ? here : sure).get(0).name()) : count + " files";
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Delete " + what + "?")
                .setMessage(here.isEmpty()
                        ? "This erases " + (sure.size() == 1 ? "it" : "them") + " from the camera for good. It"
                                + " cannot be undone. Copies already downloaded to this device are kept." + left
                        : "This erases " + sure.size() + (sure.size() == 1 ? " file" : " files")
                                + " from the camera and " + here.size() + " HDR "
                                + (here.size() == 1 ? "picture" : "pictures") + " saved on this device, for good."
                                + " It cannot be undone. Other copies downloaded to this device are kept."
                        + left)
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (!here.isEmpty()) {
                        removeSaved(here);
                    }
                    delete(sure);
                })
                .setNegativeButton("Cancel", null));
    }

    /** Every photo and video on the camera, asked for twice as nothing brings them back. */
    private void confirmClear() {
        CameraControls.present(new android.app.AlertDialog.Builder(context)
                .setTitle("Clear the camera?")
                .setMessage("This erases every photo and video on the camera, on the memory card and in its own"
                        + " storage, including files not shown here. Files saved on this device are kept.")
                .setPositiveButton("Continue", (first, which) -> CameraControls.present(
                        new android.app.AlertDialog.Builder(context)
                                .setTitle("Erase everything on the camera?")
                                .setMessage("This cannot be undone. Anything you have not downloaded is lost.")
                                .setPositiveButton("Erase everything", (second, again) -> {
                                    clearing = true;
                                    clearNext();
                                })
                                .setNegativeButton("Cancel", null)))
                .setNegativeButton("Cancel", null));
    }

    /** The camera lists only its newest files, so clearing goes round until none that it can delete is left. */
    private void clearNext() {
        List<Media.Item> next = new ArrayList<>();
        int unsure = 0;
        for (Media.Item item : all) {
            if (!item.saved && item.handle != 0) {
                next.add(item);
            } else if (!item.saved) {
                unsure++;
            }
        }
        if (next.isEmpty()) {
            clearing = false;
            android.widget.Toast.makeText(context, unsure == 0 ? "The camera is clear."
                    : unsure + " could not be deleted from here. Delete them on the camera's own screen.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        delete(next);
    }

    private void delete(List<Media.Item> chosen) {
        if (!open) {
            return;
        }
        video.stopPlayback();
        selected.clear();
        selecting = false;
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
                hdrSets.removed(item.name());
                favorites.set(item.name(), false);
                CameraFiles.previewFile(context, item.path, item.isVideo() ? ".mp4" : ".jpg").delete();
            }
        }
        Log.i(TAG, "deleted " + gone + " of " + deleting.size());
        String result = gone == deleting.size() ? (gone == 1 ? "Deleted" : "Deleted " + gone + " files")
                : "The camera did not delete " + (deleting.size() - gone) + " of " + deleting.size() + " files";
        deleting.clear();
        applyFilter();
        if (clearing && gone > 0) {
            clearNext();
            return;
        }
        clearing = false;
        android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show();
    }

    /** Moves to the neighbouring photo or clip, newest first. */
    private void step(int direction) {
        if (editor.isOpen()) {
            return; // a swipe while editing must not change the photo
        }
        int index = items.indexOf(previewing) + direction;
        if (previewing != null && index >= 0 && index < items.size()) {
            preview(items.get(index));
        }
    }

    private void showGrid() {
        editor.close();
        showing++;
        previewing = null;
        screen.findViewById(R.id.galleryNote).setVisibility(View.GONE);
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
        Icons.set(compareModeButton, R.drawable.ic_compare, "Compare");
        compareModeButton.setVisibility(View.GONE);
        showSelection();
        say(null);
        applyFilter();
    }

    private void say(String text) {
        message.setText(text);
        message.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private void preview(Media.Item item) {
        editor.close();
        int request = ++showing;
        previewing = item;
        actions.setVisibility(View.VISIBLE);
        pager.setVisibility(View.VISIBLE);
        count.setText((items.indexOf(item) + 1) + " / " + items.size());
        video.stopPlayback();
        video.setVisibility(View.GONE);
        picture.setVisibility(View.GONE);
        grid.setVisibility(View.GONE);
        backLabel("Back", R.drawable.ic_back);
        screen.findViewById(R.id.galleryFilters).setVisibility(View.GONE);
        screen.findViewById(R.id.gallerySelect).setVisibility(View.GONE);
        screen.findViewById(R.id.galleryClear).setVisibility(View.GONE);
        screen.findViewById(R.id.gallerySource).setVisibility(View.GONE);
        editWhenShown = false;
        TextView note = screen.findViewById(R.id.galleryNote);
        note.setText(!item.isVideo() ? "From camera"
                : item.proxy != null ? "From camera · low resolution" : "From camera");
        note.setVisibility(item.saved ? View.GONE : View.VISIBLE);
        loadEdit(item);
        clipSource = -1;
        compareMode = 0;
        compareFraction = 0.5f;
        compareOverlay.setMode(0, 0.5f);
        Icons.set(compareModeButton, R.drawable.ic_compare, "Compare");
        photoOriginal = null;
        photoSmall = null;
        photoDecoded = null;
        photoDetail = null;
        ((ZoomImageView) picture).setDetail(null);
        photoShowsOriginal = false;
        editButton.setVisibility(View.VISIBLE);
        showPreviewLutState();
        showFavorite();
        say("Loading " + item.name() + "…");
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
                            shown();
                        }
                    });
                } else {
                    File kept = item.saved ? new File(item.path)
                            : CameraFiles.previewFile(context, item.path, isRaw(item) ? ".dng" : ".jpg");
                    if (!kept.exists()) {
                        CameraFiles.trimPreviews(context);
                        keep(link, item, item.path, kept, request);
                    }
                    // Ordinary photos fit whole; larger ones are read part by part as they are magnified.
                    Bitmap bitmap = CameraFiles.decode(kept, 4096);
                    PhotoDetail full = PhotoDetail.open(kept, bitmap);
                    main.post(() -> {
                        if (request == showing) {
                            say(bitmap == null ? "This file could not be shown." : null);
                            picture.setImageBitmap(bitmap);
                            picture.setVisibility(View.VISIBLE);
                            photoDecoded = bitmap;
                            photoDetail = full;
                            ((ZoomImageView) picture).setDetail(full);
                            photoOriginal = bitmap == null ? null : fix.reshape(bitmap);
                            madeOriginal();
                            if (photoOriginal != bitmap) {
                                picture.setImageBitmap(photoOriginal);
                            }
                            if (bitmap != null) {
                                photoSmall = smaller(photoOriginal);
                            }
                            applyPreviewLut();
                            shown();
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
        if (item.saved) {
            return new File(item.path);
        }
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
                    say("Loading " + item.name() + "… " + amount(total, in.length));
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
        if (previewing != null && previewing.saved) {
            menu.getMenu().add(0, 2, 0, "Share");
        } else {
            menu.getMenu().add(0, 1, 0, "Download original");
            menu.getMenu().add(0, 2, 0, "Share original");
        }
        menu.getMenu().add(0, 3, 0, "Save a copy with your edits…");
        Icons.menu(menu);
        menu.setOnMenuItemClickListener(chosen -> {
            Media.Item item = previewing;
            if (item == null) {
                return true;
            }
            if (chosen.getItemId() == 3) {
                saveWithLut();
            } else if (item.saved) {
                share(item);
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
                    CameraFiles.copy(in, out, progress::cancelled, total -> progress.report(amount(total, in.length)));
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
        // Shape and detail alone need no look, so there is nothing to choose.
        if (!item.isVideo() && !fix.isNeutral() && previewKey == null && grade.isNeutral()) {
            Transfers.add(context, lutJob(item, null, 100));
            return;
        }
        withFrame(() -> LutChooser.show(context, lutStore, source, "Save a copy",
                grade.isNeutral() ? "Makes a new copy with the look applied. The original stays as it is."
                        : "Makes a new copy with the look and your colour grade applied. The original stays as it is.",
                "Save copy", !grade.isNeutral() || !item.isVideo() && !fix.isNeutral(),
                previewKey != null || !grade.isNeutral() ? previewKey : defaultKey(source), previewStrength,
                !item.isVideo(), (key, percent, chosenSource) -> {
                    lastSource = chosenSource;
                    Transfers.add(context, lutJob(item, key, percent));
                }));
    }

    private Transfers.Job lutJob(Media.Item item, String key, int percent) {
        com.pocketmonitor.app.video.GradeStack exportGrade = grade.copy();
        int exportSource = defaultSource();
        com.pocketmonitor.app.video.PhotoFix exportFix = fix.copy();
        Network link = camera.network();
        android.content.Context app = context.getApplicationContext();
        String name = item.name();
        String outName = name.substring(0, name.lastIndexOf('.'))
                // A RAW and its JPEG share a name; their copies must not.
                + (isRaw(item) ? "_RAW_LUT" : "_LUT") + (item.isVideo() ? ".mp4" : ".jpg");
        return new Transfers.Job() {
            @Override public String name() {
                return outName;
            }

            @Override public String run(Transfers.Progress progress) throws Exception {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, exportGrade, exportSource);
                if (lut == null && (item.isVideo() || exportFix.isNeutral())) {
                    throw new IOException("Nothing to apply. Pick a look or move a grade slider.");
                }
                if (app.getCacheDir().getUsableSpace() < 200_000_000L) {
                    throw new IOException("The phone is almost out of space.");
                }
                if (item.saved) {
                    return apply(new File(item.path), lut, progress);
                }
                File source = new File(app.getCacheDir(), "lut_src" + (item.isVideo() ? ".mp4" : isRaw(item) ? ".dng" : ".jpg"));
                try {
                    try (CameraFiles.Stream in = CameraFiles.open(link, item.path);
                            OutputStream out = new FileOutputStream(source)) {
                        CameraFiles.copy(in, out, progress::cancelled, total -> progress.report(
                                "downloading the original, " + amount(total, in.length)));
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
                        lutExporter.exportPhoto(source, lut, exportFix, outName, callback);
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
        fix = com.pocketmonitor.app.video.PhotoFix.decode(fixes.getString(item.name(), null));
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

    /** Photos open their editor; videos the menu. */
    private void edit() {
        if (previewing != null && !previewing.isVideo()) {
            if (photoDecoded != null) {
                editor.open();
            }
        } else {
            editMenu(editButton);
        }
    }

    private void editMenu(View anchor) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(context, anchor);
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
        Icons.menu(menu);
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
                    if (previewing != null && !previewing.isVideo()) {
                        fix = new com.pocketmonitor.app.video.PhotoFix();
                        fixChanged(true);
                    }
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

    /** The photo with its crop and rotation only, for full detail when magnified. */
    private void madeOriginal() {
        if (photoDetail != null && photoOriginal != null) {
            photoDetail.made(photoOriginal, fix, null, false, 1f);
            ((ZoomImageView) picture).refreshDetail();
        }
    }

    private static Bitmap smaller(Bitmap bitmap) {
        float f = 1000f / Math.max(bitmap.getWidth(), bitmap.getHeight());
        return f >= 1f ? bitmap : Bitmap.createScaledBitmap(bitmap,
                Math.round(bitmap.getWidth() * f), Math.round(bitmap.getHeight() * f), true);
    }

    /** Stores the change and draws the photo again. */
    private void fixChanged(boolean shape) {
        if (previewing == null || photoDecoded == null) {
            return;
        }
        if (fix.isNeutral()) {
            fixes.edit().remove(previewing.name()).apply();
        } else {
            fixes.edit().putString(previewing.name(), fix.encode()).apply();
        }
        if (shape) {
            photoOriginal = fix.reshape(photoDecoded);
            madeOriginal();
            photoSmall = smaller(photoOriginal);
            picture.setImageBitmap(photoOriginal);
        }
        showPreviewLutState();
        applyPreviewLut();
    }

    private PhotoEditor.Host editorHost() {
        return new PhotoEditor.Host() {
            @Override public com.pocketmonitor.app.video.Grade grade() {
                return grade.active();
            }

            @Override public com.pocketmonitor.app.video.PhotoFix fix() {
                return fix;
            }

            @Override public String snapshot() {
                return com.pocketmonitor.app.video.GradeCodec.encode(grade) + " " + fix.encode() + " "
                        + previewStrength + " " + (previewKey == null ? "" : previewKey);
            }

            @Override public void restore(String snapshot) {
                String[] part = snapshot.split(" ", 4);
                com.pocketmonitor.app.video.GradeCodec.decode(part[0], grade);
                fix = com.pocketmonitor.app.video.PhotoFix.decode(part[1]);
                previewStrength = Integer.parseInt(part[2]);
                previewKey = part[3].isEmpty() ? null : part[3];
                storeEdit();
                fixChanged(true);
            }

            @Override public void changed(boolean shape) {
                storeEdit();
                fixChanged(shape);
            }

            @Override public void compare(boolean original) {
                if (lastGraded != null) {
                    compareOriginal(original);
                }
            }

            @Override public void looks() {
                choosePreviewLut();
            }

            @Override public void colourLab(View anchor) {
                openGrade();
            }

            @Override public void more(View anchor) {
                editMenu(anchor);
            }

            @Override public void saveCopy() {
                saveWithLut();
            }

            @Override public float[] spot(float x, float y) {
                if (photoDecoded == null || picture.getDrawable() == null) {
                    return null;
                }
                // Screen to shown bitmap, then back through the turning and cropping.
                android.graphics.Matrix back = new android.graphics.Matrix();
                picture.getImageMatrix().invert(back);
                float[] p = {x - picture.getPaddingLeft(), y - picture.getPaddingTop()};
                back.mapPoints(p);
                float w = picture.getDrawable().getIntrinsicWidth();
                float h = picture.getDrawable().getIntrinsicHeight();
                if (p[0] < 0 || p[1] < 0 || p[0] > w || p[1] > h) {
                    return null;
                }
                float shownWidth = p[0] / w;
                float shownHeight = p[1] / h;
                Bitmap shaped = photoOriginal;
                p[0] = shownWidth * shaped.getWidth();
                p[1] = shownHeight * shaped.getHeight();
                fix.toSource(photoDecoded.getWidth(), photoDecoded.getHeight()).mapPoints(p);
                return new float[] {p[0] / photoDecoded.getWidth(), p[1] / photoDecoded.getHeight()};
            }

            @Override public void height(int pixels) {
                // The photo sits above the bar, never under it, and the other buttons step aside.
                ViewGroup.MarginLayoutParams place = (ViewGroup.MarginLayoutParams) picture.getLayoutParams();
                place.bottomMargin = pixels;
                picture.setLayoutParams(place);
                int show = pixels == 0 && previewing != null ? View.VISIBLE : View.GONE;
                actions.setVisibility(show);
                pager.setVisibility(show);
                back.setVisibility(pixels == 0 ? View.VISIBLE : View.GONE);
            }
        };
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
        boolean graded = previewKey != null || !grade.isNeutral()
                || previewing != null && !previewing.isVideo() && !fix.isNeutral();
        Icons.set(editButton, R.drawable.ic_edit, graded ? "Edit • ▾" : "Edit ▾");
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
        com.pocketmonitor.app.video.PhotoFix retouch = fix.copy();
        if (key == null && grade.isNeutral() && !(photo && (retouch.retouches() || !retouch.strokes.isEmpty()))) {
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
        Bitmap decoded = photoDecoded;
        PhotoDetail detail = photoDetail;
        gradeWork.execute(() -> {
            if (request != lutRequest) {
                return; // a newer slider position is already waiting
            }
            try {
                com.pocketmonitor.app.video.CubeLut lut = buildLut(key, percent, snapshot, source);
                Bitmap graded = null;
                if (photo) {
                    // Detail is judged on the full preview, so colour it at that size too.
                    boolean fine = retouch.retouches();
                    Bitmap base = original;
                    Bitmap quick = small;
                    if (!retouch.strokes.isEmpty()) {
                        Bitmap painted = decoded.copy(Bitmap.Config.ARGB_8888, true);
                        com.pocketmonitor.app.video.Brush.paint(painted, retouch.strokes);
                        base = retouch.reshape(painted);
                        quick = base;
                    }
                    graded = lut == null ? base : gradePhoto(lut, fine ? base : quick, base);
                    if (retouch.retouches()) {
                        graded = graded.copy(Bitmap.Config.ARGB_8888, true);
                        retouch.retouch(graded);
                    }
                    if (detail != null) {
                        // A look put on the small copy is soft as soon as that copy is stretched.
                        boolean fromSmall = lut != null && !fine && retouch.strokes.isEmpty();
                        detail.made(graded, retouch, lut, true,
                                fromSmall ? quick.getWidth() / (float) base.getWidth() : 1f);
                    }
                }
                Bitmap ready = graded;
                main.post(() -> {
                    if (request == lutRequest) {
                        if (photo) {
                            lastGraded = ready;
                            if (!photoShowsOriginal) {
                                ((ZoomImageView) picture).showVariant(ready);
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

    /** The corner button: an arrow to go back, a cross to drop a selection. */
    private void backLabel(String text, int symbol) {
        back.setText(text);
        back.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol, 0, 0, 0);
    }

    private static boolean isRaw(Media.Item item) {
        return item.name().toLowerCase(java.util.Locale.ROOT).endsWith(".dng");
    }

    /** RAW or JPG on a photo; D-Log or D-Log2 on a video shot flat. */
    private void showBadge(TextView badge, Media.Item item) {
        badge.setTag(item.path);
        if (!item.isVideo()) {
            badge.setText(isRaw(item) ? "RAW" : "JPG");
            badge.setVisibility(View.VISIBLE);
            return;
        }
        String key = item.path + " " + item.name();
        if (colours.contains(key)) {
            showColour(badge, colours.getInt(key, com.pocketmonitor.app.video.ClipInfo.UNKNOWN));
            return;
        }
        badge.setVisibility(View.GONE);
        if (!asked.add(key)) {
            return;
        }
        Network link = camera.network();
        colourWork.execute(() -> {
            if (item.saved) {
                int found = com.pocketmonitor.app.video.ClipInfo.source(new File(item.path));
                colours.edit().putInt(key, found).apply();
                main.post(adapter::notifyDataSetChanged);
                return;
            }
            try {
                // The camera notes the colour mode near one end of the clip, so read only the ends.
                byte[] end = CameraFiles.slice(link, item.path, "-400000");
                if (end == null) {
                    return;
                }
                int found = com.pocketmonitor.app.video.ClipInfo.source(end);
                if (found == com.pocketmonitor.app.video.ClipInfo.UNKNOWN) {
                    byte[] start = CameraFiles.slice(link, item.path, "0-399999");
                    found = start == null ? found : com.pocketmonitor.app.video.ClipInfo.source(start);
                }
                colours.edit().putInt(key, found).apply();
                main.post(adapter::notifyDataSetChanged);
            } catch (IOException e) {
                Log.i(TAG, "colour not read: " + e.getMessage());
                main.post(() -> asked.remove(key));
            }
        });
    }

    private static void showColour(TextView badge, int source) {
        boolean flat = source == com.pocketmonitor.app.video.ClipInfo.DLOG
                || source == com.pocketmonitor.app.video.ClipInfo.DLOG2;
        badge.setText(flat ? com.pocketmonitor.app.video.ClipInfo.label(source) : "");
        badge.setVisibility(flat ? View.VISIBLE : View.GONE);
    }

    private void thumbnail(Media.Item item, Consumer<Bitmap> done) {
        Bitmap cached = thumbs.get(item.path);
        if (cached != null) {
            done.accept(cached);
            return;
        }
        if (item.saved) {
            thumbWork.execute(() -> {
                try {
                    Bitmap small = context.getContentResolver().loadThumbnail(Uri.parse(item.uri),
                            new android.util.Size(480, 270), null);
                    main.post(() -> {
                        thumbs.put(item.path, small);
                        done.accept(small);
                    });
                } catch (IOException | RuntimeException e) {
                    Log.i(TAG, "no thumbnail: " + e.getMessage());
                }
            });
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
        String type = name.substring(name.lastIndexOf('.') + 1).toUpperCase(java.util.Locale.ROOT);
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
                // A rounded picture in the camera's own shape, however wide the column is.
                android.widget.FrameLayout frame = new android.widget.FrameLayout(context) {
                    @Override protected void onMeasure(int width, int height) {
                        super.onMeasure(width, MeasureSpec.makeMeasureSpec(
                                MeasureSpec.getSize(width) * 9 / 16, MeasureSpec.EXACTLY));
                    }
                };
                frame.setBackgroundResource(R.drawable.bg_card);
                frame.setClipToOutline(true);
                ImageView image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                float density = context.getResources().getDisplayMetrics().density;
                frame.addView(image, new android.widget.FrameLayout.LayoutParams(-1, -1));
                TextView badge = new TextView(context);
                badge.setTextColor(0xFFFFFFFF);
                badge.setTextSize(11);
                badge.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                badge.setLetterSpacing(0.04f);
                badge.setPadding((int) (8 * density), (int) (2 * density), (int) (8 * density), (int) (2 * density));
                android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
                pill.setColor(0xCC000000);
                pill.setCornerRadius(10 * density);
                badge.setBackground(pill);
                android.widget.FrameLayout.LayoutParams corner = new android.widget.FrameLayout.LayoutParams(-2, -2);
                corner.setMargins((int) (8 * density), (int) (8 * density), 0, 0);
                frame.addView(badge, corner);
                // A set can be merged from its tile, in the corner opposite its badge.
                TextView make = new TextView(context);
                Icons.set(make, R.drawable.ic_merge, "Merge to HDR");
                make.setTextColor(0xFFFFFFFF);
                make.setTextSize(15);
                make.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                make.setGravity(android.view.Gravity.CENTER);
                make.setPadding((int) (14 * density), 0, (int) (14 * density), 0);
                android.graphics.drawable.GradientDrawable round = new android.graphics.drawable.GradientDrawable();
                round.setColor(0xE6000000);
                round.setCornerRadius(20 * density);
                round.setStroke((int) Math.max(1, density), 0xFFFFB300);
                make.setBackground(round);
                android.widget.FrameLayout.LayoutParams opposite = new android.widget.FrameLayout.LayoutParams(-2,
                        (int) (40 * density), android.view.Gravity.BOTTOM | android.view.Gravity.END);
                opposite.setMargins(0, 0, (int) (6 * density), (int) (6 * density));
                frame.addView(make, opposite);
                cell.addView(frame, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                TextView name = new TextView(context);
                name.setTextSize(12);
                name.setTextColor(context.getColor(R.color.muted));
                name.setPadding((int) (4 * density), (int) (6 * density), (int) (4 * density), 0);
                name.setSingleLine();
                cell.addView(name);
            }
            Media.Item item = items.get(position);
            android.widget.FrameLayout frame = (android.widget.FrameLayout) cell.getChildAt(0);
            ImageView image = (ImageView) frame.getChildAt(0);
            List<Media.Item> shots = group == null ? set(item) : null;
            TextView make = (TextView) frame.getChildAt(2);
            boolean superSet = shots != null && isSuperSet(shots);
            boolean offer = shots != null && !selecting && (superSet ? joinable(shots) : mergeable(shots));
            Icons.set(make, R.drawable.ic_merge, superSet ? "Merge" : "Merge to HDR");
            make.setVisibility(offer ? View.VISIBLE : View.GONE);
            make.setOnClickListener(offer ? v -> makeSet(shots) : null);
            // Set after the listener, which would otherwise take the taps meant for the rest of the tile.
            make.setClickable(offer);
            make.setFocusable(false);
            if (shots == null && item.name().contains("_SR")) {
                TextView badge = (TextView) frame.getChildAt(1);
                badge.setTag(null);
                badge.setText("SUPER RES");
                badge.setVisibility(View.VISIBLE);
            } else if (shots == null && isMerged(item.name())) {
                TextView badge = (TextView) frame.getChildAt(1);
                badge.setTag(null);
                badge.setText("HDR");
                badge.setVisibility(View.VISIBLE);
            } else if (shots == null) {
                showBadge((TextView) frame.getChildAt(1), item);
            } else {
                TextView badge = (TextView) frame.getChildAt(1);
                badge.setTag(null);
                badge.setText((superSet ? "SUPER RES · " : "HDR · ") + shots.size());
                badge.setVisibility(View.VISIBLE);
            }
            image.setImageBitmap(null);
            image.setTag(item.path);
            ((TextView) cell.getChildAt(1)).setText((selected.containsKey(item.path) ? "✓ " : "")
                    + (favorites.has(item.name()) ? "★ " : "")
                    + (item.isVideo() ? "▶ " : "") + label(item.name()) + (edits.has(item.name()) || fixes.contains(item.name()) ? "  · edited" : ""));
            // A picked tile wears a ring over the picture, so its size never changes.
            boolean picked = selected.containsKey(item.path);
            android.graphics.drawable.GradientDrawable ring = null;
            if (picked) {
                float density = context.getResources().getDisplayMetrics().density;
                ring = new android.graphics.drawable.GradientDrawable();
                ring.setCornerRadius(18 * density);
                ring.setStroke((int) (3 * density), context.getColor(R.color.accent));
                ring.setColor(0x33FFC233);
            }
            frame.setForeground(ring);
            ((TextView) cell.getChildAt(1)).setTextColor(context.getColor(picked ? R.color.accent : R.color.muted));
            thumbnail(item, bitmap -> {
                if (item.path.equals(image.getTag())) {
                    image.setImageBitmap(bitmap);
                }
            });
            return cell;
        }
    };
}
