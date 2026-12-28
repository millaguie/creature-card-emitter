package com.millaguie.creatureemitter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Compression, CRC32 and protocol constants for NFC backup transfer. */
public final class BackupCodec {
    private BackupCodec() {}

    // "CEM\0\1" custom HCE AID for Creature Emitter backups.
    public static final byte[] AID = new byte[] {
        (byte) 0xF0, 0x43, 0x45, 0x4D, 0x00, 0x01
    };
    public static final int INS_AUTH = 0x05;
    public static final int INS_GET_META = 0x10;
    public static final int INS_READ_CHUNK = 0x20;
    public static final int INS_STOP = 0x30;
    public static final int CHUNK_SIZE = 240;
    public static final int META_LEN = 11;
    public static final int PROTOCOL_VERSION = 2;

    public static byte[] compress(String text) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(bos);
        try {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
            gz.finish();
        } finally {
            gz.close();
        }
        return bos.toByteArray();
    }

    public static String decompress(byte[] gz) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz));
        try {
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > 16 * 1024 * 1024) throw new Exception(I18n.s("Backup descomprimido demasiado grande"));
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public static int crc32(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return (int) crc.getValue();
    }
}
