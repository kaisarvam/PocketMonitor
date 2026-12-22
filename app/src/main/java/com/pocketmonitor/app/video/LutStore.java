package com.pocketmonitor.app.video;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The looks on offer: the built-in ones and any .cube files the person imported (kept in the app's own
 * storage). Also remembers the choice, strength and whether the preview is on.
 */
public final class LutStore {
    public static final String LOOK = "look:";
    public static final String FILE = "file:";
    /** DJI's own LUT files, shipped inside the app. */
    public static final String DJI = "dji:";
    /** A conversion with no look on top, written for this app. */
    public static final String BASE = "base:";
    /** Added to a look key to apply the look after a conversion of log footage. */
    public static final String DLOG2 = "@dlog2";
    public static final String DLOG = "@dlog";
    private static final String DJI_D2_NORMAL = "Pocket 4P D-Log2 to Rec.709.cube";
    private static final long MAX_BYTES = 40L * 1024 * 1024;

    private final Context context;
    private final SharedPreferences prefs;
    private final File folder;

    public LutStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences("lut", Context.MODE_PRIVATE);
        this.folder = new File(this.context.getFilesDir(), "luts");
    }

    public boolean on() {
        return prefs.getBoolean("on", false);
    }

    public void setOn(boolean on) {
        prefs.edit().putBoolean("on", on).apply();
    }

    /** 0..100 */
    public int strength() {
        return prefs.getInt("strength", 100);
    }

    public void setStrength(int percent) {
        prefs.edit().putInt("strength", Math.max(0, Math.min(100, percent))).apply();
    }

    /** A key such as "look:Warm film" or "file:Rec709.cube"; empty when nothing is chosen. */
    public String selected() {
        return prefs.getString("selected", "");
    }

    public void select(String key) {
        prefs.edit().putString("selected", key).apply();
    }

    /** Names of the imported files, sorted. */
    public List<String> imported() {
        List<String> names = new ArrayList<>();
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".cube"));
        if (files != null) {
            for (File file : files) {
                names.add(file.getName());
            }
        }
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** Names of DJI\'s official LUTs bundled with the app. */
    public List<String> official() {
        List<String> names = new ArrayList<>();
        try {
            String[] all = context.getAssets().list("luts/dji");
            if (all != null) {
                for (String name : all) {
                    if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".cube")) {
                        names.add(name);
                    }
                }
            }
        } catch (IOException ignored) {
            // none offered
        }
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** A readable name for a key. */
    public static String label(String key) {
        if (key.startsWith(DJI)) {
            String name = key.substring(DJI.length());
            return name.substring(0, name.length() - 5);
        }
        if (key.startsWith(BASE)) {
            return "D-Log to Rec.709 (basic)";
        }
        if (key.startsWith(LOOK)) {
            String name = key.substring(LOOK.length());
            int at = name.indexOf('@');
            return at < 0 ? name : name.substring(0, at) + (name.endsWith(DLOG2) ? "  (D-Log2)" : "  (D-Log)");
        }
        if (key.startsWith(FILE)) {
            String name = key.substring(FILE.length());
            return name.toLowerCase(java.util.Locale.ROOT).endsWith(".cube")
                    ? name.substring(0, name.length() - 5) : name;
        }
        return "None";
    }

    /** True when the key still points at something that exists. */
    public boolean exists(String key) {
        if (key.startsWith(BASE)) {
            return true;
        }
        if (key.startsWith(LOOK)) {
            return Looks.find(lookName(key)) != null;
        }
        if (key.startsWith(DJI)) {
            return official().contains(key.substring(DJI.length()));
        }
        return key.startsWith(FILE) && new File(folder, key.substring(FILE.length())).isFile();
    }

    /** The full-strength table for a key. May be slow for big files, so call it off the main thread. */
    public CubeLut load(String key) throws IOException {
        if (key.startsWith(BASE)) {
            return CubeLut.generate("D-Log basic", 65, Looks::dlogToRec709);
        }
        if (key.startsWith(LOOK)) {
            Looks.Look look = Looks.find(lookName(key));
            if (look == null) {
                throw new IOException("That look is no longer available.");
            }
            if (key.endsWith(DLOG2)) {
                CubeLut base = loadAsset(DJI_D2_NORMAL);
                return look.build("D-Log2", base::apply, base.size);
            }
            if (key.endsWith(DLOG)) {
                return look.build("D-Log", Looks::dlogToRec709, 65);
            }
            return look.build();
        }
        if (key.startsWith(DJI)) {
            try (InputStream in = context.getAssets().open("luts/dji/" + key.substring(DJI.length()))) {
                return CubeLut.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        }
        if (key.startsWith(FILE)) {
            File file = new File(folder, key.substring(FILE.length()));
            if (!file.isFile()) {
                throw new IOException("That LUT file is gone.");
            }
            try (InputStream in = new java.io.FileInputStream(file)) {
                return CubeLut.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        }
        throw new IOException("Nothing chosen.");
    }

    private static String lookName(String key) {
        String name = key.substring(LOOK.length());
        int at = name.indexOf('@');
        return at < 0 ? name : name.substring(0, at);
    }

    /** The conversion to normal colour that a log clip needs before it can be graded. */
    public CubeLut conversion(boolean dlog2) throws IOException {
        return dlog2 ? loadAsset(DJI_D2_NORMAL) : load(BASE);
    }

    /** DJI's file from the app, or the same file imported by the user (published builds do not carry it). */
    private CubeLut loadAsset(String name) throws IOException {
        try (InputStream in = openDji(name)) {
            return CubeLut.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private InputStream openDji(String name) throws IOException {
        try {
            return context.getAssets().open("luts/dji/" + name);
        } catch (java.io.FileNotFoundException notBundled) {
            File imported = new File(folder, name);
            if (imported.isFile()) {
                return new java.io.FileInputStream(imported);
            }
            throw new IOException("This build does not include DJI's D-Log2 LUT. Download \"" + name
                    + "\" from DJI and add it with Import .cube.");
        }
    }

    /**
     * The table for a key at a strength. A look on top of a log conversion fades back to the plain conversion,
     * not to the flat original, so the strength slider always gives a watchable picture.
     */
    public CubeLut loadAt(String key, int percent) throws IOException {
        float s = percent / 100f;
        CubeLut full = load(key);
        if (key.startsWith(LOOK) && key.endsWith(DLOG2)) {
            return CubeLut.blend(loadAsset(DJI_D2_NORMAL), full, s);
        }
        if (key.startsWith(LOOK) && key.endsWith(DLOG)) {
            return CubeLut.blend(load(BASE), full, s);
        }
        return full.mix(s);
    }

    /**
     * The table to show now: null when the preview is off or nothing valid is chosen. DJI's official LUTs
     * are made for D-Log2 but can be used on D-Log too; they are skipped unless {@code dlog2} says the camera is in a log colour mode.
     */
    public CubeLut current(boolean dlog2) throws IOException {
        String key = selected();
        if (!on() || key.isEmpty() || !exists(key) || (key.startsWith(DJI) && !dlog2)) {
            return null;
        }
        return load(key).mix(strength() / 100f);
    }

    /** Copies a picked .cube file into the app after checking that it can be read. Returns its stored name. */
    public String importFrom(Uri uri) throws IOException {
        String name = displayName(uri);
        if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".cube")) {
            throw new IOException(name + " is not a .cube file.");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("Could not open " + name + ".");
            }
            byte[] chunk = new byte[64 * 1024];
            for (int n; (n = in.read(chunk)) > 0; ) {
                bytes.write(chunk, 0, n);
                if (bytes.size() > MAX_BYTES) {
                    throw new IOException(name + " is too large for a LUT.");
                }
            }
        }
        byte[] data = bytes.toByteArray();
        try {
            CubeLut.parse(new InputStreamReader(new java.io.ByteArrayInputStream(data), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IOException(name + ": " + e.getMessage());
        }
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("Could not create the LUT folder.");
        }
        File target = new File(folder, name);
        try (OutputStream out = new FileOutputStream(target)) {
            out.write(data);
        }
        return target.getName();
    }

    public void delete(String name) {
        new File(folder, name).delete();
        if (selected().equals(FILE + name)) {
            select("");
        }
    }

    private String displayName(Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    name = cursor.getString(column);
                }
            }
        } catch (RuntimeException ignored) {
            // fall back to the path
        }
        if (name == null || name.isEmpty()) {
            name = uri.getLastPathSegment() == null ? "lut.cube" : uri.getLastPathSegment();
        }
        // Keep it a plain file name so it cannot point outside the LUT folder.
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        return name.equals(".") || name.equals("..") ? "lut.cube" : name;
    }

    /** For tests and the export path. */
    static String[] keysFor(List<String> names) {
        String[] keys = new String[names.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = FILE + names.get(i);
        }
        return Arrays.copyOf(keys, keys.length);
    }
}
