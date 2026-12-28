package com.millaguie.creatureemitter;

import android.graphics.Bitmap;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** One creature parsed from a journal backup or a physical NFC card. */
public final class CreatureEntry {
    public static final String ALPHABET =
        " ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-";

    public final String id;
    public final String name;
    public final String trait1;
    public final String trait2;
    public final String trait3;
    public final String typeName;
    public final int typeId;
    public final String eventIdHex;
    public static final int SIG_NONE = 0;
    public static final int SIG_VALID = 1;
    public static final int SIG_INVALID = 2;

    public final byte[] card;
    public final boolean verified;
    public final int signatureStatus;
    public final String sourceBackup;

    private Bitmap sprite;

    private CreatureEntry(String id, String name, String trait1, String trait2,
                          String trait3, int typeId, String eventIdHex,
                          byte[] card, boolean verified, String sourceBackup) {
        this.id = id;
        this.name = name;
        this.trait1 = trait1;
        this.trait2 = trait2;
        this.trait3 = trait3;
        this.typeId = typeId;
        this.typeName = Palettes.typeName(typeId);
        this.eventIdHex = eventIdHex;
        this.card = card;
        this.verified = verified;
        this.signatureStatus = hasEmptySignatureStatic(card)
            ? SIG_NONE : (verified ? SIG_VALID : SIG_INVALID);
        this.sourceBackup = sourceBackup;
    }

    public boolean isSignatureValid() {
        return signatureStatus == SIG_VALID;
    }

    public String signatureLabel() {
        if (signatureStatus == SIG_VALID) return I18n.s("FIRMA VÁLIDA ✓");
        if (signatureStatus == SIG_INVALID) return I18n.s("FIRMA INVÁLIDA");
        return I18n.s("SIN FIRMA");
    }

    public static CreatureEntry parse(String key, JSONObject entry, String sourceBackup) {
        if (entry == null) return null;
        try {
            String cardB64 = entry.optString("card", "");
            if (cardB64.isEmpty()) return null;
            byte[] decoded = Base64.decode(cardB64, Base64.DEFAULT);
            if (decoded == null || decoded.length < 858) return null;

            byte[] card = new byte[858];
            System.arraycopy(decoded, 0, card, 0, 858);

            int typeId = card[2] & 0xFF;
            if (typeId < 1 || typeId > 8) return null;
            int eventId = ((card[0] & 0xFF) << 8) | (card[1] & 0xFF);
            String eventHex = String.format("%04X", eventId);
            String cardId = String.format("%04X",
                ((card[3] & 0xFF) << 8) | (card[4] & 0xFF));
            String keyNorm = key != null ? key.trim().toUpperCase(Locale.ROOT) : "";
            if (!keyNorm.isEmpty() && !keyNorm.equals(cardId)) return null;
            String id = cardId;

            String name = decode6Bit(card, 731, 18, 24);
            String t1 = decode6Bit(card, 749, 12, 16);
            String t2 = decode6Bit(card, 761, 12, 16);
            String t3 = decode6Bit(card, 773, 12, 16);
            boolean emptySig = hasEmptySignatureStatic(card);
            boolean verified = !emptySig && EcdsaP192.verifyCached(card);

            return new CreatureEntry(id, name, t1, t2, t3, typeId, eventHex,
                card, verified, sourceBackup);
        } catch (Exception e) {
            return null;
        }
    }

    public static String decode6Bit(byte[] data, int offset, int byteCount, int charCount) {
        StringBuilder sb = new StringBuilder(charCount);
        int bitBuffer = 0;
        int bitsInBuffer = 0;
        int index = 0;
        for (int i = 0; i < byteCount && index < charCount; i++) {
            bitBuffer |= (data[offset + i] & 0xFF) << bitsInBuffer;
            bitsInBuffer += 8;
            while (bitsInBuffer >= 6 && index < charCount) {
                int charIndex = bitBuffer & 0x3F;
                bitBuffer >>>= 6;
                bitsInBuffer -= 6;
                sb.append(charIndex < ALPHABET.length()
                    ? ALPHABET.charAt(charIndex) : '?');
                index++;
            }
        }
        return sb.toString().trim();
    }

    public static String secretOfCard(byte[] card) {
        if (card == null || card.length < 809) return "";
        int end = 785;
        while (end < 809 && card[end] != 0) end++;
        byte[] bytes = new byte[end - 785];
        System.arraycopy(card, 785, bytes, 0, bytes.length);
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    public String getSecret() {
        return secretOfCard(card);
    }

    /** True when bytes 809..856 are all zero (journal backups strip the signature). */
    public boolean hasEmptySignature() {
        return hasEmptySignatureStatic(card);
    }

    public static boolean hasEmptySignatureStatic(byte[] card) {
        if (card == null) return true;
        for (int i = 809; i < 857 && i < card.length; i++) {
            if (card[i] != 0) return false;
        }
        return true;
    }

    /** Build an entry from an 858-byte card payload read from a physical card. */
    public static CreatureEntry fromRawCard(byte[] raw, boolean verified, String sourceBackup) {
        if (raw == null || raw.length < 858) return null;
        byte[] card = Arrays.copyOf(raw, 858);
        int typeId = card[2] & 0xFF;
        if (typeId < 1 || typeId > 8) return null;
        int eventId = ((card[0] & 0xFF) << 8) | (card[1] & 0xFF);
        String eventHex = String.format("%04X", eventId);
        String id = String.format("%04X",
            ((card[3] & 0xFF) << 8) | (card[4] & 0xFF));
        String name = decode6Bit(card, 731, 18, 24);
        String t1 = decode6Bit(card, 749, 12, 16);
        String t2 = decode6Bit(card, 761, 12, 16);
        String t3 = decode6Bit(card, 773, 12, 16);
        boolean emptySig = hasEmptySignatureStatic(card);
        boolean actualVerified = !emptySig && (verified || EcdsaP192.verifyCached(card));
        return new CreatureEntry(id, name, t1, t2, t3, typeId, eventHex,
            card, actualVerified, sourceBackup);
    }

    public synchronized Bitmap getSpriteBitmap() {
        if (sprite != null) return sprite;
        int[] palette = Palettes.get(typeId);
        int[] pixels = new int[38 * 38];
        for (int i = 0; i < 722; i++) {
            int b = card[9 + i] & 0xFF;
            pixels[i * 2] = palette[(b >> 4) & 0x0F];
            pixels[i * 2 + 1] = palette[b & 0x0F];
        }
        Bitmap bitmap = Bitmap.createBitmap(38, 38, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, 38, 0, 0, 38, 38);
        sprite = bitmap;
        return sprite;
    }

    public String displayName() {
        return name == null || name.isEmpty() ? I18n.s("(sin nombre)") : name;
    }
}
