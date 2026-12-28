package com.millaguie.creatureemitter;

import org.json.JSONArray;
import org.json.JSONObject;

/** A parsed Creature Journal backup file. */
public final class LoadedBackup {
    public final String uriString;
    public final String name;
    public final JSONObject root;
    public final JSONObject creatures;
    public final JSONObject player;
    public final JSONArray collections;
    public final JSONObject settings;

    public final String identityKey;
    public final String playerId;
    public final String username;
    public final String playerKey;

    private LoadedBackup(String uriString, String name, JSONObject root) {
        this.uriString = uriString;
        this.name = name;
        this.root = root;

        JSONObject c = root.optJSONObject("creatures");
        this.creatures = c != null ? c : new JSONObject();
        JSONObject p = root.optJSONObject("player");
        this.player = p != null ? p : new JSONObject();
        JSONArray col = root.optJSONArray("collections");
        this.collections = col != null ? col : new JSONArray();
        JSONObject s = root.optJSONObject("settings");
        this.settings = s != null ? s : new JSONObject();

        String pid = player.optString("player_id", "").trim();
        if (pid.isEmpty()) {
            Object legacy = player.opt("id");
            if (legacy instanceof Number) {
                pid = Integer.toHexString(((Number) legacy).intValue()).toUpperCase();
            }
        }
        this.playerId = pid;
        this.username = player.optString("username", "").trim();
        this.playerKey = player.optString("key", "").trim();
        this.identityKey = (!playerId.isEmpty() && !playerKey.isEmpty())
            ? playerId + "|" + playerKey : null;
    }

    public static LoadedBackup parse(String uriString, String name, String text) throws Exception {
        JSONObject root = new JSONObject(text);
        JSONObject creaturesObj = root.optJSONObject("creatures");
        if (creaturesObj == null) {
            throw new Exception(I18n.s("no contiene un objeto 'creatures' (formato journal v6)"));
        }
        if (creaturesObj.length() > 20000) {
            throw new Exception(I18n.s("El backup tiene demasiadas criaturas"));
        }
        int version = root.optInt("version", 6);
        if (version > 6) throw new Exception(I18n.s("versión de journal no soportada: ") + version);
        return new LoadedBackup(uriString, name, root);
    }

    /** Synthetic source for creatures stored in the app's local vault. */
    public static LoadedBackup local(String name, JSONObject creatures) {
        JSONObject root = new JSONObject();
        try {
            root.put("creatures", creatures != null ? creatures : new JSONObject());
        } catch (Exception ignored) {
        }
        return new LoadedBackup("local://store", name, root);
    }
}
