package com.millaguie.creatureemitter;

import android.nfc.Tag;
import android.nfc.tech.NfcA;

import java.util.Arrays;

/** Raw NTAG216 Type 2 read/write over NfcA (READ 0x30 / WRITE 0xA2). */
public final class NfcCardIo {
    private NfcCardIo() {}

    /** Reads pages 4..225 (888 bytes) from an NTAG216, including TLV, NDEF and signature. */
    public static byte[] readUserMemory(Tag tag) throws Exception {
        NfcA nfcA = NfcA.get(tag);
        if (nfcA == null) throw new Exception("La tarjeta no soporta NfcA / NTAG216");
        try {
            nfcA.connect();
            byte[] header = nfcA.transceive(new byte[] { 0x30, 0x00 });
            if (header == null || header.length < 16) {
                throw new Exception("No se pudo leer la cabecera de la tarjeta");
            }
            int b0 = header[12] & 0xFF;
            int b1 = header[13] & 0xFF;
            int b2 = header[14] & 0xFF;
            if (b0 != 0xE1 || (b1 >> 4) != 1 || b2 != 0x6F) {
                throw new Exception(String.format(
                    "La tarjeta no es una NTAG216 NDEF (CC %02X%02X%02X%02X)",
                    b0, b1, b2, header[15] & 0xFF));
            }
            return readUserMemoryConnected(nfcA);
        } finally {
            closeQuietly(nfcA);
        }
    }

    private static byte[] readUserMemoryConnected(NfcA nfcA) throws Exception {
        byte[] user = new byte[CardFormat.USERMEM_LEN];
        int out = 0;
        for (int page = 4; page <= 220; page += 4) {
            byte[] resp = nfcA.transceive(new byte[] { 0x30, (byte) page });
            if (resp == null || resp.length < 16) {
                throw new Exception("Lectura corta en página " + page);
            }
            System.arraycopy(resp, 0, user, out, 16);
            out += 16;
        }
        // Pages 224..225: READ returns 16 bytes (pages 224..227); take the first 8.
        byte[] last = null;
        try {
            last = nfcA.transceive(new byte[] { 0x30, (byte) 224 });
        } catch (Exception ignored) {
        }
        if (last == null || last.length < 8) {
            last = nfcA.transceive(new byte[] { 0x3A, (byte) 224, (byte) 225 }); // FAST_READ
        }
        if (last == null || last.length < 8) {
            throw new Exception("Lectura corta en páginas 224-225");
        }
        System.arraycopy(last, 0, user, out, 8);
        return user;
    }

    /**
     * Writes the 888-byte user memory to a fresh NDEF-formatted NTAG216 and verifies it.
     * Pages 0..2 (UID) are left untouched; page 3 (CC) must already be NTAG216.
     */
    public static void writeUserMemory(Tag tag, byte[] usermem) throws Exception {
        if (usermem == null || usermem.length != CardFormat.USERMEM_LEN) {
            throw new Exception("Duplicado inválido (se esperaban 888 bytes)");
        }
        NfcA nfcA = NfcA.get(tag);
        if (nfcA == null) throw new Exception("La tarjeta destino no soporta NfcA / NTAG216");
        try {
            nfcA.connect();
            byte[] header = null;
            try {
                header = nfcA.transceive(new byte[] { 0x30, 0x00 });
            } catch (Exception ignored) {
            }
            if (header != null && header.length >= 16) {
                int b0 = header[12] & 0xFF;
                int b1 = header[13] & 0xFF;
                int b2 = header[14] & 0xFF;
                if (b0 != 0xE1 || (b1 >> 4) != 1 || b2 != 0x6F) {
                    throw new Exception(String.format(
                        "La tarjeta destino no es una NTAG216 NDEF (CC %02X%02X%02X%02X)",
                        b0, b1, b2, header[15] & 0xFF));
                }
            }
            for (int i = 0; i < 222; i++) {
                int page = 4 + i;
                byte[] cmd = new byte[] {
                    (byte) 0xA2, (byte) page,
                    usermem[i * 4], usermem[i * 4 + 1],
                    usermem[i * 4 + 2], usermem[i * 4 + 3]
                };
                nfcA.transceive(cmd);
                try {
                    Thread.sleep(3);
                } catch (InterruptedException ignored) {
                }
            }
            byte[] verify = readUserMemoryConnected(nfcA);
            if (!Arrays.equals(verify, usermem)) {
                throw new Exception("La verificación falló: el contenido escrito no coincide");
            }
        } finally {
            closeQuietly(nfcA);
        }
    }

    private static void closeQuietly(NfcA nfcA) {
        try {
            nfcA.close();
        } catch (Exception ignored) {
        }
    }
}
