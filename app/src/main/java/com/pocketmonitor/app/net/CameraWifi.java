package com.pocketmonitor.app.net;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Joins the camera's access point for this app only. Android asks the user to approve it the first
 * time. The network has no internet, so sockets must be bound to it explicitly.
 */
public final class CameraWifi {
    public interface Listener {
        void onWifiJoined(Network network);

        void onWifiFailed(String reason);
    }

    private static final String TAG = "PocketWifi";
    // A 5.8 GHz camera access point can take about a minute to appear.
    private static final int TIMEOUT_MS = 90_000;

    private final ConnectivityManager connectivity;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ConnectivityManager.NetworkCallback callback;

    public CameraWifi(Context context, Listener listener) {
        connectivity = context.getSystemService(ConnectivityManager.class);
        this.listener = listener;
    }

    public void join(String ssid, String password) {
        join(ssid, password, TIMEOUT_MS);
    }

    /** {@code timeoutMs} is shorter when rejoining, so a camera that is off is noticed sooner. */
    public void join(String ssid, String password, int timeoutMs) {
        leave();
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                        .setSsid(ssid)
                        .setWpa2Passphrase(password)
                        .build())
                .build();
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                deliver(this, () -> listener.onWifiJoined(network));
            }

            @Override public void onUnavailable() {
                deliver(this, () -> listener.onWifiFailed("Could not join the camera's Wi-Fi."));
            }

            @Override public void onLost(Network network) {
                deliver(this, () -> listener.onWifiFailed("The camera's Wi-Fi dropped."));
            }
        };
        Log.i(TAG, "requesting camera network");
        connectivity.requestNetwork(request, callback, timeoutMs);
    }

    /** Releasing the request disconnects from the camera. */
    public void leave() {
        if (callback != null) {
            connectivity.unregisterNetworkCallback(callback);
            callback = null;
        }
    }

    private void deliver(ConnectivityManager.NetworkCallback from, Runnable action) {
        handler.post(() -> {
            if (from == callback) {
                action.run();
            }
        });
    }
}
