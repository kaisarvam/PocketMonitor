package com.pocketmonitor.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.pocketmonitor.app.video.GradeCodec;
import com.pocketmonitor.app.video.GradeStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The look and grade chosen for each file, and named presets that can be put on any file. */
final class ClipEdits {
    /** A look (null for none), its strength and the grade layers. */
    static final class Edit {
        final String key;
        final int strength;
        final String grade;

        Edit(String key, int strength, String grade) {
            this.key = key;
            this.strength = strength;
            this.grade = grade;
        }

        static Edit of(String key, int strength, GradeStack grade) {
            return new Edit(key, strength, GradeCodec.encode(grade));
        }

        private String text() {
            return strength + "\n" + (key == null ? "" : key) + "\n" + grade;
        }

        private static Edit parse(String text) {
            String[] part = text == null ? new String[0] : text.split("\n", -1);
            if (part.length != 3) {
                return null;
            }
            try {
                return new Edit(part[1].isEmpty() ? null : part[1], Integer.parseInt(part[0]), part[2]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final SharedPreferences files;
    private final SharedPreferences presets;

    ClipEdits(Context context) {
        files = context.getSharedPreferences("clip_edits", Context.MODE_PRIVATE);
        presets = context.getSharedPreferences("presets", Context.MODE_PRIVATE);
    }

    Edit load(String name) {
        return Edit.parse(files.getString(name, null));
    }

    /** An edit that changes nothing is not kept. */
    void save(String name, Edit edit, boolean neutral) {
        if (neutral && edit.key == null) {
            files.edit().remove(name).apply();
        } else {
            files.edit().putString(name, edit.text()).apply();
        }
    }

    boolean has(String name) {
        return files.contains(name);
    }

    List<String> presetNames() {
        List<String> names = new ArrayList<>(presets.getAll().keySet());
        Collections.sort(names);
        return names;
    }

    Edit preset(String name) {
        return Edit.parse(presets.getString(name, null));
    }

    void savePreset(String name, Edit edit) {
        presets.edit().putString(name, edit.text()).apply();
    }

    void deletePreset(String name) {
        presets.edit().remove(name).apply();
    }
}
