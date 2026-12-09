package gg.voidmc.mod;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import java.util.*;
import java.util.function.DoubleConsumer;

/** Shared look and immediate-mode input for VOID screens. */
abstract class UiScreen extends Screen {
    static final int BG = 0xF00B0B0F, SIDE = 0xFF0E0E12, CARD = 0xFF15151B, HOVER = 0xFF1D1D25, ACC = 0xFFA855F7, GLOW = 0xFFC084FC,
        TXT = 0xFFECECF1, DIM = 0xFF8B8B97, OFF = 0xFF2C2C34, WARN = 0xFFF87171;
    record R(int x, int y, int w, int h, Runnable click, DoubleConsumer drag) {
        boolean in(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
    final List<R> hits = new ArrayList<>();
    R dragging;
    final long opened = Util.getMeasuringTimeMs();
    int lastBtn;

    protected UiScreen(String t) { super(Text.literal(t)); }
    void hit(int x, int y, int w, int h, Runnable r) { if (w > 0 && h > 0) hits.add(new R(x, y, w, h, r, null)); }
    void slide(int x, int y, int w, int h, DoubleConsumer d) { hits.add(new R(x, y, w, h, null, d)); }
    float fade() { return Math.min(1f, (Util.getMeasuringTimeMs() - opened) / 200f); }
    void onRelease() {}

    @Override public boolean mouseClicked(double mx, double my, int b) {
        if (super.mouseClicked(mx, my, b)) return true;
        for (int i = hits.size() - 1; i >= 0; i--) {
            R r = hits.get(i);
            if (!r.in(mx, my)) continue;
            lastBtn = b;
            if (r.click() != null) r.click().run();
            if (r.drag() != null) { dragging = r; r.drag().accept(Math.max(0, Math.min(1, (mx - r.x()) / r.w()))); }
            return true;
        }
        return false;
    }
    @Override public boolean mouseDragged(double mx, double my, int b, double dx, double dy) {
        if (dragging != null) { dragging.drag().accept(Math.max(0, Math.min(1, (mx - dragging.x()) / dragging.w()))); return true; }
        return super.mouseDragged(mx, my, b, dx, dy);
    }
    @Override public boolean mouseReleased(double mx, double my, int b) {
        if (dragging != null) { dragging = null; onRelease(); return true; }
        return super.mouseReleased(mx, my, b);
    }
    @Override public void renderBackground(DrawContext c, int mx, int my, float d) {}

    void txt(DrawContext c, String s, int x, int y, int col) { c.drawText(textRenderer, s, x, y, col, false); }
    void pill(DrawContext c, int x, int y, int w, int h, boolean on) {
        c.fill(x, y, x + w, y + h, on ? ACC : OFF);
        int k = h - 4, kx = on ? x + w - k - 2 : x + 2;
        c.fill(kx, y + 2, kx + k, y + 2 + k, 0xFFFFFFFF);
    }
    void panel(DrawContext c, int x, int y, int w, int h) {
        c.fill(0, 0, width, height, ((int) (0xB0 * fade()) << 24) | 0x050507);
        c.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0x66A855F7);
        c.fill(x, y, x + w, y + h, BG);
    }
}
