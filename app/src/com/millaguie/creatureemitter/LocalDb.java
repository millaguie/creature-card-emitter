package com.millaguie.creatureemitter;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** SQLite storage for local cards and saved player identities. */
public final class LocalDb extends SQLiteOpenHelper {
    private static final String TAG = "CreatureEmitterDb";
    private static final String DB_NAME = "creature_emitter.db";
    private static final int DB_VERSION = 1;
    private static volatile LocalDb instance;

    public static LocalDb get(Context context) {
        if (instance == null) {
            synchronized (LocalDb.class) {
                if (instance == null) instance = new LocalDb(context.getApplicationContext());
            }
        }
        return instance;
    }

    private LocalDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE cards ("
            + "id TEXT PRIMARY KEY,"
            + "card BLOB NOT NULL,"
            + "verified INTEGER NOT NULL,"
            + "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE identities ("
            + "identity_key TEXT PRIMARY KEY,"
            + "custom_name TEXT NOT NULL,"
            + "player_json TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        for (int v = oldVersion + 1; v <= newVersion; v++) {
            if (v == 1) onCreate(db);
            // Future schema versions: add explicit non-destructive migrations here.
        }
    }

    /** One-time migration from the old JSON files in filesDir. */
    public void migrateLegacyJson(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("local_db", Context.MODE_PRIVATE);
        if (prefs.getBoolean("legacy_migrated", false)) return;
        try {
            File localFile = new File(context.getFilesDir(), "local_store.json");
            if (localFile.exists()) {
                JSONObject root = new JSONObject(new String(readFile(localFile), StandardCharsets.UTF_8));
                JSONObject creatures = root.optJSONObject("creatures");
                if (creatures != null) upsertCards(creatures);
                localFile.renameTo(new File(context.getFilesDir(), "local_store.json.migrated"));
            }
            File identitiesFile = new File(context.getFilesDir(), "identities.json");
            if (identitiesFile.exists()) {
                JSONObject root = new JSONObject(new String(readFile(identitiesFile), StandardCharsets.UTF_8));
                JSONObject ids = root.optJSONObject("identities");
                if (ids != null) saveIdentities(ids);
                identitiesFile.renameTo(new File(context.getFilesDir(), "identities.json.migrated"));
            }
            prefs.edit().putBoolean("legacy_migrated", true).apply();
        } catch (Exception e) {
            Log.w(TAG, "Error migrando JSON a SQLite", e);
        }
    }

    public JSONObject loadLocalCreatures() {
        JSONObject result = new JSONObject();
        Cursor c = null;
        try {
            c = getReadableDatabase().query("cards",
                new String[] { "id", "card", "verified" }, null, null, null, null, "id");
            while (c.moveToNext()) {
                try {
                    String id = c.getString(0);
                    byte[] card = c.getBlob(1);
                    boolean verified = c.getInt(2) != 0;
                    JSONObject entry = new JSONObject();
                    entry.put("card", Base64.encodeToString(card, Base64.NO_WRAP));
                    entry.put("verified", verified);
                    result.put(id, entry);
                } catch (Exception rowError) {
                    Log.w(TAG, "Fila de tarjeta corrupta omitida", rowError);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error leyendo tarjetas locales", e);
            throw new RuntimeException("Could not read local cards", e);
        } finally {
            if (c != null) c.close();
        }
        return result;
    }

    public void upsertCard(String id, byte[] card, boolean verified) {
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("card", card);
        cv.put("verified", verified ? 1 : 0);
        cv.put("updated_at", System.currentTimeMillis());
        long row = getWritableDatabase().insertWithOnConflict("cards", null, cv,
            SQLiteDatabase.CONFLICT_REPLACE);
        if (row == -1) throw new RuntimeException("Could not write card");
    }

    /** entries: id -> { "card": base64, "verified": bool }. */
    public void upsertCards(JSONObject entries) {
        if (entries == null || entries.length() == 0) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Iterator<String> it = entries.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject e = entries.optJSONObject(id);
                if (e == null) continue;
                String b64 = e.optString("card", "");
                if (b64.isEmpty()) continue;
                byte[] card = Base64.decode(b64, Base64.DEFAULT);
                ContentValues cv = new ContentValues();
                cv.put("id", id);
                cv.put("card", card);
                cv.put("verified", e.optBoolean("verified", false) ? 1 : 0);
                cv.put("updated_at", System.currentTimeMillis());
                long row = db.insertWithOnConflict("cards", null, cv,
                    SQLiteDatabase.CONFLICT_REPLACE);
                if (row == -1) throw new RuntimeException("Could not write card");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** identities: identity_key -> { "name": customName, "player": {...} }. */
    public JSONObject loadIdentities() {
        JSONObject result = new JSONObject();
        Cursor c = null;
        try {
            c = getReadableDatabase().query("identities",
                new String[] { "identity_key", "custom_name", "player_json" },
                null, null, null, null, "identity_key");
            while (c.moveToNext()) {
                try {
                    String key = c.getString(0);
                    String name = c.getString(1);
                    JSONObject player = new JSONObject(c.getString(2));
                    JSONObject entry = new JSONObject();
                    entry.put("name", name);
                    entry.put("player", player);
                    result.put(key, entry);
                } catch (Exception rowError) {
                    Log.w(TAG, "Fila de identidad corrupta omitida", rowError);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error leyendo identidades", e);
            throw new RuntimeException("Could not read identities", e);
        } finally {
            if (c != null) c.close();
        }
        return result;
    }

    public void saveIdentity(String key, String customName, JSONObject player) {
        ContentValues cv = new ContentValues();
        cv.put("identity_key", key);
        cv.put("custom_name", customName == null ? "" : customName);
        cv.put("player_json", player != null ? player.toString() : "{}");
        long row = getWritableDatabase().insertWithOnConflict("identities", null, cv,
            SQLiteDatabase.CONFLICT_REPLACE);
        if (row == -1) throw new RuntimeException("Could not write identity");
    }

    public void saveIdentities(JSONObject identities) {
        if (identities == null || identities.length() == 0) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Iterator<String> it = identities.keys();
            while (it.hasNext()) {
                String key = it.next();
                JSONObject stored = identities.optJSONObject(key);
                if (stored == null) continue;
                JSONObject player = stored.optJSONObject("player");
                if (player == null) continue;
                ContentValues cv = new ContentValues();
                cv.put("identity_key", key);
                cv.put("custom_name", stored.optString("name", ""));
                cv.put("player_json", player.toString());
                long row = db.insertWithOnConflict("identities", null, cv,
                    SQLiteDatabase.CONFLICT_REPLACE);
                if (row == -1) throw new RuntimeException("Could not write identity");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static byte[] readFile(File file) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
