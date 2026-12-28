package com.millaguie.creatureemitter;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import android.util.Log;

import java.nio.charset.StandardCharsets;

/**
 * Minimal NFC Forum Type 4 Tag (NDEF) emulation over ISO-DEP / HCE.
 * It exposes one external NDEF record "mysteryhack.com:cc1" with an 858-byte
 * creature payload.
 */
public class NdefHceService extends HostApduService {
    private static final String TAG = "CreatureEmitterHce";
    private static final byte[] AID_V2 = hex("D2760000850101");
    private static final byte[] AID_V1 = hex("D2760000850100");
    private static final byte[] TYPE = "mysteryhack.com:cc1".getBytes(StandardCharsets.US_ASCII);
    private static final int PAYLOAD_LEN = 858;

    // NFC Forum Type 4 Tag Capability Container (15 bytes)
    private static final byte[] CC_FILE = new byte[] {
        0x00, 0x0F,                         // CCLEN = 15
        0x20,                               // mapping version 2.0
        0x00, (byte) 0xFF,                   // MLe = 255
        0x00, (byte) 0xFF,                   // MLc = 255
        0x04, 0x06,                          // NDEF File Control TLV
        (byte) 0xE1, 0x04,                   // NDEF file ID
        0x04, 0x00,                          // max NDEF file size = 1024
        0x00, 0x00                           // read / write access: free
    };

    private int selectedFile = 0; // 0 none, 1 CC (E103), 2 NDEF (E104)
    private byte[] ndefFile;

    @Override
    public byte[] processCommandApdu(byte[] apdu, Bundle extras) {
        if (apdu == null || apdu.length < 4) {
            Log.w(TAG, "APDU nulo/corto");
            return sw(0x6F00);
        }
        Log.d(TAG, "APDU " + toHex(apdu));
        int cla = apdu[0] & 0xFF;
        int ins = apdu[1] & 0xFF;
        if (cla == 0x00 && ins == 0xA4) return handleSelect(apdu);
        if (cla == 0x00 && ins == 0xB0) return handleReadBinary(apdu);
        if (cla == 0x00 && ins == 0xD6) return sw(0x6982); // read-only
        Log.w(TAG, "INS no soportada: " + ins);
        return sw(0x6D00);
    }

    private byte[] handleSelect(byte[] apdu) {
        int p1 = apdu[2] & 0xFF;
        int lc = apdu.length > 4 ? (apdu[4] & 0xFF) : 0;
        if (p1 == 0x04) { // select by DF name / AID
            if (apdu.length >= 5 + lc &&
                (matches(apdu, 5, lc, AID_V2) || matches(apdu, 5, lc, AID_V1))) {
                selectedFile = 0;
                ndefFile = null;
                return sw(0x9000);
            }
            return sw(0x6A82);
        }
        if (lc == 2 && apdu.length >= 7) { // select EF by file ID
            int fid = ((apdu[5] & 0xFF) << 8) | (apdu[6] & 0xFF);
            if (fid == 0xE103) {
                selectedFile = 1;
                ndefFile = null;
                return sw(0x9000);
            }
            if (fid == 0xE104) {
                selectedFile = 2;
                ndefFile = buildNdefFile(CardEmulator.getPayload());
                return sw(0x9000);
            }
            return sw(0x6A82);
        }
        return sw(0x6A82);
    }

    private byte[] handleReadBinary(byte[] apdu) {
        byte[] file;
        if (selectedFile == 1) {
            file = CC_FILE;
        } else if (selectedFile == 2) {
            if (ndefFile == null) ndefFile = buildNdefFile(CardEmulator.getPayload());
            file = ndefFile;
        } else {
            return sw(0x6985);
        }

        int offset = ((apdu[2] & 0x7F) << 8) | (apdu[3] & 0xFF);
        int le = apdu.length >= 5 ? (apdu[4] & 0xFF) : 256;
        if (le == 0) le = 256;
        if (offset >= file.length) return sw(0x6B00);

        int n = Math.min(le, file.length - offset);
        byte[] response = new byte[n + 2];
        System.arraycopy(file, offset, response, 0, n);
        response[n] = (byte) 0x90;
        response[n + 1] = 0x00;

        if (selectedFile == 2 && offset + n >= file.length) {
            CardEmulator.markReadComplete();
        }
        return response;
    }

    private static byte[] buildNdefFile(byte[] payload) {
        if (payload == null || payload.length < PAYLOAD_LEN) {
            Log.w(TAG, "buildNdefFile: payload vacío o inválido ("
                + (payload == null ? "null" : payload.length) + ")");
            return new byte[] { 0x00, 0x00 }; // empty NDEF message (NLEN = 0)
        }
        int msgLen = 6 + TYPE.length + PAYLOAD_LEN; // long NDEF record
        byte[] file = new byte[2 + msgLen];
        file[0] = (byte) ((msgLen >> 8) & 0xFF);
        file[1] = (byte) (msgLen & 0xFF);
        int p = 2;
        file[p++] = (byte) 0xC4;             // MB | ME | TNF external
        file[p++] = (byte) TYPE.length;      // 0x13
        file[p++] = (byte) ((PAYLOAD_LEN >> 24) & 0xFF);
        file[p++] = (byte) ((PAYLOAD_LEN >> 16) & 0xFF);
        file[p++] = (byte) ((PAYLOAD_LEN >> 8) & 0xFF);
        file[p++] = (byte) (PAYLOAD_LEN & 0xFF);
        System.arraycopy(TYPE, 0, file, p, TYPE.length);
        p += TYPE.length;
        System.arraycopy(payload, 0, file, p, PAYLOAD_LEN);
        return file;
    }

    private static boolean matches(byte[] apdu, int off, int len, byte[] aid) {
        if (len != aid.length || apdu.length < off + len) return false;
        for (int i = 0; i < len; i++) {
            if (apdu[off + i] != aid[i]) return false;
        }
        return true;
    }

    private static byte[] sw(int value) {
        return new byte[] { (byte) ((value >> 8) & 0xFF), (byte) (value & 0xFF) };
    }

    private static byte[] hex(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(String.format("%02X", b & 0xFF));
        return sb.toString();
    }

    @Override
    public void onDeactivated(int reason) {
        Log.d(TAG, "onDeactivated reason=" + reason);
        selectedFile = 0;
        ndefFile = null;
        CardEmulator.notifyDeactivated(reason);
    }
}
