package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.nfc.tech.NfcA;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reads/writes physical NTAG216 cards and receives backups from another Creature Emitter. */
public final class CardScanController {
    public interface Listener {
        void onCardScanned(CreatureEntry entry, boolean hasSignature);
        void onDuplicateWritten(String name, boolean hasSignature);
        void onBackupReceived(JSONObject root, int sessionCode);
        void onError(String message);
    }

    private static final String TAG = "CreatureEmitterScan";
    private static final int MODE_NONE = 0;
    private static final int MODE_SCAN = 1;
    private static final int MODE_WRITE = 2;
    private static final int MODE_RECEIVE = 3;

    private final Activity activity;
    private final Listener listener;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private NfcAdapter nfcAdapter;
    private volatile int mode = MODE_NONE;
    private volatile boolean busy = false;
    private volatile boolean cancelled = false;
    private volatile int receiveCode = 0;
    private volatile IsoDep activeIso;
    private volatile int generation = 0;
    private AlertDialog waitDialog;
    private byte[] writeUsermem;
    private String writeName;
    private boolean writeHasSignature;

    public CardScanController(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public void startScan() {
        if (!ensureNfc() || busy) return;
        Log.i(TAG, "startScan");
        generation++;
        cancelled = false;
        mode = MODE_SCAN;
        writeUsermem = null;
        writeName = null;
        writeHasSignature = false;
        enableReaderMode();
        showWaitDialog(I18n.s("Escanear tarjeta"),
            I18n.s("Acerca la tarjeta Creature Card original a la parte trasera del móvil.\n")
            + I18n.s("Se leerán los 888 bytes de memoria de usuario, incluida la firma de 48 bytes."));
    }

    public void startReceiveBackup(int code) {
        if (!ensureNfc() || busy) return;
        generation++;
        cancelled = false;
        receiveCode = code;
        mode = MODE_RECEIVE;
        writeUsermem = null;
        writeName = null;
        writeHasSignature = false;
        enableReaderMode();
        showWaitDialog(I18n.s("Recibir backup"),
            I18n.s("Mantén esta pantalla abierta y acerca el otro Creature Emitter que está ")
            + I18n.s("enviando el backup por NFC. No separes los móviles hasta que termine."));
    }

    public void startWrite(final CreatureEntry selected) {
        if (selected == null) {
            toast(I18n.s("Selecciona una criatura primero"));
            return;
        }
        if (selected.hasEmptySignature()) {
            new AlertDialog.Builder(activity)
                .setTitle(I18n.s("Tarjeta sin firma"))
                .setMessage(I18n.s("Esta criatura viene de un backup y no tiene firma. El duplicado ")
                    + I18n.s("se escribirá sin firma: el badge lo acepta, pero la app del móvil no lo ")
                    + I18n.s("verificará.\n\nPara un duplicado completo con firma, escanea primero la ")
                    + I18n.s("tarjeta original con «Escanear tarjeta»."))
                .setPositiveButton(I18n.s("Continuar sin firma"), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        beginWrite(selected);
                    }
                })
                .setNegativeButton(I18n.s("Cancelar"), null)
                .show();
        } else {
            beginWrite(selected);
        }
    }

    private void beginWrite(CreatureEntry selected) {
        if (!ensureNfc() || busy) return;
        try {
            writeUsermem = CardFormat.wrapPayload(selected.card);
        } catch (Exception e) {
            toast(I18n.s("No se pudo preparar el duplicado: ") + err(e));
            return;
        }
        writeName = selected.displayName();
        writeHasSignature = selected.isSignatureValid();
        generation++;
        cancelled = false;
        mode = MODE_WRITE;
        enableReaderMode();
        showWaitDialog(I18n.s("Escribir duplicado"),
            I18n.s("Acerca una tarjeta NTAG216 virgen a la parte trasera del móvil.\n")
            + I18n.s("Se escribirán 888 bytes") + (writeHasSignature ? I18n.s(" (firma incluida)") : I18n.s(" (sin firma)"))
            + I18n.s(" y se verificará la lectura. No separes la tarjeta hasta que termine."));
    }

    public void onNewIntent(Intent intent) {
        Log.i(TAG, "onNewIntent action=" + (intent == null ? "null" : intent.getAction())
            + " mode=" + mode + " busy=" + busy + " extras="
            + (intent == null ? "null" : String.valueOf(intent.getExtras())));
        if (mode == MODE_NONE || busy || intent == null) return;
        String action = intent.getAction();
        if (!NfcAdapter.ACTION_TECH_DISCOVERED.equals(action)
            && !NfcAdapter.ACTION_TAG_DISCOVERED.equals(action)) return;
        Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        if (tag == null) {
            Log.w(TAG, "Tag extra is null");
            return;
        }
        Log.i(TAG, "Tag techs=" + Arrays.toString(tag.getTechList()));
        final int currentMode = mode;
        if (currentMode == MODE_RECEIVE) {
            if (IsoDep.get(tag) == null) {
                Log.i(TAG, "Ignoring non-IsoDep tag while receiving backup");
                return;
            }
        } else if (NfcA.get(tag) == null) {
            Log.i(TAG, "Ignoring non-NfcA tag while scanning/writing");
            return;
        }
        final byte[] data = writeUsermem;
        final String name = writeName;
        final boolean hasSig = writeHasSignature;
        final int gen = generation;
        busy = true;
        disableReaderMode();
        if (waitDialog != null) {
            waitDialog.setMessage(currentMode == MODE_SCAN
                ? I18n.s("Leyendo tarjeta... no la separes.")
                : currentMode == MODE_RECEIVE
                    ? I18n.s("Recibiendo backup... no separes los móviles.")
                    : I18n.s("Escribiendo duplicado... no separes la tarjeta."));
        }

        executor.execute(new Runnable() {
            @Override public void run() {
                if (currentMode == MODE_SCAN) scanTag(gen, tag);
                else if (currentMode == MODE_RECEIVE) receiveTag(gen, tag);
                else writeTag(gen, tag, data, name, hasSig);
            }
        });
    }

    private void receiveTag(final int gen, Tag tag) {
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            fail(gen, I18n.s("Error recibiendo backup: la etiqueta no es IsoDep"));
            return;
        }
        activeIso = iso;
        try {
            iso.connect();
            iso.setTimeout(5000);
            byte[] select = new byte[] {
                0x00, (byte) 0xA4, 0x04, 0x00, (byte) BackupCodec.AID.length,
                BackupCodec.AID[0], BackupCodec.AID[1], BackupCodec.AID[2],
                BackupCodec.AID[3], BackupCodec.AID[4], BackupCodec.AID[5]
            };
            checkSw(iso.transceive(select), "SELECT AID");
            int code = receiveCode;
            byte[] auth = new byte[] {
                (byte) 0x80, (byte) BackupCodec.INS_AUTH, 0x00, 0x00, 0x04,
                (byte) ((code >> 24) & 0xFF), (byte) ((code >> 16) & 0xFF),
                (byte) ((code >> 8) & 0xFF), (byte) (code & 0xFF)
            };
            try {
                checkSw(iso.transceive(auth), "AUTH");
            } catch (Exception authErr) {
                if (cancelled || gen != generation) throw authErr;
                throw new Exception(I18n.s("Código de sesión incorrecto o emisor no autorizado"));
            }
            byte[] meta = iso.transceive(new byte[] {
                (byte) 0x80, (byte) BackupCodec.INS_GET_META, 0x00, 0x00,
                (byte) BackupCodec.META_LEN
            });
            checkSw(meta, "GET_META");
            if (meta.length < BackupCodec.META_LEN + 2) throw new Exception(I18n.s("Metadatos incompletos"));
            int version = meta[0] & 0xFF;
            if (version != BackupCodec.PROTOCOL_VERSION) {
                throw new Exception(I18n.s("Versión de protocolo no soportada: ") + version);
            }
            int len = ((meta[1] & 0xFF) << 24) | ((meta[2] & 0xFF) << 16)
                | ((meta[3] & 0xFF) << 8) | (meta[4] & 0xFF);
            int crc = ((meta[5] & 0xFF) << 24) | ((meta[6] & 0xFF) << 16)
                | ((meta[7] & 0xFF) << 8) | (meta[8] & 0xFF);
            final int sessionCode = code;
            if (len <= 0 || len > 15 * 1024 * 1024) throw new Exception(I18n.s("Tamaño inválido: ") + len);
            int chunks = (len + BackupCodec.CHUNK_SIZE - 1) / BackupCodec.CHUNK_SIZE;
            if (chunks > 65535) throw new Exception(I18n.s("Backup demasiado grande"));
            ByteArrayOutputStream out = new ByteArrayOutputStream(len);
            for (int idx = 0; idx < chunks; idx++) {
                if (cancelled || gen != generation) throw new Exception(I18n.s("Operación cancelada"));
                byte[] cmd = new byte[] {
                    (byte) 0x80, (byte) BackupCodec.INS_READ_CHUNK,
                    (byte) ((idx >> 8) & 0xFF), (byte) (idx & 0xFF),
                    (byte) BackupCodec.CHUNK_SIZE
                };
                byte[] resp = iso.transceive(cmd);
                checkSw(resp, "READ_CHUNK " + idx);
                int n = resp.length - 2;
                if (n <= 0) throw new Exception(I18n.s("Chunk vacío en ") + idx);
                if (n > BackupCodec.CHUNK_SIZE) throw new Exception(I18n.s("Chunk inválido en ") + idx);
                if (out.size() + n > len) {
                    throw new Exception(I18n.s("Tamaño recibido distinto: ")
                        + (out.size() + n) + " != " + len);
                }
                out.write(resp, 0, n);
            }
            byte[] compressed = out.toByteArray();
            if (compressed.length != len) {
                throw new Exception(I18n.s("Tamaño recibido distinto: ") + compressed.length + " != " + len);
            }
            if (BackupCodec.crc32(compressed) != crc) throw new Exception(I18n.s("CRC32 incorrecto"));
            String json = BackupCodec.decompress(compressed);
            final JSONObject root = new JSONObject(json);
            JSONObject creatures = root.optJSONObject("creatures");
            if (creatures == null) throw new Exception(I18n.s("El backup no contiene 'creatures'"));
            if (creatures.length() > 20000) throw new Exception(I18n.s("El backup tiene demasiadas criaturas"));
            java.util.Iterator<String> keys = creatures.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (CreatureEntry.parse(key, creatures.optJSONObject(key), "recibido") == null) {
                    throw new Exception(I18n.s("El backup contiene una criatura inválida: ") + key);
                }
            }
            try {
                iso.transceive(new byte[] {
                    (byte) 0x80, (byte) BackupCodec.INS_STOP, 0x00, 0x00, 0x00
                });
            } catch (Exception ignored) {
            }
            if (!shouldDeliver(gen)) return;
            finishOperation(gen);
            activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (shouldDeliver(gen)) listener.onBackupReceived(root, sessionCode);
                }
            });
        } catch (final Exception e) {
            fail(gen, I18n.s("Error recibiendo backup: ") + err(e));
        } finally {
            if (activeIso == iso) activeIso = null;
            try { iso.close(); } catch (Exception ignored) {}
        }
    }

    private static void checkSw(byte[] resp, String what) throws Exception {
        if (resp == null || resp.length < 2) throw new Exception(what + I18n.s(": respuesta vacía"));
        int sw1 = resp[resp.length - 2] & 0xFF;
        int sw2 = resp[resp.length - 1] & 0xFF;
        if (sw1 != 0x90 || sw2 != 0x00) {
            throw new Exception(String.format("%s: SW %02X%02X", what, sw1, sw2));
        }
    }

    private void scanTag(final int gen, Tag tag) {
        try {
            Log.i(TAG, "scanTag: reading pages 4..225");
            byte[] usermem = NfcCardIo.readUserMemory(tag, cancelCheck(gen));
            Log.i(TAG, "scanTag: read " + usermem.length + " bytes");
            byte[] payload = CardFormat.extractPayload(usermem);
            Log.i(TAG, "scanTag: payload " + payload.length + " bytes");
            final boolean hasSig = !CreatureEntry.hasEmptySignatureStatic(payload);
            final boolean valid = hasSig && EcdsaP192.verify(payload);
            final CreatureEntry entry = CreatureEntry.fromRawCard(payload, valid, I18n.s("Tarjeta escaneada"));
            if (entry == null) throw new Exception(I18n.s("No se pudo interpretar la criatura"));
            Log.i(TAG, "scanTag: OK id=" + entry.id + " name=" + entry.displayName()
                + " sig=" + hasSig + " valid=" + valid);
            if (!shouldDeliver(gen)) return;
            finishOperation(gen);
            activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (shouldDeliver(gen)) listener.onCardScanned(entry, hasSig);
                }
            });
        } catch (final Exception e) {
            Log.e(TAG, "scanTag failed", e);
            fail(gen, I18n.s("Error leyendo la tarjeta: ") + err(e));
        }
    }

    private void writeTag(final int gen, Tag tag, byte[] data, final String name, final boolean hasSig) {
        try {
            Log.i(TAG, "writeTag: writing 888 bytes for " + name);
            NfcCardIo.writeUserMemory(tag, data, cancelCheck(gen));
            Log.i(TAG, "writeTag: OK");
            if (!shouldDeliver(gen)) return;
            finishOperation(gen);
            activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (shouldDeliver(gen)) listener.onDuplicateWritten(name, hasSig);
                }
            });
        } catch (final Exception e) {
            Log.e(TAG, "writeTag failed", e);
            fail(gen, I18n.s("Error escribiendo el duplicado: ") + err(e));
        }
    }

    private NfcCardIo.CancelCheck cancelCheck(final int gen) {
        return new NfcCardIo.CancelCheck() {
            @Override public boolean isCancelled() {
                return cancelled || gen != generation;
            }
        };
    }

    private boolean shouldDeliver(int gen) {
        return gen == generation && !cancelled
            && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void fail(final int gen, final String message) {
        Log.w(TAG, "fail: " + message);
        if (!shouldDeliver(gen)) {
            if (gen == generation) {
                busy = false;
                mode = MODE_NONE;
            }
            return;
        }
        finishOperation(gen);
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                if (shouldDeliver(gen)) listener.onError(message);
            }
        });
    }

    private void finishOperation(final int gen) {
        if (gen != generation) return;
        busy = false;
        mode = MODE_NONE;
        writeUsermem = null;
        writeName = null;
        writeHasSignature = false;
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                if (gen != generation) return;
                disableReaderMode();
                dismissWaitDialog();
            }
        });
    }

    public void onPause() {
        // The NFC dispatch intent can pause and resume the activity just before
        // onNewIntent() is delivered. Keep the scan/write/receive mode alive until
        // the tag arrives or the user cancels the wait dialog.
        if (mode == MODE_NONE && !busy) disableReaderMode();
    }

    public void onDestroy() {
        generation++;
        cancelled = true;
        IsoDep iso = activeIso;
        activeIso = null;
        if (iso != null) {
            try { iso.close(); } catch (Exception ignored) {}
        }
        dismissWaitDialog();
        disableReaderMode();
        executor.shutdownNow();
    }

    private void cancelInternal() {
        generation++;
        cancelled = true;
        IsoDep iso = activeIso;
        activeIso = null;
        if (iso != null) {
            try { iso.close(); } catch (Exception ignored) {}
        }
        dismissWaitDialog();
        mode = MODE_NONE;
        busy = false;
        writeUsermem = null;
        writeName = null;
        writeHasSignature = false;
        disableReaderMode();
    }

    private boolean ensureNfc() {
        nfcAdapter = NfcAdapter.getDefaultAdapter(activity);
        if (nfcAdapter == null) {
            toast(I18n.s("Este dispositivo no tiene NFC"));
            return false;
        }
        if (!nfcAdapter.isEnabled()) {
            toast(I18n.s("Activa NFC para leer/escribir tarjetas"));
            try {
                activity.startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
            } catch (Exception ignored) {
            }
            return false;
        }
        return true;
    }

    private void showWaitDialog(String title, String message) {
        dismissWaitDialog();
        waitDialog = new AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setNegativeButton(I18n.s("Cancelar"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    cancelInternal();
                }
            })
            .show();
    }

    private void dismissWaitDialog() {
        if (waitDialog != null) {
            try { waitDialog.dismiss(); } catch (Exception ignored) {}
            waitDialog = null;
        }
    }

    private void enableReaderMode() {
        if (nfcAdapter == null) return;
        try {
            Intent intent = new Intent(activity, activity.getClass())
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pi = PendingIntent.getActivity(activity, 0, intent, flags);
            IntentFilter tech = new IntentFilter(NfcAdapter.ACTION_TECH_DISCOVERED);
            String[][] techLists = mode == MODE_RECEIVE
                ? new String[][] { new String[] { IsoDep.class.getName() } }
                : new String[][] { new String[] { NfcA.class.getName() } };
            nfcAdapter.enableForegroundDispatch(activity, pi,
                new IntentFilter[] { tech }, techLists);
        } catch (Exception e) {
            toast(I18n.s("No se pudo activar el lector NFC: ") + err(e));
        }
    }

    private void disableReaderMode() {
        if (nfcAdapter == null) return;
        try {
            nfcAdapter.disableForegroundDispatch(activity);
        } catch (Exception ignored) {
        }
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private static String err(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }
}
