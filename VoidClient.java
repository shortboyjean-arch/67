package gg.voidmc.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import java.util.*;

public class VoidClient implements ClientModInitializer {
    public static VoidConfig config;
    record Bind(String key, Runnable run, boolean always) {}

    @Override public void onInitializeClient() {
        config = VoidConfig.load();
        Esp.init(config); Freecam.init(config); Server.init(config); Trades.init(config); Hud.init(config);
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.void.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.void"));

        // Every module gets a rebindable toggle key (set in the menu); a few have extra actions.
        List<Bind> binds = new ArrayList<>();
        for (Mods.M m : Mods.ALL) binds.add(new Bind(m.name() + ".bind", () -> config.toggle(m.name()), false));
        binds.add(new Bind("Trade Finder.open", () -> MinecraftClient.getInstance().setScreen(new TradeScreen(config)), false));
        binds.add(new Bind("Trade Assistance.stop", () -> Trades.stop("Stop key"), true));

        Set<String> down = new HashSet<>();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menu.wasPressed()) mc.setScreen(new VoidMenu(config));
            if (mc.player == null) return;
            long win = mc.getWindow().getHandle();
            for (Bind b : binds) {
                int code = config.i(b.key());
                if (code <= 0 || (!b.always() && mc.currentScreen != null)) { down.remove(b.key()); continue; }
                boolean p = InputUtil.isKeyPressed(win, code);
                if (p && down.add(b.key())) b.run().run(); else if (!p) down.remove(b.key());
            }
        });
    }
}
