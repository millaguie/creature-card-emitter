package com.millaguie.creatureemitter;

import android.app.Activity;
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
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** ChameleonUltra BLE upload using the Nordic UART Service (NUS) exposed by the firmware. */
public final class ChameleonBleController {
    public interface Listener {
        void onChameleonSuccess(int slot, String creatureName);
        void onChameleonSlots(List<ChameleonUsbController.SlotInfo> slots);
        void onChameleonBleDevice(String name, String address);
        void onChameleonError(String message);
    }

    private static final String TAG = "CreatureEmitterBle";
    private static final UUID NUS_SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID NUS_RX = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID NUS_TX = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int STATUS_SUCCESS = 0x68;

    private final Activity activity;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile BluetoothGatt activeGatt;
    private volatile CountDownLatch deviceDecisionLatch;
    private volatile boolean deviceDecisionApproved;
    private volatile String lastDeviceAddress;

    public ChameleonBleController(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public void upload(final CreatureEntry entry, final int slot) {
        if (entry == null) {
            fail(I18n.s("Selecciona una criatura primero"));
            return;
        }
        final byte[] dump;
        try {
            dump = ChameleonUsbController.buildDump(entry);
        } catch (Exception e) {
            fail(I18n.s("No se pudo preparar la tarjeta: ") + err(e));
            return;
        }
        final String name = entry.displayName();
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    uploadBlocking(dump, slot, name);
                    postSuccess(slot, name);
                } catch (final Exception e) {
                    Log.e(TAG, "BLE upload failed", e);
                    postError(I18n.s("Error Chameleon: ") + err(e));
                }
            }
        });
    }

    public void listSlots() {
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final List<ChameleonUsbController.SlotInfo> slots = readSlotsBlocking();
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activity.isFinishing() && !activity.isDestroyed()) {
                                listener.onChameleonSlots(slots);
                            }
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "BLE listSlots failed", e);
                    postError(I18n.s("Error leyendo slots: ") + err(e));
                }
            }
        });
    }

    public void approveDevice(boolean approved) {
        deviceDecisionApproved = approved;
        CountDownLatch l = deviceDecisionLatch;
        if (l != null) l.countDown();
    }

    private void uploadBlocking(byte[] dump, int slot, String name) throws Exception {
        if (slot < 1 || slot > 8) throw new Exception(I18n.s("Slot inválido"));
        GattSession s = openSession(true);
        try {
            sendCommand(s, 1000, null); // GET_APP_VERSION handshake
            sendCommand(s, 1001, new byte[] { 0 }); // tag emulator mode
            byte[] slotType = new byte[] { (byte) (slot - 1), 0x04, 0x4E }; // NTAG_216
            sendCommand(s, 1004, slotType); // SET_SLOT_TAG_TYPE
            sendCommand(s, 1005, slotType); // SET_SLOT_DATA_DEFAULT
            sendCommand(s, 1006, new byte[] { (byte) (slot - 1), 2, 1 }); // HF on
            sendCommand(s, 1006, new byte[] { (byte) (slot - 1), 1, 0 }); // LF off
            sendCommand(s, 1003, new byte[] { (byte) (slot - 1) }); // SET_ACTIVE_SLOT
            int totalPages = dump.length / 4;
            for (int page = 0; page < totalPages; page += 16) {
                int count = Math.min(16, totalPages - page);
                byte[] data = new byte[2 + count * 4];
                data[0] = (byte) page;
                data[1] = (byte) count;
                System.arraycopy(dump, page * 4, data, 2, count * 4);
                sendCommand(s, 4022, data); // MF0_NTAG_WRITE_EMU_PAGE_DATA
            }
            byte[] nick = name.getBytes(StandardCharsets.UTF_8);
            int nickLen = Math.min(32, nick.length);
            byte[] nickData = new byte[2 + nickLen];
            nickData[0] = (byte) (slot - 1);
            nickData[1] = 2; // HF
            System.arraycopy(nick, 0, nickData, 2, nickLen);
            try { sendCommand(s, 1007, nickData); } catch (Exception ignored) {}
            sendCommand(s, 1009, null); // SLOT_DATA_CONFIG_SAVE
            Log.i(TAG, "Upload protocol finished slot=" + slot + " name=" + name);
        } finally {
            closeSession(s);
        }
    }

    private List<ChameleonUsbController.SlotInfo> readSlotsBlocking() throws Exception {
        GattSession s = openSession(false);
        try {
            int[] hfTypes = new int[8];
            int[] lfTypes = new int[8];
            boolean[] hfEnabled = new boolean[8];
            boolean[] lfEnabled = new boolean[8];
            String[] hfNicks = new String[8];
            String[] lfNicks = new String[8];
            for (int i = 0; i < 8; i++) { hfNicks[i] = ""; lfNicks[i] = ""; }
            byte[] info = sendCommand(s, 1019, null); // GET_SLOT_INFO
            if (info.length < 32) {
                throw new Exception(I18n.s("Respuesta de slots incompleta"));
            }
            for (int i = 0; i < 8 && i * 4 + 3 < info.length; i++) {
                hfTypes[i] = ((info[i * 4] & 0xFF) << 8) | (info[i * 4 + 1] & 0xFF);
                lfTypes[i] = ((info[i * 4 + 2] & 0xFF) << 8) | (info[i * 4 + 3] & 0xFF);
            }
            try {
                byte[] en = sendCommand(s, 1023, null); // GET_ENABLED_SLOTS
                for (int i = 0; i < 8 && i * 2 + 1 < en.length; i++) {
                    hfEnabled[i] = (en[i * 2] & 0xFF) != 0;
                    lfEnabled[i] = (en[i * 2 + 1] & 0xFF) != 0;
                }
            } catch (Exception ignored) {}
            int active = -1;
            try {
                byte[] act = sendCommand(s, 1018, null); // GET_ACTIVE_SLOT
                if (act.length > 0) active = act[0] & 0xFF;
            } catch (Exception ignored) {}
            try {
                byte[] nicks = sendCommand(s, 1038, new byte[0]); // GET_ALL_SLOT_NICKS
                int pos = 0;
                for (int i = 0; i < 8 && pos < nicks.length; i++) {
                    int hlen = nicks[pos++] & 0xFF;
                    if (pos + hlen > nicks.length) break;
                    hfNicks[i] = new String(nicks, pos, hlen, StandardCharsets.UTF_8);
                    pos += hlen;
                    if (pos >= nicks.length) break;
                    int llen = nicks[pos++] & 0xFF;
                    if (pos + llen > nicks.length) break;
                    lfNicks[i] = new String(nicks, pos, llen, StandardCharsets.UTF_8);
                    pos += llen;
                }
            } catch (Exception ignored) {}
            List<ChameleonUsbController.SlotInfo> result = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                result.add(new ChameleonUsbController.SlotInfo(i + 1, hfNicks[i], lfNicks[i],
                    hfTypes[i], lfTypes[i], hfEnabled[i], lfEnabled[i], i == active));
            }
            return result;
        } finally {
            closeSession(s);
        }
    }

    private static final class GattSession {
        BluetoothGatt gatt;
        BluetoothGattCharacteristic rx;
        BluetoothGattCharacteristic tx;
        final Object rxLock = new Object();
        final ByteArrayOutputStream rxBuffer = new ByteArrayOutputStream();
        final CountDownLatch connectLatch = new CountDownLatch(1);
        final CountDownLatch discoveryLatch = new CountDownLatch(1);
        final CountDownLatch notifyLatch = new CountDownLatch(1);
        volatile boolean connected;
        volatile int discoverStatus = BluetoothGatt.GATT_FAILURE;
        volatile int notifyStatus = BluetoothGatt.GATT_FAILURE;
        volatile CountDownLatch writeLatch;
        volatile int writeStatus = BluetoothGatt.GATT_FAILURE;
    }

    private GattSession openSession(boolean reuseApprovedDevice) throws Exception {
        BluetoothDevice device = null;
        if (reuseApprovedDevice && lastDeviceAddress != null) {
            try {
                BluetoothManager bm = (BluetoothManager) activity.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
                if (adapter != null) device = adapter.getRemoteDevice(lastDeviceAddress);
            } catch (Exception e) {
                Log.w(TAG, "Could not reuse approved device, rescanning", e);
            }
        }
        if (device == null) device = scanForDevice();
        final BluetoothDevice targetDevice = device;
        GattSession s = new GattSession();
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                Log.i(TAG, "Connection state status=" + status + " newState=" + newState);
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    s.connected = true;
                    s.connectLatch.countDown();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    s.connected = false;
                    s.connectLatch.countDown();
                    s.discoveryLatch.countDown();
                    s.notifyLatch.countDown();
                }
            }

            @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
                Log.i(TAG, "Services discovered status=" + status);
                s.discoverStatus = status;
                s.discoveryLatch.countDown();
            }

            @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
                Log.i(TAG, "Descriptor write status=" + status);
                s.notifyStatus = status;
                s.notifyLatch.countDown();
            }

            @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
                s.writeStatus = status;
                CountDownLatch l = s.writeLatch;
                if (l != null) l.countDown();
            }

            @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
                appendNotification(s, c.getValue());
            }

            @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
                appendNotification(s, value);
            }
        };
        final BluetoothGatt[] holder = new BluetoothGatt[1];
        final Throwable[] createError = new Throwable[1];
        final boolean[] connectCancelled = new boolean[] { false };
        final CountDownLatch created = new CountDownLatch(1);
        mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    BluetoothGatt g;
                    if (Build.VERSION.SDK_INT >= 23) {
                        g = targetDevice.connectGatt(activity.getApplicationContext(), false, cb,
                            BluetoothDevice.TRANSPORT_LE);
                    } else {
                        g = targetDevice.connectGatt(activity.getApplicationContext(), false, cb);
                    }
                    if (connectCancelled[0]) {
                        if (g != null) { try { g.close(); } catch (Exception ignored) {} }
                    } else {
                        holder[0] = g;
                    }
                } catch (Throwable t) {
                    createError[0] = t;
                } finally {
                    created.countDown();
                }
            }
        });
        boolean createdOk;
        try {
            createdOk = created.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            connectCancelled[0] = true;
            throw ie;
        }
        if (!createdOk) {
            connectCancelled[0] = true;
            throw new Exception(I18n.s("No se pudo iniciar la conexión BLE."));
        }
        if (createError[0] != null) {
            Log.w(TAG, "connectGatt failed", createError[0]);
            throw new Exception(I18n.s("No se pudo iniciar la conexión BLE."));
        }
        s.gatt = holder[0];
        if (s.gatt == null) throw new Exception(I18n.s("No se pudo iniciar la conexión BLE."));
        activeGatt = s.gatt;
        try {
            if (!s.connectLatch.await(10, TimeUnit.SECONDS)) {
                throw new Exception(I18n.s("Timeout conectando por BLE"));
            }
            if (!s.connected) throw new Exception(I18n.s("Conexión BLE cerrada por el Chameleon"));
            if (!s.gatt.discoverServices()) {
                throw new Exception(I18n.s("No se pudo descubrir servicios BLE"));
            }
            if (!s.discoveryLatch.await(10, TimeUnit.SECONDS)) {
                throw new Exception(I18n.s("Timeout descubriendo servicios BLE"));
            }
            if (s.discoverStatus != BluetoothGatt.GATT_SUCCESS) {
                throw new Exception(I18n.s("No se pudo descubrir servicios BLE"));
            }
            BluetoothGattService svc = s.gatt.getService(NUS_SERVICE);
            if (svc == null) throw new Exception(I18n.s("Servicio NUS del Chameleon no encontrado"));
            s.rx = svc.getCharacteristic(NUS_RX);
            s.tx = svc.getCharacteristic(NUS_TX);
            if (s.rx == null || s.tx == null) {
                throw new Exception(I18n.s("El Chameleon no expone las características NUS"));
            }
            if (!s.gatt.setCharacteristicNotification(s.tx, true)) {
                throw new Exception(I18n.s("No se pudo activar las notificaciones BLE"));
            }
            BluetoothGattDescriptor desc = s.tx.getDescriptor(CCCD);
            if (desc == null) throw new Exception(I18n.s("No se encontró el descriptor CCCD"));
            desc.setValue(new byte[] { 1, 0 });
            if (!s.gatt.writeDescriptor(desc)) {
                throw new Exception(I18n.s("No se pudo escribir el descriptor CCCD"));
            }
            if (!s.notifyLatch.await(5, TimeUnit.SECONDS)
                || s.notifyStatus != BluetoothGatt.GATT_SUCCESS) {
                throw new Exception(I18n.s("No se pudo activar las notificaciones BLE"));
            }
            byte[] model = sendCommand(s, 1033, null); // GET_DEVICE_MODEL
            if (model.length < 1 || (model[0] != 0 && model[0] != 1)) {
                throw new Exception(I18n.s("El dispositivo Bluetooth no es un ChameleonUltra/Lite"));
            }
            return s;
        } catch (Exception e) {
            closeSession(s);
            throw e;
        }
    }

    private static void appendNotification(GattSession s, byte[] value) {
        if (value == null || value.length == 0) return;
        synchronized (s.rxLock) {
            s.rxBuffer.write(value, 0, value.length);
        }
    }

    private void closeSession(GattSession s) {
        if (s == null) return;
        activeGatt = null;
        try { if (s.gatt != null) s.gatt.disconnect(); } catch (Exception ignored) {}
        try { if (s.gatt != null) s.gatt.close(); } catch (Exception ignored) {}
    }

    private BluetoothDevice scanForDevice() throws Exception {
        BluetoothManager bm = (BluetoothManager) activity.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null || !adapter.isEnabled()) {
            throw new Exception(I18n.s("Bluetooth desactivado. Actívalo para usar el Chameleon."));
        }
        final BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) throw new Exception(I18n.s("No se pudo iniciar la búsqueda Bluetooth."));
        final CountDownLatch latch = new CountDownLatch(1);
        final BluetoothDevice[] found = new BluetoothDevice[1];
        final String[] foundName = new String[1];
        final int[] scanError = new int[1];
        final ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int callbackType, ScanResult result) {
                if (found[0] != null) return;
                String name = result.getScanRecord() != null
                    ? result.getScanRecord().getDeviceName() : null;
                if (name == null || !name.startsWith("Chameleon")) return;
                boolean hasNus = false;
                if (result.getScanRecord() != null
                    && result.getScanRecord().getServiceUuids() != null) {
                    for (ParcelUuid u : result.getScanRecord().getServiceUuids()) {
                        if (NUS_SERVICE.equals(u.getUuid())) { hasNus = true; break; }
                    }
                }
                if (!hasNus) {
                    Log.w(TAG, "Ignoring Chameleon-named device without NUS service UUID");
                    return;
                }
                Log.i(TAG, "Found BLE device name=" + name);
                found[0] = result.getDevice();
                foundName[0] = name;
                latch.countDown();
            }

            @Override public void onScanFailed(int errorCode) {
                Log.w(TAG, "BLE scan failed code=" + errorCode);
                scanError[0] = errorCode;
                latch.countDown();
            }
        };
        final CountDownLatch started = new CountDownLatch(1);
        mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    scanner.startScan(cb);
                } catch (Exception e) {
                    Log.w(TAG, "startScan failed", e);
                    scanError[0] = -1;
                    latch.countDown();
                } finally {
                    started.countDown();
                }
            }
        });
        try {
            started.await(2, TimeUnit.SECONDS);
            latch.await(12, TimeUnit.SECONDS);
        } finally {
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    try { scanner.stopScan(cb); } catch (Exception ignored) {}
                }
            });
        }
        if (found[0] == null) {
            if (scanError[0] != 0) {
                throw new Exception(I18n.s("No se pudo iniciar la búsqueda Bluetooth.")
                    + " (" + scanError[0] + ")");
            }
            throw new Exception(I18n.s("ChameleonUltra no encontrado. Actívalo y acércalo al móvil."));
        }
        String address = "";
        try { address = found[0].getAddress(); } catch (Exception ignored) {}
        final String devName = foundName[0] != null ? foundName[0] : "Chameleon";
        final String devAddress = address;
        deviceDecisionApproved = false;
        final CountDownLatch decision = new CountDownLatch(1);
        deviceDecisionLatch = decision;
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    approveDevice(false);
                } else {
                    listener.onChameleonBleDevice(devName, devAddress);
                }
            }
        });
        boolean decided;
        try {
            decided = decision.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            throw ie;
        } finally {
            deviceDecisionLatch = null;
        }
        if (!decided) {
            throw new Exception(I18n.s("Tiempo agotado confirmando el dispositivo Bluetooth"));
        }
        if (!deviceDecisionApproved) {
            throw new Exception(I18n.s("Conexión Bluetooth cancelada"));
        }
        lastDeviceAddress = devAddress.isEmpty() ? null : devAddress;
        return found[0];
    }

    private byte[] sendCommand(GattSession s, int cmd, byte[] data) throws Exception {
        if (data == null) data = new byte[0];
        synchronized (s.rxLock) { s.rxBuffer.reset(); }
        byte[] frame = buildFrame(cmd, data);
        writeFrame(s, frame);
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (!s.connected) {
                throw new Exception(I18n.s("Conexión BLE cerrada por el Chameleon"));
            }
            byte[] buf;
            synchronized (s.rxLock) { buf = s.rxBuffer.toByteArray(); }
            byte[] resp = tryParseResponse(buf, cmd);
            if (resp != null) return resp;
            Thread.sleep(10);
        }
        throw new Exception(I18n.s("Timeout esperando respuesta del Chameleon por BLE"));
    }

    private void writeFrame(GattSession s, byte[] frame) throws Exception {
        final int chunkSize = 20; // safe with the default ATT MTU (23 -> 20 payload)
        for (int off = 0; off < frame.length; off += chunkSize) {
            int n = Math.min(chunkSize, frame.length - off);
            byte[] part = Arrays.copyOfRange(frame, off, off + n);
            CountDownLatch latch = new CountDownLatch(1);
            s.writeStatus = BluetoothGatt.GATT_FAILURE;
            s.writeLatch = latch;
            s.rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            s.rx.setValue(part);
            boolean started = s.gatt.writeCharacteristic(s.rx);
            if (!started) {
                throw new Exception(I18n.s("No se pudo escribir en el Chameleon por BLE"));
            }
            if (!latch.await(3, TimeUnit.SECONDS)) {
                throw new Exception(I18n.s("Timeout escribiendo en el Chameleon por BLE"));
            }
            if (s.writeStatus != BluetoothGatt.GATT_SUCCESS) {
                throw new Exception(I18n.s("Error GATT escribiendo (status ")
                    + s.writeStatus + ")");
            }
        }
    }

    private static byte[] tryParseResponse(byte[] b, int expectedCmd) throws Exception {
        int i = 0;
        while (i + 10 <= b.length) {
            if ((b[i] & 0xFF) != 0x11 || (b[i + 1] & 0xFF) != 0xEF) { i++; continue; }
            if (lrc(b, i, 1) != (b[i + 1] & 0xFF)) { i++; continue; }
            int len = ((b[i + 6] & 0xFF) << 8) | (b[i + 7] & 0xFF);
            if (len > 4096) { i++; continue; }
            int total = 10 + len;
            if (i + total > b.length) return null;
            if (lrc(b, i, 8) != (b[i + 8] & 0xFF)) { i++; continue; }
            if (lrc(b, i, 9 + len) != (b[i + 9 + len] & 0xFF)) { i++; continue; }
            int rcmd = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            int status = ((b[i + 4] & 0xFF) << 8) | (b[i + 5] & 0xFF);
            if (rcmd == expectedCmd) {
                if (status != STATUS_SUCCESS) {
                    throw new Exception(String.format(
                        I18n.s("Chameleon respondió error 0x%04X"), status));
                }
                byte[] resp = new byte[len];
                System.arraycopy(b, i + 9, resp, 0, len);
                return resp;
            }
            i += total;
        }
        return null;
    }

    private static byte[] buildFrame(int cmd, byte[] data) {
        byte[] frame = new byte[10 + data.length];
        frame[0] = 0x11;
        frame[1] = (byte) 0xEF;
        frame[2] = (byte) ((cmd >> 8) & 0xFF);
        frame[3] = (byte) (cmd & 0xFF);
        frame[4] = 0;
        frame[5] = 0;
        frame[6] = (byte) ((data.length >> 8) & 0xFF);
        frame[7] = (byte) (data.length & 0xFF);
        frame[8] = (byte) lrc(frame, 0, 8);
        System.arraycopy(data, 0, frame, 9, data.length);
        frame[9 + data.length] = (byte) lrc(frame, 0, 9 + data.length);
        return frame;
    }

    private static int lrc(byte[] data, int off, int len) {
        int sum = 0;
        for (int i = 0; i < len; i++) sum = (sum + (data[off + i] & 0xFF)) & 0xFF;
        return (0x100 - sum) & 0xFF;
    }

    private void postSuccess(final int slot, final String name) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    listener.onChameleonSuccess(slot, name);
                }
            }
        });
    }

    private void postError(final String message) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    listener.onChameleonError(message);
                }
            }
        });
    }

    private void fail(String message) {
        Log.w(TAG, message);
        postError(message);
    }

    public void onDestroy() {
        approveDevice(false);
        BluetoothGatt g = activeGatt;
        activeGatt = null;
        if (g != null) {
            try { g.disconnect(); } catch (Exception ignored) {}
            try { g.close(); } catch (Exception ignored) {}
        }
        executor.shutdownNow();
    }

    private static String err(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }
}
