package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ChameleonUltra USB host upload: writes the NTAG216 header + user memory (pages 0..225) over USB CDC. */
public final class ChameleonUsbController {
    public interface Listener {
        void onChameleonSuccess(int slot, String creatureName);
        void onChameleonSlots(List<SlotInfo> slots);
        void onChameleonError(String message);
    }

    public static final class SlotInfo {
        public final int slot;
        public final String hfNick;
        public final String lfNick;
        public final int hfType;
        public final int lfType;
        public final boolean hfEnabled;
        public final boolean lfEnabled;
        public final boolean active;

        SlotInfo(int slot, String hfNick, String lfNick, int hfType, int lfType,
                 boolean hfEnabled, boolean lfEnabled, boolean active) {
            this.slot = slot;
            this.hfNick = hfNick;
            this.lfNick = lfNick;
            this.hfType = hfType;
            this.lfType = lfType;
            this.hfEnabled = hfEnabled;
            this.lfEnabled = lfEnabled;
            this.active = active;
        }

        public boolean hasHfContent() {
            return hfType != 0 || (hfNick != null && !hfNick.isEmpty());
        }

        public boolean hasAnyContent() {
            return hasHfContent() || lfType != 0 || (lfNick != null && !lfNick.isEmpty());
        }

        public String label() {
            String hf;
            if (hfType == 0 && (hfNick == null || hfNick.isEmpty())) {
                hf = I18n.s("HF vacío");
            } else {
                String typeName = tagTypeName(hfType);
                hf = I18n.s("HF: ") + (hfNick == null || hfNick.isEmpty() ? typeName : hfNick + " (" + typeName + ")");
            }
            if (!hfEnabled && hfType != 0) hf += I18n.s(" [desactivado]");
            String lf = "";
            if (lfType != 0 || (lfNick != null && !lfNick.isEmpty())) {
                String typeName = tagTypeName(lfType);
                lf = I18n.s(" · LF: ") + (lfNick == null || lfNick.isEmpty() ? typeName : lfNick + " (" + typeName + ")");
            }
            return I18n.s("Slot ") + slot + (active ? I18n.s(" (activo)") : "")
                + I18n.s(" · ") + hf + lf;
        }
    }

    private static final String TAG = "CreatureEmitterUsb";
    private static final String ACTION_USB_PERMISSION =
        "com.millaguie.creatureemitter.USB_PERMISSION";
    private static final int VID = 0x6868;
    private static final int PID = 0x8686;

    private final Activity activity;
    private final Listener listener;
    private final UsbManager usbManager;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private BroadcastReceiver receiver;
    private boolean receiverRegistered = false;
    private int pendingAction = 0; // 1 = upload, 2 = list slots
    private CreatureEntry pendingEntry;
    private int pendingSlot;
    private UsbDevice pendingDevice;
    private volatile boolean destroyed = false;
    private volatile Session activeSession;

    public ChameleonUsbController(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        this.usbManager = (UsbManager) activity.getSystemService(Context.USB_SERVICE);
    }

    public void upload(CreatureEntry entry, int slot) {
        Log.i(TAG, "upload requested slot=" + slot + " entry="
            + (entry == null ? "null" : entry.id));
        if (entry == null) {
            fail(I18n.s("Selecciona una criatura primero"));
            return;
        }
        if (usbManager == null) {
            fail(I18n.s("USB host no disponible"));
            return;
        }
        UsbDevice device = findChameleon();
        if (device == null) {
            fail(I18n.s("ChameleonUltra no encontrado. Conéctalo por USB-C OTG."));
            return;
        }
        Log.i(TAG, "Chameleon found vid=" + Integer.toHexString(device.getVendorId())
            + " pid=" + Integer.toHexString(device.getProductId()));
        if (!usbManager.hasPermission(device)) {
            Log.i(TAG, "Requesting USB permission");
            requestPermission(device, 1, entry, slot);
            return;
        }
        Log.i(TAG, "USB permission already granted");
        startUpload(device, entry, slot);
    }

    public void listSlots() {
        if (usbManager == null) {
            fail(I18n.s("USB host no disponible"));
            return;
        }
        UsbDevice device = findChameleon();
        if (device == null) {
            fail(I18n.s("ChameleonUltra no encontrado. Conéctalo por USB-C OTG."));
            return;
        }
        if (!usbManager.hasPermission(device)) {
            requestPermission(device, 2, null, 0);
            return;
        }
        startListSlots(device);
    }

    private UsbDevice findChameleon() {
        for (UsbDevice device : usbManager.getDeviceList().values()) {
            if (device.getVendorId() == VID && device.getProductId() == PID) return device;
        }
        return null;
    }

    private void requestPermission(final UsbDevice device, final int action,
                                   final CreatureEntry entry, final int slot) {
        unregisterReceiver();
        pendingAction = action;
        pendingEntry = entry;
        pendingSlot = slot;
        pendingDevice = device;
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (!ACTION_USB_PERMISSION.equals(intent.getAction())) return;
                UsbDevice extra = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                UsbDevice expected = pendingDevice;
                if (extra == null || expected == null
                    || !expected.getDeviceName().equals(extra.getDeviceName())) {
                    Log.w(TAG, "Ignoring USB permission broadcast for another device");
                    return;
                }
                boolean granted = intent.getBooleanExtra(
                    UsbManager.EXTRA_PERMISSION_GRANTED, false);
                Log.i(TAG, "USB permission result granted=" + granted);
                unregisterReceiver();
                int act = pendingAction;
                CreatureEntry ent = pendingEntry;
                int sl = pendingSlot;
                UsbDevice dev = pendingDevice;
                pendingAction = 0;
                pendingEntry = null;
                pendingDevice = null;
                if (!granted) {
                    fail(I18n.s("Permiso USB denegado"));
                } else if (act == 2) {
                    startListSlots(dev);
                } else {
                    startUpload(dev, ent, sl);
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                activity.registerReceiver(receiver, filter);
            }
            receiverRegistered = true;
        } catch (Exception e) {
            fail(I18n.s("No se pudo registrar el receptor USB: ") + err(e));
            return;
        }
        Intent intent = new Intent(ACTION_USB_PERMISSION).setPackage(activity.getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(activity, 0, intent, flags);
        usbManager.requestPermission(device, pi);
    }

    private void startUpload(final UsbDevice device, final CreatureEntry entry, final int slot) {
        Log.i(TAG, "Starting USB upload");
        final byte[] dump;
        try {
            dump = buildDump(entry);
        } catch (Exception e) {
            fail(I18n.s("No se pudo preparar la tarjeta: ") + err(e));
            return;
        }
        final String name = entry.displayName();
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    uploadBlocking(device, dump, slot, name);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                                listener.onChameleonSuccess(slot, name);
                            }
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "upload failed", e);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                                listener.onChameleonError(I18n.s("Error Chameleon: ") + err(e));
                            }
                        }
                    });
                }
            }
        });
    }

    static byte[] buildDump(CreatureEntry entry) throws Exception {
        byte[] usermem = CardFormat.wrapPayload(entry.card);
        // Pages 0..225 only: header/UID + CC E1 10 6F 00 + 888 bytes user memory.
        // Pages 226..230 (config/AUTH0/PWD) are left to the firmware factory data.
        byte[] dump = new byte[16 + 888];
        System.arraycopy(hex("04D84E1A527F23909E480000E1106F00"), 0, dump, 0, 16);
        System.arraycopy(usermem, 0, dump, 16, 888);
        return dump;
    }

    private static final class Session {
        UsbDeviceConnection conn;
        UsbEndpoint out;
        UsbEndpoint in;
        UsbInterface dataIntf;
        UsbInterface commIntf;
        boolean dataClaimed;
        boolean commClaimed;
        boolean closed;
        final ByteArrayOutputStream rx = new ByteArrayOutputStream();
    }

    private Session openSession(UsbDevice device) throws Exception {
        if (destroyed) throw new Exception(I18n.s("Operación cancelada"));
        UsbInterface dataInterface = null;
        UsbEndpoint outEp = null;
        UsbEndpoint inEp = null;
        UsbInterface commInterface = null;
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface intf = device.getInterface(i);
            if (intf.getInterfaceClass() == UsbConstants.USB_CLASS_COMM
                && commInterface == null) {
                commInterface = intf;
            }
            UsbEndpoint o = null;
            UsbEndpoint in = null;
            for (int j = 0; j < intf.getEndpointCount(); j++) {
                UsbEndpoint ep = intf.getEndpoint(j);
                if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                if (ep.getDirection() == UsbConstants.USB_DIR_OUT) o = ep;
                else in = ep;
            }
            if (o != null && in != null) {
                dataInterface = intf;
                outEp = o;
                inEp = in;
            }
        }
        if (dataInterface == null || outEp == null || inEp == null) {
            throw new Exception(I18n.s("No se encontraron endpoints CDC bulk"));
        }
        Log.i(TAG, "Using data iface=" + dataInterface.getId()
            + " comm iface=" + (commInterface != null ? commInterface.getId() : -1)
            + " out=" + Integer.toHexString(outEp.getAddress())
            + " in=" + Integer.toHexString(inEp.getAddress()));
        UsbDeviceConnection conn = usbManager.openDevice(device);
        if (conn == null) throw new Exception(I18n.s("No se pudo abrir el dispositivo USB"));
        Session session = new Session();
        session.conn = conn;
        session.out = outEp;
        session.in = inEp;
        session.dataIntf = dataInterface;
        session.commIntf = commInterface;
        try {
            if (commInterface != null) {
                if (!conn.claimInterface(commInterface, true)) {
                    throw new Exception(I18n.s("No se pudo reclamar la interfaz CDC"));
                }
                session.commClaimed = true;
                int iface = commInterface.getId();
                byte[] lineCoding = new byte[] { 0x00, (byte) 0xC2, 0x01, 0x00, 0x00, 0x00, 0x08 };
                int r1 = conn.controlTransfer(0x21, 0x20, 0x0000, iface, lineCoding, 7, 1000);
                int r2 = conn.controlTransfer(0x21, 0x22, 0x0003, iface, null, 0, 1000);
                Log.i(TAG, "CDC control transfers: lineCoding=" + r1 + " dtr=" + r2);
                if (r1 != 7 || r2 < 0) {
                    throw new Exception(I18n.s("No se pudo configurar la interfaz CDC"));
                }
            }
            if (!conn.claimInterface(dataInterface, true)) {
                throw new Exception(I18n.s("No se pudo reclamar la interfaz CDC"));
            }
            session.dataClaimed = true;
            activeSession = session;
            Log.i(TAG, "Claimed data interface; starting protocol");
            return session;
        } catch (Exception e) {
            closeSession(session);
            throw e;
        }
    }

    private void closeSession(Session s) {
        if (s == null) return;
        synchronized (s) {
            if (s.closed) return;
            s.closed = true;
        }
        if (activeSession == s) activeSession = null;
        try { if (s.dataClaimed && s.dataIntf != null) s.conn.releaseInterface(s.dataIntf); } catch (Exception ignored) {}
        try { if (s.commClaimed && s.commIntf != null) s.conn.releaseInterface(s.commIntf); } catch (Exception ignored) {}
        try { s.conn.close(); } catch (Exception ignored) {}
    }

    private void uploadBlocking(UsbDevice device, byte[] dump, int slot, String name)
            throws Exception {
        if (slot < 1 || slot > 8) throw new Exception(I18n.s("Slot inválido"));
        Session ses = openSession(device);
        try {
            sendCommand(ses, 1000, null); // GET_APP_VERSION handshake
            sendCommand(ses, 1001, new byte[] { 0 }); // tag emulator mode
            byte[] slotType = new byte[] { (byte) (slot - 1), 0x04, 0x4E }; // NTAG_216
            sendCommand(ses, 1004, slotType); // SET_SLOT_TAG_TYPE
            sendCommand(ses, 1005, slotType); // SET_SLOT_DATA_DEFAULT
            sendCommand(ses, 1006, new byte[] { (byte) (slot - 1), 2, 1 }); // HF on
            sendCommand(ses, 1006, new byte[] { (byte) (slot - 1), 1, 0 }); // LF off
            sendCommand(ses, 1003, new byte[] { (byte) (slot - 1) }); // active slot
            int totalPages = dump.length / 4;
            for (int page = 0; page < totalPages; page += 16) {
                int count = Math.min(16, totalPages - page);
                byte[] data = new byte[2 + count * 4];
                data[0] = (byte) page;
                data[1] = (byte) count;
                System.arraycopy(dump, page * 4, data, 2, count * 4);
                sendCommand(ses, 4022, data);
            }
            byte[] nick = name.getBytes(StandardCharsets.UTF_8);
            int nickLen = Math.min(32, nick.length);
            byte[] nickData = new byte[2 + nickLen];
            nickData[0] = (byte) (slot - 1);
            nickData[1] = 2;
            System.arraycopy(nick, 0, nickData, 2, nickLen);
            try { sendCommand(ses, 1007, nickData); } catch (Exception ignored) {}
            sendCommand(ses, 1009, null); // SLOT_DATA_CONFIG_SAVE
            Log.i(TAG, "Upload protocol finished slot=" + slot + " name=" + name);
        } finally {
            closeSession(ses);
        }
    }

    private void startListSlots(final UsbDevice device) {
        Log.i(TAG, "Listing Chameleon slots");
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final List<SlotInfo> slots = readSlotsBlocking(device);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                                listener.onChameleonSlots(slots);
                            }
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "listSlots failed", e);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                                listener.onChameleonError(I18n.s("Error leyendo slots: ") + err(e));
                            }
                        }
                    });
                }
            }
        });
    }

    private List<SlotInfo> readSlotsBlocking(UsbDevice device) throws Exception {
        Session ses = openSession(device);
        try {
            int[] hfTypes = new int[8];
            int[] lfTypes = new int[8];
            boolean[] hfEnabled = new boolean[8];
            boolean[] lfEnabled = new boolean[8];
            String[] hfNicks = new String[8];
            String[] lfNicks = new String[8];
            for (int i = 0; i < 8; i++) { hfNicks[i] = ""; lfNicks[i] = ""; }
            byte[] info = sendCommand(ses, 1019, null);
            if (info.length < 32) {
                throw new Exception(I18n.s("Respuesta de slots incompleta"));
            }
            for (int i = 0; i < 8 && i * 4 + 3 < info.length; i++) {
                hfTypes[i] = ((info[i * 4] & 0xFF) << 8) | (info[i * 4 + 1] & 0xFF);
                lfTypes[i] = ((info[i * 4 + 2] & 0xFF) << 8) | (info[i * 4 + 3] & 0xFF);
            }
            try {
                byte[] en = sendCommand(ses, 1023, null);
                for (int i = 0; i < 8 && i * 2 + 1 < en.length; i++) {
                    hfEnabled[i] = (en[i * 2] & 0xFF) != 0;
                    lfEnabled[i] = (en[i * 2 + 1] & 0xFF) != 0;
                }
            } catch (Exception ignored) {
            }
            int active = -1;
            try {
                byte[] act = sendCommand(ses, 1018, null);
                if (act.length > 0) active = act[0] & 0xFF;
            } catch (Exception ignored) {
            }
            try {
                byte[] nicks = sendCommand(ses, 1038, new byte[0]);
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
            } catch (Exception ignored) {
            }
            List<SlotInfo> result = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                result.add(new SlotInfo(i + 1, hfNicks[i], lfNicks[i], hfTypes[i], lfTypes[i],
                    hfEnabled[i], lfEnabled[i], i == active));
            }
            return result;
        } finally {
            closeSession(ses);
        }
    }

    static String tagTypeName(int type) {
        switch (type) {
            case 0: return I18n.s("vacío");
            case 1100: return "NTAG213";
            case 1101: return "NTAG215";
            case 1102: return "NTAG216";
            case 1103: return "MF0ICU1";
            case 1104: return "MF0ICU2";
            case 1105: return "MF0UL11";
            case 1106: return "MF0UL21";
            case 1107: return "NTAG210";
            case 1108: return "NTAG212";
            case 1000: return "MIFARE Mini";
            case 1001: return "MIFARE 1K";
            case 1002: return "MIFARE 2K";
            case 1003: return "MIFARE 4K";
            case 100: return "EM410X";
            case 150: return "PAC";
            case 170: return "Viking";
            case 180: return "Jablotron";
            case 200: return "HIDProx";
            case 201: return "ioProx";
            case 202: return "Pyramid";
            case 203: return "Paradox";
            case 300: return "Indala";
            case 310: return "IDTECK";
            case 3000: return "HF14A_4";
            case 3001: return "SEOS";
            default: return I18n.s("tipo ") + type;
        }
    }

    private byte[] sendCommand(Session ses, int cmd, byte[] data) throws Exception {
        if (destroyed) throw new Exception(I18n.s("Operación cancelada"));
        if (data == null) data = new byte[0];
        byte[] frame = buildFrame(cmd, data);
        Log.i(TAG, "Sending cmd=" + cmd + " dataLen=" + data.length);
        int offset = 0;
        while (offset < frame.length) {
            int n = ses.conn.bulkTransfer(ses.out, frame, offset, frame.length - offset, 2000);
            if (n <= 0) throw new Exception(I18n.s("Error escribiendo USB"));
            offset += n;
        }
        byte[] chunk = new byte[4096];
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (destroyed) throw new Exception(I18n.s("Operación cancelada"));
            int n = ses.conn.bulkTransfer(ses.in, chunk, chunk.length, 1000);
            if (n > 0) {
                ses.rx.write(chunk, 0, n);
                Log.d(TAG, "Read chunk=" + n);
            } else {
                Log.d(TAG, "bulk read timed out n=" + n);
            }
            while (true) {
                byte[] b = ses.rx.toByteArray();
                int scan = 0;
                boolean consumed = false;
                while (scan + 10 <= b.length) {
                    if ((b[scan] & 0xFF) != 0x11 || (b[scan + 1] & 0xFF) != 0xEF) { scan++; continue; }
                    if (lrc(b, scan, 1) != (b[scan + 1] & 0xFF)) { scan++; continue; }
                    int len = ((b[scan + 6] & 0xFF) << 8) | (b[scan + 7] & 0xFF);
                    if (len > 4096) { scan++; continue; }
                    int total = 10 + len;
                    if (scan + total > b.length) break;
                    if (lrc(b, scan, 8) != (b[scan + 8] & 0xFF)) { scan++; continue; }
                    if (lrc(b, scan, 9 + len) != (b[scan + 9 + len] & 0xFF)) { scan++; continue; }
                    int status = ((b[scan + 4] & 0xFF) << 8) | (b[scan + 5] & 0xFF);
                    int rcmd = ((b[scan + 2] & 0xFF) << 8) | (b[scan + 3] & 0xFF);
                    Log.i(TAG, "Response cmd=" + rcmd
                        + " status=0x" + Integer.toHexString(status) + " len=" + len);
                    byte[] resp = new byte[len];
                    System.arraycopy(b, scan + 9, resp, 0, len);
                    ses.rx.reset();
                    if (scan + total < b.length) {
                        ses.rx.write(b, scan + total, b.length - (scan + total));
                    }
                    consumed = true;
                    if (rcmd == cmd) {
                        if (status != 0x68) {
                            throw new Exception(String.format(
                                I18n.s("Chameleon respondió error 0x%04X"), status));
                        }
                        return resp;
                    }
                    break;
                }
                if (!consumed) break;
            }
            if (ses.rx.size() > 16384) {
                byte[] all = ses.rx.toByteArray();
                ses.rx.reset();
                ses.rx.write(all, all.length - 128, 128);
            }
        }
        throw new Exception(I18n.s("Timeout esperando respuesta del Chameleon"));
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

    private static byte[] hex(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private void fail(String message) {
        Log.w(TAG, message);
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                    listener.onChameleonError(message);
                }
            }
        });
    }

    public void onDestroy() {
        destroyed = true;
        unregisterReceiver();
        Session s = activeSession;
        if (s != null) closeSession(s);
        executor.shutdownNow();
    }

    private void unregisterReceiver() {
        if (receiverRegistered && receiver != null) {
            try { activity.unregisterReceiver(receiver); } catch (Exception ignored) {}
        }
        receiverRegistered = false;
        receiver = null;
    }

    private static String err(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }
}
