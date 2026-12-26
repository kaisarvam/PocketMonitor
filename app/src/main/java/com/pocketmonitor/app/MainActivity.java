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
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.pocketmonitor.app.ble.CameraBle;
import com.pocketmonitor.app.net.CameraDatalink;
import com.pocketmonitor.app.net.CameraWifi;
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
    private static final int REJOIN_TIMEOUT_MS = 20_000;
    private static final long ATTEMPT_LIMIT_MS = 60_000;
    private static final long NEXT_ATTEMPT_MS = 3_000;
    private int retries;
    private String password;
    /** The live view has been up and the operator has not asked to leave it. */
    private boolean linked;
    private boolean reconnecting;
    private int attempt;
    /** Waiting for the camera's Wi-Fi details over Bluetooth. */
    private boolean pairing;
    private MonitorOverlay monitor;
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
    private com.pocketmonitor.app.moves.MoveGuide moves;
    private OfflineGuides guides;
    private final SoftStick softStick = new SoftStick();
    private boolean steering;
    private long steered;
    private final Runnable steer = this::steerGimbal;
    private Button lutChip;
    private TextView info;
    private Button record;

    private CameraControls controls;
    private int shootingMode = -1;
    private ZoomControls zoom;
    private TrackingOverlay overlay;
    private Gallery gallery;
    private TrackingPanel trackPanel;
    private ModeBar modes;
    private PhotoStyles photoStyles;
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

    /** The height in dp a phone is given, so that the controls have room around the picture. */
    private static final int PHONE_HEIGHT_DP = 540;

    /** A phone held sideways is only about 400 dp high: everything is drawn a little smaller there. */
    @Override protected void attachBaseContext(android.content.Context base) {
        android.content.res.Configuration now = base.getResources().getConfiguration();
        if (now.smallestScreenWidthDp < PHONE_HEIGHT_DP) {
            float scale = now.smallestScreenWidthDp / (float) PHONE_HEIGHT_DP;
            android.content.res.Configuration smaller = new android.content.res.Configuration(now);
            smaller.densityDpi = Math.round(now.densityDpi * scale);
            smaller.screenWidthDp = Math.round(now.screenWidthDp / scale);
            smaller.screenHeightDp = Math.round(now.screenHeightDp / scale);
            smaller.smallestScreenWidthDp = PHONE_HEIGHT_DP;
            base = base.createConfigurationContext(smaller);
        }
        super.attachBaseContext(base);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        names = new ArrayAdapter<>(this, R.layout.camera_row);
        ListView list = findViewById(R.id.cameras);
        list.setAdapter(names);
        list.setOnItemClickListener((parent, view, position, id) -> connect(position));
        findViewById(R.id.scan).setOnClickListener(v -> scan());
        findViewById(R.id.disconnect).setOnClickListener(v -> {
            disconnect();
            status.setText(R.string.idle);
        });
        findViewById(R.id.forget).setOnClickListener(v -> {
            getPreferences(MODE_PRIVATE).edit().remove("last_camera").remove("last_name").apply();
            disconnect();
            status.setText(R.string.idle);
            showSaved();
        });
        findViewById(R.id.retryNow).setOnClickListener(v -> {
            handler.removeCallbacks(reconnect);
            handler.post(reconnect);
        });
        findViewById(R.id.giveUp).setOnClickListener(v -> {
            disconnect();
            status.setText(R.string.idle);
        });
        monitor = findViewById(R.id.monitor);
        findViewById(R.id.cleanOn).setOnClickListener(v -> clean(true));
        findViewById(R.id.cleanOff).setOnClickListener(v -> clean(false));
        ble = new CameraBle(this, this);
        wifi = new CameraWifi(this, this);
        info = findViewById(R.id.info);
        record = findViewById(R.id.record);
        record.setOnClickListener(v -> {
            if (datalink != null) {
                // The button follows the camera's state; in the photo modes it is the shutter.
                if (CameraSettings.isPhoto(shootingMode)) {
                    shoot();
                } else {
                    datalink.send(Datalink.record(!recording));
                }
            }
        });
        paths = new PathFollower(command -> {
            if (datalink != null) {
                datalink.send(command);
            }
        }, findViewById(R.id.pathPad), findViewById(R.id.pathBox), findViewById(R.id.pathPlay),
                findViewById(R.id.pathClear), findViewById(R.id.pathLoop),
                findViewById(R.id.pathLive), findViewById(R.id.pathLess), findViewById(R.id.pathTime), findViewById(R.id.pathMore));
        findViewById(R.id.specialMoves).setOnClickListener(v -> {
            CameraControls.dismissPanel();
            moves.open();
        });
        findViewById(R.id.drawPath).setOnClickListener(v -> {
            moves.closeReminder();
            paths.toggle();
            v.setActivated(paths.isOpen());
            // The pad sits where the tool rail is, so the rail steps aside while drawing.
            findViewById(R.id.rail).setVisibility(paths.isOpen() ? View.GONE : View.VISIBLE);
        });
        int[][] symbols = {{R.id.savedFiles, R.drawable.ic_folder}, {R.id.offlineMoves, R.drawable.ic_moves},
            {R.id.offlineGuides, R.drawable.ic_pro}, {R.id.disconnect, R.drawable.ic_exit},
            {R.id.forget, R.drawable.ic_delete}, {R.id.drawPath, R.drawable.ic_path},
            {R.id.specialMoves, R.drawable.ic_moves}, {R.id.lookFront, R.drawable.ic_center},
            {R.id.lookBack, R.drawable.ic_turn}, {R.id.pathClear, R.drawable.ic_delete},
            {R.id.galleryDelete, R.drawable.ic_delete}, {R.id.galleryExport, R.drawable.ic_share},
            {R.id.galleryClear, R.drawable.ic_delete}, {R.id.gallerySelect, R.drawable.ic_select},
            {R.id.selectionFavorite, R.drawable.ic_star}, {R.id.selectionDelete, R.drawable.ic_delete}};
        for (int[] symbol : symbols) {
            Icons.set((TextView) findViewById(symbol[0]), symbol[1]);
        }
        View gallerySheet = findViewById(R.id.gallery);
        android.view.ViewGroup window = (android.view.ViewGroup) gallerySheet.getParent();
        moves = new com.pocketmonitor.app.moves.MoveGuide(this, window, gallerySheet,
                (FrameLayout) findViewById(R.id.live));
        moves.gimbalSettings(() -> new int[] {CameraControls.stickSpeed(this), CameraControls.chosenFollow(),
            CameraControls.chosenSpeed()});
        guides = new OfflineGuides(this, window, gallerySheet);
        findViewById(R.id.offlineMoves).setOnClickListener(v -> moves.open());
        findViewById(R.id.offlineGuides).setOnClickListener(v -> guides.open());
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
        zoom.onTouched(() -> {
            if (superRes != null) {
                superRes.takeOver();
            }
        });
        this.<Joystick>findViewById(R.id.joystick).setListener((x, y) -> {
            if (x != 0 || y != 0) {
                superRes.takeOver(); // a hand on the stick ends the automatic shots
                paths.interrupt();
            }
            softStick.speed(CameraControls.stickSpeed(this));
            softStick.push(x, y);
            if (!steering) {
                steering = true;
                steered = android.os.SystemClock.uptimeMillis();
                steer.run();
            }
        });
        Joystick zoomStick = findViewById(R.id.zoomStick);
        zoomStick.setVertical();
        zoomStick.setListener((x, y) -> {
            if (y != 0) {
                superRes.takeOver();
            }
            zoom.stick(y);
        });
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
                return datalink != null ? cameraNetwork : null;
            }
        });
        hdr = new HdrCapture(this, new HdrCapture.Host() {
            @Override public void send(com.pocketmonitor.app.protocol.DumlFrame frame) {
                if (datalink != null) {
                    datalink.send(frame);
                }
            }

            @Override public CameraStatus status() {
                return reported;
            }

            @Override public android.net.Network network() {
                return datalink != null ? cameraNetwork : null;
            }

            @Override public void browsing(boolean on) {
                if (datalink != null) {
                    datalink.setBrowsing(on);
                }
            }

            @Override public void show(String text, boolean cancellable) {
                showHdr(text, cancellable);
            }

            @Override public void look(java.util.function.Consumer<int[]> pixels) {
                readLiveView(pixels);
            }
        });
        superRes = new SuperCapture(this, new SuperCapture.Host() {
            @Override public void send(DumlFrame frame) {
                if (datalink != null) {
                    datalink.send(frame);
                }
            }

            @Override public CameraStatus status() {
                return reported;
            }

            @Override public Network network() {
                return datalink != null ? cameraNetwork : null;
            }

            @Override public void browsing(boolean on) {
                if (datalink != null) {
                    datalink.setBrowsing(on);
                }
            }

            @Override public void show(String text, boolean cancellable) {
                showHdr(text, cancellable);
            }

            @Override public void zoom(double factor) {
                zoom.set(factor);
            }

            @Override public void meter(java.util.function.Consumer<int[]> bins) {
                if (bins != null) {
                    surface.setHistogram(bins);
                    return;
                }
                applyAids(); // back to the operator's own histogram, if it is on
            }
        });
        superFrame = new SuperFrame(this);
        controls.onChanged(this::showSuperFrame);
        superFrame.onStart(this::shoot);
        superFrame.onExit(() -> {
            SuperCapture.setOn(this, false);
            if (reported != null) {
                controls.update(reported);
            }
            showSuperFrame();
        });
        // Just above the picture's other overlays and below every control.
        android.widget.FrameLayout liveView = findViewById(R.id.live);
        liveView.addView(superFrame, liveView.indexOfChild(findViewById(R.id.monitor)) + 1,
                new FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER));
        // Its buttons sit under the top row, where the progress of the shots shows afterwards.
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(-2, -2,
                android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        under.topMargin = (int) ((getResources().getConfiguration().smallestScreenWidthDp < 600 ? 52 : 110) * getResources().getDisplayMetrics().density);
        liveView.addView(superFrame.bar, under);
        photoStyles = new PhotoStyles(this, liveView, style -> controls.choosePhotoStyle(style));
        // The files kept on this device need no camera.
        findViewById(R.id.savedFiles).setOnClickListener(v -> gallery.openSaved());
        findViewById(R.id.openGallery).setOnClickListener(v -> {
            if (datalink != null && !recording && !hdr.busy() && !superRes.busy()) {
                CameraControls.dismissPanel();
                gallery.open();
            }
        });
        modes = new ModeBar(this, findViewById(R.id.modes), mode -> {
            if (datalink != null && !recording && !superRes.busy()) {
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
            for (int id : new int[] {R.id.modes, R.id.zoomBox, R.id.record, R.id.joystick, R.id.floatRow}) {
                // Clean view has put the mode row away; closing a panel must not bring it back.
                findViewById(id).setVisibility(!open && clean && id == R.id.modes ? View.GONE : shown);
            }
            // The gallery's own buttons are faded rather than hidden, because the gallery decides when they exist.
            for (int id : new int[] {R.id.galleryActions, R.id.galleryPager}) {
                findViewById(id).setAlpha(open ? 0f : 1f);
            }
        };
        lutChip = controls.addChip("LUT", R.drawable.ic_lut, v -> lutPanel.open());
        lutPanel = new LutPanel(this, surface, new LutStore(this),
                () -> {
                    lutChip.setActivated(lutPanel.active());
                    showInfo();
                });
        lutPanel.apply();
        Button aids = controls.addChip("Monitor", R.drawable.ic_monitor, v -> AssistPanel.show(this, this::applyAids));
        aids.setActivated(AssistPanel.anyAid(this));
        monitorChip = aids;
        applyAids();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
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
        if (getResources().getConfiguration().smallestScreenWidthDp < 600) {
            stackFloatButtons();
        }
        Screen.immersive(getWindow());
        Screen.keepClearOfCutout(findViewById(R.id.window),
                new android.view.ViewGroup[] {findViewById(R.id.live), findViewById(R.id.gallery)},
                findViewById(R.id.video), findViewById(R.id.overlay), findViewById(R.id.monitor), superFrame,
                findViewById(R.id.bottomShade), findViewById(R.id.galleryGrid), findViewById(R.id.galleryPicture),
                findViewById(R.id.galleryVideo), findViewById(R.id.galleryCompareOverlay));
        // Reconnect to the camera used last time without any taps.
        showSaved();
        if (lastCamera() != null && hasPermissions()
                && AssistPanel.settings(this).getBoolean(AssistPanel.AUTO_CONNECT, true)) {
            scan();
        }
    }

    private Button monitorChip;

    private void applyAids() {
        android.content.SharedPreferences s = AssistPanel.settings(this);
        float zebra = !s.getBoolean(AssistPanel.ZEBRA, false) ? 0f
                : s.getBoolean(AssistPanel.ZEBRA_HIGH, false) ? 0.95f : 0.70f;
        surface.setAssists(zebra, s.getBoolean(AssistPanel.PEAKING, false),
                s.getBoolean(AssistPanel.FALSE_COLOUR, false));
        monitor.show(s.getBoolean(AssistPanel.GRID, false), s.getBoolean(AssistPanel.LEVEL, false));
        if (s.getBoolean(AssistPanel.HISTOGRAM, false)) {
            surface.setHistogram(monitor::setHistogram);
        } else {
            surface.setHistogram(null);
            monitor.setHistogram(null);
        }
        monitorChip.setActivated(AssistPanel.anyAid(this));
        keepAwake();
    }

    private void keepAwake() {
        if (linked && AssistPanel.settings(this).getBoolean(AssistPanel.KEEP_AWAKE, true)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private boolean clean;

    /**
     * Clears the picture of menus and readouts. What moves the camera stays: the shutter, both sticks, the
     * zoom row and the two centring buttons.
     */
    private void clean(boolean on) {
        clean = on;
        if (on) {
            paths.close();
            findViewById(R.id.drawPath).setActivated(false);
            CameraControls.dismissPanel();
        }
        for (int id : new int[] {R.id.topBar, R.id.gauges, R.id.modes, R.id.rail}) {
            findViewById(id).setVisibility(on ? View.GONE : View.VISIBLE);
        }
        // Invisible, not gone: the column holds the row's height, so Center front and back stay put.
        findViewById(R.id.pathColumn).setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        findViewById(R.id.cleanBar).setVisibility(on ? View.VISIBLE : View.GONE);
        showPhotoStyles();
    }

    @android.annotation.SuppressLint("GestureBackNavigation") // Android 13+ uses the callback in onCreate
    @Override public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (moves != null && moves.isOpen()) {
            moves.back();
        } else if (guides != null && guides.isOpen()) {
            guides.close();
        } else if (trackPanel != null && trackPanel.isOpen()) {
            trackPanel.hide();
        } else if (paths != null && paths.isOpen()) {
            // The path pad stays up until Draw path is tapped again; Back never hides it by accident.
            android.widget.Toast.makeText(this, "Tap Draw path to close the pad", android.widget.Toast.LENGTH_SHORT).show();
        } else if (gallery != null && gallery.isOpen()) {
            gallery.back();
        } else if (clean) {
            clean(false);
        } else {
            moveTaskToBack(true); // leave the camera connected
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

    /** A phone has no width to spare: the gimbal buttons stand in one column down the right edge. */
    private void stackFloatButtons() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout row = findViewById(R.id.floatRow);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(android.view.Gravity.END);
        View column = findViewById(R.id.pathColumn);
        LinearLayout.LayoutParams whole = (LinearLayout.LayoutParams) column.getLayoutParams();
        whole.setMargins(0, 0, 0, 0);
        column.setLayoutParams(whole);
        for (int id : new int[] {R.id.drawPath, R.id.specialMoves, R.id.lookFront, R.id.lookBack}) {
            View button = findViewById(id);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
                    Math.round(132 * dp), Math.round(34 * dp));
            place.topMargin = id == R.id.drawPath ? 0 : Math.round(6 * dp);
            button.setLayoutParams(place);
            // Less room at the sides, so the longest name keeps to one line in this width.
            button.setPadding(Math.round(6 * dp), 0, Math.round(6 * dp), 0);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            Screen.immersive(getWindow()); // a dialog or the keyboard brings the bars back
        }
    }

    @Override protected void onResume() {
        super.onResume();
        surface.onResume();
    }

    @Override protected void onStop() {
        super.onStop();
        if (moves != null) {
            moves.hush();
        }
        if (paths != null) {
            paths.halt();
        }
        if (moves != null) {
        }
        if (hdr != null) {
            hdr.cancel();
        }
        if (superRes != null) {
            superRes.cancel();
        }
        ble.stopScan();
    }

    @Override protected void onDestroy() {
        if (moves != null) {
            moves.release();
        }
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
        showSaved();
    }

    @Override public void onRequestPermissionsResult(int code, String[] asked, int[] results) {
        if (code != 0) {
            return; // the notification permission is optional
        }
        for (int result : results) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                status.setText(R.string.need_permission);
                return;
            }
        }
        if (code == 0 && results.length > 0) {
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
        pairing = true;
        findViewById(R.id.disconnect).setVisibility(View.VISIBLE);
        getPreferences(MODE_PRIVATE).edit().putString("pending_name", names.getItem(position)).apply();
        status.setText("Connecting to " + names.getItem(position) + "…");
        session = new PairingSession(identifier(), this, this);
        ble.connect(devices.get(position));
    }

    private void disconnect() {
        if (paths != null) {
            paths.halt();
        }
        handler.removeCallbacks(keepalive);
        handler.removeCallbacks(reconnect);
        linked = false;
        reconnecting = false;
        if (moves != null) {
            moves.close();
            moves.closeReminder();
        }
        pairing = false;
        findViewById(R.id.banner).setVisibility(View.GONE);
        findViewById(R.id.disconnect).setVisibility(View.GONE);
        findViewById(R.id.steps).setVisibility(View.GONE);
        clean(false);
        if (retry != null) {
            handler.removeCallbacks(retry);
        }
        if (session != null) {
            session.stop();
            session = null;
        }
        ble.stopScan();
        ble.release();
        if (hdr != null) {
            hdr.reset();
        }
        if (superRes != null) {
            superRes.reset();
        }
        closeDatalink();
        wifi.leave();
        recording = false;
        reported = null;
        wasStill = false;
        info.setText("");
        showLive(false);
        controls.update(new CameraStatus());
        overlay.reset();
        gallery.reset();
        ssid = null;
        password = null;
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
        names.add(name);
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
        if (!pairing) {
            // Pairing is done; the Wi-Fi connection does not depend on Bluetooth staying up.
            handler.removeCallbacks(keepalive);
            ble.release();
            return;
        }
        onFailure(reason);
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
                progress(1, "Pairing…");
                break;
            case AWAITING_APPROVAL:
                progress(1, "Tap Approve on the camera screen.");
                break;
            case WAKING_WIFI:
                progress(2, "Waking the camera's Wi-Fi…");
                break;
            default:
                progress(2, "Reading Wi-Fi details…");
        }
    }

    private static final String[] STEPS = {"Find the camera over Bluetooth", "Pair", "Get the camera's Wi-Fi",
        "Join the Wi-Fi", "Start the live view"};

    private void progress(int at, String text) {
        if (reconnecting) {
            banner(text);
            return;
        }
        status.setText(text);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < STEPS.length; i++) {
            list.append(i < at ? "✓  " : i == at ? "▶  " : "○  ").append(STEPS[i]).append('\n');
        }
        TextView steps = findViewById(R.id.steps);
        steps.setText(list.toString().trim());
        steps.setVisibility(View.VISIBLE);
    }

    private void banner(String text) {
        TextView view = findViewById(R.id.bannerText);
        view.setText("Connection lost. Reconnecting (try " + attempt + ")…\n" + text);
        findViewById(R.id.banner).setVisibility(View.VISIBLE);
    }

    @Override public void onCredentials(String ssid, String password) {
        this.ssid = ssid;
        this.password = password;
        pairing = false;
        android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        prefs.edit().putString("last_camera", selected.getAddress())
                .putString("last_name", prefs.getString("pending_name", ssid)).apply();
        progress(3, "Joining " + ssid + "… Allow the connection if Android asks.");
        wifi.join(ssid, password);
    }

    /** The camera's details are kept, so a saved camera is named on the first screen. */
    private void showSaved() {
        String name = getPreferences(MODE_PRIVATE).getString("last_name", null);
        if (name != null) {
            name = name.replaceFirst(" \\(model 0x.*\\)$", ""); // saved by 0.1
        }
        findViewById(R.id.forget).setVisibility(lastCamera() == null ? View.GONE : View.VISIBLE);
        Icons.set((Button) findViewById(R.id.scan), R.drawable.ic_bluetooth,
                name == null ? getString(R.string.scan) : "Connect to " + name);
    }

    /**
     * The picture was up and something dropped. The open screen stays; the Wi-Fi is rejoined first, and
     * every other try goes through Bluetooth again, which also wakes a camera that was switched off.
     */
    private final Runnable reconnect = new Runnable() {
        @Override public void run() {
            if (!reconnecting || selected == null) {
                return;
            }
            attempt++;
            cancelTimer();
            handler.removeCallbacks(keepalive);
            if (session != null) {
                session.stop();
                session = null;
            }
            ble.release();
            closeDatalink();
            wifi.leave();
            pairing = attempt % 2 == 0 || ssid == null;
            if (pairing) {
                banner("Calling the camera over Bluetooth…");
                session = new PairingSession(identifier(), MainActivity.this, MainActivity.this);
                ble.connect(selected);
            } else {
                banner("Rejoining " + ssid + "…");
                wifi.join(ssid, password, REJOIN_TIMEOUT_MS);
            }
            handler.postDelayed(this, ATTEMPT_LIMIT_MS);
        }
    };

    private void lostLink(String reason) {
        paths.halt();
        moves.close();
        moves.closeReminder();
        recording = false;
        if (superRes.busy()) {
            superRes.reset();
            showHdr(null, false);
        }
        closeDatalink();
        overlay.reset();
        handler.removeCallbacks(reconnect);
        if (!reconnecting) {
            reconnecting = true;
            attempt = 0;
            handler.postDelayed(reconnect, 500);
        } else {
            handler.postDelayed(reconnect, NEXT_ATTEMPT_MS);
        }
        banner(reason);
    }

    @Override public void onWifiJoined(Network network) {
        closeDatalink();
        cameraNetwork = network;
        progress(4, "Joined " + ssid + ". Connecting to the camera…");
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
        if (superRes.listing()) {
            superRes.onFrame(frame);
        } else if (hdr.listing()) {
            hdr.onFrame(frame);
        } else {
            gallery.onFrame(frame);
        }
    }

    @Override public void onRefused(int command, int result) {
        controls.refused(command);
    }

    @Override public void onLinkUp() {
        retries = 0;
        boolean again = reconnecting;
        reconnecting = false;
        linked = true;
        handler.removeCallbacks(reconnect);
        findViewById(R.id.banner).setVisibility(View.GONE);
        findViewById(R.id.steps).setVisibility(View.GONE);
        keepAwake();
        showLive(true);
        startVideo();
        if (again && gallery.isOpen()) {
            gallery.reconnected();
        }
    }


    private float lastYaw = Float.NaN;
    private boolean centering;
    private PathFollower paths;

    /** Sends the softened joystick to the gimbal until it has come to rest. */
    private void steerGimbal() {
        long now = android.os.SystemClock.uptimeMillis();
        boolean moving = softStick.step(Math.min(0.2, (now - steered) / 1000.0),
                reported == null ? Float.NaN : reported.pan, reported == null ? Float.NaN : reported.tilt);
        steered = now;
        if (datalink == null) {
            softStick.stop();
            moving = false;
        } else {
            datalink.send(CameraSettings.gimbalStick(softStick.x, softStick.y));
        }
        if (moving) {
            handler.postDelayed(steer, 40);
        } else {
            steering = false;
        }
    }

    private void send(int action) {
        if (datalink != null) {
            for (DumlFrame frame : CameraSettings.gimbalAction(action)) {
                datalink.send(frame);
            }
        }
    }

    /** Resets the gimbal to its centre pose, facing away from you (front) or back at you (selfie). */
    private void centerGimbal(boolean back) {
        superRes.takeOver();
        if (datalink == null || centering) {
            return;
        }
        centering = true;
        paths.halt();
        Button front = findViewById(R.id.lookFront);
        Button rear = findViewById(R.id.lookBack);
        Button pressed = back ? rear : front;
        front.setEnabled(false);
        rear.setEnabled(false);
        front.setAlpha(0.5f);
        rear.setAlpha(0.5f);
        pressed.setText("Centering…");
        send(0);
        whenSettled(() -> {
            boolean flip = !Float.isNaN(lastYaw) && (Math.abs(lastYaw) > 90) != back;
            Runnable finish = () -> {
                centering = false;
                front.setEnabled(true);
                rear.setEnabled(true);
                front.setAlpha(1f);
                rear.setAlpha(1f);
                Icons.set(front, R.drawable.ic_center, "Center front");
                Icons.set(rear, R.drawable.ic_turn, "Center back");
            };
            if (!flip) {
                finish.run();
                return;
            }
            send(1);
            whenSettled(() -> {
                send(0);
                whenSettled(finish);
            });
        });
    }

    /** Runs {@code next} once the reported heading has stopped changing, or after a few seconds. */
    private void whenSettled(Runnable next) {
        long started = android.os.SystemClock.elapsedRealtime();
        float[] last = {lastYaw};
        int[] still = {0};
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                boolean same = !Float.isNaN(lastYaw) && Math.abs(lastYaw - last[0]) < 1f;
                still[0] = same ? still[0] + 1 : 0;
                last[0] = lastYaw;
                if (still[0] >= 3 || android.os.SystemClock.elapsedRealtime() - started > 5_000) {
                    next.run();
                } else {
                    handler.postDelayed(this, 200);
                }
            }
        }, 800); // give the gimbal time to start moving
    }

    private boolean wasStill;
    private boolean photoNeedsMetering;

    /** On entering Photo mode the camera meters for itself, unless Manual was picked in the app. */
    private void meterPhotos(CameraStatus camera) {
        boolean still = CameraSettings.isStillPhoto(camera.shootingMode);
        if (still && !wasStill) {
            photoNeedsMetering = true;
        }
        wasStill = still;
        if (!still || !photoNeedsMetering || camera.exposureMode < 0 || camera.photoSize < 0 || superRes.busy()) {
            return;
        }
        photoNeedsMetering = false;
        boolean ours = HdrCapture.active(this, camera.photoSize) > 0 || SuperCapture.active(this, camera.photoSize);
        if (camera.exposureMode == CameraSettings.MANUAL && (ours || !CameraControls.manualChosen(this))
                && datalink != null) {
            datalink.send(CameraSettings.exposureMode(CameraSettings.AUTO));
        }
    }

    @Override public void onStatus(CameraStatus camera) {
        if (lutPanel != null) {
            lutPanel.colorMode(camera.colorMode);
        }
        if (gallery != null) {
            gallery.setColorMode(camera.colorMode);
        }
        recording = camera.recording;
        controls.update(camera);
        meterPhotos(camera);
        zoom.update(camera.zoomLens);
        lastYaw = camera.yawRaw;
        if (!Float.isNaN(camera.pan)) {
            rollBar.setValue(camera.roll);
            panBar.setValue(camera.pan);
            if (paths != null) {
                paths.onGimbal(camera.pan, camera.tilt);
            }
            tiltBar.setValue(camera.tilt);
            monitor.setRoll(camera.roll);
        }
        trackPanel.update(camera);
        modes.show(camera.shootingMode, camera.shootingMode >= 0 && !camera.recording);
        shootingMode = camera.shootingMode;
        showVideoTools(!CameraSettings.isPhoto(shootingMode));
        record.setSelected(CameraSettings.isPhoto(shootingMode));
        record.setForeground(CameraSettings.isPhoto(shootingMode) ? shutterSymbol() : null);
        record.setActivated(recording);
        record.setContentDescription(CameraSettings.isPhoto(shootingMode) ? "Take photo"
                : recording ? "Stop recording" : "Record");
        reported = camera;
        showSuperFrame();
        showInfo();
    }

    private android.graphics.drawable.Drawable shutter;

    /** A camera in the middle of the white button, so it reads as taking a photo. */
    private android.graphics.drawable.Drawable shutterSymbol() {
        if (shutter == null) {
            android.graphics.drawable.Drawable camera = getDrawable(R.drawable.ic_photo).mutate();
            camera.setTint(0xFF17181C);
            int edge = Math.round(23 * getResources().getDisplayMetrics().density);
            shutter = new android.graphics.drawable.InsetDrawable(camera, edge);
        }
        return shutter;
    }

    private boolean videoTools = true;

    /** LUT preview, drawn paths and special moves are for filming: they step aside for still photos. */
    private void showVideoTools(boolean filming) {
        if (filming == videoTools) {
            return;
        }
        videoTools = filming;
        if (!filming) {
            CameraControls.dismissPanel();
            moves.closeReminder();
            if (paths.isOpen()) {
                findViewById(R.id.drawPath).performClick();
            }
            paths.halt();
        }
        // Unseen rather than removed: the Center buttons beside them must not drop onto the joystick.
        int column = filming ? View.VISIBLE : View.INVISIBLE;
        findViewById(R.id.drawPath).setVisibility(column);
        findViewById(R.id.specialMoves).setVisibility(column);
        if (lutChip != null) {
            lutChip.setVisibility(filming ? View.VISIBLE : View.GONE);
        }
        if (lutPanel != null) {
            lutPanel.suspend(!filming);
        }
    }

    /** The shutter in the photo modes; while the camera is counting down, a tap cancels. */
    private void shoot() {
        if (hdr.busy() || superRes.busy()) {
            return;
        }
        if (reported != null && SuperCapture.active(this, reported.photoSize) && CameraSettings.isStillPhoto(shootingMode) && reported.photoCountdown == 0) {
            warnTripod();
            return;
        }
        int bracket = reported == null ? 0 : HdrCapture.active(this, reported.photoSize);
        if (bracket > 0 && CameraSettings.isStillPhoto(shootingMode) && reported.photoCountdown == 0) {
            hdr.start(bracket);
            return;
        }
        if (reported != null && reported.photoCountdown > 0) {
            datalink.send(CameraSettings.cancelPhoto());
            return;
        }
        datalink.send(CameraSettings.takePhoto(CameraSettings.isStillPhoto(shootingMode)
                && reported != null && reported.photoSize == CameraSettings.PHOTO_SUPER));
    }

    private HdrCapture hdr;
    private android.widget.LinearLayout hdrBar;
    private SuperCapture superRes;
    private SuperFrame superFrame;

    /** The marked area and its buttons, while super resolution is chosen and nothing else is going on. */
    private void showSuperFrame() {
        CameraStatus camera = reported;
        boolean on = camera != null && CameraSettings.isStillPhoto(camera.shootingMode) && !superRes.busy()
                && SuperCapture.active(this, camera.photoSize);
        overlay.quiet(camera != null && SuperCapture.active(this, camera.photoSize)
                && CameraSettings.isStillPhoto(camera.shootingMode));
        superFrame.show(on, camera == null ? Double.NaN : camera.pan, camera == null ? Double.NaN : camera.tilt,
                camera == null || camera.zoomLens <= 0 ? 1 : CameraSettings.zoomFactor(camera.zoomLens),
                camera != null && camera.photoRatio == CameraSettings.RATIO_1_1);
        showHdrStart();
        showPhotoStyles();
    }

    private void showPhotoStyles() {
        CameraStatus camera = reported;
        boolean on = camera != null && !clean && !camera.recording && camera.photoCountdown <= 0
                && CameraSettings.isStillPhoto(camera.shootingMode) && camera.photoSize >= 0
                && !hdr.busy() && !superRes.busy();
        photoStyles.show(on, on ? controls.photoStyle() : -1, on && controls.offersSuperPhoto());
    }

    private android.widget.LinearLayout hdrStart;

    /** Manual HDR's own Start button, where the progress of its shots shows afterwards. */
    private void showHdrStart() {
        CameraStatus camera = reported;
        boolean on = camera != null && CameraSettings.isStillPhoto(camera.shootingMode) && !hdr.busy()
                && !superRes.busy() && HdrCapture.active(this, camera.photoSize) > 0
                && !SuperCapture.active(this, camera.photoSize)
                && (hdrBar == null || hdrBar.getVisibility() != View.VISIBLE);
        if (hdrStart == null) {
            if (!on) {
                return;
            }
            float density = getResources().getDisplayMetrics().density;
            hdrStart = new android.widget.LinearLayout(this);
            hdrStart.setGravity(android.view.Gravity.CENTER_VERTICAL);
            hdrStart.setBackgroundResource(R.drawable.bg_sheet);
            hdrStart.setPadding((int) (16 * density), (int) (6 * density), (int) (8 * density), (int) (6 * density));
            android.widget.TextView label = new android.widget.TextView(this);
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(15);
            label.setText("Keep the camera still");
            hdrStart.addView(label);
            android.widget.Button go = new android.widget.Button(this, null, 0, R.style.Primary);
            Icons.set(go, R.drawable.ic_play, "Start");
            go.setOnClickListener(v -> shoot());
            android.widget.LinearLayout.LayoutParams place =
                    new android.widget.LinearLayout.LayoutParams(-2, (int) (44 * density));
            place.setMarginStart((int) (12 * density));
            hdrStart.addView(go, place);
            FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2,
                    android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            top.topMargin = (int) (110 * density);
            ((FrameLayout) findViewById(R.id.live)).addView(hdrStart, top);
        }
        hdrStart.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** Asks for the tripod before the gimbal starts moving. */
    private void warnTripod() {
        com.pocketmonitor.app.video.SuperPlan plan;
        String why;
        try {
            plan = superFrame.plan();
            why = plan == null ? "Wait for the camera to report where it is pointing."
                    : superRes.blocked(plan);
        } catch (com.pocketmonitor.app.video.SuperPlan.Refused e) {
            plan = null;
            why = e.getMessage();
        }
        if (why != null) {
            android.widget.Toast.makeText(this, why, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        com.pocketmonitor.app.video.SuperPlan chosen = plan;
        int minutes = Math.max(1, Math.round(chosen.shots() * 4 / 60f));
        CameraControls.present(new android.app.AlertDialog.Builder(this)
                .setTitle("Tripod required")
                .setMessage("Put the camera on a tripod and keep the scene still. Do not touch the camera until all "
                        + chosen.shots() + " photos are taken, in about " + minutes
                        + (minutes == 1 ? " minute" : " minutes") + ": the gimbal will move by itself.")
                .setPositiveButton("Start", (dialog, which) -> {
                    paths.halt();
                    softStick.stop();
                    superRes.start(chosen);
                    showSuperFrame();
                })
                .setNegativeButton("Cancel", null));
    }

    /** HDR progress, below the top bar, with a way to stop it. */
    /** A small copy of the live picture, for measuring the light. */
    private void readLiveView(java.util.function.Consumer<int[]> then) {
        if (surface == null || !surface.getHolder().getSurface().isValid()) {
            then.accept(null);
            return;
        }
        android.graphics.Bitmap frame = android.graphics.Bitmap.createBitmap(320, 180,
                android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(surface, frame, result -> {
                int[] pixels = null;
                if (result == android.view.PixelCopy.SUCCESS) {
                    pixels = new int[frame.getWidth() * frame.getHeight()];
                    frame.getPixels(pixels, 0, frame.getWidth(), 0, 0, frame.getWidth(), frame.getHeight());
                }
                then.accept(pixels);
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (IllegalArgumentException surfaceGone) {
            then.accept(null);
        }
    }

    private void showHdr(String text, boolean cancellable) {
        if (text == null) {
            if (hdrBar != null) {
                hdrBar.setVisibility(View.GONE);
            }
            showHdrStart();
            return;
        }
        if (hdrBar == null) {
            float density = getResources().getDisplayMetrics().density;
            hdrBar = new android.widget.LinearLayout(this);
            hdrBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
            hdrBar.setBackgroundResource(R.drawable.bg_sheet);
            hdrBar.setPadding((int) (16 * density), (int) (6 * density), (int) (8 * density), (int) (6 * density));
            android.widget.TextView label = new android.widget.TextView(this);
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(15);
            label.setMinHeight((int) (40 * density));
            label.setGravity(android.view.Gravity.CENTER_VERTICAL);
            hdrBar.addView(label);
            android.widget.Button cancel = new android.widget.Button(this, null, 0, R.style.Chip);
            Icons.set(cancel, R.drawable.ic_close, "Cancel");
            cancel.setOnClickListener(v -> {
                hdr.cancel();
                superRes.cancel();
            });
            android.widget.LinearLayout.LayoutParams place =
                    new android.widget.LinearLayout.LayoutParams(-2, (int) (40 * density));
            place.setMarginStart((int) (12 * density));
            hdrBar.addView(cancel, place);
            android.widget.FrameLayout.LayoutParams top = new android.widget.FrameLayout.LayoutParams(-2, -2,
                    android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            top.topMargin = (int) (110 * density);
            ((android.widget.FrameLayout) findViewById(R.id.live)).addView(hdrBar, top);
        }
        ((android.widget.TextView) hdrBar.getChildAt(0)).setText(text);
        hdrBar.getChildAt(1).setVisibility(cancellable ? View.VISIBLE : View.GONE);
        hdrBar.setVisibility(View.VISIBLE);
        hdrBar.bringToFront();
        showHdrStart();
    }

    /** The camera's last report, kept so the status line can be redrawn when the LUT changes. */
    private CameraStatus reported;

    /** The status line at the top: recording time, exposure, LUT, battery and card space. */
    private void showInfo() {
        CameraStatus camera = reported;
        if (camera == null) {
            return;
        }
        StringBuilder line = new StringBuilder();
        if (camera.recording && !CameraSettings.isPhoto(camera.shootingMode)) {
            line.append(String.format(Locale.ROOT, "● REC %02d:%02d   ",
                    camera.elapsedSeconds / 60, camera.elapsedSeconds % 60));
        }
        // What the camera is exposing with right now, whether it chose the values or you did.
        if (camera.isoIndex > 0) {
            line.append("ISO ").append(CameraSettings.isoLabel(camera.isoIndex)).append("   ");
        } else if (camera.iso > 0) {
            line.append("ISO ").append(camera.iso).append("   ");
        }
        if (camera.photoCountdown > 0 && CameraSettings.isPhoto(camera.shootingMode)) {
            line.append("Timer ").append(camera.photoCountdown).append(" s   ");
        }
        if (camera.shutter > 0) {
            line.append("1/").append(camera.shutter).append("   ");
        }
        String lut = lutPanel == null ? null : lutPanel.appliedName();
        if (lut != null) {
            line.append("LUT ").append(lut).append("   ");
        }
        if (camera.colorMode == 0x3C) {
            line.append("HDR   ");
        }
        if (camera.storageFreeMb >= 0) {
            line.append(String.format(Locale.ROOT, "SD %.0f GB free", camera.storageFreeMb / 1024f));
        }
        android.text.SpannableString text = new android.text.SpannableString(line);
        if (lut != null) {
            int start = line.indexOf("LUT " + lut);
            text.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFC83D), start, start + 4 + lut.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (camera.recording && !CameraSettings.isPhoto(camera.shootingMode)) {
            int end = line.indexOf("   ");
            text.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF5252), 0, end,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        // The battery has badges of its own, so it is found at a glance.
        ((BatteryBadge) findViewById(R.id.battery)).set(camera.battery, camera.charging);
        ((BatteryBadge) findViewById(R.id.cleanBattery)).set(camera.battery, camera.charging);
        info.setText(text);
        ((TextView) findViewById(R.id.cleanInfo)).setText(text);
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

    /**
     * Sizes the picture to the video's shape: it fills the screen, cropping whatever overhangs. An upright
     * video stays whole, since filling a sideways screen with it would leave only a narrow band of it.
     */
    private void fitVideo() {
        View parent = findViewById(R.id.live);
        if (videoWidth <= 0 || parent.getWidth() == 0) {
            return;
        }
        float across = (float) parent.getWidth() / videoWidth;
        float down = (float) parent.getHeight() / videoHeight;
        boolean sameWay = (videoWidth >= videoHeight) == (parent.getWidth() >= parent.getHeight());
        float scale = sameWay ? Math.max(across, down) : Math.min(across, down);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) surface.getLayoutParams();
        params.width = Math.round(videoWidth * scale);
        params.height = Math.round(videoHeight * scale);
        surface.setLayoutParams(params);
        superFrame.setLayoutParams(new FrameLayout.LayoutParams(params.width, params.height, params.gravity));
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                params.width, params.height, params.gravity));
        monitor.setLayoutParams(new FrameLayout.LayoutParams(
                params.width, params.height, params.gravity));
    }

    @Override public void onLinkFailed(String reason) {
        onFailure(reason);
    }

    @Override public void onFailure(String reason) {
        if (linked && selected != null) {
            lostLink(reason);
            return;
        }
        BluetoothDevice failed = selected;
        disconnect();
        status.setText(reason);
        // Right after a restart the camera can refuse its Wi-Fi details; a later try works.
        if (failed != null && retries < MAX_RETRIES) {
            retries++;
            status.setText(reason + "\nTrying again in a few seconds…");
            findViewById(R.id.disconnect).setVisibility(View.VISIBLE);
            handler.postDelayed(retry = () -> connectTo(failed), RETRY_MS);
        }
    }

    private void connectTo(BluetoothDevice device) {
        status.setText("Reconnecting…");
        selected = device;
        pairing = true;
        findViewById(R.id.disconnect).setVisibility(View.VISIBLE);
        session = new PairingSession(identifier(), this, this);
        ble.connect(device);
    }
}
