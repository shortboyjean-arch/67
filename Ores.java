package gg.voidmc.mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import java.util.*;

/** Chunk-cached ore scanner: loaded chunks only, palette pre-check skips empty sections, 2 chunks per tick. */
public final class Ores {
    public static final String[] NAMES = {"Diamond", "Emerald", "Gold", "Iron", "Coal", "Redstone", "Lapis", "Copper", "Ancient Debris", "Nether Quartz", "Nether Gold"};
    public static final int[] COLORS = {0x22D3EE, 0x22C55E, 0xFACC15, 0xD1D5DB, 0x4B5563, 0xEF4444, 0x1D4ED8, 0xF97316, 0x6B3A1E, 0xFFFFFF, 0xF5B301};
    static final Map<Block, Integer> TYPE = new HashMap<>();
    static final String[] KEYS = new String[NAMES.length];
    record Hit(BlockPos pos, int type) {}
    static final class Entry { long at; List<Hit> hits = new ArrayList<>(); }
    static final Map<Long, Entry> cache = new HashMap<>();
    static VoidConfig cfg;

    static void reg(int t, Block... b) { for (Block x : b) TYPE.put(x, t); }
    static {
        reg(0, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE); reg(1, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        reg(2, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE); reg(3, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE);
        reg(4, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE); reg(5, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE);
        reg(6, Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE); reg(7, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE);
        reg(8, Blocks.ANCIENT_DEBRIS); reg(9, Blocks.NETHER_QUARTZ_ORE); reg(10, Blocks.NETHER_GOLD_ORE);
        for (int i = 0; i < NAMES.length; i++) KEYS[i] = "Ore ESP.ore." + NAMES[i];
    }

    public static void init(VoidConfig c) { cfg = c; ClientTickEvents.END_CLIENT_TICK.register(Ores::tick); }

    static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null || !cfg.on("Ore ESP") || !Esp.allowed(mc)) { cache.clear(); return; }
        Vec3d o = mc.gameRenderer.getCamera().getPos();
        int r = ((int) (cfg.n("Ore ESP.distance") * Hud.scale()) >> 4) + 1;
        int cx = (int) Math.floor(o.x) >> 4, cz = (int) Math.floor(o.z) >> 4;
        cache.keySet().removeIf(k -> Math.abs(ChunkPos.getPackedX(k) - cx) > r + 1 || Math.abs(ChunkPos.getPackedZ(k) - cz) > r + 1);
        long now = mc.world.getTime();
        int budget = 2;
        for (int dx = -r; dx <= r && budget > 0; dx++) for (int dz = -r; dz <= r && budget > 0; dz++) {
            long key = ChunkPos.toLong(cx + dx, cz + dz);
            Entry e = cache.get(key);
            if (e != null && now - e.at < 100) continue;
            WorldChunk ch = mc.world.getChunkManager().getWorldChunk(cx + dx, cz + dz);
            if (ch == null) continue;                       // never scan unloaded chunks
            cache.put(key, scan(ch, now)); budget--;
        }
    }

    static Entry scan(WorldChunk ch, long now) {
        Entry e = new Entry(); e.at = now;
        ChunkSection[] secs = ch.getSectionArray();
        int bottom = ch.getBottomSectionCoord();
        ChunkPos cp = ch.getPos();
        for (int i = 0; i < secs.length; i++) {
            ChunkSection s = secs[i];
            if (s == null || s.isEmpty() || !s.hasAny(st -> TYPE.containsKey(st.getBlock()))) continue;
            int by = (bottom + i) << 4;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                Integer t = TYPE.get(s.getBlockState(x, y, z).getBlock());
                if (t != null) e.hits.add(new Hit(new BlockPos(cp.getStartX() + x, by + y, cp.getStartZ() + z), t));
            }
        }
        return e;
    }

    static void collect(MinecraftClient mc, Vec3d cam, List<Esp.D> ds, List<Esp.L> ls, double k) {
        double max = cfg.n("Ore ESP.distance") * k, m2 = max * max;
        float th = (float) cfg.n("Ore ESP.thickness");
        boolean names = cfg.b("Ore ESP.names");
        boolean[] on = new boolean[NAMES.length];
        for (int i = 0; i < on.length; i++) on[i] = cfg.b(KEYS[i]);
        int labels = 0;
        for (Entry e : cache.values()) for (Hit h : e.hits) {
            if (!on[h.type]) continue;
            Vec3d c = h.pos.toCenterPos();
            double d2 = c.squaredDistanceTo(cam);
            if (d2 > m2 || !TYPE.containsKey(mc.world.getBlockState(h.pos).getBlock())) continue;   // skip mined ore
            ds.add(new Esp.D(new Box(h.pos).expand(0.003), COLORS[h.type], th, 0.14f));
            if (names && d2 < 576 && labels++ < 30) ls.add(new Esp.L(c.add(0, 0.8, 0), Text.literal(NAMES[h.type]).styled(s -> s.withColor(COLORS[h.type]))));
        }
    }
}
