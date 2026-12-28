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
    public final List<LoadedBackup> backups = new ArrayList<>();
    public final Set<String> baselineCreatureIds = new HashSet<>();

    public Identity(LoadedBackup first) {
        this.key = first.identityKey;
        this.playerId = first.playerId;
        this.username = first.username;
        this.playerKey = first.playerKey;
        this.playerJson = deepCopy(first.player);
    }

    public void addBackup(LoadedBackup backup) {
        backups.add(backup);
        java.util.Iterator<String> it = backup.creatures.keys();
        while (it.hasNext()) {
            baselineCreatureIds.add(it.next().trim().toUpperCase(java.util.Locale.ROOT));
        }
    }

    public String label() {
        String who = username.isEmpty() ? playerId : username + " (" + playerId + ")";
        return who + " · " + backups.size() + " backup(s) · "
            + baselineCreatureIds.size() + " criaturas";
    }

    private static JSONObject deepCopy(JSONObject obj) {
        try {
            return new JSONObject(obj.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
