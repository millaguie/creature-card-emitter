package com.millaguie.creatureemitter;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import android.util.Log;

import java.util.Arrays;

/** HCE service that serves one compressed backup in chunks to another Creature Emitter. */
public class BackupHceService extends HostApduService {
    private static final String TAG = "CreatureEmitterBackup";

    private static volatile byte[] transferData;
    private static volatile int transferCrc;
    private static volatile int transferCode;
    private static volatile String transferName;
    private static volatile int transferGeneration;
    private int seenGeneration = -1;
    private boolean authorized = false;
    private int authFailures = 0;

    public static synchronized void setTransfer(byte[] data, int crc, String name, int code) {
        transferData = data == null ? null : Arrays.copyOf(data, data.length);
        transferCrc = crc;
        transferCode = code;
        transferName = name;
        transferGeneration++;
    }

    public static synchronized void clearTransfer() {
        transferData = null;
        transferCrc = 0;
        transferCode = 0;
        transferName = null;
        transferGeneration++;
    }

    private void syncGeneration() {
        if (seenGeneration != transferGeneration) {
            seenGeneration = transferGeneration;
            authorized = false;
            authFailures = 0;
        }
    }

    @Override
    public byte[] processCommandApdu(byte[] apdu, Bundle extras) {
        syncGeneration();
        if (apdu == null || apdu.length < 4) return sw(0x6F00);
        int cla = apdu[0] & 0xFF;
        int ins = apdu[1] & 0xFF;
        int p1 = apdu[2] & 0xFF;
        int p2 = apdu[3] & 0xFF;

        if (cla == 0x00 && ins == 0xA4) {
            int lc = apdu.length > 4 ? (apdu[4] & 0xFF) : 0;
            if (p1 == 0x04 && lc == BackupCodec.AID.length
                && apdu.length >= 5 + lc && matches(apdu, 5, BackupCodec.AID)) {
                authorized = false;
                return sw(0x9000);
            }
            return sw(0x6A82);
        }
        if (cla == 0x80) {
            if (ins == BackupCodec.INS_AUTH) {
                if (transferData == null) return sw(0x6A82);
                if (authFailures >= 5) return sw(0x6983);
                if (apdu.length < 9 || (apdu[4] & 0xFF) != 4) return sw(0x6700);
                int entered = ((apdu[5] & 0xFF) << 24) | ((apdu[6] & 0xFF) << 16)
                    | ((apdu[7] & 0xFF) << 8) | (apdu[8] & 0xFF);
                if (entered == transferCode) {
                    authorized = true;
                    authFailures = 0;
                    return sw(0x9000);
                }
                authFailures++;
                return sw(0x6982);
            }
            if (ins == BackupCodec.INS_GET_META) {
                byte[] data = transferData;
                if (data == null) return sw(0x6A82);
                if (!authorized) return sw(0x6982);
                int crc = transferCrc;
                byte[] resp = new byte[BackupCodec.META_LEN + 2];
                resp[0] = (byte) BackupCodec.PROTOCOL_VERSION;
                int len = data.length;
                resp[1] = (byte) ((len >> 24) & 0xFF);
                resp[2] = (byte) ((len >> 16) & 0xFF);
                resp[3] = (byte) ((len >> 8) & 0xFF);
                resp[4] = (byte) (len & 0xFF);
                resp[5] = (byte) ((crc >> 24) & 0xFF);
                resp[6] = (byte) ((crc >> 16) & 0xFF);
                resp[7] = (byte) ((crc >> 8) & 0xFF);
                resp[8] = (byte) (crc & 0xFF);
                resp[9] = 0;
                resp[10] = 0;
                resp[11] = (byte) 0x90;
                resp[12] = 0x00;
                Log.d(TAG, "GET_META len=" + len + " crc=" + crc);
                return resp;
            }
            if (ins == BackupCodec.INS_READ_CHUNK) {
                byte[] data = transferData;
                if (data == null) return sw(0x6A82);
                if (!authorized) return sw(0x6982);
                int index = (p1 << 8) | p2;
                int offset = index * BackupCodec.CHUNK_SIZE;
                if (offset < 0 || offset >= data.length) return sw(0x6B00);
                int n = Math.min(BackupCodec.CHUNK_SIZE, data.length - offset);
                byte[] resp = new byte[n + 2];
                System.arraycopy(data, offset, resp, 0, n);
                resp[n] = (byte) 0x90;
                resp[n + 1] = 0x00;
                return resp;
            }
            if (ins == BackupCodec.INS_STOP) {
                if (!authorized) return sw(0x6982);
                Log.d(TAG, "STOP (name=" + transferName + ")");
                clearTransfer();
                return sw(0x9000);
            }
        }
        Log.w(TAG, "APDU no soportada: " + toHex(apdu));
        return sw(0x6D00);
    }

    private static boolean matches(byte[] apdu, int off, byte[] aid) {
        if (apdu.length < off + aid.length) return false;
        for (int i = 0; i < aid.length; i++) {
            if (apdu[off + i] != aid[i]) return false;
        }
        return true;
    }

    private static byte[] sw(int value) {
        return new byte[] { (byte) ((value >> 8) & 0xFF), (byte) (value & 0xFF) };
    }

    private static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(String.format("%02X", b & 0xFF));
        return sb.toString();
    }

    @Override
    public void onDeactivated(int reason) {
        authorized = false;
    }
}
