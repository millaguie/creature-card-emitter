package com.millaguie.creatureemitter;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** In-memory state shared by the activities and the HCE service. */
public final class AppState {
    private static final String TAG = "CreatureEmitter";
    private static final String PREFS = "emitter_state";
    private static final String KEY_URIS = "backup_uris";
    private static final String LOCAL_STORE_FILE = "local_store.json";
    private static final String IDENTITIES_FILE = "identities.json";

    private static final AppState INSTANCE = new AppState();
    public static AppState get() { return INSTANCE; }

    public final List<LoadedBackup> backups = new ArrayList<>();
    public final LinkedHashMap<String, CreatureEntry> creatures = new LinkedHashMap<>();
    public final List<Identity> identities = new ArrayList<>();
    public final List<String> loadErrors = new ArrayList<>();

    public String currentCreatureId;
    public boolean queueMode = false;

    private boolean loaded = false;
    private boolean loading = false;
    private String storageError;
    private List<CreatureEntry> sortedCache;
    private final List<Runnable> listeners = new ArrayList<>();
    private JSONObject localCreatures = new JSONObject();
    private final Set<String> localIds = new HashSet<>();
    private JSONObject savedIdentities = new JSONObject();

    private AppState() {}

    /** Loads persisted backups, local vault and identities once per process. */
    public synchronized void ensureLoaded(Context context) {
        if (loaded) return;
        if (loading) {
            while (loading) {
                try { wait(); } catch (InterruptedException ignored) {}
            }
            if (loaded) return;
        }
        loading = true;
        try {
            reloadFromPrefs(context);
            loaded = true;
        } finally {
            loading = false;
            notifyAll();
        }
    }

    /** Loads persisted state on a background thread and invokes onDone on that thread. */
    public void ensureLoadedAsync(final Context context, final Runnable onDone) {
        synchronized (this) {
            if (loaded) {
                if (onDone != null) onDone.run();
                return;
            }
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                ensureLoaded(context.getApplicationContext());
                if (onDone != null) onDone.run();
            }
        }, "CreatureEmitterLoad");
        t.start();
    }

    public synchronized boolean isLoaded() { return loaded; }

    public synchronized List<LoadedBackup> getBackupsSnapshot() {
        return new ArrayList<>(backups);
    }

    public synchronized List<Identity> getIdentitiesSnapshot() {
        return new ArrayList<>(identities);
    }

    public synchronized List<String> getLoadErrorsSnapshot() {
        List<String> result = new ArrayList<>(loadErrors);
        if (storageError != null) result.add(storageError);
        return result;
    }

    public synchronized int backupCount() { return backups.size(); }
    public synchronized int creatureCount() { return creatures.size(); }
    public synchronized int identityCount() { return identities.size(); }
    public synchronized boolean hasCreatures() { return !creatures.isEmpty(); }
    public synchronized boolean hasCreature(String id) { return creatures.containsKey(id); }

    public List<String> loadFromUris(Context context, List<Uri> inputUris) {
        ContentResolver cr = context.getContentResolver();
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (Uri u : inputUris) if (u != null) unique.add(u.toString());

        List<LoadedBackup> parsed = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (String uriString : unique) {
            Uri uri = Uri.parse(uriString);
            String name = displayName(cr, uri);
            try (InputStream in = cr.openInputStream(uri)) {
                if (in == null) throw new Exception(I18n.s("no se pudo abrir el archivo"));
                String text = new String(readAll(in), StandardCharsets.UTF_8);
                parsed.add(LoadedBackup.parse(uriString, name, text));
            } catch (Exception e) {
                String msg = name + ": " + (e.getMessage() != null ? e.getMessage() : e.toString());
                errors.add(msg);
                Log.w(TAG, "No se pudo cargar backup " + uriString, e);
            }
        }

        synchronized (this) {
            backups.clear();
            backups.addAll(parsed);
            loadErrors.clear();
            loadErrors.addAll(errors);
            creatures.clear();
            identities.clear();
            currentCreatureId = null;
            sortedCache = null;
            loadLocalStoreLocked(context);
            loadIdentitiesLocked(context);
            savePrefs(context, unique);
            mergeIdentitiesFromBackupsLocked(context);
            rebuildInternal();
            notifyListeners();
            return new ArrayList<>(loadErrors);
        }
    }

    public synchronized List<String> reloadFromPrefs(Context context) {
        loadLocalStoreLocked(context);
        loadIdentitiesLocked(context);
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_URIS, null);
        List<Uri> uris = new ArrayList<>();
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String s = arr.optString(i, "");
                    if (!s.isEmpty()) uris.add(Uri.parse(s));
                }
            } catch (Exception e) {
                Log.w(TAG, "Prefs de backups corruptas", e);
            }
        }
        if (uris.isEmpty()) {
            rebuildInternal();
            notifyListeners();
            return new ArrayList<>();
        }
        return loadFromUris(context, uris);
    }

    private void savePrefs(Context context, Set<String> uris) {
        JSONArray arr = new JSONArray();
        for (String s : uris) arr.put(s);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_URIS, arr.toString()).apply();
    }

    private void rebuildInternal() {
        creatures.clear();
        identities.clear();
        localIds.clear();

        java.util.Iterator<String> localIt = localCreatures.keys();
        while (localIt.hasNext()) {
            String key = localIt.next();
            String id = key.trim().toUpperCase(Locale.ROOT);
            JSONObject obj = localCreatures.optJSONObject(key);
            CreatureEntry entry = CreatureEntry.parse(id, obj, I18n.s("Almacén local"));
            if (entry == null) continue;
            creatures.put(id, entry);
            localIds.add(id);
        }

        for (LoadedBackup backup : backups) {
            java.util.Iterator<String> it = backup.creatures.keys();
            while (it.hasNext()) {
                String key = it.next();
                String id = key.trim().toUpperCase(Locale.ROOT);
                JSONObject obj = backup.creatures.optJSONObject(key);
                CreatureEntry entry = CreatureEntry.parse(id, obj, backup.name);
                if (entry == null) continue;
                CreatureEntry old = creatures.get(id);
                if (old == null || shouldPrefer(entry, old)) {
                    creatures.put(id, entry);
                }
            }
        }

        LinkedHashMap<String, Identity> byKey = new LinkedHashMap<>();
        for (LoadedBackup backup : backups) {
            if (backup.identityKey == null) continue;
            Identity identity = byKey.get(backup.identityKey);
            if (identity == null) {
                JSONObject stored = savedIdentities.optJSONObject(backup.identityKey);
                String custom = stored != null ? stored.optString("name", "") : "";
                JSONObject savedPlayer = stored != null ? stored.optJSONObject("player") : null;
                identity = savedPlayer != null
                    ? new Identity(backup.identityKey, savedPlayer, custom)
                    : new Identity(backup, custom);
                byKey.put(backup.identityKey, identity);
            }
            identity.addBackup(backup);
        }
        java.util.Iterator<String> savedIt = savedIdentities.keys();
        while (savedIt.hasNext()) {
            String key = savedIt.next();
            if (byKey.containsKey(key)) continue;
            JSONObject stored = savedIdentities.optJSONObject(key);
            if (stored == null) continue;
            JSONObject player = stored.optJSONObject("player");
            if (player == null) continue;
            byKey.put(key, new Identity(key, player, stored.optString("name", "")));
        }
        identities.addAll(byKey.values());

        sortedCache = null;
        if (currentCreatureId == null || !creatures.containsKey(currentCreatureId)) {
            List<CreatureEntry> sorted = getSortedCreatures();
            currentCreatureId = sorted.isEmpty() ? null : sorted.get(0).id;
        }
        applyCurrentPayload();
    }

    private static boolean shouldPrefer(CreatureEntry candidate, CreatureEntry old) {
        if (candidate.verified && !old.verified) return true;
        return old.getSecret().isEmpty() && !candidate.getSecret().isEmpty();
    }

    private void applyCurrentPayload() {
        CreatureEntry entry = getSelectedCreature();
        if (entry == null) {
            CardEmulator.setPayload(null, null, null);
        } else {
            CardEmulator.setPayload(entry.card, entry.id, entry.displayName());
        }
    }

    public synchronized List<CreatureEntry> getSortedCreatures() {
        if (sortedCache == null) {
            List<CreatureEntry> list = new ArrayList<>(creatures.values());
            Collections.sort(list, new Comparator<CreatureEntry>() {
                @Override
                public int compare(CreatureEntry a, CreatureEntry b) {
                    int c = a.displayName().compareToIgnoreCase(b.displayName());
                    return c != 0 ? c : a.id.compareTo(b.id);
                }
            });
            sortedCache = Collections.unmodifiableList(list);
        }
        return sortedCache;
    }

    public synchronized CreatureEntry getSelectedCreature() {
        if (currentCreatureId == null) return null;
        return creatures.get(currentCreatureId);
    }

    public synchronized int getSelectedIndex() {
        List<CreatureEntry> list = getSortedCreatures();
        if (currentCreatureId == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(currentCreatureId)) return i;
        }
        return -1;
    }

    public synchronized void selectCreature(String id) {
        if (id == null || !creatures.containsKey(id)) return;
        currentCreatureId = id;
        applyCurrentPayload();
        notifyListeners();
    }

    /** Moves to the next/previous creature in the complete sorted list. */
    public synchronized boolean advance(int delta) {
        List<CreatureEntry> list = getSortedCreatures();
        if (list.isEmpty()) return false;
        int idx = getSelectedIndex();
        int next = idx + delta;
        if (next < 0 || next >= list.size()) return false;
        currentCreatureId = list.get(next).id;
        applyCurrentPayload();
        notifyListeners();
        return true;
    }

    public synchronized void setQueueMode(boolean enabled) {
        queueMode = enabled;
        notifyListeners();
    }

    public synchronized Identity findIdentity(String key) {
        if (key == null) return null;
        for (Identity id : identities) {
            if (id.key.equals(key)) return id;
        }
        return null;
    }

    /** Number of merged creatures that are not in the chosen identity's backups. */
    public synchronized int countNewForIdentity(Identity identity) {
        if (identity == null) return creatures.size();
        int count = 0;
        for (String id : creatures.keySet()) {
            if (!identity.baselineCreatureIds.contains(id)) count++;
        }
        return count;
    }

    public synchronized void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public synchronized void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public synchronized void notifyListeners() {
        List<Runnable> copy = new ArrayList<>(listeners);
        for (Runnable r : copy) {
            try {
                r.run();
            } catch (Exception e) {
                Log.w(TAG, "Listener failed", e);
            }
        }
    }

    public synchronized boolean isLocal(String id) {
        return id != null && localIds.contains(id.toUpperCase(Locale.ROOT));
    }

    public synchronized boolean hasUnsignedCards() {
        for (CreatureEntry c : creatures.values()) {
            if (!c.isSignatureValid()) return true;
        }
        return false;
    }

    public synchronized int countSigned() {
        int count = 0;
        for (CreatureEntry c : creatures.values()) {
            if (c.isSignatureValid()) count++;
        }
        return count;
    }

    public synchronized Set<String> getLocalIds() {
        return new HashSet<>(localIds);
    }

    public synchronized int localCount() {
        return localIds.size();
    }

    /** Imports the given creature IDs into the app's persistent local vault. */
    public synchronized int importIdsToLocal(Context context, List<String> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        int added = 0;
        try {
            JSONObject pending = new JSONObject();
            for (String rawId : ids) {
                if (rawId == null) continue;
                String id = rawId.trim().toUpperCase(Locale.ROOT);
                CreatureEntry entry = creatures.get(id);
                if (entry == null) continue;
                JSONObject stored = new JSONObject();
                stored.put("card", Base64.encodeToString(entry.card, Base64.NO_WRAP));
                stored.put("verified", entry.isSignatureValid());
                pending.put(id, stored);
                if (!localCreatures.has(id)) added++;
            }
            if (pending.length() == 0) return 0;
            LocalDb.get(context).upsertCards(pending);
            java.util.Iterator<String> it = pending.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject stored = pending.optJSONObject(id);
                if (stored == null) continue;
                localCreatures.put(id, stored);
                localIds.add(id);
            }
            rebuildInternal();
            notifyListeners();
        } catch (Exception e) {
            Log.w(TAG, "No se pudo guardar en almacén local", e);
            return -1;
        }
        return added;
    }

    public synchronized int importAllToLocal(Context context) {
        return importIdsToLocal(context, new ArrayList<>(creatures.keySet()));
    }

    /** Saves a received backup through MediaStore/app storage and adds it to loaded backups. */
    public synchronized LoadedBackup addReceivedBackup(Context context, JSONObject root)
            throws Exception {
        if (root == null || root.optJSONObject("creatures") == null) {
            throw new Exception(I18n.s("El backup recibido no tiene un objeto 'creatures' válido"));
        }
        JSONObject creatures = root.optJSONObject("creatures");
        java.util.Iterator<String> keys = creatures.keys();
        int validCount = 0;
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject entry = creatures.optJSONObject(key);
            if (entry == null || CreatureEntry.parse(key, entry, "recibido") == null) {
                throw new Exception(I18n.s("El backup recibido contiene criaturas inválidas"));
            }
            validCount++;
        }
        if (validCount > 20000) throw new Exception(I18n.s("El backup recibido tiene demasiadas criaturas"));

        String json = root.toString();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
        String fileName = "creature_journal_nfc_" + stamp + ".journal";
        // Validate before writing anything.
        LoadedBackup.parse("pending://received", fileName, json);

        Uri writeUri = null;
        File internalFile = null;
        String uriString;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            writeUri = context.getContentResolver().insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (writeUri == null) throw new Exception(I18n.s("No se pudo crear el archivo en Descargas"));
            try (OutputStream os = context.getContentResolver().openOutputStream(writeUri)) {
                if (os == null) throw new Exception(I18n.s("No se pudo abrir el archivo de destino"));
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.flush();
            } catch (Exception e) {
                try { context.getContentResolver().delete(writeUri, null, null); } catch (Exception ignored) {}
                throw e;
            }
            uriString = writeUri.toString();
        } else {
            File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = context.getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            internalFile = new File(dir, fileName);
            try (FileOutputStream out = new FileOutputStream(internalFile)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                if (internalFile.exists()) internalFile.delete();
                throw e;
            }
            uriString = Uri.fromFile(internalFile).toString();
        }

        try {
            LoadedBackup backup = LoadedBackup.parse(uriString, fileName, json);
            backups.add(backup);
            LinkedHashSet<String> uris = new LinkedHashSet<>();
            for (LoadedBackup b : backups) {
                if (b.uriString != null && !b.uriString.isEmpty()) uris.add(b.uriString);
            }
            savePrefs(context, uris);
            mergeIdentitiesFromBackupsLocked(context);
            rebuildInternal();
            notifyListeners();
            return backup;
        } catch (Exception e) {
            if (writeUri != null) {
                try { context.getContentResolver().delete(writeUri, null, null); } catch (Exception ignored) {}
            }
            if (internalFile != null && internalFile.exists()) internalFile.delete();
            throw e;
        }
    }

    /** Stores a card scanned from a physical tag, preserving the full 48-byte signature. */
    public synchronized boolean addScannedCard(Context context, CreatureEntry entry) {
        if (entry == null) return false;
        try {
            JSONObject stored = new JSONObject();
            stored.put("card", Base64.encodeToString(entry.card, Base64.NO_WRAP));
            stored.put("verified", entry.isSignatureValid());
            LocalDb.get(context).upsertCard(entry.id, entry.card, entry.isSignatureValid());
            localCreatures.put(entry.id, stored);
            localIds.add(entry.id);
            rebuildInternal();
            currentCreatureId = entry.id;
            applyCurrentPayload();
            Log.i(TAG, "Tarjeta escaneada guardada id=" + entry.id + " name=" + entry.displayName()
                + " local=" + localIds.size());
            notifyListeners();
            return true;
        } catch (Exception e) {
            Log.w(TAG, I18n.s("No se pudo guardar la tarjeta escaneada"), e);
            return false;
        }
    }

    /** Sources for remix: loaded backups plus a synthetic source for the local vault. */
    public synchronized List<LoadedBackup> getSourcesForRemix() {
        List<LoadedBackup> sources = new ArrayList<>(backups);
        if (localCreatures.length() > 0) {
            try {
                sources.add(LoadedBackup.local(I18n.s("Almacén local"),
                    new JSONObject(localCreatures.toString())));
            } catch (Exception ignored) {
            }
        }
        return sources;
    }

    private void loadLocalStoreLocked(Context context) {
        try {
            LocalDb db = LocalDb.get(context);
            db.migrateLegacyJson(context);
            localCreatures = db.loadLocalCreatures();
            if (storageError != null && storageError.equals(I18n.s("No se pudo leer el almacén local"))) {
                storageError = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read local store", e);
            storageError = I18n.s("No se pudo leer el almacén local");
            localCreatures = new JSONObject();
        }
    }

    private void loadIdentitiesLocked(Context context) {
        try {
            LocalDb db = LocalDb.get(context);
            db.migrateLegacyJson(context);
            savedIdentities = db.loadIdentities();
            if (storageError != null && storageError.equals(I18n.s("No se pudo leer el almacén local"))) {
                storageError = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read identities", e);
            storageError = I18n.s("No se pudo leer el almacén local");
            savedIdentities = new JSONObject();
        }
    }

    private void saveIdentitiesLocked(Context context) {
        LocalDb.get(context).saveIdentities(savedIdentities);
    }

    private void mergeIdentitiesFromBackupsLocked(Context context) {
        boolean dirty = false;
        try {
            for (LoadedBackup backup : backups) {
                if (backup.identityKey == null) continue;
                JSONObject stored = savedIdentities.optJSONObject(backup.identityKey);
                if (stored == null) {
                    stored = new JSONObject();
                    String defaultName = backup.username.isEmpty()
                        ? backup.playerId : backup.username;
                    stored.put("name", defaultName);
                    stored.put("player", new JSONObject(backup.player.toString()));
                    savedIdentities.put(backup.identityKey, stored);
                    dirty = true;
                } else {
                    if (backup.player.length() > 0) {
                        stored.put("player", new JSONObject(backup.player.toString()));
                        dirty = true;
                    }
                    if (stored.optString("name", "").trim().isEmpty()) {
                        String defaultName = backup.username.isEmpty()
                            ? backup.playerId : backup.username;
                        stored.put("name", defaultName);
                        dirty = true;
                    }
                }
            }
            if (dirty) saveIdentitiesLocked(context);
        } catch (Exception e) {
            Log.w(TAG, I18n.s("No se pudieron actualizar las identidades"), e);
        }
    }

    public synchronized boolean renameIdentity(Context context, String key, String newName) {
        if (key == null) return false;
        String oldName = "";
        try {
            JSONObject stored = savedIdentities.optJSONObject(key);
            if (stored == null) return false;
            oldName = stored.optString("name", "");
            String name = newName == null ? "" : newName.trim();
            stored.put("name", name);
            try {
                saveIdentitiesLocked(context);
            } catch (Exception dbError) {
                stored.put("name", oldName);
                throw dbError;
            }
            for (Identity identity : identities) {
                if (identity.key.equals(key)) identity.customName = name;
            }
            notifyListeners();
            return true;
        } catch (Exception e) {
            Log.w(TAG, I18n.s("No se pudo renombrar la identidad"), e);
            return false;
        }
    }

    private static String displayName(ContentResolver cr, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String s = cursor.getString(idx);
                    if (s != null && !s.isEmpty()) return s;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        String last = uri.getLastPathSegment();
        return last == null || last.isEmpty() ? "backup.journal" : last;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > 16 * 1024 * 1024) {
                throw new Exception(I18n.s("Archivo demasiado grande"));
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
