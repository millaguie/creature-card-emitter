package com.millaguie.creatureemitter;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

    private static final AppState INSTANCE = new AppState();
    public static AppState get() { return INSTANCE; }

    public final List<LoadedBackup> backups = new ArrayList<>();
    public final LinkedHashMap<String, CreatureEntry> creatures = new LinkedHashMap<>();
    public final List<Identity> identities = new ArrayList<>();
    public final List<String> loadErrors = new ArrayList<>();

    public String currentCreatureId;
    public boolean queueMode = false;

    private List<CreatureEntry> sortedCache;
    private final List<Runnable> listeners = new ArrayList<>();
    private JSONObject localCreatures = new JSONObject();
    private final Set<String> localIds = new HashSet<>();

    private AppState() {}

    public synchronized List<String> loadFromUris(Context context, List<Uri> inputUris) {
        ContentResolver cr = context.getContentResolver();
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (Uri u : inputUris) if (u != null) unique.add(u.toString());

        backups.clear();
        creatures.clear();
        identities.clear();
        loadErrors.clear();
        currentCreatureId = null;
        sortedCache = null;
        loadLocalStoreLocked(context);

        for (String uriString : unique) {
            Uri uri = Uri.parse(uriString);
            String name = displayName(cr, uri);
            try (InputStream in = cr.openInputStream(uri)) {
                if (in == null) throw new Exception("no se pudo abrir el archivo");
                String text = new String(readAll(in), StandardCharsets.UTF_8);
                LoadedBackup backup = LoadedBackup.parse(uriString, name, text);
                backups.add(backup);
            } catch (Exception e) {
                String msg = name + ": " + (e.getMessage() != null ? e.getMessage() : e.toString());
                loadErrors.add(msg);
                Log.w(TAG, "No se pudo cargar backup " + uriString, e);
            }
        }

        savePrefs(context, unique);
        rebuildInternal();
        notifyListeners();
        return new ArrayList<>(loadErrors);
    }

    public synchronized List<String> reloadFromPrefs(Context context) {
        loadLocalStoreLocked(context);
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

    public synchronized void clearAll(Context context) {
        backups.clear();
        creatures.clear();
        identities.clear();
        loadErrors.clear();
        currentCreatureId = null;
        sortedCache = null;
        CardEmulator.setPayload(null, null, null);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_URIS).apply();
        notifyListeners();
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
            CreatureEntry entry = CreatureEntry.parse(id, obj, "Almacén local");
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
                identity = new Identity(backup);
                byKey.put(backup.identityKey, identity);
            }
            identity.addBackup(backup);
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
            if (c.hasEmptySignature()) return true;
        }
        return false;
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
            for (String rawId : ids) {
                if (rawId == null) continue;
                String id = rawId.trim().toUpperCase(Locale.ROOT);
                CreatureEntry entry = creatures.get(id);
                if (entry == null) continue;
                JSONObject stored = new JSONObject();
                stored.put("card", Base64.encodeToString(entry.card, Base64.NO_WRAP));
                stored.put("verified", entry.verified);
                boolean existed = localCreatures.has(id);
                localCreatures.put(id, stored);
                localIds.add(id);
                if (!existed) added++;
            }
            saveLocalStoreLocked(context);
            rebuildInternal();
            notifyListeners();
        } catch (Exception e) {
            Log.w(TAG, "No se pudo guardar en almacén local", e);
        }
        return added;
    }

    public synchronized int importAllToLocal(Context context) {
        return importIdsToLocal(context, new ArrayList<>(creatures.keySet()));
    }

    /** Sources for remix: loaded backups plus a synthetic source for the local vault. */
    public synchronized List<LoadedBackup> getSourcesForRemix() {
        List<LoadedBackup> sources = new ArrayList<>(backups);
        if (localCreatures.length() > 0) {
            try {
                sources.add(LoadedBackup.local("Almacén local",
                    new JSONObject(localCreatures.toString())));
            } catch (Exception ignored) {
            }
        }
        return sources;
    }

    private void loadLocalStoreLocked(Context context) {
        localCreatures = new JSONObject();
        File file = new File(context.getFilesDir(), LOCAL_STORE_FILE);
        if (!file.exists()) return;
        try (InputStream in = new FileInputStream(file)) {
            String text = new String(readAll(in), StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(text);
            JSONObject cr = root.optJSONObject("creatures");
            if (cr != null) localCreatures = cr;
        } catch (Exception e) {
            Log.w(TAG, "No se pudo leer el almacén local", e);
        }
    }

    private void saveLocalStoreLocked(Context context) {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("creatures", localCreatures);
            File file = new File(context.getFilesDir(), LOCAL_STORE_FILE);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo escribir el almacén local", e);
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
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        return out.toByteArray();
    }
}
