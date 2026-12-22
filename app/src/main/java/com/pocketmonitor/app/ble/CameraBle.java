package com.pocketmonitor.app.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.pocketmonitor.app.protocol.BleAdvert;
import com.pocketmonitor.app.protocol.DumlFrame;

import com.pocketmonitor.app.protocol.DumlAssembler;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;

/**
 * Bluetooth scan and GATT link for Osmo cameras: service fff0, notify fff4, write fff5.
 * Ported from OpenCine's BleLink.kt. All state lives on the main thread.
 * The caller must hold the Bluetooth permissions before using this class.
 */
@SuppressLint("MissingPermission")
public final class CameraBle {
    public interface Listener {
        void onCameraFound(BluetoothDevice device, String name, int modelId);

        /** The link is armed and frames can be sent. */
        void onReady();

        void onFrame(DumlFrame frame);

        /** The link is closed; {@code reason} says why. */
        void onClosed(String reason);
    }

    // Logs opcodes and lengths only: payloads can carry the Wi-Fi password.
    private static final String TAG = "PocketBle";
    private static final UUID SERVICE = uuid16("fff0");
    private static final UUID NOTIFY = uuid16("fff4");
    private static final UUID WRITE = uuid16("fff5");
    private static final UUID CCCD = uuid16("2902");
    private static final int[] DJI_COMPANY_IDS = {0x08AA, 0xF7AA, 0xE5C0};
    private static final String[] NAME_HINTS =
            {"osmo", "pocket", "nano", "dji", "action", "xtra", "edge"};
    private static final long CONNECT_TIMEOUT_MS = 10_000;
    private static final long MTU_FALLBACK_MS = 1_500;
    private static final long WRITE_PACE_MS = 120;

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DumlAssembler assembler = new DumlAssembler();
    private final ArrayDeque<byte[]> writes = new ArrayDeque<>();
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic notify;
    private BluetoothGattCharacteristic write;
    private boolean discovering;
    private boolean writing;

    private final Runnable connectTimeout = () -> close("Bluetooth connection timed out.");
    private final Runnable discover = this::discover;
    private final Runnable nextWrite = () -> {
        writing = false;
        pumpWrites();
    };

    public CameraBle(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** False if Bluetooth is off or unavailable. */
    public boolean startScan() {
        stopScan();
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            return false;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            return false;
        }
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        scanner.startScan(null, settings, scanCallback);
        return true;
    }

    public void stopScan() {
        if (scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (IllegalStateException bluetoothTurnedOff) {
                // The system already dropped the scan.
            }
            scanner = null;
        }
    }

    public void connect(BluetoothDevice device) {
        stopScan();
        release();
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) {
            close("Bluetooth connection unavailable.");
        }
    }

    /** Queues a frame; the camera drops writes that arrive too close together. */
    public void send(byte[] frame) {
        Log.i(TAG, String.format(Locale.ROOT, "queue %02X/%02X len=%d", frame[9], frame[10],
                frame.length));
        if (gatt != null) {
            writes.addLast(frame);
            pumpWrites();
        }
    }

    /** Closes without telling the listener; for disconnects the app asked for. */
    public void release() {
        handler.removeCallbacks(connectTimeout);
        handler.removeCallbacks(discover);
        handler.removeCallbacks(nextWrite);
        writes.clear();
        writing = false;
        discovering = false;
        assembler.reset();
        notify = null;
        write = null;
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
    }

    private void close(String reason) {
        Log.i(TAG, "closed: " + reason);
        release();
        listener.onClosed(reason);
    }

    private void pumpWrites() {
        if (writing || write == null || gatt == null || writes.isEmpty()) {
            return;
        }
        writing = true;
        boolean accepted = writeCharacteristic(write, writes.removeFirst(),
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        Log.i(TAG, "write accepted=" + accepted);
        handler.postDelayed(nextWrite, WRITE_PACE_MS);
    }

    @SuppressWarnings("deprecation")
    private boolean writeCharacteristic(BluetoothGattCharacteristic c, byte[] value, int type) {
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeCharacteristic(c, value, type)
                    == android.bluetooth.BluetoothStatusCodes.SUCCESS;
        }
        c.setWriteType(type);
        c.setValue(value);
        return gatt.writeCharacteristic(c);
    }

    private void discover() {
        handler.removeCallbacks(discover);
        if (discovering || gatt == null) {
            return;
        }
        discovering = true;
        if (!gatt.discoverServices()) {
            close("Bluetooth service discovery failed.");
        }
    }

    /** Turns notifications on. Returns false if no descriptor write is pending. */
    @SuppressWarnings("deprecation")
    private boolean subscribe(BluetoothGattCharacteristic c) {
        if (!gatt.setCharacteristicNotification(c, true)) {
            return false;
        }
        BluetoothGattDescriptor descriptor = c.getDescriptor(CCCD);
        if (descriptor == null) {
            return false;
        }
        byte[] enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeDescriptor(descriptor, enable)
                    == android.bluetooth.BluetoothStatusCodes.SUCCESS;
        }
        descriptor.setValue(enable);
        return gatt.writeDescriptor(descriptor);
    }

    // Android allows one GATT request at a time: fff4 notify, then fff5 notify, then arm.
    private void subscribed(UUID characteristic) {
        Log.i(TAG, "subscribed " + characteristic.toString().substring(4, 8));
        if (NOTIFY.equals(characteristic) && subscribe(write)) {
            return;
        }
        if (!writeCharacteristic(notify, new byte[] {0x01, 0x00},
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)) {
            close("Could not start pairing over Bluetooth.");
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            ScanRecord record = result.getScanRecord();
            if (record == null) {
                return;
            }
            String name = record.getDeviceName();
            int modelId = BleAdvert.UNKNOWN;
            boolean dji = false;
            for (int company : DJI_COMPANY_IDS) {
                byte[] payload = record.getManufacturerSpecificData(company);
                if (payload != null) {
                    dji = true;
                    int decoded = BleAdvert.modelId(payload);
                    if (decoded != BleAdvert.UNKNOWN) {
                        modelId = decoded;
                    }
                }
            }
            if (!dji && !looksLikeCamera(name)) {
                return;
            }
            listener.onCameraFound(result.getDevice(), name == null ? "DJI camera" : name, modelId);
        }

        @Override public void onScanFailed(int errorCode) {
            listener.onClosed("Bluetooth scan failed (code " + errorCode + ").");
        }
    };

    private static boolean looksLikeCamera(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String hint : NAME_HINTS) {
            if (lower.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    // Callbacks arrive on binder threads; each hops to the main thread and ignores stale links.
    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        private void onMain(BluetoothGatt source, Runnable action) {
            handler.post(() -> {
                if (source == gatt) {
                    action.run();
                }
            });
        }

        @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
            onMain(source, () -> {
                if (status != BluetoothGatt.GATT_SUCCESS
                        || state == BluetoothProfile.STATE_DISCONNECTED) {
                    close("The camera disconnected.");
                } else if (state == BluetoothProfile.STATE_CONNECTED) {
                    // Discovering while the MTU exchange is pending is dropped by some phones.
                    if (gatt.requestMtu(512)) {
                        handler.postDelayed(discover, MTU_FALLBACK_MS);
                    } else {
                        discover();
                    }
                }
            });
        }

        @Override public void onMtuChanged(BluetoothGatt source, int mtu, int status) {
            onMain(source, CameraBle.this::discover);
        }

        @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
            onMain(source, () -> {
                BluetoothGattService service = gatt.getService(SERVICE);
                if (status == BluetoothGatt.GATT_SUCCESS && service != null) {
                    notify = service.getCharacteristic(NOTIFY);
                    write = service.getCharacteristic(WRITE);
                }
                if (notify == null || write == null) {
                    close("This device has no camera control service.");
                    return;
                }
                Log.i(TAG, "fff4 properties=" + notify.getProperties() + " fff5 properties="
                        + write.getProperties());
                if (!subscribe(notify)) {
                    close("Bluetooth notification setup failed.");
                }
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt source,
                BluetoothGattDescriptor descriptor, int status) {
            onMain(source, () -> subscribed(descriptor.getCharacteristic().getUuid()));
        }

        @Override public void onCharacteristicWrite(BluetoothGatt source,
                BluetoothGattCharacteristic c, int status) {
            onMain(source, () -> {
                Log.i(TAG, "write done " + c.getUuid().toString().substring(4, 8) + " status="
                        + status);
                if (!NOTIFY.equals(c.getUuid())) {
                    return;
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    close("Could not start pairing over Bluetooth.");
                    return;
                }
                handler.removeCallbacks(connectTimeout);
                listener.onReady();
            });
        }

        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt source,
                BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33 && c.getValue() != null) {
                receive(source, c.getValue().clone());
            }
        }

        @Override public void onCharacteristicChanged(BluetoothGatt source,
                BluetoothGattCharacteristic c, byte[] value) {
            receive(source, value.clone());
        }

        private void receive(BluetoothGatt source, byte[] value) {
            onMain(source, () -> {
                Log.i(TAG, "notify len=" + value.length);
                for (DumlFrame frame : assembler.append(value)) {
                    Log.i(TAG, String.format(Locale.ROOT, "frame %02X/%02X flags=%02X len=%d",
                            frame.cmdSet, frame.cmdId, frame.flags, frame.payload.length));
                    if (frame.key() == 0x0745 && frame.payload.length >= 2) {
                        Log.i(TAG, "pairing reply " + frame.payload[0] + " " + frame.payload[1]);
                    }
                    listener.onFrame(frame);
                }
            });
        }
    };

    private static UUID uuid16(String id) {
        return UUID.fromString("0000" + id + "-0000-1000-8000-00805f9b34fb");
    }
}
