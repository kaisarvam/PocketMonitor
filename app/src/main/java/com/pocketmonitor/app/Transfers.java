package com.pocketmonitor.app;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayDeque;

/**
 * Downloads and exports, one after another, for the whole app: they carry on while the operator browses, and
 * {@link TransferService} keeps the app alive while any are left. Public methods are for the main thread.
 */
final class Transfers {
    interface Job {
        String name();

        /** Runs on the transfer thread. Returns the message to show when done. */
        String run(Progress progress) throws Exception;
    }

    interface Progress {
        void report(String stage);

        boolean cancelled();

        /** Run on the main thread if the operator cancels during a step that cannot poll. */
        void onCancel(Runnable stop);
    }

    interface Watcher {
        /** A line to show, or null when nothing is running. */
        void transfers(String line);
    }

    private static final String TAG = "PocketTransfer";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<Job> queue = new ArrayDeque<>();
    private static Context app;
    private static Watcher watcher;
    private static Current current;
    private static String line;

    private static final class Current implements Progress {
        volatile boolean cancelled;
        volatile Runnable stop;
        String name;

        @Override public void report(String stage) {
            main.post(() -> {
                if (current == this && !cancelled) {
                    show(name + " · " + stage);
                }
            });
        }

        @Override public boolean cancelled() {
            return cancelled;
        }

        @Override public void onCancel(Runnable stop) {
            this.stop = stop;
        }
    }

    private Transfers() {}

    static void watch(Watcher next) {
        watcher = next;
        if (next != null) {
            next.transfers(line);
        }
    }

    static String line() {
        return line;
    }

    static void add(Context context, Job job) {
        app = context.getApplicationContext();
        queue.add(job);
        if (current == null) {
            app.startForegroundService(new Intent(app, TransferService.class));
            next();
        } else {
            show(line);
        }
    }

    /** Stops the running transfer and forgets the waiting ones. */
    static void cancel() {
        queue.clear();
        if (current != null) {
            current.cancelled = true;
            Runnable stop = current.stop;
            if (stop != null) {
                stop.run();
            }
            show("Cancelling…");
        }
    }

    private static void next() {
        Job job = queue.poll();
        if (job == null) {
            current = null;
            show(null);
            app.stopService(new Intent(app, TransferService.class));
            return;
        }
        Current running = new Current();
        running.name = job.name();
        current = running;
        show(running.name);
        new Thread(() -> {
            String result;
            try {
                result = job.run(running);
            } catch (Exception e) {
                Log.w(TAG, "transfer failed", e);
                result = running.cancelled ? "Cancelled. Nothing was saved."
                        : "Failed: " + running.name + ": " + e.getMessage();
            }
            String message = result;
            main.post(() -> {
                if (message != null) {
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show();
                }
                next();
            });
        }, "transfer").start();
    }

    private static void show(String text) {
        line = text == null || queue.isEmpty() || text.endsWith("waiting)") ? text
                : text + "  (" + queue.size() + " waiting)";
        if (watcher != null) {
            watcher.transfers(line);
        }
        TransferService.update(line);
    }
}
