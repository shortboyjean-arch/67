package gg.voidmc.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.entity.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.chunk.WorldChunk;
import org.joml.Matrix4f;
import java.util.*;

/**
 * All world-space overlays. Drawn in WorldRenderEvents.LAST with depth test off, so they work in normal
 * first-person view (no Freecam needed). Entities use interpolated positions, so nothing flickers.
 */
public final class Esp {
    public record D(Box box, int color, float thick, float fill) {}
    public record L(Vec3d pos, Text text) {}
    static VoidConfig cfg;
    public static int drawn;

    public static void init(VoidConfig c) { cfg = c; Ores.init(c); WorldRenderEvents.LAST.register(Esp::render); }

    /** Single-player always; multiplayer only on servers the user explicitly allowed. */
    public static boolean allowed(MinecraftClient mc) {
        if (mc.isInSingleplayer()) return true;
        ServerInfo s = mc.getCurrentServerEntry();
        return s != null && cfg.allowedServers.contains(s.address.toLowerCase());
    }
    static double sq(double d) { return d * d; }

    static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld w = mc.world;
        if (w == null || mc.player == null || ctx.matrixStack() == null || !allowed(mc)) { drawn = 0; return; }
        boolean ch = cfg.on("Chest ESP"), pl = cfg.on("Player ESP"), hb = cfg.on("Hitbox ESP"), en = cfg.on("Entity ESP"), or = cfg.on("Ore ESP");
        if (!(ch || pl || hb || en || or)) { drawn = 0; return; }

        Vec3d cam = ctx.camera().getPos();
        float td = ctx.tickCounter().getTickDelta(true);
        double k = Hud.scale();
        List<D> ds = new ArrayList<>();
        List<L> ls = new ArrayList<>();

        if (ch) {
            double max = cfg.n("Chest ESP.distance") * k;
            int col = cfg.i("Chest ESP.color"); float th = (float) cfg.n("Chest ESP.thickness");
            int cr = ((int) max >> 4) + 1, cx = (int) Math.floor(cam.x) >> 4, cz = (int) Math.floor(cam.z) >> 4;
            for (int dx = -cr; dx <= cr; dx++) for (int dz = -cr; dz <= cr; dz++) {
                WorldChunk c = w.getChunkManager().getWorldChunk(cx + dx, cz + dz);
                if (c == null) continue;
                for (BlockEntity be : c.getBlockEntities().values()) {
                    if (!(be instanceof ChestBlockEntity || be instanceof EnderChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity)) continue;
                    if (be.getPos().toCenterPos().squaredDistanceTo(cam) > sq(max)) continue;
                    ds.add(new D(new Box(be.getPos()).expand(0.002), col, th, 0.16f));
                }
            }
        }
        if (or) Ores.collect(mc, cam, ds, ls, k);

        if (pl || hb || en) {
            boolean fp = mc.options.getPerspective().isFirstPerson() && !Freecam.active();
            for (Entity e : w.getEntities()) {
                if (e == mc.player && fp) continue;
                boolean isP = e instanceof PlayerEntity;
                if (!isP && !(en && e instanceof LivingEntity)) continue;
                Vec3d lp = e.getLerpedPos(td);
                double d2 = lp.squaredDistanceTo(cam);
                Box b = e.getBoundingBox().offset(lp.subtract(e.getPos()));
                if (!isP) {
                    if (d2 <= sq(cfg.n("Entity ESP.distance") * k)) ds.add(new D(b, cfg.i("Entity ESP.color"), (float) cfg.n("Entity ESP.thickness"), 0.12f));
                    continue;
                }
                if (pl && d2 <= sq(cfg.n("Player ESP.distance") * k)) ds.add(new D(b, cfg.i("Player ESP.color"), (float) cfg.n("Player ESP.thickness"), 0.18f));
                if (hb && d2 <= sq(cfg.n("Hitbox ESP.distance") * k)) {
                    if (cfg.b("Hitbox ESP.hitbox")) ds.add(new D(b, cfg.i("Hitbox ESP.color"), (float) cfg.n("Hitbox ESP.thickness"), 0f));
                    PlayerEntity p = (PlayerEntity) e;
                    double top = b.maxY + 0.3;
                    if (cfg.b("Hitbox ESP.health")) { ls.add(new L(new Vec3d(lp.x, top, lp.z), hearts(p, cfg.b("Hitbox ESP.number")))); top += 0.32; }
                    if (cfg.b("Hitbox ESP.name")) ls.add(new L(new Vec3d(lp.x, top, lp.z), Text.literal(p.getGameProfile().getName()).styled(s -> s.withColor(0xFFFFFF).withBold(true))));
                }
            }
        }
        drawn = ds.size();
        if (ds.isEmpty() && ls.isEmpty()) return;

        RenderSystem.disableDepthTest(); RenderSystem.disableCull();
        RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc();
        if (!ds.isEmpty()) {
            Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
            RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
            BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            for (D d : ds) {
                Box x = d.box.offset(-cam.x, -cam.y, -cam.z);
                if (d.fill > 0) fill(b, m, x, rgba(d.color, d.fill));
                edges(b, m, x, rgba(d.color, 1f), d.thick);
            }
            BufferRenderer.drawWithGlobalProgram(b.end());
        }
        if (!ls.isEmpty()) labels(ctx, mc, cam, ls);
        RenderSystem.enableCull(); RenderSystem.enableDepthTest(); RenderSystem.disableBlend();
    }

    static Text hearts(PlayerEntity p, boolean num) {
        float hp = p.getHealth(), ab = p.getAbsorptionAmount();
        int tot = (int) Math.ceil(p.getMaxHealth() / 2f), full = (int) Math.floor(hp / 2f);
        boolean half = hp - full * 2 >= 1f;
        MutableText t = Text.literal("");
        t.append(Text.literal("♥".repeat(full)).styled(s -> s.withColor(0xEF4444)));
        if (half) t.append(Text.literal("♥").styled(s -> s.withColor(0xFB923C)));
        t.append(Text.literal("♥".repeat(Math.max(0, tot - full - (half ? 1 : 0)))).styled(s -> s.withColor(0x4B5563)));
        if (ab > 0) t.append(Text.literal(" +" + (int) Math.ceil(ab / 2f) + "♥").styled(s -> s.withColor(0xFACC15)));
        if (num) t.append(Text.literal(String.format(" %.1f", hp)).styled(s -> s.withColor(0xFFFFFF)));
        return t;
    }

    /** Camera-facing text that scales with distance so it stays readable. */
    static void labels(WorldRenderContext ctx, MinecraftClient mc, Vec3d cam, List<L> ls) {
        MatrixStack ms = ctx.matrixStack();
        TextRenderer tr = mc.textRenderer;
        VertexConsumerProvider.Immediate vcp = ctx.consumers() instanceof VertexConsumerProvider.Immediate i ? i : mc.getBufferBuilders().getEntityVertexConsumers();
        for (L l : ls) {
            Vec3d p = l.pos.subtract(cam);
            float sc = Math.min(0.12f, 0.02f + 0.0012f * (float) p.length());
            ms.push();
            ms.translate(p.x, p.y, p.z);
            ms.multiply(ctx.camera().getRotation());
            ms.scale(-sc, -sc, sc);
            tr.draw(l.text, -tr.getWidth(l.text) / 2f, 0f, 0xFFFFFFFF, false, ms.peek().getPositionMatrix(), vcp,
                TextRenderer.TextLayerType.SEE_THROUGH, 0x66000000, 0xF000F0);
            ms.pop();
        }
        vcp.draw();
    }

    static float[] rgba(int c, float a) { return new float[]{(c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, a}; }
    static void quad(BufferBuilder b, Matrix4f m, float[] c, float... p) {
        for (int i = 0; i < 12; i += 3) b.vertex(m, p[i], p[i + 1], p[i + 2]).color(c[0], c[1], c[2], c[3]);
    }
    static void fill(BufferBuilder b, Matrix4f m, Box x, float[] c) {
        float a = (float) x.minX, y = (float) x.minY, z = (float) x.minZ, A = (float) x.maxX, Y = (float) x.maxY, Z = (float) x.maxZ;
        quad(b, m, c, a, y, z, A, y, z, A, y, Z, a, y, Z);
        quad(b, m, c, a, Y, z, a, Y, Z, A, Y, Z, A, Y, z);
        quad(b, m, c, a, y, z, a, Y, z, A, Y, z, A, y, z);
        quad(b, m, c, a, y, Z, A, y, Z, A, Y, Z, a, Y, Z);
        quad(b, m, c, a, y, z, a, y, Z, a, Y, Z, a, Y, z);
        quad(b, m, c, A, y, z, A, Y, z, A, Y, Z, A, y, Z);
    }
    static final int[][] E = {{0,1},{1,2},{2,3},{3,0},{4,5},{5,6},{6,7},{7,4},{0,4},{1,5},{2,6},{3,7}};
    static void edges(BufferBuilder b, Matrix4f m, Box x, float[] c, float th) {
        float a = (float) x.minX, y = (float) x.minY, z = (float) x.minZ, A = (float) x.maxX, Y = (float) x.maxY, Z = (float) x.maxZ;
        float[][] v = {{a,y,z},{A,y,z},{A,y,Z},{a,y,Z},{a,Y,z},{A,Y,z},{A,Y,Z},{a,Y,Z}};
        for (int[] e : E) line(b, m, v[e[0]], v[e[1]], c, th);
    }
    /** An edge as a flat strip facing the camera (camera is the origin), so any thickness works on macOS. */
    static void line(BufferBuilder b, Matrix4f m, float[] p, float[] q, float[] c, float th) {
        float dx = q[0] - p[0], dy = q[1] - p[1], dz = q[2] - p[2];
        float mx = (p[0] + q[0]) / 2, my = (p[1] + q[1]) / 2, mz = (p[2] + q[2]) / 2;
        float nx = dy * mz - dz * my, ny = dz * mx - dx * mz, nz = dx * my - dy * mx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return;
        float dist = (float) Math.sqrt(mx * mx + my * my + mz * mz);
        float s = th * 0.0007f * Math.max(dist, 1.5f) / len;
        nx *= s; ny *= s; nz *= s;
        b.vertex(m, p[0] + nx, p[1] + ny, p[2] + nz).color(c[0], c[1], c[2], c[3]);
        b.vertex(m, p[0] - nx, p[1] - ny, p[2] - nz).color(c[0], c[1], c[2], c[3]);
        b.vertex(m, q[0] - nx, q[1] - ny, q[2] - nz).color(c[0], c[1], c[2], c[3]);
        b.vertex(m, q[0] + nx, q[1] + ny, q[2] + nz).color(c[0], c[1], c[2], c[3]);
    }
}
