package gg.voidmc.mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.MerchantScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.screen.MerchantScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trade Finder (read offers, rate them, keep history) and Trade Assistance.
 * Assistance only runs after the user selects a trade, opens that villager, and confirms twice.
 * Fixed delays, a visible status, a stop button and key, and a hard trade cap. No concealment.
 */
public final class Trades {
    public record Offer(String buy1, String buy2, String sell, int emeralds, int uses, int max, boolean out, int rating, String why) {}
    public record Vil(UUID id, String prof, int level, double dist) {}

    static VoidConfig cfg;
    public static final Map<UUID, List<Offer>> known = new ConcurrentHashMap<>();
    public static volatile List<Vil> nearby = List.of();
    public static final List<String> history = Collections.synchronizedList(new ArrayList<>());
    public static UUID selV; public static int selI = -1; public static String selText = "";
    static UUID last;
    static final Set<String> WANTED = Set.of("mending", "unbreaking", "efficiency", "fortune", "sharpness", "protection", "silk_touch", "looting", "power", "feather_falling");

    // assistance state
    public static boolean running;
    static int remaining, total, cool, phase, fails, idx, t;
    static long confirmUntil;
    static String confirmText = "", status = "";
    static ButtonWidget goBtn, stopBtn;
    static int[] prevUses; static UUID prevFor;

    public static void init(VoidConfig c) {
        cfg = c;
        ClientTickEvents.END_CLIENT_TICK.register(Trades::tick);
        UseEntityCallback.EVENT.register((p, w, h, e, hit) -> { if (w.isClient() && e instanceof VillagerEntity) last = e.getUuid(); return ActionResult.PASS; });
        ScreenEvents.AFTER_INIT.register((mc, screen, sw, sh) -> {
            if (!(screen instanceof MerchantScreen) || !cfg.on("Trade Assistance")) return;
            if (!Esp.allowed(mc)) {
                goBtn = ButtonWidget.builder(Text.literal("VOID: server not allowed"), b -> {}).dimensions(6, 6, 130, 20).build();
                goBtn.active = false; stopBtn = null;
                Screens.getButtons(screen).add(goBtn);
                return;
            }
            goBtn = ButtonWidget.builder(Text.literal("VOID auto-trade"), b -> onGo(mc)).dimensions(6, 6, 130, 20).build();
            stopBtn = ButtonWidget.builder(Text.literal("VOID stop"), b -> stop("Stopped by you")).dimensions(6, 28, 130, 20).build();
            Screens.getButtons(screen).add(goBtn);
            Screens.getButtons(screen).add(stopBtn);
        });
    }

    public static List<String> professions() {
        TreeSet<String> s = new TreeSet<>();
        for (Vil v : nearby) s.add(v.prof());
        return new ArrayList<>(s);
    }
    public static String statusLine() {
        if (running) return "VOID auto-trade " + (total - remaining) + "/" + total + "  (stop key or Stop button)";
        return status.isEmpty() ? null : status;
    }

    static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) { if (running) stop("Left the world"); return; }
        boolean finder = cfg.on("Trade Finder"), assist = cfg.on("Trade Assistance");
        if (!finder && !assist) { nearby = List.of(); if (running) stop("Module turned off"); return; }
        if (finder && ++t % 20 == 0) scan(mc);
        if (mc.currentScreen instanceof MerchantScreen ms) capture(ms);
        else { prevUses = null; if (running) stop("Trade window closed"); }
        if (goBtn != null && mc.currentScreen instanceof MerchantScreen && goBtn.active)
            goBtn.setMessage(Text.literal(running ? "Running " + (total - remaining) + "/" + total : System.currentTimeMillis() < confirmUntil ? confirmText : "VOID auto-trade"));
        if (running) assistTick(mc);
    }

    static void scan(MinecraftClient mc) {
        double r = cfg.n("Trade Finder.radius");
        List<Vil> out = new ArrayList<>();
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof VillagerEntity v) || e.squaredDistanceTo(mc.player) > r * r) continue;
            String prof = v.getVillagerData().getProfession().getKey().map(k -> k.getValue().getPath()).orElse("none");
            out.add(new Vil(v.getUuid(), prof, v.getVillagerData().getLevel(), Math.sqrt(e.squaredDistanceTo(mc.player))));
            if (mc.isInSingleplayer() && mc.getServer() != null) {   // single-player: read offers straight from the integrated server
                UUID id = v.getUuid(); int eid = v.getId(); var key = mc.world.getRegistryKey();
                mc.getServer().execute(() -> {
                    var sw = mc.getServer().getWorld(key);
                    if (sw != null && sw.getEntityById(eid) instanceof VillagerEntity sv && !sv.getOffers().isEmpty()) known.put(id, conv(sv.getOffers()));
                });
            }
        }
        out.sort(Comparator.comparingDouble(Vil::dist));
        nearby = out;
    }

    /** Offers the server sent when the user opened a villager window; also logs manual trades. */
    static void capture(MerchantScreen ms) {
        if (last == null) return;
        TradeOfferList list = ms.getScreenHandler().getRecipes();
        known.put(last, conv(list));
        if (prevUses != null && last.equals(prevFor) && prevUses.length == list.size())
            for (int i = 0; i < list.size(); i++) if (list.get(i).getUses() > prevUses[i] && !running)
                history.add("Traded: " + desc(list.get(i).getDisplayedFirstBuyItem()) + " -> " + desc(list.get(i).getSellItem()));
        prevUses = new int[list.size()];
        for (int i = 0; i < list.size(); i++) prevUses[i] = list.get(i).getUses();
        prevFor = last;
    }

    static List<Offer> conv(TradeOfferList l) {
        List<Offer> r = new ArrayList<>();
        for (TradeOffer o : l) {
            ItemStack a = o.getDisplayedFirstBuyItem(), b = o.getDisplayedSecondBuyItem(), s = o.getSellItem();
            int em = (a.isOf(Items.EMERALD) ? a.getCount() : 0) + (b.isOf(Items.EMERALD) ? b.getCount() : 0);
            boolean disc = o.getOriginalFirstBuyItem().getCount() > a.getCount();
            int score = 0; String why = "";
            var st = s.get(DataComponentTypes.STORED_ENCHANTMENTS);
            if (s.isOf(Items.ENCHANTED_BOOK) && st != null) {
                for (var en : st.getEnchantmentEntries()) {
                    String id = en.getKey().getKey().map(k -> k.getValue().getPath()).orElse("");
                    int max = en.getKey().value().getMaxLevel();
                    if (id.equals("mending")) { score = 3; why = "Mending"; }
                    else if (WANTED.contains(id) && en.getIntValue() >= max && score < 2) { score = em <= 30 ? 2 : 1; why = "Max-level " + id.replace('_', ' '); }
                }
            } else {
                String path = net.minecraft.registry.Registries.ITEM.getId(s.getItem()).getPath();
                if (path.startsWith("diamond_") || path.startsWith("netherite_")) { score = 1; why = "Diamond-tier gear"; }
            }
            if (disc) { score = Math.min(3, score + 1); why = why.isEmpty() ? "Discounted" : why + ", discounted"; }
            r.add(new Offer(desc(a), desc(b), desc(s), em, o.getUses(), o.getMaxUses(), o.isDisabled(), score, why));
        }
        return r;
    }
    static String desc(ItemStack s) {
        if (s.isEmpty()) return "";
        var st = s.get(DataComponentTypes.STORED_ENCHANTMENTS);
        if (s.isOf(Items.ENCHANTED_BOOK) && st != null && !st.isEmpty()) {
            StringBuilder b = new StringBuilder("Book: ");
            boolean f = true;
            for (var en : st.getEnchantmentEntries()) { if (!f) b.append(", "); f = false; b.append(Enchantment.getName(en.getKey(), en.getIntValue()).getString()); }
            return b.toString();
        }
        return (s.getCount() > 1 ? s.getCount() + "x " : "") + s.getName().getString();
    }

    public static void select(UUID v, int i, String text) { selV = v; selI = i; selText = text; }

    // ----- assistance -----
    static void onGo(MinecraftClient mc) {
        if (running) return;
        List<Offer> list = last == null ? null : known.get(last);
        if (selV == null || !selV.equals(last) || list == null || selI < 0 || selI >= list.size()) {
            status = "Select this villager's trade in Trade Finder first."; return;
        }
        int max = (int) cfg.n("Trade Assistance.max");
        long now = System.currentTimeMillis();
        if (now > confirmUntil) { confirmUntil = now + 6000; confirmText = "Confirm: " + max + " trades"; return; }   // first click asks for approval
        confirmUntil = 0; status = "";
        idx = selI; remaining = total = max; cool = 0; phase = 0; fails = 0; running = true;
        history.add("Started auto-trade x" + max + ": " + selText);
    }
    public static void stop(String why) {
        if (!running && status.isEmpty()) return;
        if (running) history.add("Stopped (" + why + "), done " + (total - remaining) + "/" + total);
        running = false; status = why;
    }
    static void assistTick(MinecraftClient mc) {
        if (!(mc.currentScreen instanceof MerchantScreen ms)) { stop("Trade window closed"); return; }
        if (--cool > 0) return;
        MerchantScreenHandler h = ms.getScreenHandler();
        if (idx >= h.getRecipes().size()) { stop("Trade no longer exists"); return; }
        TradeOffer o = h.getRecipes().get(idx);
        if (o.isDisabled()) { stop("Trade out of stock"); return; }
        if (phase == 0) {
            h.setRecipeIndex(idx); h.switchTo(idx);
            mc.getNetworkHandler().sendPacket(new SelectMerchantTradeC2SPacket(idx));
            phase = 1; cool = 3; return;
        }
        phase = 0; cool = Math.max(1, (int) cfg.n("Trade Assistance.delay"));
        if (!h.getSlot(2).hasStack()) { if (++fails >= 3) stop("Missing items or inventory full"); return; }
        fails = 0;
        mc.interactionManager.clickSlot(h.syncId, 2, 0, SlotActionType.QUICK_MOVE, mc.player);
        history.add("Auto: " + desc(o.getDisplayedFirstBuyItem()) + " -> " + desc(o.getSellItem()));
        if (--remaining <= 0) stop("Finished");
    }
}
