package com.millaguie.creatureemitter;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A player identity found in one or more loaded backups. */
public final class Identity {
    public final String key;
    public final String playerId;
    public final String username;
    public final String playerKey;
    public final JSONObject playerJson;
    public String customName;
    public final List<LoadedBackup> backups = new ArrayList<>();
    public final Set<String> baselineCreatureIds = new HashSet<>();

    public Identity(LoadedBackup first, String customName) {
        this(first.identityKey, first.player, customName);
    }

    public Identity(String key, JSONObject playerJson, String customName) {
        this.key = key;
        this.playerJson = deepCopy(playerJson);
        String pid = this.playerJson.optString("player_id", "").trim();
        if (pid.isEmpty() && key != null) {
            int bar = key.indexOf('|');
            pid = bar > 0 ? key.substring(0, bar) : key;
        }
        this.playerId = pid;
        this.username = this.playerJson.optString("username", "").trim();
        this.playerKey = this.playerJson.optString("key", "").trim();
        this.customName = customName == null ? "" : customName.trim();
    }

    public void addBackup(LoadedBackup backup) {
        backups.add(backup);
        java.util.Iterator<String> it = backup.creatures.keys();
        while (it.hasNext()) {
            baselineCreatureIds.add(it.next().trim().toUpperCase(java.util.Locale.ROOT));
        }
    }

    public String label() {
        String base = customName == null || customName.isEmpty()
            ? (username.isEmpty() ? playerId : username) : customName;
        String who = base;
        if (!username.isEmpty() && !username.equals(base)) who = base + " [" + username + "]";
        return who + I18n.s(" · ID ") + playerId + " · " + backups.size() + I18n.s(" backup(s) · ")
            + baselineCreatureIds.size() + I18n.s(" criaturas");
    }

    private static JSONObject deepCopy(JSONObject obj) {
        try {
            return new JSONObject(obj.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
