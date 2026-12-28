package com.millaguie.creatureemitter;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Persistent quick-action shortcuts on the home screen. */
public final class QuickActions {
    private QuickActions() {}

    public static final String PREFS = "quick_actions_prefs";
    public static final String KEY_ACTIONS = "actions";
    public static final String DEFAULT_ACTION = "scan_card";
    public static final int MAX_ACTIONS = 3;

    public static final String SCAN_CARD = "scan_card";
    public static final String EMIT = "emit";
    public static final String VAULT = "vault";
    public static final String BACKUPS = "backups";
    public static final String REMIX = "remix";
    public static final String SEND_BACKUP = "send_backup";
    public static final String RECEIVE_BACKUP = "receive_backup";

    private static final String[] KEYS = {
        SCAN_CARD, EMIT, VAULT, BACKUPS, REMIX, SEND_BACKUP, RECEIVE_BACKUP
    };

    public static List<String> allKeys() {
        return new ArrayList<>(Arrays.asList(KEYS));
    }

    public static boolean isValid(String key) {
        for (String k : KEYS) if (k.equals(key)) return true;
        return false;
    }

    public static String label(Context context, String key) {
        if (SCAN_CARD.equals(key)) return I18n.s("Escanear tarjeta NFC");
        if (EMIT.equals(key)) return I18n.s("Emitir por NFC");
        if (VAULT.equals(key)) return I18n.s("Almacén local");
        if (BACKUPS.equals(key)) return I18n.s("Backups y transferencia");
        if (REMIX.equals(key)) return I18n.s("Crear backup remix");
        if (SEND_BACKUP.equals(key)) return I18n.s("Enviar backup NFC");
        if (RECEIVE_BACKUP.equals(key)) return I18n.s("Recibir backup NFC");
        return key;
    }

    public static String description(Context context, String key) {
        if (SCAN_CARD.equals(key)) return I18n.s("Abre Tarjetas físicas y empieza a escanear una tarjeta.");
        if (EMIT.equals(key)) return I18n.s("Abre la pantalla para emitir criaturas por NFC.");
        if (VAULT.equals(key)) return I18n.s("Abre el almacén local y la edición de criaturas.");
        if (BACKUPS.equals(key)) return I18n.s("Abre backups, remix y transferencia.");
        if (REMIX.equals(key)) return I18n.s("Abre directamente el creador de backup remix.");
        if (SEND_BACKUP.equals(key)) return I18n.s("Abre el selector para enviar un backup por NFC.");
        if (RECEIVE_BACKUP.equals(key)) return I18n.s("Empieza a recibir un backup por NFC.");
        return "";
    }

    public static List<String> load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_ACTIONS, null);
        if (raw == null) {
            List<String> defaults = new ArrayList<>();
            defaults.add(DEFAULT_ACTION);
            return defaults;
        }
        List<String> result = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String part : raw.split(",")) {
                String key = part.trim();
                if (!key.isEmpty() && isValid(key) && !result.contains(key)
                    && result.size() < MAX_ACTIONS) {
                    result.add(key);
                }
            }
        }
        return result;
    }

    public static void save(Context context, List<String> keys) {
        List<String> cleaned = new ArrayList<>();
        for (String key : keys) {
            if (isValid(key) && !cleaned.contains(key) && cleaned.size() < MAX_ACTIONS) {
                cleaned.add(key);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cleaned.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(cleaned.get(i));
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIONS, sb.toString()).apply();
    }

    public static Intent intentFor(Context context, String key) {
        if (SCAN_CARD.equals(key)) {
            return new Intent(context, CardsActivity.class)
                .putExtra(CardsActivity.EXTRA_START_SCAN, true);
        }
        if (EMIT.equals(key)) return new Intent(context, EmitActivity.class);
        if (VAULT.equals(key)) return new Intent(context, VaultActivity.class);
        if (BACKUPS.equals(key)) return new Intent(context, BackupActivity.class);
        if (REMIX.equals(key)) return new Intent(context, RemixActivity.class);
        if (SEND_BACKUP.equals(key)) {
            return new Intent(context, BackupActivity.class)
                .putExtra(BackupActivity.EXTRA_START_SEND, true);
        }
        if (RECEIVE_BACKUP.equals(key)) {
            return new Intent(context, BackupActivity.class)
                .putExtra(BackupActivity.EXTRA_START_RECEIVE, true);
        }
        return new Intent(context, MainActivity.class);
    }
}
