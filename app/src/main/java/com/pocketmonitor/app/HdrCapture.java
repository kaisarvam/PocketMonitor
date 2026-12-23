package com.pocketmonitor.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Network;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.provider.MediaStore;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.Media;
import com.pocketmonitor.app.video.HdrMerge;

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
 * One HDR picture: photos taken at several exposures, fetched from the camera and merged on this device.
 * The shots stay on the camera, and its exposure, file type and timer are put back afterwards.
 */
final class HdrCapture {
    interface Host {
        void send(DumlFrame frame);

        CameraStatus status();

        Network network();

        /** The camera has been switched to its files and back, so the live view pauses. */
        void browsing(boolean on);

        /** What is happening, to show over the live view; null to take it away. */
        void show(String text, boolean cancellable);

        /** The live view's pixels, or null when they cannot be read. */
        void look(Consumer<int[]> pixels);
    }

    private static final String PREFS = "hdr";
    /** The countdown after the shutter; a longer camera timer is used instead. */
    private static final int COUNTDOWN_S = 3;
    /** ISO indexes: 3 is ISO 100, each step doubles. */
    static final int LOWEST_ISO = 3;

    private final Context context;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Media.Assembler assembler = new Media.Assembler();
    private boolean busy;
    private boolean listing;
    /** Whether the camera was switched to its files for the listing. */
    private boolean viewing;
    private volatile int run;
    private int counter = 64;
    private Runnable restore;

    HdrCapture(Context context, Host host) {
        this.context = context;
        this.host = host;
        holder.postDelayed(new Runnable() {
            @Override public void run() {
                hold();
                holder.postDelayed(this, 1_000);
            }
        }, 1_000);
    }

    /** Apart from {@link #main}, whose waiting work is dropped when a run ends. */
    private final Handler holder = new Handler(Looper.getMainLooper());
    private long asked;
    /** The shutter asked of the camera and not yet seen, or 0. */
    private int pending;
    private int tries;

    /**
     * While Manual HDR is chosen the camera is kept at the ISO of its shots, so the live view shows the picture
     * as it will be taken. The user's own exposure comes back when another photo mode is chosen.
     */
    private void hold() {
        CameraStatus status = host.status();
        if (busy || status == null || status.proMode != 1 || status.recording || status.photoCountdown > 0
                || !CameraSettings.isStillPhoto(status.shootingMode) || status.photoSize < 0
                || android.os.SystemClock.elapsedRealtime() - asked < 2_500) {
            return;
        }
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean held = prefs.getBoolean("held", false);
        int shots = active(context, status.photoSize);
        if (shots == 0 || !live(context)) {
            if (held) {
                asked = android.os.SystemClock.elapsedRealtime();
                prefs.edit().putBoolean("held", false).apply();
                release(prefs);
            }
            return;
        }
        if (!held) {
            if (status.iso <= 0 || status.shutter <= 0) {
                return;
            }
            prefs.edit().putBoolean("held", true)
                    .putInt("was_mode", status.exposureMode)
                    .putInt("was_iso", status.isoIndex)
                    .putInt("was_shutter", status.shutter)
                    .putInt("was_ev", status.evThirds == Integer.MIN_VALUE ? 0 : status.evThirds)
                    .putInt("seen_iso", status.iso)
                    .putInt("seen_shutter", status.shutter)
                    .apply();
        }
        int index;
        int shutter;
        boolean wrong;
        if (custom(context)) {
            int[] first = own(context, shots, status)[0];
            index = first[0];
            shutter = first[1];
            wrong = status.isoIndex != index || status.shutter != shutter;
        } else {
            index = iso(context);
            shutter = manual(prefs.getInt("seen_iso", 100), prefs.getInt("seen_shutter", 30), 0, index,
                    shutters(status), 0)[1];
            // The shutter is asked for until the camera shows it, as it can miss the first request; after
            // that it is left to the user, whose setting of it decides how bright the picture is.
            wrong = status.isoIndex != index || pending > 0 && status.shutter != pending;
        }
        if (!wrong && status.exposureMode == CameraSettings.MANUAL) {
            pending = 0;
            return;
        }
        if (status.isoIndex != index || status.exposureMode != CameraSettings.MANUAL) {
            pending = shutter;
            tries = 0;
        } else if (++tries > 4) {
            pending = 0;
            return;
        }
        asked = android.os.SystemClock.elapsedRealtime();
        host.send(CameraSettings.exposureMode(CameraSettings.MANUAL));
        holder.postDelayed(() -> host.send(CameraSettings.iso(index)), 300);
        holder.postDelayed(() -> host.send(CameraSettings.shutter(shutter)), 900);
    }

    private void release(android.content.SharedPreferences prefs) {
        boolean manual = prefs.getInt("was_mode", CameraSettings.AUTO) == CameraSettings.MANUAL;
        host.send(CameraSettings.exposureMode(manual ? CameraSettings.MANUAL : CameraSettings.AUTO));
        holder.postDelayed(() -> {
            if (manual) {
                host.send(CameraSettings.iso(prefs.getInt("was_iso", LOWEST_ISO)));
                host.send(CameraSettings.shutter(prefs.getInt("was_shutter", 30)));
            } else {
                host.send(CameraSettings.exposureCompensation(prefs.getInt("was_ev", 0)));
            }
        }, 300);
    }

    static int[] shutters(CameraStatus status) {
        int[] offered = status.shutterChoices.length > 0 ? status.shutterChoices : CameraSettings.DEFAULT_SHUTTERS;
        // The camera lists a one second shutter for photos but refuses it.
        return java.util.Arrays.stream(offered).filter(shutter -> shutter >= 2).toArray();
    }

    /** Whether the live view is kept at the ISO of the HDR shots. */
    static boolean live(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("live", true);
    }

    static void setLive(Context context, boolean live) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("live", live).apply();
    }

    /** Whether the user gives the ISO and shutter of every shot. */
    static boolean custom(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("custom", false);
    }

    static void setCustom(Context context, boolean custom) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("custom", custom).apply();
    }

    /**
     * The user's ISO index and shutter for each shot. A shot not yet set starts from the automatic steps: the
     * locked ISO, each shot darker than the one before.
     */
    static int[][] own(Context context, int shots, CameraStatus status) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        double[] steps = plan(shots, step(context));
        int[][] out = new int[shots][];
        android.content.SharedPreferences.Editor edit = prefs.edit();
        for (int i = 0; i < shots; i++) {
            if (!prefs.contains("own_shutter_" + i)) {
                // While the camera holds our ISO, the scene was measured before that.
                boolean measured = prefs.getBoolean("held", false) || status.iso <= 0 || status.shutter <= 0;
                int[] start = manual(measured ? prefs.getInt("seen_iso", 100) : status.iso,
                        measured ? prefs.getInt("seen_shutter", 30) : status.shutter, steps[i],
                        iso(context), shutters(status), top(shots, step(context)));
                edit.putInt("own_iso_" + i, start[0]).putInt("own_shutter_" + i, start[1]);
                out[i] = start;
            } else {
                out[i] = new int[] {prefs.getInt("own_iso_" + i, LOWEST_ISO), prefs.getInt("own_shutter_" + i, 30)};
            }
        }
        edit.apply();
        return out;
    }

    static void setOwn(Context context, int shot, int isoIndex, int shutter) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("own_iso_" + shot, isoIndex).putInt("own_shutter_" + shot, shutter).apply();
    }

    /** Forgets the user's values, so every shot starts again from the automatic ones. */
    static void resetOwn(Context context) {
        android.content.SharedPreferences.Editor edit =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        for (int i = 0; i < MOST_SHOTS; i++) {
            edit.remove("own_iso_" + i).remove("own_shutter_" + i);
        }
        edit.apply();
    }

    static final int MOST_SHOTS = 8;

    /** Two shots brighter than normal, the normal one and two darker at the least. */
    static final int FEWEST = 5;

    /** The space between neighbouring shots, in half stops: 1 to 4. */
    static int halfStops(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("half_stops", 3);
    }

    static void setHalfStops(Context context, int halfStops) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("half_stops", halfStops).apply();
    }

    /** The space between neighbouring shots, in thirds of a stop. */
    private static double step(Context context) {
        return halfStops(context) * 1.5;
    }

    /** 0 when HDR is off, else 5 to 8. */
    static int shots(Context context) {
        int shots = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("shots", 0);
        return shots == 0 ? 0 : Math.max(FEWEST, shots);
    }

    /** The shots to merge if our HDR is what the shutter does now: never in SuperPhoto, which stays the camera's. */
    static int active(Context context, int photoSize) {
        return photoSize == CameraSettings.PHOTO_STANDARD ? shots(context) : 0;
    }

    static void setShots(Context context, int shots) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("shots", shots).apply();
    }

    /** The ISO index the user locked for every HDR shot; ISO 100 until chosen. */
    static int iso(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("iso", LOWEST_ISO);
    }

    static void setIso(Context context, int index) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("iso", index).apply();
    }

    boolean busy() {
        return busy;
    }

    /** The camera's file list is coming to us rather than to the gallery. */
    boolean listing() {
        return listing;
    }

    void onFrame(DumlFrame frame) {
        assembler.add(frame);
    }

    void start(int shots) {
        CameraStatus status = host.status();
        if (busy || status == null) {
            return;
        }
        if (status.proMode != 1) {
            finish("HDR needs PRO. Switch PRO on at the camera: swipe left, tap PRO.");
            return;
        }
        busy = true;
        int mine = ++run;
        int storage = status.photoStorage;
        int timer = status.photoTimer;
        boolean manual = status.exposureMode == CameraSettings.MANUAL;
        int ev = status.evThirds == Integer.MIN_VALUE ? 0 : status.evThirds;
        int shutter = status.shutter;
        int[] shutters = shutters(status);
        int isoIndex = status.isoIndex;
        // What the camera is exposing at right now. With it, each shot gets an exact ISO and shutter,
        // which reaches much further than auto exposure's compensation; without it, compensation is used.
        int baseIso = status.iso > 0 ? status.iso
                : isoIndex >= LOWEST_ISO ? 100 << isoIndex - LOWEST_ISO : 0;
        int[][] own = custom(context) ? own(context, shots, status) : null;
        boolean exact = own != null || baseIso > 0 && shutter > 0;
        Exposure exposure = new Exposure(manual, exact, ev, isoIndex, baseIso, shutter,
                iso(context), shutters);
        double[] steps = plan(shots, step(context));
        exposure.head = top(shots, step(context));
        exposure.own = own;
        restore = () -> {
            if (exact) {
                host.send(CameraSettings.exposureMode(manual ? CameraSettings.MANUAL : CameraSettings.AUTO));
                later(200, () -> {
                    if (manual) {
                        host.send(CameraSettings.iso(isoIndex));
                        host.send(CameraSettings.shutter(shutter));
                    } else {
                        host.send(CameraSettings.exposureCompensation(ev));
                    }
                });
            } else if (manual) {
                host.send(CameraSettings.shutter(shutter));
            } else {
                host.send(CameraSettings.exposureCompensation(ev));
            }
            later(300, () -> {
                if (storage == 0) {
                    host.send(CameraSettings.photoStorage(0));
                }
            });
            later(600, () -> {
                if (timer > 0) {
                    host.send(CameraSettings.photoTimer(timer));
                }
            });
        };
        // Nothing is read from the card first: that closes the camera and opens it again, just when the
        // shots should start.
        countdown(mine, Math.max(COUNTDOWN_S, timer / 1000), () -> {
            host.show("HDR shot 1 of " + shots + " · hold still", true);
            // RAW alone cannot be merged here, and a timer would slow every shot.
            if (storage == 0) {
                host.send(CameraSettings.photoStorage(1));
            }
            later(300, () -> {
                if (timer > 0) {
                    host.send(CameraSettings.photoTimer(0));
                }
            });
            later(600, () -> {
                if (exact) {
                    host.send(CameraSettings.exposureMode(CameraSettings.MANUAL));
                }
            });
            later(900, () -> {
                // The user's own values are one setting a shot; otherwise the shots are spaced evenly.
                double[] each = steps;
                if (own != null) {
                    each = new double[shots];
                    for (int i = 0; i < shots; i++) {
                        each[i] = i;
                    }
                }
                shoot(mine, each, 0, exposure);
            });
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
        host.show("HDR in " + seconds + " s · keep the camera still", true);
        main.postDelayed(() -> countdown(mine, seconds - 1, then), 1_000);
    }

    /** Where the camera's exposure stood when HDR began, and what it accepts. */
    private static final class Exposure {
        final boolean manual;
        final boolean exact;
        final int ev;
        final int isoIndex;
        final int iso;
        final int shutter;
        final int locked;
        final int[] shutters;
        /** ISO index and shutter for each shot when the user set them; otherwise null. */
        int[][] own;
        /** How far above normal the brightest shot goes, in thirds of a stop. */
        double head;

        Exposure(boolean manual, boolean exact, int ev, int isoIndex, int iso, int shutter, int locked,
                 int[] shutters) {
            this.manual = manual;
            this.exact = exact;
            this.ev = ev;
            this.isoIndex = isoIndex;
            this.iso = iso;
            this.shutter = shutter;
            this.locked = locked;
            this.shutters = shutters;
        }

        int[] at(double thirds) {
            return manual(iso, shutter, thirds, locked, shutters, head);
        }
    }

    /**
     * The ISO index and shutter that expose {@code thirds} of a stop brighter than the given ISO and shutter.
     * The ISO is the one the user locked, so only the shutter changes. If the slowest shutter cannot reach the
     * brightest shot, {@code head} thirds above normal, every shot moves down together and stays evenly spaced.
     */
    static int[] manual(int iso, int shutter, double thirds, int locked, int[] shutters, double head) {
        double sensitivity = 100 << locked - LOWEST_ISO;
        int slowest = java.util.Arrays.stream(shutters).min().orElse(shutter);
        double normal = Math.min(iso / (double) shutter, sensitivity / slowest / Math.pow(2, head / 3));
        double light = normal * Math.pow(2, thirds / 3);
        int wanted = (int) Math.max(slowest, Math.round(sensitivity / light));
        return new int[] {locked, nearest(shutters, wanted, 0)};
    }

    /** Sets the exposure that many thirds of a stop from where the user had it. */
    private void expose(Exposure e, double thirds) {
        if (e.exact) {
            int[] setting = e.own != null ? e.own[(int) thirds] : e.at(thirds);
            host.send(CameraSettings.iso(setting[0]));
            later(150, () -> host.send(CameraSettings.shutter(setting[1])));
        } else if (e.manual) {
            host.send(CameraSettings.shutter(nearest(e.shutters, e.shutter, (int) Math.round(thirds))));
        } else {
            host.send(CameraSettings.exposureCompensation(Math.max(-9, Math.min(9, e.ev + (int) Math.round(thirds)))));
        }
    }

    /** How far above normal the brightest of the evenly spaced shots is, in thirds of a stop. */
    static double top(int shots, double step) {
        return (shots - 1) / 2 * step;
    }

    /**
     * The exposures to take, in thirds of a stop from normal: the normal one first, then the others from the
     * brightest down, evenly spaced on both sides. With an even number the extra one is on the darker side.
     */
    static double[] plan(int shots, double step) {
        double[] steps = new double[shots];
        int at = 1;
        for (int k = (shots - 1) / 2; at < shots; k--) {
            if (k != 0) {
                steps[at++] = k * step;
            }
        }
        return steps;
    }

    private void shoot(int mine, double[] steps, int index, Exposure exposure) {
        if (mine != run) {
            return;
        }
        if (index == steps.length) {
            host.show("HDR · reading the shots…", true);
            restore.run();
            later(1_200, () -> {
                if (mine == run) {
                    collect(mine, steps.length, true, 2);
                }
            });
            return;
        }
        host.show("HDR shot " + (index + 1) + " of " + steps.length + " · hold still", true);
        expose(exposure, steps[index]);
        later(1_200, () -> {
            if (mine != run) {
                return;
            }
            host.send(CameraSettings.takePhoto(false));
            later(3_500, () -> shoot(mine, steps, index + 1, exposure));
        });
    }

    /** The shutter speed that many thirds of a stop brighter than {@code from}. */
    static int nearest(int[] shutters, int from, int thirds) {
        double wanted = Math.log(from) - thirds / 3.0 * Math.log(2);
        int best = from;
        double off = Double.MAX_VALUE;
        for (int choice : shutters) {
            double d = Math.abs(Math.log(choice) - wanted);
            if (d < off) {
                off = d;
                best = choice;
            }
        }
        return best;
    }

    /**
     * Everything the camera lists. It sometimes answers an empty listing the first time, so asks twice.
     * A quiet listing asks while the camera stays as it is. Otherwise the camera is switched to its files,
     * which closes and reopens it, and stays there until {@link #leaveListing}.
     */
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
                if (mine != run) {
                    return;
                }
                List<Media.Item> found = assembler.items();
                Log.i("HdrCapture", "listing " + (quiet ? "quiet" : "in file view") + ": " + found.size());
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

    private static boolean isJpeg(Media.Item item) {
        return item.path.toUpperCase(java.util.Locale.ROOT).endsWith(".JPG");
    }

    /** The camera's running number in a file name such as DJI_date_0026_D.JPG, or -1. */
    static int number(String path) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_(\\d{4})_[^/]*$").matcher(path);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** When a file was taken by the camera's clock, from a name such as DJI_20261223190350_0104_D.JPG, or -1. */
    static long seconds(String path) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_(\\d{14})_[^/]*$").matcher(path);
        if (!m.find()) {
            return -1;
        }
        try {
            return java.time.LocalDateTime
                    .parse(m.group(1), java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                    .toEpochSecond(java.time.ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException e) {
            return -1;
        }
    }

    /**
     * The shots just taken, from JPEG paths in the order they were taken: the newest ones that are numbered one
     * after another and as far apart in time as the shots are. An earlier photo is not, so it is never taken for
     * one of them, and fewer than {@code count} means some shot is missing.
     */
    static List<String> ours(List<String> photos, int count) {
        if (photos.isEmpty()) {
            return new ArrayList<>();
        }
        int from = photos.size() - 1;
        while (from > 0 && photos.size() - from < count) {
            String earlier = photos.get(from - 1);
            String later = photos.get(from);
            long gap = seconds(later) - seconds(earlier);
            if (number(earlier) != number(later) - 1 || gap < 3 || gap > 7) {
                break;
            }
            from--;
        }
        return new ArrayList<>(photos.subList(from, photos.size()));
    }

    private void collect(int mine, int count, boolean quiet, int tries) {
        list(mine, quiet, listed -> {
            HdrSets sets = new HdrSets(context);
            List<String> photos = new ArrayList<>();
            for (Media.Item item : listed) {
                // Shots of an earlier HDR picture may still be on the card.
                if (isJpeg(item) && sets.of(item.name()) == null) {
                    photos.add(item.path);
                }
            }
            // File names carry the time and number, so this is the order they were taken in.
            photos.sort(Comparator.comparing((String path) -> path.substring(path.lastIndexOf('/') + 1)));
            List<String> taken = ours(photos, count);
            if (taken.size() < count) {
                if (tries > 1) {
                    later(2_000, () -> collect(mine, count, quiet, tries - 1));
                    return;
                }
                if (quiet) {
                    collect(mine, count, false, 2);
                    return;
                }
            }
            leaveListing();
            if (taken.size() < 2) {
                finish("HDR failed: the camera did not list the new photos.");
                return;
            }
            later(1_000, () -> merge(mine, taken, host.network(), taken.size() == count));
        });
    }

    /** Deletes the originals, then lists again, as only that shows what the camera really did. */
    private void remove(int mine, List<String> names) {
        host.show("HDR saved · removing the original shots…", false);
        list(mine, true, listed -> {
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
                leaveListing();
                finish(kept == 0 ? "HDR saved in Saved files. The originals were removed."
                        : "HDR saved. The originals will be removed when you open the gallery.");
            }));
        });
    }

    private void merge(int mine, List<String> paths, Network network, boolean sure) {
        List<Media.Item> shots = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String path : paths) {
            Media.Item item = Media.Item.saved(path, null);
            item.saved = false;
            shots.add(item);
            names.add(item.name());
        }
        // Marked before merging, so a failed or cancelled merge can be run again from the gallery.
        new HdrSets(context).add(names);
        work.execute(() -> {
            try {
                make(context, network, shots, () -> mine != run, stage -> tell(mine, "HDR · " + stage));
                main.post(() -> {
                    if (sure) {
                        // Marked first, so a lost connection only delays the removal.
                        new HdrSets(context).markRemove(names);
                    }
                    if (mine != run) {
                        return;
                    }
                    if (sure) {
                        remove(mine, names);
                    } else {
                        finish("HDR saved in Saved files. The originals were kept.");
                    }
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                main.post(() -> {
                    if (mine == run) {
                        finish("HDR failed: " + e.getMessage() + ". The shots are grouped in the gallery.");
                    }
                });
            }
        });
    }

    /**
     * Fetches the shots (from the camera, or from this device), merges them and saves one JPEG. Returns its
     * name. One merge runs at a time, as each needs a lot of memory.
     */
    static String make(Context context, Network network, List<Media.Item> shots, BooleanSupplier cancelled,
                       Consumer<String> stage) throws IOException {
        synchronized (HdrCapture.class) {
            File folder = new File(context.getCacheDir(), "hdr");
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
                Bitmap merged = HdrMerge.merge(files, percent -> {
                    if (cancelled.getAsBoolean()) {
                        throw new IllegalStateException("cancelled");
                    }
                    stage.accept("merging " + percent + "%");
                });
                String name = shots.get(0).name();
                name = name.substring(0, name.lastIndexOf('.')) + "_HDR.jpg";
                save(context, merged, name);
                merged.recycle();
                return name;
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

    /** Stops, putting the camera's settings back if they were changed. */
    void cancel() {
        if (!busy) {
            return;
        }
        boolean shooting = restore != null;
        finish("HDR cancelled.");
        if (shooting) {
            restore.run();
        }
    }

    /** The connection is gone: nothing can be sent. */
    void reset() {
        run++;
        main.removeCallbacksAndMessages(null);
        busy = false;
        listing = false;
        restore = null;
        host.show(null, false);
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
        }, 4_000);
    }
}
