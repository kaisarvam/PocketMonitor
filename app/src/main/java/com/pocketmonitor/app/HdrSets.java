package com.pocketmonitor.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.List;

/**
 * Which photos were taken together to become one picture, by HDR or by super resolution. Kept by file name, which carries the time and
 * number, so a set is recognised both on the camera and among the downloaded files.
 */
final class HdrSets {
    private final SharedPreferences prefs;

    HdrSets(Context context) {
        prefs = context.getSharedPreferences("hdr_sets", Context.MODE_PRIVATE);
    }

    /** The first name is the normal exposure, shown as the set's picture. */
    void add(List<String> names) {
        SharedPreferences.Editor editor = prefs.edit();
        String all = String.join("|", names);
        for (String name : names) {
            editor.putString(name, all);
        }
        editor.apply();
    }

    /** Marks a set as taken for one super resolution picture, not for HDR. */
    void markSuper(List<String> names) {
        prefs.edit().putBoolean("#super_" + names.get(0), true).apply();
    }

    boolean isSuper(String name) {
        List<String> set = of(name);
        return set != null && prefs.getBoolean("#super_" + set.get(0), false);
    }

    /** Originals on the camera whose HDR picture is safely saved, waiting to be deleted. */
    java.util.Set<String> toRemove() {
        return new java.util.HashSet<>(prefs.getStringSet("#remove", java.util.Collections.emptySet()));
    }

    void markRemove(List<String> names) {
        java.util.Set<String> all = toRemove();
        all.addAll(names);
        prefs.edit().putStringSet("#remove", all).apply();
    }

    void removed(String name) {
        java.util.Set<String> all = toRemove();
        if (all.remove(name)) {
            prefs.edit().putStringSet("#remove", all).remove(name).apply();
        }
    }

    /** Every file of the set this one belongs to, or null. */
    List<String> of(String name) {
        String all = prefs.getString(name, null);
        return all == null ? null : Arrays.asList(all.split("\\|"));
    }
}
