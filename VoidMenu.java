package gg.voidmc.mod;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import java.util.*;

/** The VOID Menu: categories, expandable module cards, live settings, key capture, search. */
public class VoidMenu extends UiScreen {
    static int cat = 0;
    static String query = "";
    static final Set<String> open = new HashSet<>();
    static final Map<String, Float> anim = new HashMap<>();
    final VoidConfig cfg;
    float scroll;
    String listening;
    int px, py, pw, ph;

    public VoidMenu(VoidConfig cfg) { super("VOID"); this.cfg = cfg; }

    @Override protected void init() {
        pw = Math.min(380, width - 12); ph = Math.min(250, height - 12); px = (width - pw) / 2; py = (height - ph) / 2;
        TextFieldWidget s = new TextFieldWidget(textRenderer, px + 88, py + 8, pw - 96, 16, Text.literal("Search"));
        s.setPlaceholder(Text.literal("Search modules"));
        s.setText(query);
        s.setChangedListener(t -> { query = t.toLowerCase(); scroll = 0; });
        addDrawableChild(s);
    }

    /** Compatibility check: why a module can't run right now, or null. */
    static String blocked(String m) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return null;
        return switch (m) {
            case "Flight", "Armor Switch" -> mc.isInSingleplayer() ? null : "Single-player only";
            case "Performance HUD", "Adaptive ESP", "Configuration Manager" -> null;
            default -> Esp.allowed(mc) ? null : "Server not allowed";
        };
    }

    static void run(String k, VoidConfig cfg) {
        MinecraftClient mc = MinecraftClient.getInstance();
        switch (k) {
            case "Trade Finder.openbtn" -> mc.setScreen(new TradeScreen(cfg));
            case "Configuration Manager.save" -> cfg.write(VoidConfig.file());
            case "Configuration Manager.saveslot" -> cfg.saveProfile(cfg.i("Configuration Manager.slot"));
            case "Configuration Manager.loadslot" -> cfg.loadProfile(cfg.i("Configuration Manager.slot"));
            case "Configuration Manager.reset" -> cfg.reset();
            case "Configuration Manager.allow" -> {
                ServerInfo si = mc.getCurrentServerEntry();
                if (si != null && !mc.isInSingleplayer()) {
                    String a = si.address.toLowerCase();
                    if (!cfg.allowedServers.remove(a)) cfg.allowedServers.add(a);
                    cfg.save();
                }
            }
            default -> {}
        }
    }
    static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0); }

    @Override public boolean keyPressed(int key, int sc, int mod) {
        if (listening != null) { cfg.set(listening, key == 256 ? -1 : key); listening = null; return true; }
        return super.keyPressed(key, sc, mod);
    }
    @Override public boolean mouseScrolled(double mx, double my, double hx, double vy) { scroll = Math.max(0, scroll - (float) vy * 14); return true; }
    @Override void onRelease() { cfg.save(); }

    @Override public void render(DrawContext c, int mx, int my, float d) {
        hits.clear();
        panel(c, px, py, pw, ph);
        c.fill(px, py, px + 80, py + ph, SIDE);
        c.drawText(textRenderer, Text.literal("V O I D").styled(s -> s.withBold(true).withColor(0xC084FC)), px + 12, py + 12, 0xFFFFFFFF, false);
        for (int i = 0; i < Mods.CATS.length; i++) {
            int y = py + 36 + i * 22; final int k = i;
            boolean on = i == cat && query.isEmpty();
            if (on) { c.fill(px + 4, y, px + 76, y + 20, 0x22A855F7); c.fill(px + 4, y, px + 6, y + 20, ACC); }
            txt(c, Mods.CATS[i], px + 12, y + 6, on ? GLOW : DIM);
            hit(px + 4, y, 72, 20, () -> { cat = k; scroll = 0; });
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean ok = mc.isInSingleplayer() || Esp.allowed(mc);
        txt(c, mc.isInSingleplayer() ? "Single-player" : ok ? "Server: allowed" : "Server: blocked", px + 8, py + ph - 14, ok ? DIM : WARN);

        int x0 = px + 88, cw = pw - 96, top = py + 30, bot = py + ph - 16;
        List<Mods.M> list = new ArrayList<>();
        for (Mods.M m : Mods.ALL)
            if (query.isEmpty() ? m.cat().equals(Mods.CATS[cat]) : m.name().toLowerCase().contains(query)) list.add(m);
        int y = top - (int) scroll, startY = y;
        for (Mods.M m : list) {
            String n = m.name();
            float tg = open.contains(n) ? 1f : 0f, a = anim.getOrDefault(n, 0f);
            a += (tg - a) * 0.3f; if (Math.abs(tg - a) < 0.02f) a = tg;
            anim.put(n, a);
            int h = 24 + Math.round((m.s().size() * 18 + 6) * a);
            if (y + h > top && y < bot) {
                c.enableScissor(x0, Math.max(y, top), x0 + cw, Math.min(y + h, bot));
                boolean on = cfg.on(n);
                int ry = Math.max(y, top), rh = Math.min(y + 24, bot) - ry;
                c.fill(x0, y, x0 + cw, y + h, CARD);
                if (mx >= x0 && mx < x0 + cw && my >= ry && my < ry + rh) c.fill(x0, y, x0 + cw, y + 24, HOVER);
                if (on) c.fill(x0, y, x0 + 2, y + h, ACC);
                txt(c, n, x0 + 8, y + 8, on ? TXT : DIM);
                String why = blocked(n);
                if (why != null) txt(c, why, x0 + 14 + textRenderer.getWidth(n), y + 8, WARN);
                pill(c, x0 + cw - 42, y + 6, 28, 12, on);
                txt(c, a > 0.5f ? "v" : ">", x0 + cw - 10, y + 8, DIM);
                hit(x0, ry, cw - 46, rh, () -> { if (!open.remove(n)) open.add(n); });
                hit(x0 + cw - 46, ry, 40, rh, () -> cfg.toggle(n));
                if (a > 0.02f) for (int i = 0; i < m.s().size(); i++) setting(c, m.s().get(i), x0, y + 27 + i * 18, cw, top, bot, y + h);
                c.disableScissor();
            }
            y += h + 4;
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, y - startY - (bot - top))));
        if (listening != null) txt(c, "Press a key  (Esc clears)", x0, py + ph - 12, GLOW);
        super.render(c, mx, my, d);
    }

    void setting(DrawContext c, Mods.S s, int x, int y, int w, int top, int bot, int cardBot) {
        int rx = x + w - 10;
        boolean vis = y >= top && y + 18 <= bot && y + 18 <= cardBot;
        String k = s.key();
        txt(c, s.label(), x + 10, y + 5, DIM);
        switch (s.t()) {
            case BOOL -> {
                boolean v = cfg.b(k);
                pill(c, rx - 22, y + 4, 22, 10, v);
                if (vis) hit(rx - 28, y, 34, 18, () -> cfg.set(k, v ? 0 : 1));
            }
            case CHOICE -> {
                int n = s.opts().length, i = Math.max(0, Math.min(cfg.i(k), n - 1));
                String o = "< " + s.opts()[i] + " >";
                int tw = textRenderer.getWidth(o);
                txt(c, o, rx - tw, y + 5, GLOW);
                if (vis) hit(rx - tw - 4, y, tw + 8, 18, () -> cfg.set(k, (i + (lastBtn == 1 ? -1 : 1) + n) % n));
            }
            case SLIDER -> {
                double v = cfg.n(k), f = (v - s.min()) / (s.max() - s.min());
                int tx = rx - 90, kx = tx + (int) (90 * f);
                c.fill(tx, y + 8, tx + 90, y + 10, OFF); c.fill(tx, y + 8, kx, y + 10, ACC); c.fill(kx - 2, y + 5, kx + 2, y + 13, 0xFFFFFFFF);
                String vs = fmt(v);
                txt(c, vs, tx - 6 - textRenderer.getWidth(vs), y + 5, TXT);
                if (vis) slide(tx - 2, y, 94, 18, fr -> {
                    double nv = Math.round((s.min() + fr * (s.max() - s.min())) / s.step()) * s.step();
                    cfg.put(k, Math.max(s.min(), Math.min(s.max(), nv)));
                });
            }
            case COLOR -> {
                int col = cfg.i(k);
                c.fill(rx - 14, y + 3, rx, y + 15, 0xFF000000 | col);
                if (vis) hit(rx - 18, y, 22, 18, () -> {
                    int idx = 0, n = Mods.PRESETS.length;
                    for (int j = 0; j < n; j++) if (Mods.PRESETS[j] == col) idx = j;
                    cfg.set(k, Mods.PRESETS[(idx + (lastBtn == 1 ? -1 : 1) + n) % n]);
                });
            }
            case KEY -> {
                int code = cfg.i(k);
                boolean l = k.equals(listening);
                String ks = l ? "press key" : code <= 0 ? "None" : InputUtil.fromKeyCode(code, 0).getLocalizedText().getString();
                int tw = textRenderer.getWidth(ks) + 10;
                c.fill(rx - tw, y + 2, rx, y + 16, l ? 0x55A855F7 : OFF);
                txt(c, ks, rx - tw + 5, y + 5, TXT);
                if (vis) hit(rx - tw, y, tw, 18, () -> listening = k);
            }
            case ACTION -> {
                int tw = textRenderer.getWidth("Run") + 10;
                c.fill(rx - tw, y + 2, rx, y + 16, OFF);
                txt(c, "Run", rx - tw + 5, y + 5, GLOW);
                if (vis) hit(rx - tw, y, tw, 18, () -> run(k, cfg));
            }
        }
    }
}
