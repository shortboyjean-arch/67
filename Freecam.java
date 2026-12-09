package gg.voidmc.mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.input.Input;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Vec3d;

/** Detached camera: a client-only entity becomes the camera; the real player is frozen and can't interact. */
public final class Freecam {
    static OtherClientPlayerEntity cam;
    static Input saved;
    public static boolean active() { return cam != null; }

    public static void init(VoidConfig cfg) {
        ClientTickEvents.START_CLIENT_TICK.register(mc -> tick(mc, cfg));
        WorldRenderEvents.START.register(ctx -> syncLook(MinecraftClient.getInstance()));
        AttackBlockCallback.EVENT.register((p, w, h, pos, d) -> block());
        UseBlockCallback.EVENT.register((p, w, h, hit) -> block());
        UseItemCallback.EVENT.register((p, w, h) -> block());
        AttackEntityCallback.EVENT.register((p, w, h, e, hit) -> block());
        UseEntityCallback.EVENT.register((p, w, h, e, hit) -> block());
    }
    static ActionResult block() { return cam != null ? ActionResult.FAIL : ActionResult.PASS; }

    static void syncLook(MinecraftClient mc) {
        if (cam == null || mc.player == null) return;
        cam.setYaw(mc.player.getYaw()); cam.setPitch(mc.player.getPitch());
        cam.prevYaw = cam.getYaw(); cam.prevPitch = cam.getPitch();
    }
    static float axis(KeyBinding a, KeyBinding b) { return (a.isPressed() ? 1 : 0) - (b.isPressed() ? 1 : 0); }

    static void tick(MinecraftClient mc, VoidConfig cfg) {
        boolean want = cfg.on("Freecam") && mc.world != null && mc.player != null && Esp.allowed(mc);
        if (want && cam == null) enter(mc);
        else if (!want && cam != null) exit(mc);
        if (cam == null || mc.currentScreen != null) return;
        syncLook(mc);
        GameOptions o = mc.options;
        Vec3d f = Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
        Vec3d r = Vec3d.fromPolar(0, cam.getYaw() + 90);
        Vec3d mv = f.multiply(axis(o.forwardKey, o.backKey)).add(r.multiply(axis(o.rightKey, o.leftKey)))
            .add(0, axis(o.jumpKey, o.sneakKey), 0);
        cam.prevX = cam.getX(); cam.prevY = cam.getY(); cam.prevZ = cam.getZ();
        if (mv.lengthSquared() > 1e-6) cam.setPosition(cam.getPos().add(mv.normalize().multiply((float) cfg.n("Freecam.speed"))));
    }

    static void enter(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        cam = new OtherClientPlayerEntity(mc.world, p.getGameProfile());
        cam.noClip = true;
        cam.copyPositionAndRotation(p);
        cam.prevX = p.getX(); cam.prevY = p.getY(); cam.prevZ = p.getZ();
        saved = p.input;
        p.input = new Input();            // body stays put; WASD now drives the camera
        mc.setCameraEntity(cam);
        mc.chunkCullingEnabled = false;   // keep chunks visible behind walls
    }
    static void exit(MinecraftClient mc) {
        if (mc.player != null) {
            if (saved != null) mc.player.input = saved;
            mc.setCameraEntity(mc.player);
        }
        mc.chunkCullingEnabled = true;
        cam = null; saved = null;
    }
}
