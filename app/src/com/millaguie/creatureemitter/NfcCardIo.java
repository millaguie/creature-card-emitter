package com.millaguie.creatureemitter;

import android.nfc.Tag;
import android.nfc.tech.NfcA;
import android.util.Log;

import java.util.Arrays;

/** Raw NTAG216 Type 2 read/write over NfcA (READ 0x30 / WRITE 0xA2). */
public final class NfcCardIo {
    private static final String TAG = "CreatureEmitterNdef";

    private NfcCardIo() {}

    public interface CancelCheck {
        boolean isCancelled();
    }

    /** Reads pages 4..225 (888 bytes) from an NTAG216, including TLV, NDEF and signature. */
    public static byte[] readUserMemory(Tag tag) throws Exception {
        return readUserMemory(tag, null);
    }

    public static byte[] readUserMemory(Tag tag, CancelCheck cancel) throws Exception {
        NfcA nfcA = NfcA.get(tag);
        if (nfcA == null) throw new Exception(I18n.s("La tarjeta no soporta NfcA / NTAG216"));
        try {
            nfcA.connect();
            byte[] header = nfcA.transceive(new byte[] { 0x30, 0x00 });
            if (header == null || header.length < 16) {
                throw new Exception(I18n.s("No se pudo leer la cabecera de la tarjeta"));
            }
            int cc2 = header[14] & 0xFF;
            if (!isNtag216Cc(header)) {
                throw new Exception(String.format(
                    I18n.s("La tarjeta no es una NTAG216 NDEF (CC %02X%02X%02X%02X)"),
                    header[12] & 0xFF, header[13] & 0xFF, cc2, header[15] & 0xFF));
            }
            return readUserMemoryConnected(nfcA, cancel);
        } finally {
            closeQuietly(nfcA);
        }
    }

    private static boolean isNtag216Cc(byte[] header) {
        if (header == null || header.length < 16) return false;
        int b0 = header[12] & 0xFF;
        int b1 = header[13] & 0xFF;
        int b2 = header[14] & 0xFF;
        return b0 == 0xE1 && (b1 >> 4) == 1 && (b2 == 0x6D || b2 == 0x6F);
    }

    private static byte[] readUserMemoryConnected(NfcA nfcA, CancelCheck cancel) throws Exception {
        byte[] user = new byte[CardFormat.USERMEM_LEN];
        int out = 0;
        for (int page = 4; page <= 220; page += 4) {
            checkCancel(cancel);
            byte[] resp = nfcA.transceive(new byte[] { 0x30, (byte) page });
            if (resp == null || resp.length < 16) {
                throw new Exception(I18n.s("Lectura corta en página ") + page);
            }
            System.arraycopy(resp, 0, user, out, 16);
            out += 16;
        }
        checkCancel(cancel);
        byte[] last = null;
        try {
            last = nfcA.transceive(new byte[] { 0x30, (byte) 224 });
        } catch (Exception ignored) {
        }
        if (last == null || last.length < 8) {
            last = nfcA.transceive(new byte[] { 0x3A, (byte) 224, (byte) 225 }); // FAST_READ
        }
        if (last == null || last.length < 8) {
            throw new Exception(I18n.s("Lectura corta en páginas 224-225"));
        }
        System.arraycopy(last, 0, user, out, 8);
        return user;
    }

    /**
     * Writes the 888-byte user memory to a fresh NDEF-formatted NTAG216 and verifies it.
     * Pages 0..2 (UID) are left untouched. CC E1 10 6D 00 or E1 10 6F 00 is accepted;
     * for 6D we try to update it to 6F so standard NDEF stacks can see all 888 bytes.
     */
    public static void writeUserMemory(Tag tag, byte[] usermem) throws Exception {
        writeUserMemory(tag, usermem, null);
    }

    public static void writeUserMemory(Tag tag, byte[] usermem, CancelCheck cancel) throws Exception {
        if (usermem == null || usermem.length != CardFormat.USERMEM_LEN) {
            throw new Exception(I18n.s("Duplicado inválido (se esperaban 888 bytes)"));
        }
        NfcA nfcA = NfcA.get(tag);
        if (nfcA == null) throw new Exception(I18n.s("La tarjeta destino no soporta NfcA / NTAG216"));
        try {
            nfcA.connect();
            byte[] header = nfcA.transceive(new byte[] { 0x30, 0x00 });
            if (header == null || header.length < 16) {
                throw new Exception(I18n.s("No se pudo leer la cabecera de la tarjeta destino"));
            }
            if (!isNtag216Cc(header)) {
                throw new Exception(String.format(
                    I18n.s("La tarjeta destino no es una NTAG216 NDEF (CC %02X%02X%02X%02X)"),
                    header[12] & 0xFF, header[13] & 0xFF, header[14] & 0xFF,
                    header[15] & 0xFF));
            }
            if ((header[14] & 0xFF) == 0x6D) {
                writePage(nfcA, 3, new byte[] {
                    (byte) 0xE1, 0x10, 0x6F, 0x00
                }, cancel);
                byte[] updated = nfcA.transceive(new byte[] { 0x30, 0x00 });
                if (updated == null || updated.length < 16 || (updated[14] & 0xFF) != 0x6F) {
                    throw new Exception(I18n.s("No se pudo actualizar CC 6D -> 6F"));
                }
            }
            for (int i = 0; i < 222; i++) {
                checkCancel(cancel);
                int page = 4 + i;
                byte[] data = new byte[] {
                    usermem[i * 4], usermem[i * 4 + 1],
                    usermem[i * 4 + 2], usermem[i * 4 + 3]
                };
                writePage(nfcA, page, data, cancel);
            }
            byte[] verify = readUserMemoryConnected(nfcA, cancel);
            if (!Arrays.equals(verify, usermem)) {
                throw new Exception(I18n.s("La verificación falló: el contenido escrito no coincide"));
            }
            byte[] finalHeader = nfcA.transceive(new byte[] { 0x30, 0x00 });
            if (finalHeader == null || finalHeader.length < 16
                || (finalHeader[12] & 0xFF) != 0xE1 || (finalHeader[13] & 0xFF) != 0x10
                || (finalHeader[14] & 0xFF) != 0x6F || (finalHeader[15] & 0xFF) != 0x00) {
                throw new Exception(I18n.s("No se pudo actualizar CC 6D -> 6F"));
            }
        } finally {
            closeQuietly(nfcA);
        }
    }

    private static void writePage(NfcA nfcA, int page, byte[] data, CancelCheck cancel) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            checkCancel(cancel);
            try {
                byte[] cmd = new byte[] {
                    (byte) 0xA2, (byte) page, data[0], data[1], data[2], data[3]
                };
                byte[] resp = nfcA.transceive(cmd);
                if (resp != null && resp.length == 1 && (resp[0] & 0xFF) == 0x0A) {
                    Thread.sleep(8);
                    return;
                }
                last = new Exception(I18n.s("ACK inválido al escribir página ") + page
                    + (resp == null ? I18n.s(" (null)") : " (" + resp.length + I18n.s(" bytes)")));
            } catch (Exception e) {
                last = e;
            }
            Thread.sleep(12);
        }
        throw (last != null ? last : new Exception(I18n.s("WRITE falló en página ") + page));
    }

    private static void checkCancel(CancelCheck cancel) throws Exception {
        if (cancel != null && cancel.isCancelled()) {
            throw new Exception(I18n.s("Operación cancelada"));
        }
    }

    private static void closeQuietly(NfcA nfcA) {
        try {
            nfcA.close();
        } catch (Exception ignored) {
        }
    }
}
