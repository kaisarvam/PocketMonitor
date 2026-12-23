package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.PopupMenu;
import android.widget.TextView;

/**
 * A flat symbol beside a label. The symbol travels with the words, so the two stay centred together in a button
 * of any width, and it takes the colour the words have at that moment (chosen, idle or switched off).
 */
public final class Icons {
    private Icons() {
    }

    public static void set(TextView view, int icon) {
        set(view, icon, view.getText());
    }

    public static void set(TextView view, int icon, CharSequence words) {
        view.setText(label(view, icon, words));
        view.setContentDescription(words);
    }

    static CharSequence label(TextView view, int icon, CharSequence words) {
        if (icon == 0) {
            return words;
        }
        Context context = view.getContext();
        Drawable symbol = context.getDrawable(icon).mutate();
        int size = Math.round(view.getTextSize() * 1.25f);
        symbol.setBounds(0, 0, size, size);
        SpannableStringBuilder text = new SpannableStringBuilder("\uFFFC");
        text.setSpan(new ImageSpan(symbol, ImageSpan.ALIGN_CENTER) {
            @Override public void draw(Canvas canvas, CharSequence all, int start, int end, float x, int top, int y,
                    int bottom, Paint paint) {
                getDrawable().setTint(paint.getColor());
                super.draw(canvas, all, start, end, x, top, y, bottom, paint);
            }
        }, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (words.length() > 0) {
            text.append("  ").append(words);
        }
        return text;
    }

    /** Gives every entry of a popup menu its symbol. */
    static void menu(PopupMenu popup) {
        Menu menu = popup.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            item.setIcon(named(item.getTitle().toString()));
        }
        popup.setForceShowIcon(true);
    }

    /** The symbol for a setting or an action called this, or 0 where none would say more than the words. */
    static int named(String name) {
        String words = name.toLowerCase(java.util.Locale.ROOT);
        Object[][] known = {
            {R.drawable.ic_share, "share"}, {R.drawable.ic_download, "download", "paste"},
            {R.drawable.ic_save, "save", "copy"}, {R.drawable.ic_lut, "lut", "look"},
            {R.drawable.ic_color, "grade", "colour", "color"}, {R.drawable.ic_tune, "preset", "my own"},
            {R.drawable.ic_undo, "reset"}, {R.drawable.ic_iso, "iso"}, {R.drawable.ic_shutter, "shutter"},
            {R.drawable.ic_exposure, "exposure"}, {R.drawable.ic_wb, "white"}, {R.drawable.ic_focus, "focus"},
            {R.drawable.ic_gimbal, "gimbal", "follow", "selfie", "move"}, {R.drawable.ic_timelapse, "speed"},
            {R.drawable.ic_audio, "audio", "mic", "wind"}, {R.drawable.ic_format, "format", "ratio", "file type"},
            {R.drawable.ic_timer, "timer", "between"}, {R.drawable.ic_grid, "shots"},
            {R.drawable.ic_photo, "photo", "each shot"}, {R.drawable.ic_video, "mode"},
        };
        for (Object[] entry : known) {
            for (int i = 1; i < entry.length; i++) {
                if (words.contains((String) entry[i])) {
                    return (Integer) entry[0];
                }
            }
        }
        return 0;
    }
}
