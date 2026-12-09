package gg.voidmc.mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;

/** FPS overlay, trade-assist status, and the adaptive ESP distance scale. */
public final class Hud {
    static double scale = 1;
    static int fps, t;
    public static double scale() { return scale; }

    public static void init(VoidConfig cfg) {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.world == null || ++t % 20 != 0) return;
            fps = mc.getCurrentFps();
            if (cfg.on("Adaptive ESP")) {
                double target = cfg.n("Adaptive ESP.target");
                if (fps < target * 0.9) scale = Math.max(0.4, scale - 0.1);
                else if (fps > target * 1.15) scale = Math.min(1, scale + 0.05);
            } else scale = 1;
        });
        HudRenderCallback.EVENT.register((ctx, tc) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.options.hudHidden || mc.world == null) return;
            if (cfg.on("Performance HUD")) {
                String s = "FPS " + mc.getCurrentFps() + (cfg.b("Performance HUD.counts") ? "   ESP " + Esp.drawn : "") + (scale < 1 ? "   range " + (int) (scale * 100) + "%" : "");
                int x = cfg.i("Performance HUD.corner") == 0 ? 6 : mc.getWindow().getScaledWidth() - mc.textRenderer.getWidth(s) - 6;
                ctx.fill(x - 3, 3, x + mc.textRenderer.getWidth(s) + 3, 15, 0x990A0A0C);
                ctx.drawTextWithShadow(mc.textRenderer, s, x, 5, 0xFFC084FC);
            }
            String ts = Trades.statusLine();
            if (ts != null) {
                ctx.fill(6, 20, 12 + mc.textRenderer.getWidth(ts), 34, 0xCC0A0A0C);
                ctx.drawTextWithShadow(mc.textRenderer, ts, 9, 23, 0xFFFACC15);
            }
        });
    }
}
