package gg.voidmc.mod;

import java.util.*;

/** Registry of every module and its settings. The menu, config and key binds are all generated from this. */
public final class Mods {
    public enum T { BOOL, CHOICE, SLIDER, COLOR, KEY, ACTION }
    public record S(String key, String label, T t, double def, double min, double max, double step, String[] opts) {}
    public record M(String name, String cat, boolean defOn, List<S> s) {}

    public static final String[] CATS = {"VISUALS", "UTILITY", "MOVEMENT", "PERFORMANCE"};
    public static final int[] PRESETS = {0xA855F7, 0x22D3EE, 0xF43F5E, 0x4ADE80, 0xFACC15, 0xF97316, 0xFFFFFF};
    public static final String[] ARMOR = {"minecraft:iron_chestplate", "minecraft:diamond_chestplate", "minecraft:netherite_chestplate",
        "minecraft:golden_chestplate", "minecraft:chainmail_chestplate", "minecraft:leather_chestplate"};
    public static final List<M> ALL = new ArrayList<>();
    public static final Map<String, S> SET = new HashMap<>();
    public static final Map<String, M> BY = new HashMap<>();

    static S bool(String m, String k, String l, boolean d) { return new S(m + "." + k, l, T.BOOL, d ? 1 : 0, 0, 1, 1, null); }
    static S slider(String m, String k, String l, double d, double lo, double hi, double st) { return new S(m + "." + k, l, T.SLIDER, d, lo, hi, st, null); }
    static S color(String m, String k, String l, int c) { return new S(m + "." + k, l, T.COLOR, c, 0, 0xFFFFFF, 1, null); }
    static S choice(String m, String k, String l, int d, String... o) { return new S(m + "." + k, l, T.CHOICE, d, 0, o.length - 1, 1, o); }
    static S key(String m, String k, String l, int code) { return new S(m + "." + k, l, T.KEY, code, -1, 400, 1, null); }
    static S action(String m, String k, String l) { return new S(m + "." + k, l, T.ACTION, 0, 0, 0, 1, null); }
    static S bind(String m, int code) { return key(m, "bind", "Toggle key", code); }

    static void add(String n, String cat, boolean on, S... s) {
        M m = new M(n, cat, on, List.of(s));
        ALL.add(m); BY.put(n, m);
        for (S x : s) SET.put(x.key(), x);
    }

    static {
        add("Chest ESP", "VISUALS", false, color("Chest ESP", "color", "Color", 0xA855F7), slider("Chest ESP", "distance", "Distance", 64, 16, 128, 8),
            slider("Chest ESP", "thickness", "Thickness", 2, 1, 6, 0.5), bind("Chest ESP", -1));
        add("Player ESP", "VISUALS", false, color("Player ESP", "color", "Color", 0xF43F5E), slider("Player ESP", "distance", "Distance", 96, 16, 192, 8),
            slider("Player ESP", "thickness", "Thickness", 2, 1, 6, 0.5), bind("Player ESP", -1));
        add("Hitbox ESP", "VISUALS", false, bool("Hitbox ESP", "hitbox", "Hitbox outline", true), bool("Hitbox ESP", "name", "Usernames", true),
            bool("Hitbox ESP", "health", "Health hearts", true), bool("Hitbox ESP", "number", "Numeric health", false),
            color("Hitbox ESP", "color", "Color", 0xF97316), slider("Hitbox ESP", "thickness", "Thickness", 1.5, 1, 6, 0.5),
            slider("Hitbox ESP", "distance", "Distance", 96, 16, 192, 8), bind("Hitbox ESP", -1));
        List<S> o = new ArrayList<>(List.of(slider("Ore ESP", "distance", "Distance", 32, 16, 64, 8), slider("Ore ESP", "thickness", "Thickness", 1.5, 1, 6, 0.5),
            bool("Ore ESP", "names", "Show ore names", false)));
        for (String n : Ores.NAMES) o.add(bool("Ore ESP", "ore." + n, n, true));
        o.add(bind("Ore ESP", -1));
        add("Ore ESP", "VISUALS", false, o.toArray(new S[0]));
        add("Entity ESP", "VISUALS", false, color("Entity ESP", "color", "Color", 0x4ADE80), slider("Entity ESP", "distance", "Distance", 64, 16, 128, 8),
            slider("Entity ESP", "thickness", "Thickness", 1.5, 1, 6, 0.5), bind("Entity ESP", -1));
        add("Freecam", "VISUALS", false, slider("Freecam", "speed", "Speed", 0.5, 0.25, 2, 0.25), bind("Freecam", 71));

        add("Trade Finder", "UTILITY", false, slider("Trade Finder", "radius", "Villager radius", 32, 8, 64, 8),
            bool("Trade Finder", "favorable", "Only favorable trades", false), action("Trade Finder", "openbtn", "Open Trade Finder"),
            key("Trade Finder", "open", "Open key", 75), bind("Trade Finder", -1));
        add("Trade Assistance", "UTILITY", false, slider("Trade Assistance", "delay", "Delay (ticks)", 20, 5, 100, 5),
            slider("Trade Assistance", "max", "Max trades", 8, 1, 64, 1), key("Trade Assistance", "stop", "Stop key", 259), bind("Trade Assistance", -1));
        add("Configuration Manager", "UTILITY", true, choice("Configuration Manager", "slot", "Profile slot", 0, "Slot 1", "Slot 2", "Slot 3"),
            action("Configuration Manager", "save", "Save now"), action("Configuration Manager", "saveslot", "Save to slot"),
            action("Configuration Manager", "loadslot", "Load slot"), action("Configuration Manager", "allow", "Allow/block server"),
            action("Configuration Manager", "reset", "Reset all"), bind("Configuration Manager", -1));

        add("Flight", "MOVEMENT", false, slider("Flight", "speed", "Speed", 1, 1, 8, 1), bind("Flight", 86));
        add("Armor Switch", "MOVEMENT", false, choice("Armor Switch", "item", "Chestplate", 0, "Iron", "Diamond", "Netherite", "Gold", "Chainmail", "Leather"),
            bind("Armor Switch", -1));

        add("Performance HUD", "PERFORMANCE", false, bool("Performance HUD", "counts", "Show ESP count", true),
            choice("Performance HUD", "corner", "Corner", 0, "Top left", "Top right"), bind("Performance HUD", -1));
        add("Adaptive ESP", "PERFORMANCE", false, slider("Adaptive ESP", "target", "Target FPS", 60, 30, 144, 10), bind("Adaptive ESP", -1));
    }
}
