package com.pocketmonitor.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** The kinds of still photo, side by side above the picture, so none of them hides in a menu. */
final class PhotoStyles {
    static final int STANDARD = 0;
    static final int SUPER_PHOTO = 1;
    static final int HDR = 2;
    static final int SUPER_RESOLUTION = 3;
    private static final String[] NAMES = {"Standard", "SuperPhoto", "HDR", "Super Res"};

    private static final int[] ICONS = {R.drawable.ic_photo, R.drawable.ic_glamour, R.drawable.ic_hdr,
        R.drawable.ic_grid};

    private final LinearLayout row;
    private final TextView[] items = new TextView[NAMES.length];

    PhotoStyles(Context context, FrameLayout parent, IntConsumer chosen) {
        float density = context.getResources().getDisplayMetrics().density;
        row = new LinearLayout(context);
        row.setBackgroundResource(R.drawable.bg_float);
        int pad = (int) (3 * density);
        row.setPadding(pad, pad, pad, pad);
        for (int i = 0; i < NAMES.length; i++) {
            int style = i;
            TextView item = new TextView(context);
            android.text.SpannableString text = new android.text.SpannableString(
                    i >= HDR ? NAMES[i] + " BETA" : NAMES[i]);
            if (i >= HDR) {
                text.setSpan(new android.text.style.RelativeSizeSpan(0.68f), NAMES[i].length(), text.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new android.text.style.ForegroundColorSpan(context.getColor(R.color.accent)),
                        NAMES[i].length(), text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            item.setTextSize(13);
            item.setText(Icons.label(item, ICONS[i], text));
            item.setTextColor(context.getColor(R.color.text));
            item.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            item.setGravity(Gravity.CENTER);
            item.setBackgroundResource(R.drawable.bg_segment);
            item.setPadding((int) (16 * density), 0, (int) (16 * density), 0);
            item.setOnClickListener(v -> chosen.accept(style));
            row.addView(item, new LinearLayout.LayoutParams(-2, (int) (34 * density)));
            items[i] = item;
        }
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        place.topMargin = (int) (60 * density);
        parent.addView(row, place);
        row.setVisibility(View.GONE);
    }

    /** @param superPhoto whether the camera offers its own SuperPhoto */
    void show(boolean visible, int current, boolean superPhoto) {
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        items[SUPER_PHOTO].setVisibility(superPhoto ? View.VISIBLE : View.GONE);
        for (int i = 0; i < items.length; i++) {
            items[i].setActivated(i == current);
        }
    }
}
