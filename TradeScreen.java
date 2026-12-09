package gg.voidmc.mod;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import java.util.*;

/** Trade Finder window: nearby villagers, filterable offers, favorable highlights, trade history. */
public class TradeScreen extends UiScreen {
    static final int[] RATE = {0xFF8B8B97, 0xFF22D3EE, 0xFFC084FC, 0xFFFACC15};
    static String prof = "All"; static UUID sel; static int tab = 0;
    final VoidConfig cfg; float scroll;

    public TradeScreen(VoidConfig cfg) { super("Trade Finder"); this.cfg = cfg; }

    @Override public boolean mouseScrolled(double mx, double my, double hx, double vy) { scroll = Math.max(0, scroll - (float) vy * 14); return true; }

    @Override public void render(DrawContext c, int mx, int my, float d) {
        hits.clear();
        int pw = Math.min(400, width - 12), ph = Math.min(250, height - 12), px = (width - pw) / 2, py = (height - ph) / 2;
        panel(c, px, py, pw, ph);
        c.fill(px, py, px + 120, py + ph, SIDE);
        c.drawText(textRenderer, Text.literal("TRADE FINDER").styled(s -> s.withBold(true).withColor(0xC084FC)), px + 10, py + 10, 0xFFFFFFFF, false);

        List<String> profs = new ArrayList<>(List.of("All")); profs.addAll(Trades.professions());
        if (!profs.contains(prof)) prof = "All";
        c.fill(px + 6, py + 26, px + 114, py + 44, CARD);
        txt(c, "< " + prof + " >", px + 12, py + 31, GLOW);
        hit(px + 6, py + 26, 108, 18, () -> prof = profs.get((profs.indexOf(prof) + (lastBtn == 1 ? -1 : 1) + profs.size()) % profs.size()));

        List<Trades.Vil> vs = new ArrayList<>();
        for (Trades.Vil v : Trades.nearby) if (prof.equals("All") || v.prof().equals(prof)) vs.add(v);
        if (sel == null && !vs.isEmpty()) sel = vs.get(0).id();
        int y = py + 50;
        c.enableScissor(px, py + 48, px + 120, py + ph - 6);
        for (Trades.Vil v : vs) {
            if (y > py + ph - 20) break;
            boolean on = v.id().equals(sel);
            c.fill(px + 6, y, px + 114, y + 22, on ? HOVER : CARD);
            if (on) c.fill(px + 6, y, px + 8, y + 22, ACC);
            txt(c, v.prof().replace('_', ' ') + " L" + v.level(), px + 12, y + 3, TXT);
            txt(c, (int) v.dist() + " m", px + 12, y + 12, DIM);
            hit(px + 6, y, 108, 22, () -> { sel = v.id(); scroll = 0; });
            y += 24;
        }
        c.disableScissor();
        if (vs.isEmpty()) txt(c, "No villagers in range", px + 8, py + 52, DIM);

        int x0 = px + 128, cw = pw - 136, top = py + 34, bot = py + ph - 24;
        for (int i = 0; i < 2; i++) {
            final int k = i;
            c.fill(x0 + i * 66, py + 8, x0 + i * 66 + 62, py + 26, tab == i ? 0x33A855F7 : CARD);
            txt(c, i == 0 ? "Offers" : "History", x0 + i * 66 + 10, py + 13, tab == i ? GLOW : DIM);
            hit(x0 + i * 66, py + 8, 62, 18, () -> { tab = k; scroll = 0; });
        }
        boolean fav = cfg.b("Trade Finder.favorable");
        txt(c, "Favorable only", x0 + cw - 84, py + 13, DIM);
        pill(c, x0 + cw - 22, py + 14, 22, 10, fav);
        hit(x0 + cw - 90, py + 8, 94, 18, () -> cfg.set("Trade Finder.favorable", fav ? 0 : 1));

        c.enableScissor(x0, top, x0 + cw, bot);
        int ry = top - (int) scroll, startY = ry;
        if (tab == 0) {
            List<Trades.Offer> offers = sel == null ? null : Trades.known.get(sel);
            if (offers == null) txt(c, "Offers unknown. Open this villager's trade window once.", x0, top + 4, DIM);
            else for (int i = 0; i < offers.size(); i++) {
                Trades.Offer o = offers.get(i);
                if (fav && o.rating() < 2) continue;
                boolean chosen = sel.equals(Trades.selV) && i == Trades.selI;
                c.fill(x0, ry, x0 + cw, ry + 30, chosen ? HOVER : CARD);
                c.fill(x0, ry, x0 + 2, ry + 30, RATE[o.rating()]);
                String cost = o.buy1() + (o.buy2().isEmpty() ? "" : " + " + o.buy2());
                txt(c, textRenderer.trimToWidth(cost + "  ->  " + o.sell(), cw - 12), x0 + 8, ry + 4, o.out() ? DIM : TXT);
                String info = "Uses " + o.uses() + "/" + o.max() + (o.out() ? " (sold out)" : "") + "   " + o.emeralds() + " emeralds" + (o.why().isEmpty() ? "" : "   " + o.why());
                txt(c, textRenderer.trimToWidth(info, cw - 12), x0 + 8, ry + 17, RATE[o.rating()]);
                final int idx = i; final String label = o.buy1() + " -> " + o.sell();
                if (ry >= top - 10 && ry + 30 <= bot + 10) hit(x0, Math.max(ry, top), cw, 30, () -> Trades.select(sel, idx, label));
                ry += 33;
            }
        } else {
            synchronized (Trades.history) {
                if (Trades.history.isEmpty()) txt(c, "No trades yet.", x0, top + 4, DIM);
                for (int i = Trades.history.size() - 1; i >= 0; i--) { txt(c, textRenderer.trimToWidth(Trades.history.get(i), cw), x0, ry + 2, TXT); ry += 12; }
            }
        }
        c.disableScissor();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, ry - startY - (bot - top))));
        String foot = Trades.selV == null ? "Click an offer to select it for Trade Assistance." : "Selected: " + Trades.selText;
        txt(c, textRenderer.trimToWidth(foot, cw), x0, py + ph - 16, GLOW);
        super.render(c, mx, my, d);
    }
}
