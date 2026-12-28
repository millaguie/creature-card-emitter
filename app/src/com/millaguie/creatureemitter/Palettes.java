package com.millaguie.creatureemitter;

import android.graphics.Color;

/** Creature type names and 16-color sprite palettes (from types.json). */
public final class Palettes {
    private Palettes() {}

    private static final String[][] HEX = {
        null,
        // 1 Default
        {"#1f1723","#3c2f52","#b22741","#4656a5","#f5464c","#d86830","#8c7f90","#4995f3",
         "#3ec54b","#f09548","#bcb0b3","#f79c88","#72deeb","#b4e656","#efd081","#ffffff"},
        // 2 Blueprint
        {"#53437f","#2c6f99","#8e586f","#00bcaa","#9968e2","#6d81ff","#ff5470","#c48f9e",
         "#a89fcc","#be9bff","#ff9b71","#7fceff","#ff9bb6","#ffd9ae","#ffd9e8","#ffffff"},
        // 3 CYBER
        {"#000000","#00007e","#0000ff","#7e0000","#7e007e","#047e00","#fe0000","#047e7e",
         "#fe00ff","#7e7e00","#7e7e7e","#06ff04","#06ffff","#bebebe","#ffff04","#ffffff"},
        // 4 Nature
        {"#232228","#284261","#1e7453","#754d45","#5f5854","#2485a6","#c65046","#55a058",
         "#878573","#54bad2","#a1bf41","#e6928a","#b8b095","#e3c054","#c3d5c7","#ffffff"},
        // 5 Fossil
        {"#4b3d44","#774251","#4e5463","#645355","#9c524e","#846d59","#5b7d73","#7d7b62",
         "#8c7c79","#b97a60","#a88a5e","#8e9f7d","#aaa25d","#a99c8d","#cca87b","#ffffff"},
        // 6 Ghost
        {"#000000","#181818","#282828","#383838","#474747","#565656","#646464","#717171",
         "#7e7e7e","#8c8c8c","#9b9b9b","#ababab","#bdbdbd","#d1d1d1","#e7e7e7","#ffffff"},
        // 7 Daemon
        {"#00033c","#600088","#003884","#2a2e79","#005260","#b10585","#ff004e","#ac29ce",
         "#009d4a","#008ac5","#4e6ea8","#ff5cff","#0aff52","#00f7ff","#add4fa","#ffffff"},
        // 8 Fairy
        {"#28282e","#6c5671","#87a889","#f98284","#b0a9e4","#dea38b","#accce4","#feaae4",
         "#d9c8bf","#ffc384","#b0eb93","#b3e3da","#e9f59d","#ffe6c6","#fff7a0","#ffffff"}
    };

    private static final String[] TYPE_NAMES = {
        "Default", "Default", "Blueprint", "CYBER", "Nature",
        "Fossil", "Ghost", "Daemon", "Fairy"
    };

    private static final int[][] PALETTES = new int[9][];

    static {
        for (int t = 1; t <= 8; t++) {
            PALETTES[t] = new int[16];
            for (int i = 0; i < 16; i++) {
                PALETTES[t][i] = Color.parseColor(HEX[t][i]);
            }
        }
    }

    public static int[] get(int typeId) {
        if (typeId < 1 || typeId > 8) return PALETTES[1];
        return PALETTES[typeId];
    }

    public static String typeName(int typeId) {
        if (typeId < 1 || typeId > 8) return TYPE_NAMES[1];
        return TYPE_NAMES[typeId];
    }
}
