package com.millaguie.creatureemitter;

import java.nio.charset.StandardCharsets;

/** Converts between the 858-byte creature payload and the 888-byte NTAG216 user memory. */
public final class CardFormat {
    private CardFormat() {}

    public static final String CARD_TYPE = "mysteryhack.com:cc1";
    public static final int PAYLOAD_LEN = 858;
    public static final int USERMEM_LEN = 888;

    /** Builds TLV + extended NDEF record + terminator (888 bytes). Signature is kept as-is. */
    public static byte[] wrapPayload(byte[] payload) throws Exception {
        if (payload == null || payload.length != PAYLOAD_LEN) {
            throw new Exception(I18n.s("payload de criatura inválido (se esperaban 858 bytes)"));
        }
        byte[] type = CARD_TYPE.getBytes(StandardCharsets.US_ASCII);
        // 3-byte TLV header + NDEF message (6+19+858) + 1-byte terminator = 888
        int msgLen = 6 + type.length + PAYLOAD_LEN;
        byte[] out = new byte[USERMEM_LEN];
        int p = 0;
        out[p++] = 0x03;             // NDEF TLV
        out[p++] = (byte) 0xFF;      // extended length
        out[p++] = (byte) ((msgLen >> 8) & 0xFF);
        out[p++] = (byte) (msgLen & 0xFF);
        out[p++] = (byte) 0xC4;      // MB | ME | TNF external
        out[p++] = (byte) type.length;
        out[p++] = (byte) ((PAYLOAD_LEN >> 24) & 0xFF);
        out[p++] = (byte) ((PAYLOAD_LEN >> 16) & 0xFF);
        out[p++] = (byte) ((PAYLOAD_LEN >> 8) & 0xFF);
        out[p++] = (byte) (PAYLOAD_LEN & 0xFF);
        System.arraycopy(type, 0, out, p, type.length);
        p += type.length;
        System.arraycopy(payload, 0, out, p, PAYLOAD_LEN);
        p += PAYLOAD_LEN;
        out[p] = (byte) 0xFE;        // terminator TLV
        return out;
    }

    /** Extracts the 858-byte payload from the 888-byte NTAG216 user memory. */
    public static byte[] extractPayload(byte[] usermem) throws Exception {
        if (usermem == null || usermem.length < USERMEM_LEN) {
            throw new Exception(I18n.s("memoria de usuario incompleta"));
        }
        int pos = 0;
        while (pos < usermem.length) {
            int tag = usermem[pos++] & 0xFF;
            if (tag == 0xFE) break;
            if (tag == 0x00) continue; // NULL TLV
            if (pos >= usermem.length) break;
            int len = usermem[pos++] & 0xFF;
            if (len == 0xFF) {
                if (pos + 2 > usermem.length) throw new Exception(I18n.s("TLV largo incompleto"));
                len = ((usermem[pos] & 0xFF) << 8) | (usermem[pos + 1] & 0xFF);
                pos += 2;
            }
            if (pos + len > usermem.length) throw new Exception(I18n.s("TLV excede la memoria"));
            if (tag == 0x03) return parseNdefRecord(usermem, pos, len);
            pos += len;
        }
        throw new Exception(I18n.s("No se encontró TLV NDEF (0x03)"));
    }

    private static byte[] parseNdefRecord(byte[] data, int off, int len) throws Exception {
        int end = off + len;
        int pos = off;
        if (pos + 2 > end) throw new Exception(I18n.s("NDEF demasiado corto"));
        int header = data[pos++] & 0xFF;
        int typeLen = data[pos++] & 0xFF;
        int payloadLen;
        if ((header & 0x10) != 0) {
            if (pos + 1 > end) throw new Exception(I18n.s("NDEF SR incompleto"));
            payloadLen = data[pos++] & 0xFF;
        } else {
            if (pos + 4 > end) throw new Exception(I18n.s("NDEF largo incompleto"));
            payloadLen = ((data[pos] & 0xFF) << 24)
                | ((data[pos + 1] & 0xFF) << 16)
                | ((data[pos + 2] & 0xFF) << 8)
                | (data[pos + 3] & 0xFF);
            pos += 4;
        }
        int idLen = 0;
        if ((header & 0x08) != 0) {
            if (pos + 1 > end) throw new Exception(I18n.s("NDEF IL incompleto"));
            idLen = data[pos++] & 0xFF;
        }
        if ((header & 0x07) != 0x04) throw new Exception(I18n.s("NDEF no es de tipo externo"));
        if (pos + typeLen + idLen > end) throw new Exception(I18n.s("NDEF type/id fuera de rango"));
        String type = new String(data, pos, typeLen, StandardCharsets.US_ASCII);
        pos += typeLen + idLen;
        if (!CARD_TYPE.equals(type)) {
            throw new Exception(I18n.s("Tipo NDEF no compatible: ") + type);
        }
        if (payloadLen != PAYLOAD_LEN || pos + payloadLen > end) {
            throw new Exception(I18n.s("Payload NDEF inválido: ") + payloadLen);
        }
        byte[] payload = new byte[PAYLOAD_LEN];
        System.arraycopy(data, pos, payload, 0, PAYLOAD_LEN);
        return payload;
    }
}
