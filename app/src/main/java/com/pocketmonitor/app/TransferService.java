package com.pocketmonitor.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Holds a notification while {@link Transfers} has work, so Android does not stop it in the background. */
public final class TransferService extends Service {
    private static final String CHANNEL = "transfers";
    private static final int ID = 1;
    private static TransferService running;

    static void update(String line) {
        if (running != null && line != null) {
            running.getSystemService(NotificationManager.class).notify(ID, running.notification(line));
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        running = this;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Downloads and exports", NotificationManager.IMPORTANCE_LOW));
        Notification first = notification(Transfers.line() == null ? "Working…" : Transfers.line());
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(ID, first);
        }
        if (Transfers.line() == null) {
            stopSelf(); // finished before the service came up
        }
        return START_NOT_STICKY;
    }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Pocket Monitor")
                .setContentText(text)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    @Override public void onDestroy() {
        running = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
