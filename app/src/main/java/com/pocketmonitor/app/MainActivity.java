package com.pocketmonitor.app;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.pocketmonitor.app.ble.CameraBle;
import com.pocketmonitor.app.net.CameraDatalink;
import com.pocketmonitor.app.net.CameraWifi;
import com.pocketmonitor.app.protocol.BleAdvert;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.Commands;
import com.pocketmonitor.app.protocol.Datalink;
import com.pocketmonitor.app.protocol.Duml;
import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.PairingSession;
import com.pocketmonitor.app.protocol.Tracking;
import com.pocketmonitor.app.video.LiveDecoder;
import com.pocketmonitor.app.video.LutStore;
import com.pocketmonitor.app.video.LutSurfaceView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Connects to a camera (Bluetooth, then Wi-Fi), shows its live view and controls recording. */
public class MainActivity extends Activity
        implements CameraBle.Listener, PairingSession.Link, PairingSession.Listener,
        CameraWifi.Listener, CameraDatalink.Listener, SurfaceHolder.Callback,
        LiveDecoder.Listener {
    private static final long KEEPALIVE_MS = 1_000;
    private static final long RETRY_MS = 5_000;
    private static final int MAX_RETRIES = 3;
    private int retries;
    private Runnable retry;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<BluetoothDevice> devices = new ArrayList<>();
    private CameraBle ble;
    private CameraWifi wifi;
    private CameraDatalink datalink;
    private String ssid;
    private BluetoothDevice selected;
    private LiveDecoder decoder;
    private LutSurfaceView surface;
    private LutPanel lutPanel;
    private Button lutChip;
    private TextView info;
    private Button record;

    private CameraControls controls;
    private int shootingMode = -1;
    private ZoomControls zoom;
    private TrackingOverlay overlay;
    private Gallery gallery;
    private TrackingPanel trackPanel;
    private ModeStrip modes;
    private GimbalBar panBar;
    private GimbalBar tiltBar;
    private GimbalBar rollBar;
    private Network cameraNetwork;
    private FaceFinder faces;
    private boolean surfaceReady;
    private boolean recording;
    private int videoWidth;
    private int videoHeight;
    private PairingSession session;
    private ArrayAdapter<String> names;
    private TextView status;
    private Runnable timer;

    private final Runnable keepalive = new Runnable() {
        @Override public void run() {
            ble.send(Duml.encode(Commands.sessionKeepalive()));
            handler.postDelayed(this, KEEPALIVE_MS);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        names = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        ListView list = findViewById(R.id.cameras);
        list.setAdapter(names);
        list.setOnItemClickListener((parent, view, position, id) -> connect(position));
        findViewById(R.id.scan).setOnClickListener(v -> scan());
        findViewById(R.id.disconnect).setOnClickListener(v -> {
            disconnect();
            status.setText(R.string.idle);
        });
        ble = new CameraBle(this, this);
        wifi = new CameraWifi(this, this);
        info = findViewById(R.id.info);
        record = findViewById(R.id.record);
        record.setOnClickListener(v -> {
            if (datalink != null) {
                // The button follows the camera's state; in the photo modes it is the shutter.
                datalink.send(CameraSettings.isPhoto(shootingMode)
                        ? CameraSettings.takePhoto() : Datalink.record(!recording));
            }
        });
        paths = new PathFollower(command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        }, findViewById(R.id.pathPad), findViewById(R.id.pathBox), findViewById(R.id.pathPlay),
                findViewById(R.id.pathClear), findViewById(R.id.pathLoop),
                findViewById(R.id.pathLive), findViewById(R.id.pathLess), findViewById(R.id.pathTime), findViewById(R.id.pathMore));
        findViewById(R.id.drawPath).setOnClickListener(v -> {
            paths.toggle();
            v.setActivated(paths.isOpen());
        });
        findViewById(R.id.lookFront).setOnClickListener(v -> centerGimbal(false));
        findViewById(R.id.lookBack).setOnClickListener(v -> centerGimbal(true));
        findViewById(R.id.leave).setOnClickListener(v -> {
            disconnect();
            status.setText(R.string.idle);
        });
        controls = new CameraControls(this, new android.widget.LinearLayout(this), findViewById(R.id.strip),
                findViewById(R.id.more),
                () -> trackPanel.open(), command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        });
        zoom = new ZoomControls(this, findViewById(R.id.zoom), command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        });
        this.<Joystick>findViewById(R.id.joystick).setListener((x, y) -> {
            if (datalink != null) {
                if (paths != null) {
                    paths.interrupt();
                }
                datalink.send(CameraSettings.gimbalStick(x, y));
            }
        });
        Joystick zoomStick = findViewById(R.id.zoomStick);
        zoomStick.setVertical();
        zoomStick.setListener((x, y) -> zoom.stick(y));
        gallery = new Gallery(this, findViewById(R.id.gallery), new Gallery.Camera() {
            @Override public void send(DumlFrame command) {
                if (datalink != null) {
                    datalink.send(command);
                }
            }

            @Override public void browsing(boolean on) {
                if (datalink != null) {
                    datalink.setBrowsing(on);
                }
            }

            @Override public Network network() {
                return cameraNetwork;
            }
        });
        findViewById(R.id.openGallery).setOnClickListener(v -> {
            if (datalink != null && !recording) {
                CameraControls.dismissPanel();
                gallery.open();
            }
        });
        modes = new ModeStrip(this, findViewById(R.id.modes), mode -> {
            if (datalink != null && !recording) {
                datalink.send(CameraSettings.shootingMode(mode));
            }
        });
        zoom.onHelp(() -> controls.explain("Zoom", ""));
        panBar = findViewById(R.id.panBar);
        panBar.configure(-48, 225, 0, "Left", "Right");
        rollBar = findViewById(R.id.rollBar);
        rollBar.configure(-45, 45, 2, "Lean left", "Lean right");
        tiltBar = findViewById(R.id.tiltBar);
        tiltBar.configure(-44, 70, 1, "Down", "Up");
        overlay = findViewById(R.id.overlay);
        trackPanel = new TrackingPanel(this, findViewById(R.id.trackPanel), command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        }, new TrackingPanel.Host() {
            @Override public boolean tracking() {
                return overlay.isTracking();
            }

            @Override public void stopTracking() {
                overlay.stopTracking();
            }

            @Override public void suggestFaces(boolean on) {
                overlay.suggest(on);
            }

            @Override public boolean suggestingFaces() {
                return overlay.suggesting();
            }
        });
        overlay.setSender(command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        });
        surface = findViewById(R.id.video);
        faces = new FaceFinder(surface, overlay::faces);
        surface.getHolder().addCallback(this);
        CameraControls.panelWatcher = open -> {
            int shown = open ? View.INVISIBLE : View.VISIBLE;
            for (int id : new int[] {R.id.modes, R.id.record, R.id.joystick, R.id.floatRow}) {
                findViewById(id).setVisibility(shown);
            }
            // The gallery's own buttons are faded rather than hidden, because the gallery decides when they exist.
            for (int id : new int[] {R.id.galleryActions, R.id.galleryPager}) {
                findViewById(id).setAlpha(open ? 0f : 1f);
            }
        };
        lutChip = controls.addChip("LUT", R.drawable.ic_lut, v -> lutPanel.open());
        lutPanel = new LutPanel(this, surface, new LutStore(this),
                () -> lutChip.setActivated(lutPanel.active()));
        lutPanel.apply();
        surface.setListener(available -> {
            if (available) {
                startVideo();
            } else {
                stopVideo();
            }
        });
        findViewById(R.id.live).addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    if (r - l != or - ol || b - t != ob - ot) {
                        v.post(this::fitVideo);
                    }
                });
        // Reconnect to the camera used last time without any taps.
        if (lastCamera() != null && hasPermissions()) {
            scan();
        }
    }

    @Override public void onBackPressed() {
        if (trackPanel != null && trackPanel.isOpen()) {
            trackPanel.hide();
        } else if (paths != null && paths.isOpen()) {
            // The path pad stays up until Draw path is tapped again; Back never hides it by accident.
            android.widget.Toast.makeText(this, "Tap Draw path to close the pad", android.widget.Toast.LENGTH_SHORT).show();
        } else if (gallery != null && gallery.isOpen()) {
            gallery.close();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == LutPanel.PICK && resultCode == RESULT_OK) {
            lutPanel.imported(data);
        }
    }

    @Override protected void onPause() {
        surface.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        surface.onResume();
    }

    @Override protected void onStop() {
        super.onStop();
        if (paths != null) {
            paths.halt();
        }
        ble.stopScan();
    }

    @Override protected void onDestroy() {
        CameraControls.panelWatcher = null;
        faces.stop();
        disconnect();
        super.onDestroy();
    }

    private String[] permissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[] {Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT}
                : new String[] {Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean hasPermissions() {
        for (String permission : permissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private String lastCamera() {
        return getPreferences(MODE_PRIVATE).getString("last_camera", null);
    }

    private void scan() {
        if (!hasPermissions()) {
            requestPermissions(permissions(), 0);
            return;
        }
        disconnect();
        devices.clear();
        names.clear();
        status.setText(ble.startScan() ? R.string.scanning : R.string.bluetooth_off);
    }

    @Override public void onRequestPermissionsResult(int code, String[] asked, int[] results) {
        for (int result : results) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                status.setText(R.string.need_permission);
                return;
            }
        }
        if (results.length > 0) {
            scan();
        }
    }

    /** Random per install, so the camera asks for approval once and then remembers this device. */
    private String identifier() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        String id = prefs.getString("pairing_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "");
            prefs.edit().putString("pairing_id", id).apply();
        }
        return id;
    }

    private void connect(int position) {
        if (devices.get(position).equals(selected)) {
            return; // already connecting; a second tap must not restart it
        }
        disconnect();
        selected = devices.get(position);
        status.setText("Connecting to " + names.getItem(position) + "…");
        session = new PairingSession(identifier(), this, this);
        ble.connect(devices.get(position));
    }

    private void disconnect() {
        if (paths != null) {
            paths.halt();
        }
        handler.removeCallbacks(keepalive);
        if (retry != null) {
            handler.removeCallbacks(retry);
        }
        if (session != null) {
            session.stop();
            session = null;
        }
        ble.stopScan();
        ble.release();
        closeDatalink();
        wifi.leave();
        recording = false;
        info.setText("");
        showLive(false);
        controls.update(new CameraStatus());
        overlay.reset();
        gallery.reset();
        ssid = null;
        selected = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void closeDatalink() {
        stopVideo();
        if (datalink != null) {
            datalink.stop();
            datalink = null;
        }
    }

    @Override public void onCameraFound(BluetoothDevice device, String name, int modelId) {
        if (devices.contains(device)) {
            return;
        }
        devices.add(device);
        names.add(modelId == BleAdvert.UNKNOWN
                ? name : String.format(Locale.ROOT, "%s (model 0x%02X)", name, modelId));
        if (selected == null && device.getAddress().equals(lastCamera())) {
            connect(devices.size() - 1);
        }
    }

    @Override public void onReady() {
        if (session != null) {
            session.start();
            handler.postDelayed(keepalive, KEEPALIVE_MS);
        }
    }

    @Override public void onFrame(DumlFrame frame) {
        if (session != null) {
            session.onFrame(frame);
        }
    }

    @Override public void onClosed(String reason) {
        if (ssid != null) {
            // Pairing is done; the Wi-Fi connection does not depend on Bluetooth staying up.
            handler.removeCallbacks(keepalive);
            ble.release();
            return;
        }
        disconnect();
        status.setText(reason);
    }

    @Override public void send(byte[] frame) {
        ble.send(frame);
    }

    @Override public void startTimer(long millis, Runnable onExpiry) {
        cancelTimer();
        timer = onExpiry;
        handler.postDelayed(onExpiry, millis);
    }

    @Override public void cancelTimer() {
        if (timer != null) {
            handler.removeCallbacks(timer);
            timer = null;
        }
    }

    @Override public void onStep(PairingSession.Step step) {
        switch (step) {
            case PAIRING:
                status.setText("Pairing…");
                break;
            case AWAITING_APPROVAL:
                status.setText("Tap Approve on the camera screen.");
                break;
            case WAKING_WIFI:
                status.setText("Waking the camera's Wi-Fi…");
                break;
            default:
                status.setText("Reading Wi-Fi details…");
        }
    }

    @Override public void onCredentials(String ssid, String password) {
        this.ssid = ssid;
        getPreferences(MODE_PRIVATE).edit().putString("last_camera", selected.getAddress()).apply();
        status.setText("Paired. Joining " + ssid + "…\nAllow the connection if Android asks.");
        wifi.join(ssid, password);
    }

    @Override public void onWifiJoined(Network network) {
        closeDatalink();
        cameraNetwork = network;
        status.setText("Joined " + ssid + ". Connecting to the camera…");
        datalink = new CameraDatalink(network, identifier(), this);
        datalink.start();
    }

    @Override public void onWifiFailed(String reason) {
        onFailure(reason);
    }

    @Override public void onTracking(Tracking.Report report) {
        overlay.report(report);
    }

    @Override public void onMedia(DumlFrame frame) {
        gallery.onFrame(frame);
    }

    @Override public void onRefused(int command, int result) {
        controls.refused(command);
    }

    @Override public void onLinkUp() {
        retries = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showLive(true);
        startVideo();
    }

    private float lastYaw = Float.NaN;

    private boolean centering;
    private PathFollower paths;

    private void send(int action) {
        if (datalink != null) {
            for (DumlFrame frame : CameraSettings.gimbalAction(action)) {
                datalink.send(frame);
            }
        }
    }

    /** Resets the gimbal to its centre pose, facing away from you (front) or back at you (selfie). */
    private void centerGimbal(boolean back) {
        if (datalink == null || centering) {
            return;
        }
        centering = true;
        Button front = findViewById(R.id.lookFront);
        Button rear = findViewById(R.id.lookBack);
        Button pressed = back ? rear : front;
        front.setEnabled(false);
        rear.setEnabled(false);
        front.setAlpha(0.5f);
        rear.setAlpha(0.5f);
        pressed.setText("Centering…");
        Handler later = new Handler(Looper.getMainLooper());
        send(0);
        later.postDelayed(() -> {
            boolean flip = !Float.isNaN(lastYaw) && (Math.abs(lastYaw) > 90) != back;
            if (flip) {
                send(1);
            }
            later.postDelayed(() -> {
                if (flip) {
                    send(0);
                }
                later.postDelayed(() -> {
                    centering = false;
                    front.setEnabled(true);
                    rear.setEnabled(true);
                    front.setAlpha(1f);
                    rear.setAlpha(1f);
                    front.setText("Center front");
                    rear.setText("Center back");
                }, 1500);
            }, flip ? 2300 : 200);
        }, 1500);
    }

    @Override public void onStatus(CameraStatus camera) {
        if (lutPanel != null) {
            lutPanel.colorMode(camera.colorMode);
        }
        if (gallery != null) {
            gallery.setColorMode(camera.colorMode);
        }
        lastYaw = camera.yawRaw;
        recording = camera.recording;
        controls.update(camera);
        zoom.update(camera.zoomLens);
        if (!Float.isNaN(camera.pan)) {
            rollBar.setValue(camera.roll);
            panBar.setValue(camera.pan);
            if (paths != null) {
                paths.onGimbal(camera.pan, camera.tilt);
            }
            tiltBar.setValue(camera.tilt);
        }
        trackPanel.update(camera);
        modes.show(camera.shootingMode, camera.shootingMode >= 0 && !camera.recording);
        shootingMode = camera.shootingMode;
        record.setSelected(CameraSettings.isPhoto(shootingMode));
        record.setActivated(recording);
        record.setContentDescription(CameraSettings.isPhoto(shootingMode) ? "Take photo"
                : recording ? "Stop recording" : "Record");
        StringBuilder line = new StringBuilder();
        if (camera.recording && !CameraSettings.isPhoto(camera.shootingMode)) {
            line.append(String.format(Locale.ROOT, "● REC %02d:%02d   ",
                    camera.elapsedSeconds / 60, camera.elapsedSeconds % 60));
        }
        if (camera.colorMode == 0x3C) {
            line.append("HDR   ");
        }
        if (camera.battery >= 0) {
            line.append("🔋 ").append(camera.battery).append("%   ");
        }
        if (camera.storageFreeMb >= 0) {
            line.append(String.format(Locale.ROOT, "SD %.0f GB free", camera.storageFreeMb / 1024f));
        }
        android.text.SpannableString text = new android.text.SpannableString(line);
        if (camera.recording && !CameraSettings.isPhoto(camera.shootingMode)) {
            int end = line.indexOf("   ");
            text.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF5252), 0, end,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        info.setText(text);
    }

    @Override public void onVideoSize(int width, int height) {
        videoWidth = width;
        videoHeight = height;
        fitVideo();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        startVideo();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        stopVideo();
    }

    private void showLive(boolean show) {
        findViewById(R.id.setup).setVisibility(show ? View.GONE : View.VISIBLE);
        findViewById(R.id.live).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void startVideo() {
        android.view.Surface target = surface.videoSurface();
        if (!surfaceReady || target == null || datalink == null || decoder != null) {
            return;
        }
        LiveDecoder next = new LiveDecoder(target, this);
        decoder = next;
        datalink.setVideo(new CameraDatalink.Video() {
            @Override public void onPicture(byte[] accessUnit) {
                next.offer(accessUnit);
            }

            @Override public void onPictureLost() {
                next.lost();
            }

            @Override public boolean needsKeyframe() {
                return next.needsKeyframe();
            }
        });
    }

    private void stopVideo() {
        if (datalink != null) {
            datalink.setVideo(null);
        }
        if (decoder != null) {
            decoder.stop();
            decoder = null;
        }
    }

    /** Letterboxes the surface to the video's shape. */
    private void fitVideo() {
        View parent = findViewById(R.id.live);
        if (videoWidth <= 0 || parent.getWidth() == 0) {
            return;
        }
        float scale = Math.min((float) parent.getWidth() / videoWidth,
                (float) parent.getHeight() / videoHeight);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) surface.getLayoutParams();
        params.width = Math.round(videoWidth * scale);
        params.height = Math.round(videoHeight * scale);
        surface.setLayoutParams(params);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                params.width, params.height, params.gravity));
    }

    @Override public void onLinkFailed(String reason) {
        onFailure(reason);
    }

    @Override public void onFailure(String reason) {
        BluetoothDevice failed = selected;
        disconnect();
        status.setText(reason);
        // Right after a restart the camera can refuse its Wi-Fi details; a later try works.
        if (failed != null && retries < MAX_RETRIES) {
            retries++;
            status.setText(reason + "\nTrying again in a few seconds…");
            handler.postDelayed(retry = () -> connectTo(failed), RETRY_MS);
        }
    }

    private void connectTo(BluetoothDevice device) {
        status.setText("Reconnecting…");
        selected = device;
        session = new PairingSession(identifier(), this, this);
        ble.connect(device);
    }
}
