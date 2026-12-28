package com.millaguie.creatureemitter;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Builds a single remix backup from several loaded backups. */
public final class JournalRemix {
    private JournalRemix() {}

    public static final class Result {
        public final JSONObject json;
        public final int total;
        public final int newCount;
        public final String identityLabel;

        Result(JSONObject json, int total, int newCount, String identityLabel) {
            this.json = json;
            this.total = total;
            this.newCount = newCount;
            this.identityLabel = identityLabel;
        }
    }

    public static Result build(List<LoadedBackup> backups, Identity chosen,
                               boolean markNewPending) throws Exception {
        if (backups == null || backups.isEmpty()) {
            throw new Exception(I18n.s("No hay backups cargados"));
        }
        long now = System.currentTimeMillis();

        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (LoadedBackup b : backups) {
            java.util.Iterator<String> it = b.creatures.keys();
            while (it.hasNext()) ids.add(it.next().trim().toUpperCase(Locale.ROOT));
        }

        JSONObject mergedCreatures = new JSONObject();
        Map<String, JSONObject> globalCollections = new LinkedHashMap<>();
        int newCount = 0;

        for (String id : ids) {
            List<JSONObject> entries = new ArrayList<>();
            for (LoadedBackup b : backups) {
                JSONObject e = findEntryIgnoreCase(b.creatures, id);
                if (e != null && CreatureEntry.parse(id, e, b.name) != null) entries.add(e);
            }
            if (entries.isEmpty()) continue;

            boolean isNew = chosen == null || !chosen.baselineCreatureIds.contains(id);
            if (isNew) newCount++;

            JSONObject primary = pickPrimary(backups, chosen, id, isNew);
            JSONObject merged = new JSONObject(primary.toString());

            // Collections union
            LinkedHashMap<String, JSONObject> collMap = new LinkedHashMap<>();
            for (JSONObject e : entries) {
                collectCollections(e.optJSONArray("collections"), collMap, globalCollections);
            }
            if (!collMap.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (JSONObject c : collMap.values()) arr.put(c);
                merged.put("collections", arr);
            } else {
                merged.remove("collections");
            }

            // Note: keep the first non-empty note
            String note = merged.optString("note", "");
            if (note.isEmpty()) {
                for (JSONObject e : entries) {
                    String n = e.optString("note", "");
                    if (!n.isEmpty()) { note = n; break; }
                }
            }
            if (!note.isEmpty()) merged.put("note", note); else merged.remove("note");

            // Verified is derived from the actual card signature, never from the stored flag.
            byte[] primaryCard = cardOf(primary);
            boolean verified = primaryCard != null
                && !CreatureEntry.hasEmptySignatureStatic(primaryCard)
                && EcdsaP192.verifyCached(primaryCard);
            merged.put("verified", verified);

            // Discoveries
            if (isNew && markNewPending) {
                JSONArray found = new JSONArray();
                JSONObject d = new JSONObject();
                d.put("timestamp", now);
                d.put("sync", "pending");
                found.put(d);
                merged.put("found", found);
            } else {
                JSONArray found = mergeFound(entries);
                String eventHex = eventHexOf(primary);
                if (isNew && !markNewPending) {
                    // Option off: do not accidentally sync new cards from other backups.
                    for (int i = 0; i < found.length(); i++) {
                        JSONObject d = found.optJSONObject(i);
                        if (d == null) continue;
                        if ("pending".equals(d.optString("sync", ""))) {
                            d.put("sync", "counted");
                            if (!d.has("event_id")) d.put("event_id", eventHex);
                        }
                    }
                }
                if (found.length() == 0) {
                    JSONObject d = new JSONObject();
                    d.put("timestamp", now);
                    d.put("event_id", eventHex);
                    d.put("sync", "counted");
                    found.put(d);
                }
                merged.put("found", found);
            }

            mergedCreatures.put(id, merged);
        }

        // Global collections union from backups and creature refs.
        for (LoadedBackup b : backups) {
            collectCollections(b.collections, null, globalCollections);
        }
        // Count found per collection using merged creatures.
        Map<String, Integer> foundCounts = new LinkedHashMap<>();
        java.util.Iterator<String> mergedIds = mergedCreatures.keys();
        while (mergedIds.hasNext()) {
            String id = mergedIds.next();
            JSONObject c = mergedCreatures.optJSONObject(id);
            if (c == null) continue;
            JSONArray arr = c.optJSONArray("collections");
            if (arr == null) continue;
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                Object raw = arr.opt(i);
                String slug = null;
                if (raw instanceof JSONObject) slug = ((JSONObject) raw).optString("slug", null);
                else if (raw instanceof String) slug = (String) raw;
                if (slug == null || slug.isEmpty()) continue;
                slug = slug.toLowerCase(Locale.ROOT);
                if (seen.add(slug)) {
                    Integer old = foundCounts.get(slug);
                    foundCounts.put(slug, old == null ? 1 : old + 1);
                }
            }
        }
        JSONArray collectionsJson = new JSONArray();
        for (Map.Entry<String, JSONObject> e : globalCollections.entrySet()) {
            JSONObject c = e.getValue();
            Integer found = foundCounts.get(e.getKey());
            c.put("found", found == null ? 0 : found);
            collectionsJson.put(c);
        }

        JSONObject root = new JSONObject();
        root.put("version", 6);
        if (chosen != null) {
            root.put("player", deepCopy(chosen.playerJson));
        } else {
            root.put("player", new JSONObject());
        }
        root.put("creatures", mergedCreatures);
        root.put("collections", collectionsJson);

        LoadedBackup settingsSource = null;
        if (chosen != null && !chosen.backups.isEmpty()) {
            settingsSource = chosen.backups.get(0);
        } else if (!backups.isEmpty()) {
            settingsSource = backups.get(0);
        }
        root.put("settings", settingsSource != null
            ? deepCopy(settingsSource.settings) : new JSONObject());

        String identityLabel = chosen == null ? I18n.s("Sin identidad (jugador nuevo)") : chosen.label();
        return new Result(root, mergedCreatures.length(), newCount, identityLabel);
    }

    private static JSONObject findEntryIgnoreCase(JSONObject creatures, String id) {
        JSONObject direct = creatures.optJSONObject(id);
        if (direct != null) return direct;
        java.util.Iterator<String> it = creatures.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (key.trim().equalsIgnoreCase(id)) return creatures.optJSONObject(key);
        }
        return null;
    }

    private static JSONObject pickPrimary(List<LoadedBackup> backups, Identity chosen,
                                          String id, boolean isNew) {
        JSONObject best = null;
        int bestScore = Integer.MIN_VALUE;
        for (LoadedBackup b : backups) {
            JSONObject e = findEntryIgnoreCase(b.creatures, id);
            if (e == null || CreatureEntry.parse(id, e, b.name) == null) continue;
            byte[] card = cardOf(e);
            String secret = card != null ? CreatureEntry.secretOfCard(card) : "";
            boolean hasNonEmptySig = card != null && !CreatureEntry.hasEmptySignatureStatic(card);
            boolean verified = hasNonEmptySig && EcdsaP192.verifyCached(card);
            boolean fromChosen = chosen != null && !isNew && chosen.backups.contains(b);
            int score = 0;
            if (!secret.isEmpty()) score += 2000;
            if (verified) score += 100;
            if (hasNonEmptySig) score += 20;
            if (fromChosen) score += 10;
            JSONArray found = e.optJSONArray("found");
            if (found != null && found.length() > 0) score += 1;
            if (best == null || score > bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    private static byte[] cardOf(JSONObject entry) {
        try {
            String b64 = entry.optString("card", "");
            if (b64.isEmpty()) return null;
            byte[] card = Base64.decode(b64, Base64.DEFAULT);
            return card.length >= 858 ? card : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String eventHexOf(JSONObject entry) {
        try {
            String b64 = entry.optString("card", "");
            byte[] card = Base64.decode(b64, Base64.DEFAULT);
            if (card.length >= 2) {
                int ev = ((card[0] & 0xFF) << 8) | (card[1] & 0xFF);
                return String.format("%04X", ev);
            }
        } catch (Exception ignored) {
        }
        return "0000";
    }

    private static void collectCollections(JSONArray arr, Map<String, JSONObject> local,
                                           Map<String, JSONObject> global) throws Exception {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            Object raw = arr.opt(i);
            String slug;
            String name = "";
            int amount = 0;
            if (raw instanceof JSONObject) {
                JSONObject o = (JSONObject) raw;
                slug = o.optString("slug", "");
                name = o.optString("name", "");
                amount = o.optInt("amount", 0);
            } else if (raw instanceof String) {
                slug = (String) raw;
            } else {
                continue;
            }
            if (slug == null || slug.isEmpty()) continue;
            slug = slug.toLowerCase(Locale.ROOT);
            if (local != null) {
                JSONObject existing = local.get(slug);
                if (existing == null) {
                    existing = new JSONObject();
                    existing.put("slug", slug);
                    if (!name.isEmpty()) existing.put("name", name);
                    existing.put("amount", amount);
                    local.put(slug, existing);
                } else {
                    if (existing.optString("name", "").isEmpty() && !name.isEmpty()) {
                        existing.put("name", name);
                    }
                    if (amount > existing.optInt("amount", 0)) existing.put("amount", amount);
                }
            }
            if (global != null) {
                JSONObject existing = global.get(slug);
                if (existing == null) {
                    existing = new JSONObject();
                    existing.put("slug", slug);
                    if (!name.isEmpty()) existing.put("name", name);
                    existing.put("amount", amount);
                    global.put(slug, existing);
                } else {
                    if (existing.optString("name", "").isEmpty() && !name.isEmpty()) {
                        existing.put("name", name);
                    }
                    if (amount > existing.optInt("amount", 0)) existing.put("amount", amount);
                }
            }
        }
    }

    private static JSONArray mergeFound(List<JSONObject> entries) throws Exception {
        LinkedHashMap<String, JSONObject> byKey = new LinkedHashMap<>();
        {
            for (JSONObject e : entries) {
                JSONArray fa = e.optJSONArray("found");
                if (fa == null) continue;
                for (int i = 0; i < fa.length(); i++) {
                    JSONObject d = fa.optJSONObject(i);
                    if (d == null) continue;
                    JSONObject copy;
                    try { copy = new JSONObject(d.toString()); }
                    catch (Exception ex) { continue; }
                    if (!copy.has("timestamp") && copy.has("time")) {
                        copy.put("timestamp", copy.opt("time"));
                        copy.remove("time");
                    }
                    String eventId = copy.optString("event_id", "");
                    if (eventId.isEmpty()) eventId = copy.optString("event", "");
                    String key = eventId.isEmpty()
                        ? "noevent:" + copy.optString("sync", "") + ":"
                            + copy.optLong("timestamp", 0) + ":" + copy.optString("uid", "")
                        : "event:" + eventId.toUpperCase(Locale.ROOT);
                    JSONObject existing = byKey.get(key);
                    if (existing == null) {
                        byKey.put(key, copy);
                    } else {
                        long oldTs = existing.optLong("timestamp", Long.MAX_VALUE);
                        long newTs = copy.optLong("timestamp", Long.MAX_VALUE);
                        if (newTs < oldTs) existing.put("timestamp", newTs);
                        if (existing.optString("event_id", "").isEmpty() && !eventId.isEmpty()) {
                            existing.put("event_id", eventId);
                        }
                        if (!"counted".equals(existing.optString("sync", "")) &&
                            "counted".equals(copy.optString("sync", ""))) {
                            existing.put("sync", "counted");
                        }
                        if (existing.optString("uid", "").isEmpty() && copy.has("uid")) {
                            existing.put("uid", copy.opt("uid"));
                        }
                        if (!existing.has("reads") && copy.has("reads")) {
                            existing.put("reads", copy.opt("reads"));
                        }
                    }
                }
            }
        }
        JSONArray result = new JSONArray();
        for (JSONObject d : byKey.values()) result.put(d);
        return result;
    }

    private static JSONObject deepCopy(JSONObject o) {
        try {
            return new JSONObject(o.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
