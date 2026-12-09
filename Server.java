package gg.voidmc.mod;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.item.*;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.Unit;
import java.util.*;

/** Flight and Armor Switch. Runs on the integrated server, host only, so it never touches other servers. */
public final class Server {
    static final Set<UUID> flying = new HashSet<>();
    static final String MARK = "void_glide";

    public static void init(VoidConfig cfg) {
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (!s.isSingleplayer()) return;
            for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
                if (!s.isHost(p.getGameProfile())) continue;
                flight(cfg, p);
                armor(cfg, p);
            }
        });
    }

    static void flight(VoidConfig c, ServerPlayerEntity p) {
        PlayerAbilities a = p.getAbilities();
        float speed = 0.05f * (float) c.n("Flight.speed");
        if (c.on("Flight")) {
            if (!a.allowFlying || a.getFlySpeed() != speed || !flying.contains(p.getUuid())) {
                a.allowFlying = true; a.setFlySpeed(speed); flying.add(p.getUuid()); p.sendAbilitiesUpdate();
            }
        } else if (flying.remove(p.getUuid())) {
            a.setFlySpeed(0.05f);
            if (!p.isCreative() && !p.isSpectator()) { a.allowFlying = false; a.flying = false; }
            p.sendAbilitiesUpdate();
        }
    }

    /** Gives the equipped chestplate Minecraft's own glider component. It stays an iron chestplate. */
    static void armor(VoidConfig c, ServerPlayerEntity p) {
        Item target = Registries.ITEM.get(Identifier.of(Mods.ARMOR[c.i("Armor Switch.item")]));
        ItemStack chest = p.getEquippedStack(EquipmentSlot.CHEST);
        boolean grant = c.on("Armor Switch") && target != Items.AIR && chest.isOf(target);
        for (ItemStack s : p.getInventory().main) strip(s);
        if (grant) {
            if (!chest.contains(DataComponentTypes.GLIDER)) {
                chest.set(DataComponentTypes.GLIDER, Unit.INSTANCE);
                chest.apply(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT, n -> n.apply(t -> t.putBoolean(MARK, true)));
            }
        } else strip(chest);
    }

    /** Removes only gliders that VOID added, never a real Elytra. */
    static void strip(ItemStack s) {
        if (s.isEmpty() || s.isOf(Items.ELYTRA) || !s.contains(DataComponentTypes.GLIDER)) return;
        if (!s.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT).contains(MARK)) return;
        s.remove(DataComponentTypes.GLIDER);
        s.apply(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT, n -> n.apply(t -> t.remove(MARK)));
    }
}
