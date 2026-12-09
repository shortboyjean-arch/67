package gg.voidmc.mod;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.*;
import java.util.*;

public class VoidConfig {
    public Map<String, Boolean> modules = new LinkedHashMap<>();
    public Map<String, Double> v = new LinkedHashMap<>();
    public List<String> allowedServers = new ArrayList<>();
    static final Gson G = new GsonBuilder().setPrettyPrinting().create();

    static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("void.json"); }
    static Path slot(int i) { return FabricLoader.getInstance().getConfigDir().resolve("void-profile-" + (i + 1) + ".json"); }

    public static VoidConfig load() { return read(file()); }
    static VoidConfig read(Path p) {
        try { if (Files.exists(p)) { VoidConfig c = G.fromJson(Files.readString(p), VoidConfig.class); if (c != null) return c.fix(); } }
        catch (Exception ignored) {}
        return new VoidConfig();
    }
    VoidConfig fix() {
        if (modules == null) modules = new LinkedHashMap<>(); if (v == null) v = new LinkedHashMap<>();
        if (allowedServers == null) allowedServers = new ArrayList<>(); return this;
    }

    public synchronized boolean on(String m) {
        Boolean b = modules.get(m);
        if (b != null) return b;
        Mods.M x = Mods.BY.get(m);
        return x != null && x.defOn();
    }
    public synchronized void toggle(String m) { modules.put(m, !on(m)); save(); }
    public synchronized double n(String k) {
        Double d = v.get(k);
        if (d != null) return d;
        Mods.S s = Mods.SET.get(k);
        return s == null ? 0 : s.def();
    }
    public boolean b(String k) { return n(k) >= 0.5; }
    public int i(String k) { return (int) Math.round(n(k)); }
    public synchronized void put(String k, double d) { v.put(k, d); }
    public void set(String k, double d) { put(k, d); save(); }

    /** Autosave only while the Configuration Manager module is on. */
    public void save() { if (on("Configuration Manager")) write(file()); }
    public synchronized void write(Path p) { try { Files.writeString(p, G.toJson(this)); } catch (Exception ignored) {} }
    public void saveProfile(int i) { write(slot(i)); }
    public synchronized void loadProfile(int i) {
        if (!Files.exists(slot(i))) return;
        VoidConfig o = read(slot(i));
        modules.clear(); modules.putAll(o.modules); v.clear(); v.putAll(o.v); save();
    }
    public synchronized void reset() { modules.clear(); v.clear(); save(); }
}
