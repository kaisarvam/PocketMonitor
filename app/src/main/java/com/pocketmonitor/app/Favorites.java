package com.pocketmonitor.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Which of the camera's files are marked as favorites. Kept on this device, by file name. */
final class Favorites {
    private final SharedPreferences store;

    Favorites(Context context) {
        store = context.getSharedPreferences("favorites", Context.MODE_PRIVATE);
    }

    boolean has(String name) {
        return store.contains(name);
    }

    void set(String name, boolean on) {
        SharedPreferences.Editor edit = store.edit();
        if (on) {
            edit.putBoolean(name, true);
        } else {
            edit.remove(name);
        }
        edit.apply();
    }
}
