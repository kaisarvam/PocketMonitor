package com.pocketmonitor.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Network;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.Tracking;
import com.pocketmonitor.app.protocol.Media;
import com.pocketmonitor.app.video.SuperMerge;
import com.pocketmonitor.app.video.SuperMeter;
import com.pocketmonitor.app.video.SuperPlan;
import com.pocketmonitor.app.video.SuperStitch;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Manual Super Resolution: the camera, on a tripod, takes a grid of zoomed-in photos by turning its gimbal, and
 * they are joined into one larger picture on this device. Once it is saved the photos are deleted; zoom, exposure,
 * white balance, focus, file type, timer and aim are put back afterwards.
 */
final class SuperCapture {
    interface Host {
        void send(DumlFrame frame);

        CameraStatus status();

        Network network();

        void browsing(boolean on);

        /** What is happening, to show over the live view; null to take it away. */
        void show(String text, boolean cancellable);

        void zoom(double factor);

        /** Brightness counts of the live picture as they come, or null to stop. */
        void meter(java.util.function.Consumer<int[]> bins);
    }

    private static final String PREFS = "super";
    private static final int COUNTDOWN_S = 3;
    /** The slowest shutter metering uses at the lowest ISO, and how many adjustments it may make. */
    private static final int SLOWEST = 15;
    private static final int METER_STEPS = 6;
    /** A last moment for the camera to stop shaking once the gimbal reports it is at rest. */
    private static final long SETTLE_MS = 500;
    /** Time the camera needs to take and store one photo before it is turned away. */
    private static final long STORE_MS = 1_800;
    /** How close to its place the head is asked to be, and how close it must be after the corrections. */
    private static final double AIM_DEG = 0.15;
    private static final double AIM_LIMIT_DEG = 1.5;
    private static final int CORRECTIONS = 2;
    /** Gimbal speed for the moves between shots, in degrees a second. */
    private static final double TURN_DEG_S = 40;
    private static final long ARRIVE_MS = 8_000;

    private final Context context;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Media.Assembler assembler = new Media.Assembler();
    private boolean busy;
    private boolean listing;
    private boolean viewing;
    private volatile int run;
    private int counter = 96;
    /** Puts the camera back; true to aim and zoom it as before too. */
    private java.util.function.Consumer<Boolean> restore;

    SuperCapture(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    // ------------------------------------------------------------------------------------------ settings

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean("on", on).apply();
    }

    static boolean active(Context context, int photoSize) {
        return photoSize == CameraSettings.PHOTO_STANDARD && prefs(context).getBoolean("on", false);
    }

    /** Why the gimbal cannot reach every photo of the plan, or null when it can. */
    static String outOfReach(SuperPlan plan) {
        double across = (plan.columns - 1) / 2.0 * plan.panStep;
        double up = (plan.rows - 1) / 2.0 * plan.tiltStep;
        if (plan.pan - across < CameraSettings.PAN_LOW || plan.pan + across > CameraSettings.PAN_HIGH) {
            return "The gimbal cannot turn far enough for that area. Mark it closer to straight ahead.";
        }
        if (plan.tilt - up < CameraSettings.TILT_LOW || plan.tilt + up > CameraSettings.TILT_HIGH) {
            return "The gimbal cannot tilt far enough for that area. Mark it closer to level.";
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------- capture

    boolean busy() {
        return busy;
    }

    boolean listing() {
        return listing;
    }

    void onFrame(DumlFrame frame) {
        assembler.add(frame);
    }

    /** Why the shots cannot start now, or null. Asked before the tripod warning, so it is not shown in vain. */
    String blocked(SuperPlan plan) {
        CameraStatus status = host.status();
        if (status == null) {
            return "The camera has not reported its settings yet.";
        }
        if (status.proMode != 1) {
            return "Manual Super Resolution needs PRO. Switch PRO on at the camera: swipe left, tap PRO.";
        }
        if (status.selfieFlip == 1 && Math.abs(status.pan) > 90) {
            return "Turn Selfie flip off first: mirrored photos cannot be joined.";
        }
        return outOfReach(plan);
    }

    void start(SuperPlan plan) {
        CameraStatus status = host.status();
        if (busy || status == null) {
            return;
        }
        String why = blocked(plan);
        if (why != null) {
            finish(why);
            return;
        }
        busy = true;
        int mine = ++run;
        float pan = status.pan;
        float tilt = status.tilt;
        int ratio = status.photoRatio;
        double zoom = status.zoomLens > 0 ? CameraSettings.zoomFactor(status.zoomLens) : 1;
        int storage = status.photoStorage;
        int timer = status.photoTimer;
        boolean manual = status.exposureMode == CameraSettings.MANUAL;
        int ev = status.evThirds == Integer.MIN_VALUE ? 0 : status.evThirds;
        boolean autoWhite = status.whiteBalanceMode == CameraSettings.WB_AUTO;
        int tint = status.tint;
        restore = aimToo -> {
            if (aimToo) {
                host.send(CameraSettings.gimbalAngle(pan, tilt, 15));
                host.zoom(zoom);
            }
            host.send(CameraSettings.exposureMode(CameraSettings.AUTO));
            later(300, () -> host.send(CameraSettings.exposureCompensation(ev)));
            later(500, () -> {
                if (autoWhite) {
                    host.send(CameraSettings.whiteBalance(CameraSettings.WB_AUTO, 0, tint));
                }
                host.send(CameraSettings.focusMode(2));
            });
            later(800, () -> {
                if (storage == 0 || storage == 2) {
                    host.send(CameraSettings.photoStorage(storage));
                }
                if (timer > 0) {
                    host.send(CameraSettings.photoTimer(timer));
                }
            });
        };
        host.send(CameraSettings.photoStorage(1));
        later(300, () -> {
            if (timer > 0) {
                host.send(CameraSettings.photoTimer(0));
            }
        });
        SuperStitch.Aim[] aims = plan.aims();
        // A manual setting may not suit this scene, so the camera meters it itself during the countdown.
        if (manual) {
            host.send(CameraSettings.exposureMode(CameraSettings.AUTO));
            later(1_500, () -> {
                CameraStatus now = host.status();
                if (now != null && now.exposureMode == CameraSettings.MANUAL) {
                    host.send(CameraSettings.exposureMode(CameraSettings.AUTO));
                }
            });
        }
        // Exposure is metered at the middle of the picture, the photo at the zoom the operator chose.
        host.send(CameraSettings.gimbalAngle(plan.pan, plan.tilt, 15));
        countdown(mine, COUNTDOWN_S + 1, () -> {
            meter(mine, () -> {
                lock();
                // Once the exposure is held, one tap on the middle focuses; nothing asks for focus again after it.
                later(1_000, () -> {
                    for (DumlFrame frame : Tracking.tapFocus(0.5f, 0.5f)) {
                        host.send(frame);
                    }
                });
                later(3_000, () -> shoot(mine, plan, aims, 0));
            });
        });
    }

    /** One white balance and focus setting for every shot, taken from what the camera uses now. */
    private void lock() {
        CameraStatus status = host.status();
        if (status == null) {
            return;
        }
        host.send(CameraSettings.focusMode(1));
        if (status.whiteBalanceMode == CameraSettings.WB_AUTO && status.kelvin > 0) {
            host.send(CameraSettings.whiteBalance(CameraSettings.WB_CUSTOM, status.kelvin, status.tint));
        }
    }

    /**
     * Holds the lowest ISO and moves the shutter until the live picture is balanced, then carries on. On a
     * tripod a slow shutter costs nothing; ISO rises only past 1/15, which the live picture cannot show well.
     */
    private void meter(int mine, Runnable then) {
        CameraStatus status = host.status();
        if (status == null) {
            return;
        }
        // Seconds of exposure at ISO 100 that match what the camera chose for itself.
        double light = status.iso > 0 && status.shutter > 0 ? status.iso / 100.0 / status.shutter : 1 / 50.0;
        host.show("Super resolution · setting exposure…", true);
        host.send(CameraSettings.exposureMode(CameraSettings.MANUAL));
        later(300, () -> meter(mine, light, 0, then));
    }

    private void meter(int mine, double light, int step, Runnable then) {
        CameraStatus status = host.status();
        if (status == null) {
            return;
        }
        int[] shutters = HdrCapture.shutters(status);
        int index = HdrCapture.LOWEST_ISO;
        while (index < 11 && (1 << index - HdrCapture.LOWEST_ISO) / light < SLOWEST) {
            index++;
        }
        int wanted = (int) Math.round((1 << index - HdrCapture.LOWEST_ISO) / light);
        int shutter = HdrCapture.nearest(shutters, Math.max(2, wanted), 0);
        int iso = index;
        host.send(CameraSettings.iso(iso));
        later(200, () -> host.send(CameraSettings.shutter(shutter)));
        later(1_100, () -> {
            boolean[] read = {false};
            java.util.function.Consumer<int[]> judge = bins -> {
                if (mine != run || read[0]) {
                    return;
                }
                read[0] = true;
                host.meter(null);
                int thirds = bins == null ? 0 : SuperMeter.correction(bins);
                android.util.Log.i("SuperCapture", "meter " + step + ": ISO index " + iso + " 1/" + shutter
                        + " correction " + thirds + "/3");
                if (thirds == 0 || step >= METER_STEPS) {
                    then.run();
                } else {
                    meter(mine, light * Math.pow(2, thirds / 3.0), step + 1, then);
                }
            };
            host.meter(bins -> main.post(() -> judge.accept(bins)));
            later(2_000, () -> judge.accept(null));
        });
    }

    private void countdown(int mine, int seconds, Runnable then) {
        if (mine != run) {
            return;
        }
        if (seconds <= 0) {
            then.run();
            return;
        }
        host.show("Super resolution in " + seconds + " s · do not touch the camera", true);
        main.postDelayed(() -> countdown(mine, seconds - 1, then), 1_000);
    }

    private void shoot(int mine, SuperPlan plan, SuperStitch.Aim[] aims, int index) {
        if (mine != run) {
            return;
        }
        if (index == aims.length) {
            host.show("Super resolution · reading the shots…", true);
            restore.accept(true);
            restore = null;
            later(2_000, () -> collect(mine, plan, true, 2));
            return;
        }
        host.show("Super resolution · shot " + (index + 1) + " of " + aims.length + " · do not touch", true);
        double toPan = plan.pan + aims[index].pan;
        double toTilt = plan.tilt + aims[index].tilt;
        long since = SystemClock.elapsedRealtime();
        turn(mine, toPan, toTilt, () -> later(SETTLE_MS, () -> {
            CameraStatus at = host.status();
            if (at != null) {
                Log.i("SuperCapture", String.format(java.util.Locale.ROOT,
                        "shot %d/%d aim %.1f,%.1f at %.1f,%.1f off %+.1f,%+.1f after %d ms focus %d", index + 1,
                        aims.length,
                        toPan, toTilt, at.pan, at.tilt, at.pan - toPan, at.tilt - toTilt,
                        SystemClock.elapsedRealtime() - since, at.focusMode));
            }
            host.send(CameraSettings.takePhoto(false));
            later(STORE_MS, () -> shoot(mine, plan, aims, index + 1));
        }));
    }

    /** Turns to a pose, no slower than the distance needs, and calls back once the head rests there. */
    private void turn(int mine, double pan, double tilt, Runnable then) {
        CameraStatus status = host.status();
        double far = status == null ? 30 : Math.max(Math.abs(status.pan - pan), Math.abs(status.tilt - tilt));
        int tenths = (int) Math.max(5, Math.min(30, Math.ceil(far / TURN_DEG_S * 10)));
        host.send(CameraSettings.gimbalAngle(pan, tilt, tenths));
        later(tenths * 100L, () -> arrive(mine, pan, tilt, pan, tilt, Float.NaN, Float.NaN, 0,
                SystemClock.elapsedRealtime(), then));
    }

    /**
     * Waits until the gimbal has stopped moving. Stopped short of its place, it is sent again, aimed past by what
     * it missed.
     */
    private void arrive(int mine, double pan, double tilt, double sentPan, double sentTilt, float lastPan,
            float lastTilt, int corrections, long since, Runnable then) {
        later(150, () -> {
            CameraStatus status = host.status();
            boolean late = SystemClock.elapsedRealtime() - since > ARRIVE_MS;
            if (status != null && status.pan == lastPan && status.tilt == lastTilt) {
                double panOff = pan - status.pan;
                double tiltOff = tilt - status.tilt;
                double off = Math.max(Math.abs(panOff), Math.abs(tiltOff));
                if (off <= AIM_DEG || off <= AIM_LIMIT_DEG && (corrections >= CORRECTIONS || late)) {
                    then.run();
                    return;
                }
                if (corrections < CORRECTIONS) {
                    double nextPan = sentPan + panOff;
                    double nextTilt = sentTilt + tiltOff;
                    host.send(CameraSettings.gimbalAngle(nextPan, nextTilt, 3));
                    later(300, () -> arrive(mine, pan, tilt, nextPan, nextTilt, Float.NaN, Float.NaN,
                            corrections + 1, since, then));
                    return;
                }
            }
            if (late) {
                stop("Super resolution stopped: the gimbal did not reach its place. Check that nothing blocks it.",
                        true);
            } else {
                arrive(mine, pan, tilt, sentPan, sentTilt, status == null ? Float.NaN : status.pan,
                        status == null ? Float.NaN : status.tilt, corrections, since, then);
            }
        });
    }

    // ------------------------------------------------------------------------------------------- collect

    private void list(int mine, boolean quiet, Consumer<List<Media.Item>> then) {
        listing = true;
        if (!quiet && !viewing) {
            viewing = true;
            host.browsing(true);
            host.send(Media.playback(true));
        }
        Runnable[] ask = new Runnable[1];
        int[] tries = {0};
        ask[0] = () -> {
            if (mine != run) {
                return;
            }
            assembler.clear();
            host.send(Media.list(counter++ & 0x7F, false));
            host.send(Media.trigger());
            host.send(Media.list(counter++ & 0x7F, true));
            later(quiet ? 2_500 : 4_000, () -> {
                List<Media.Item> found = assembler.items();
                if (found.isEmpty() && ++tries[0] < 2) {
                    ask[0].run();
                    return;
                }
                then.accept(found);
            });
        };
        later(quiet ? 100 : 1_000, ask[0]);
    }

    private void leaveListing() {
        listing = false;
        if (viewing) {
            viewing = false;
            host.send(Media.playback(false));
            host.browsing(false);
        }
    }

    /**
     * The shots just taken: the newest {@code count} photos, numbered one after another and no further apart in
     * time than a move and a shot take. Fewer means one is missing.
     */
    static List<String> ours(List<String> photos, int count) {
        if (photos.isEmpty()) {
            return new ArrayList<>();
        }
        int from = photos.size() - 1;
        while (from > 0 && photos.size() - from < count) {
            String earlier = photos.get(from - 1);
            String later = photos.get(from);
            long gap = HdrCapture.seconds(later) - HdrCapture.seconds(earlier);
            if (HdrCapture.number(earlier) != HdrCapture.number(later) - 1 || gap < 1 || gap > 20) {
                break;
            }
            from--;
        }
        return new ArrayList<>(photos.subList(from, photos.size()));
    }

    private void collect(int mine, SuperPlan plan, boolean quiet, int tries) {
        list(mine, quiet, listed -> {
            List<String> photos = new ArrayList<>();
            for (Media.Item item : listed) {
                if (item.path.toUpperCase(java.util.Locale.ROOT).endsWith(".JPG")) {
                    photos.add(item.path);
                }
            }
            photos.sort(Comparator.comparing((String path) -> path.substring(path.lastIndexOf('/') + 1)));
            List<String> taken = ours(photos, plan.shots());
            if (taken.size() < plan.shots()) {
                if (tries > 1) {
                    later(2_000, () -> collect(mine, plan, quiet, tries - 1));
                } else if (quiet) {
                    collect(mine, plan, false, 2);
                } else {
                    finish("Super resolution failed: the camera did not list all the new photos. "
                            + "They are on the camera.");
                }
                return;
            }
            leaveListing();
            later(500, () -> merge(mine, taken, host.network(), plan));
        });
    }

    private void merge(int mine, List<String> paths, Network network, SuperPlan plan) {
        List<Media.Item> shots = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String path : paths) {
            Media.Item item = Media.Item.saved(path, null);
            item.saved = false;
            shots.add(item);
            names.add(item.name());
        }
        // Kept, so that a failed or cancelled merge can be run again from the gallery.
        remember(context, names, plan);
        work.execute(() -> {
            try {
                Joined done = make(context, network, shots, () -> mine != run,
                        stage -> tell(mine, "Super resolution · " + stage));
                main.post(() -> {
                    if (!done.sure) {
                        // Kept, so that a doubled or broken edge can still be dealt with.
                        if (mine == run) {
                            finish(done.message + " The source photos are kept.");
                        }
                        return;
                    }
                    // Marked first, so a lost connection only delays the removal.
                    new HdrSets(context).markRemove(names);
                    if (mine == run) {
                        remove(mine, names, done.message);
                    }
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w("SuperCapture", "merge failed", e);
                main.post(() -> {
                    if (mine == run) {
                        finish("Super resolution failed: " + e.getMessage() + ". The shots are on the camera.");
                    }
                });
            }
        });
    }

    /** Deletes the shots the saved picture was made from, then lists again to see that they went. */
    private void remove(int mine, List<String> names, String done) {
        host.show("Super resolution saved · removing the source photos…", false);
        list(mine, false, listed -> {
            long wait = 0;
            for (Media.Item item : listed) {
                if (names.contains(item.name()) && item.handle != 0) {
                    main.postDelayed(() -> {
                        if (mine == run) {
                            host.send(Media.delete(item.handle, counter++));
                        }
                    }, wait);
                    wait += 700;
                }
            }
            later(wait + 1_500, () -> list(mine, true, left -> {
                java.util.Set<String> still = new java.util.HashSet<>();
                for (Media.Item item : left) {
                    still.add(item.name());
                }
                HdrSets sets = new HdrSets(context);
                int kept = 0;
                for (String name : names) {
                    // An empty answer proves nothing, so those stay marked for the gallery.
                    if (left.isEmpty() || still.contains(name)) {
                        kept++;
                    } else {
                        sets.removed(name);
                    }
                }
                finish(done + (kept == 0 ? " The source photos were removed."
                        : " The source photos will be removed when you open the gallery."));
            }));
        });
    }

    /** Records the shots as one set: a single tile in the gallery, which can be joined from there. */
    static void remember(Context context, List<String> names, SuperPlan plan) {
        if (plan != null) {
            prefs(context).edit().putString("plan_" + names.get(0), plan.save()).apply();
        }
        HdrSets sets = new HdrSets(context);
        sets.add(names);
        sets.markSuper(names);
    }

    /** What came of a join: what to tell, and whether every join was checked. */
    static final class Joined {
        final String message;
        final boolean sure;

        Joined(String message, boolean sure) {
            this.message = message;
            this.sure = sure;
        }
    }

    /**
     * Fetches the shots (from the camera, or from this device), joins them and saves one JPEG.
     *
     * @param shots the photos of one set, oldest first
     * @return what to tell the user
     */
    static Joined make(Context context, Network network, List<Media.Item> shots,
            BooleanSupplier cancelled, Consumer<String> stage) throws IOException {
        // The same lock as HDR: only one of these large merges may run at a time.
        synchronized (HdrCapture.class) {
            File folder = new File(context.getCacheDir(), "super");
            File[] files = new File[shots.size()];
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    throw new IOException("no space for the shots");
                }
                for (int i = 0; i < files.length; i++) {
                    Media.Item shot = shots.get(i);
                    files[i] = new File(folder, i + ".jpg");
                    String label = (shot.saved ? "reading " : "downloading ") + (i + 1) + " of " + files.length;
                    stage.accept(label);
                    try (CameraFiles.Stream from = shot.saved
                            ? new CameraFiles.Stream(new FileInputStream(shot.path), new File(shot.path).length())
                            : CameraFiles.open(network, shot.path);
                         OutputStream to = new FileOutputStream(files[i])) {
                        long length = from.length;
                        CameraFiles.copy(from, to, cancelled,
                                done -> stage.accept(label + (length > 0 ? " · " + done * 100 / length + "%" : "")));
                    }
                }
                SuperPlan plan = SuperPlan.load(prefs(context).getString("plan_" + shots.get(0).name(), null));
                if (plan == null) {
                    android.graphics.BitmapFactory.Options first = new android.graphics.BitmapFactory.Options();
                    first.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(files[0].getPath(), first);
                    try {
                        plan = SuperPlan.preset(files.length,
                                Math.abs(first.outWidth - first.outHeight) < first.outWidth / 10,
                                prefs(context).getFloat("lift_" + shots.get(0).name(), 0));
                    } catch (SuperPlan.Refused e) {
                        throw new IOException(e.getMessage());
                    }
                }
                SuperMerge.Picture picture = SuperMerge.merge(files, plan, true,
                        percent -> {
                            if (cancelled.getAsBoolean()) {
                                throw new IllegalStateException("cancelled");
                            }
                            stage.accept("joining " + percent + "%");
                        });
                Bitmap joined = picture.bitmap;
                String name = shots.get(0).name();
                name = name.substring(0, name.lastIndexOf('.')) + "_SR.jpg";
                String size = joined.getWidth() + "×" + joined.getHeight();
                save(context, joined, name);
                joined.recycle();
                return new Joined("Saved a " + size + " picture to Saved files."
                        + (picture.unsure ? " One or more joins could not be checked, so look at them." : ""),
                        !picture.unsure);
            } finally {
                for (File file : files) {
                    if (file != null) {
                        file.delete();
                    }
                }
            }
        }
    }

    private static void save(Context context, Bitmap bitmap, String name) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/PocketMonitor");
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("could not create the file");
        }
        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                throw new IOException("could not write the file");
            }
        } catch (IOException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
    }

    // ----------------------------------------------------------------------------------------------- end

    private void tell(int mine, String text) {
        main.post(() -> {
            if (mine == run) {
                host.show(text, true);
            }
        });
    }

    private void later(long millis, Runnable then) {
        int mine = run;
        main.postDelayed(() -> {
            if (mine == run) {
                then.run();
            }
        }, millis);
    }

    /** Ends a run part way, putting the camera back if the shots were still being taken. */
    private void stop(String message, boolean aimBack) {
        java.util.function.Consumer<Boolean> back = restore;
        restore = null;
        finish(message);
        if (back != null) {
            host.send(CameraSettings.gimbalStop());
            back.accept(aimBack);
        }
    }

    void cancel() {
        if (busy) {
            stop("Super resolution cancelled.", true);
        }
    }

    /** The operator took hold of the gimbal or zoom: stop, and leave both where they are being put. */
    void takeOver() {
        if (busy) {
            stop("Super resolution cancelled.", false);
        }
    }

    /** The connection is gone: nothing can be sent. */
    void reset() {
        run++;
        main.removeCallbacksAndMessages(null);
        busy = false;
        listing = false;
        restore = null;
    }

    private void finish(String message) {
        run++;
        busy = false;
        leaveListing();
        host.show(message, false);
        int mine = run;
        main.postDelayed(() -> {
            if (mine == run) {
                host.show(null, false);
            }
        }, 6_000);
    }
}
