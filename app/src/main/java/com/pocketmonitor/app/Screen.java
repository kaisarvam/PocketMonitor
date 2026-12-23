package com.pocketmonitor.app;

import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

/**
 * Uses the whole display: backgrounds and the picture reach into the camera cut-out and behind the system
 * bars, while everything that can be touched or read stays clear of the camera.
 */
public final class Screen {
    /** The tag of a page that places its own contents around the cut-out. */
    private static final String OWN = "ownCutout";

    private Screen() {
    }

    /** Hides the status and navigation bars; a swipe from the edge shows them for a moment. */
    static void immersive(Window window) {
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /**
     * @param root the window's content; a full-screen page in it is padded past the cut-out
     * @param open pages that use the cut-out themselves: only the controls in them are moved in
     * @param layers the views of those pages that run to the edge: the picture and what is drawn over it,
     *     and the gallery's thumbnails
     */
    static void keepClearOfCutout(ViewGroup root, ViewGroup[] open, View... layers) {
        java.util.List<View> wide = java.util.Arrays.asList(open);
        java.util.List<View> edge = java.util.Arrays.asList(layers);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            DisplayCutout cut = insets.getDisplayCutout();
            int left = cut == null ? 0 : cut.getSafeInsetLeft();
            int right = cut == null ? 0 : cut.getSafeInsetRight();
            for (int i = 0; i < root.getChildCount(); i++) {
                View page = root.getChildAt(i);
                if (!wide.contains(page) && !OWN.equals(page.getTag())
                        && page.getLayoutParams().width == ViewGroup.LayoutParams.MATCH_PARENT) {
                    pad(page, left, right);
                }
            }
            for (ViewGroup page : open) {
                for (int i = 0; i < page.getChildCount(); i++) {
                    View control = page.getChildAt(i);
                    if (!edge.contains(control)) {
                        move(control, left, right);
                    }
                }
            }
            return insets;
        });
        // A control added later, such as the photo editor's, is placed as it arrives.
        for (ViewGroup page : open) {
            page.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override public void onChildViewAdded(View parent, View child) {
                    root.requestApplyInsets();
                }

                @Override public void onChildViewRemoved(View parent, View child) {
                }
            });
        }
        root.requestApplyInsets();
    }

    /** A bar as wide as the screen keeps its background and draws its contents further in; others move. */
    private static void move(View control, int left, int right) {
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) control.getLayoutParams();
        if (place.width == ViewGroup.LayoutParams.MATCH_PARENT) {
            pad(control, left, right);
            return;
        }
        int side = Gravity.getAbsoluteGravity(place.gravity, control.getLayoutDirection())
                & Gravity.HORIZONTAL_GRAVITY_MASK;
        control.setTranslationX(side == Gravity.RIGHT ? -right : side == Gravity.CENTER_HORIZONTAL ? 0 : left);
    }

    /**
     * A page with a list down its left side starts at the very edge of the screen. Only the rows the camera
     * actually covers move their words past it, as the list scrolls.
     *
     * @param column the page's content, which keeps its own padding on the other sides
     */
    public static void runToEdge(View page, View column, android.widget.ScrollView list) {
        int side = column.getPaddingRight();
        android.graphics.Rect hole = new android.graphics.Rect();
        Runnable step = () -> {
            ViewGroup rows = (ViewGroup) list.getChildAt(0);
            for (int i = 0; i < rows.getChildCount(); i++) {
                stepPast(rows.getChildAt(i), hole);
            }
        };
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            DisplayCutout cut = insets.getDisplayCutout();
            hole.set(cut == null ? new android.graphics.Rect() : cut.getBoundingRectLeft());
            int left = cut == null ? 0 : cut.getSafeInsetLeft();
            int right = cut == null ? 0 : cut.getSafeInsetRight();
            float dp = view.getResources().getDisplayMetrics().density;
            column.setPadding(left > 0 ? Math.round(6 * dp) : side, column.getPaddingTop(), side + right,
                    column.getPaddingBottom());
            list.post(step);
            return insets;
        });
        list.setOnScrollChangeListener((view, x, y, oldX, oldY) -> step.run());
        list.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> view.post(step));
    }

    private static void stepPast(View row, android.graphics.Rect hole) {
        int[] at = new int[2];
        row.getLocationInWindow(at);
        boolean covered = !hole.isEmpty() && at[1] < hole.bottom && at[1] + row.getHeight() > hole.top;
        int[] own = (int[]) row.getTag(R.id.ownPadding);
        if (own == null) {
            own = new int[] {row.getPaddingLeft(), row.getPaddingRight()};
            row.setTag(R.id.ownPadding, own);
        }
        int left = own[0] + (covered ? Math.max(0, hole.right - at[0]) : 0);
        if (row.getPaddingLeft() != left) {
            row.setPadding(left, row.getPaddingTop(), own[1], row.getPaddingBottom());
        }
    }

    /** Adds to the padding the view was built with, however often the insets change. */
    private static void pad(View view, int left, int right) {
        int[] own = (int[]) view.getTag(R.id.ownPadding);
        if (own == null) {
            own = new int[] {view.getPaddingLeft(), view.getPaddingRight()};
            view.setTag(R.id.ownPadding, own);
        }
        view.setPadding(own[0] + left, view.getPaddingTop(), own[1] + right, view.getPaddingBottom());
    }
}
