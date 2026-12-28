package com.millaguie.creatureemitter;

import java.util.Arrays;

/** Holds the card payload currently exposed through HCE. */
public final class CardEmulator {
    private CardEmulator() {}

    public interface Listener {
        void onCardDeactivated(int reason, boolean wasRead);
    }

    private static volatile byte[] payload;
    private static volatile String currentId;
    private static volatile String currentName;
    private static volatile boolean readComplete = false;
    private static volatile boolean emitting = false;
    private static volatile Listener listener;

    public static void setEmitting(boolean active) {
        emitting = active;
        if (!active) readComplete = false;
    }

    public static synchronized void setPayload(byte[] card, String id, String name) {
        payload = card == null ? null : Arrays.copyOf(card, card.length);
        currentId = id;
        currentName = name;
        readComplete = false;
    }

    public static byte[] getPayload() {
        if (!emitting) return null;
        byte[] p = payload;
        return p == null ? null : Arrays.copyOf(p, p.length);
    }

    public static String getCurrentId() { return currentId; }
    public static String getCurrentName() { return currentName; }

    public static synchronized void markReadComplete() {
        readComplete = true;
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void notifyDeactivated(int reason) {
        boolean wasRead = readComplete;
        readComplete = false;
        Listener l = listener;
        if (l != null) l.onCardDeactivated(reason, wasRead);
    }
}
