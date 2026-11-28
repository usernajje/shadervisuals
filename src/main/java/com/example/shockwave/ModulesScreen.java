package com.example.shockwave;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * "Shader Visuals" module menu: search, scrollable two-column toggle grid.
 * Left-click a card to toggle it, right-click it to open the colour picker.
 */
public class ModulesScreen extends Screen {
    private static final int BG = 0xF0141418, CARD = 0xFF1E1E24, CARD_HOVER = 0xFF282830,
            BTN = 0xFF2A2A32, TEXT = 0xFFFFFFFF, SUB = 0xFF8A8A96, OFF = 0xFF3A3A44, POPUP = 0xFF22222A;
    private static final int CARD_H = 44, GAP = 10;
    private static final int WHEEL_R = 50, CELL = 4, SQ = 100, POP_W = 252, POP_H = 160;

    private final Screen parent;
    private EditBox search;
    private double scroll;
    private int px, py, pw, ph, listTop, listBottom, colW;

    // colour picker state
    private String pickerId = null;
    private float hue, sat, val;
    private int drag = 0; // 0 none, 1 wheel, 2 square

    public ModulesScreen(Screen parent) {
        super(Component.literal("Shader Visuals"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 30, 560);
        ph = Math.min(height - 30, 380);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        listTop = py + 96;
        listBottom = py + ph - 12;
        colW = (pw - 32 - 12) / 2;

        search = new EditBox(font, px + pw - 196, py + 22, 176, 20, Component.literal("Search"));
        search.setHint(Component.literal("Search modules..."));
        search.setResponder(s -> scroll = 0);
        addRenderableWidget(search);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) { /* drawn in render() */ }

    private List<Modules.Module> visible() {
        String q = search == null ? "" : search.getValue().trim().toLowerCase();
        List<Modules.Module> out = new ArrayList<>();
        for (Modules.Module m : Modules.ALL)
            if (q.isEmpty() || m.name().toLowerCase().contains(q) || m.desc().toLowerCase().contains(q)) out.add(m);
        return out;
    }

    private int contentHeight(int n) { return ((n + 1) / 2) * (CARD_H + GAP); }
    private double maxScroll(int n) { return Math.max(0, contentHeight(n) - (listBottom - listTop)); }
    private static Component bold(String s) { return Component.literal(s).withStyle(ChatFormatting.BOLD); }
    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // picker geometry
    private int popX() { return px + (pw - POP_W) / 2; }
    private int popY() { return py + (ph - POP_H) / 2; }
    private int wheelCx() { return popX() + 14 + WHEEL_R; }
    private int wheelCy() { return popY() + 38 + WHEEL_R; }
    private int sqX() { return popX() + POP_W - 14 - SQ; }
    private int sqY() { return popY() + 38; }

    // ---------- rendering ----------
    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        boolean popup = pickerId != null;
        int hmx = popup ? -1000 : mx, hmy = popup ? -1000 : my; // no hover behind the popup

        g.fill(0, 0, width, height, 0x88000000);
        g.fill(px, py, px + pw, py + ph, BG);

        boolean backHover = in(hmx, hmy, px + 14, py + 14, 34, 34);
        g.fill(px + 14, py + 14, px + 48, py + 48, backHover ? CARD_HOVER : BTN);
        g.drawCenteredString(font, "<", px + 31, py + 27, TEXT);
        g.drawString(font, bold("Shader Visuals"), px + 60, py + 18, TEXT, false);
        g.drawString(font, "Looks & effects", px + 60, py + 32, SUB, false);

        // "set all" swatches
        int ry = py + 64;
        g.drawString(font, "All", px + 16, ry + 5, SUB, false);
        int i = 0;
        for (int rgb : ShockwaveClient.PRESETS.values()) {
            int x = px + 44 + i * 22;
            g.fill(x, ry, x + 16, ry + 16, 0xFF000000 | rgb);
            i++;
        }
        g.drawString(font, "Right-click a module for its colour", px + pw - 16 - font.width("Right-click a module for its colour"), ry + 5, SUB, false);

        super.render(g, mx, my, pt); // search box

        List<Modules.Module> list = visible();
        scroll = Math.max(0, Math.min(scroll, maxScroll(list.size())));
        g.enableScissor(px + 8, listTop, px + pw - 8, listBottom);
        for (int n = 0; n < list.size(); n++) {
            Modules.Module m = list.get(n);
            int x = px + 16 + (n % 2) * (colW + 12);
            int y = listTop + (n / 2) * (CARD_H + GAP) - (int) scroll;
            if (y + CARD_H < listTop || y > listBottom) continue;
            boolean hover = hmy >= listTop && hmy <= listBottom && in(hmx, hmy, x, y, colW, CARD_H);
            g.fill(x, y, x + colW, y + CARD_H, hover ? CARD_HOVER : CARD);
            g.drawString(font, bold(m.name()), x + 14, y + 10, m.implemented() ? TEXT : SUB, false);
            g.drawString(font, m.implemented() ? m.desc() : "Coming soon", x + 14, y + 24, SUB, false);

            int accent = 0xFF000000 | Modules.color(m.id());
            boolean on = m.implemented() && Modules.on(m.id());
            int tx = x + colW - 46, ty = y + 14;
            if (m.implemented()) g.fill(tx - 18, ty + 4, tx - 10, ty + 12, accent); // colour dot
            g.fill(tx, ty, tx + 30, ty + 16, on ? accent : OFF);
            int kx = on ? tx + 16 : tx + 2;
            g.fill(kx, ty + 2, kx + 12, ty + 14, m.implemented() ? 0xFFFFFFFF : 0xFF6A6A74);
        }
        g.disableScissor();

        double max = maxScroll(list.size());
        if (max > 0) {
            int trackH = listBottom - listTop;
            int barH = Math.max(24, (int) (trackH * (trackH / (double) contentHeight(list.size()))));
            int barY = listTop + (int) ((trackH - barH) * (scroll / max));
            g.fill(px + pw - 10, barY, px + pw - 7, barY + barH, 0xFF55555F);
        }

        if (popup) renderPicker(g);
    }

    private void renderPicker(GuiGraphics g) {
        Modules.Module mod = null;
        for (Modules.Module m : Modules.ALL) if (m.id().equals(pickerId)) mod = m;
        int x0 = popX(), y0 = popY();
        g.fill(x0 - 1, y0 - 1, x0 + POP_W + 1, y0 + POP_H + 1, 0xFF3A3A44);
        g.fill(x0, y0, x0 + POP_W, y0 + POP_H, POPUP);
        g.drawString(font, bold((mod == null ? "" : mod.name()) + " colour"), x0 + 14, y0 + 12, TEXT, false);
        g.drawString(font, "x", x0 + POP_W - 18, y0 + 12, SUB, false);

        // hue/saturation wheel
        int cx = wheelCx(), cy = wheelCy();
        for (int dy = -WHEEL_R; dy < WHEEL_R; dy += CELL) {
            for (int dx = -WHEEL_R; dx < WHEEL_R; dx += CELL) {
                double ox = dx + CELL / 2.0, oy = dy + CELL / 2.0;
                double r = Math.sqrt(ox * ox + oy * oy);
                if (r > WHEEL_R) continue;
                float h = (float) ((Math.atan2(oy, ox) / (Math.PI * 2) + 1) % 1);
                g.fill(cx + dx, cy + dy, cx + dx + CELL, cy + dy + CELL, 0xFF000000 | Mth.hsvToRgb(h, (float) (r / WHEEL_R), 1f));
            }
        }
        double ang = hue * Math.PI * 2;
        marker(g, (int) (cx + Math.cos(ang) * sat * WHEEL_R), (int) (cy + Math.sin(ang) * sat * WHEEL_R));

        // saturation (x) / brightness (y) square
        int sx = sqX(), sy = sqY();
        for (int yy = 0; yy < SQ; yy += CELL) {
            for (int xx = 0; xx < SQ; xx += CELL) {
                float s = (xx + CELL / 2f) / SQ, v = 1f - (yy + CELL / 2f) / SQ;
                g.fill(sx + xx, sy + yy, sx + xx + CELL, sy + yy + CELL, 0xFF000000 | Mth.hsvToRgb(hue, s, v));
            }
        }
        marker(g, (int) (sx + sat * SQ), (int) (sy + (1 - val) * SQ));

        // current colour preview
        g.fill(x0 + 14, y0 + POP_H - 14, x0 + POP_W - 14, y0 + POP_H - 8, 0xFF000000 | Mth.hsvToRgb(hue, sat, val));
    }

    private static void marker(GuiGraphics g, int x, int y) {
        g.fill(x - 4, y - 4, x + 4, y + 4, 0xFF000000);
        g.fill(x - 2, y - 2, x + 2, y + 2, 0xFFFFFFFF);
    }

    // ---------- picker logic ----------
    private void openPicker(String id) {
        pickerId = id;
        int c = Modules.color(id);
        float r = ((c >> 16) & 0xFF) / 255f, gg = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        float max = Math.max(r, Math.max(gg, b)), min = Math.min(r, Math.min(gg, b)), d = max - min;
        val = max;
        sat = max == 0 ? 0 : d / max;
        float h;
        if (d == 0) h = 0;
        else if (max == r) h = ((gg - b) / d) % 6;
        else if (max == gg) h = (b - r) / d + 2;
        else h = (r - gg) / d + 4;
        h /= 6f;
        hue = h < 0 ? h + 1 : h;
    }

    private void applyPicker() {
        if (pickerId != null) Modules.setColor(pickerId, Mth.hsvToRgb(hue, sat, val));
    }

    private void updateDrag(double mx, double my) {
        if (drag == 1) {
            double dx = mx - wheelCx(), dy = my - wheelCy();
            hue = (float) ((Math.atan2(dy, dx) / (Math.PI * 2) + 1) % 1);
            sat = (float) Math.min(1.0, Math.sqrt(dx * dx + dy * dy) / WHEEL_R);
        } else if (drag == 2) {
            sat = (float) Mth.clamp((mx - sqX()) / SQ, 0, 1);
            val = (float) (1 - Mth.clamp((my - sqY()) / SQ, 0, 1));
        }
        applyPicker();
    }

    // ---------- input ----------
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int btn = event.button();

        if (pickerId != null) {
            if (btn == 0 && in(mx, my, popX() + POP_W - 24, popY() + 6, 20, 20)) { closePicker(); return true; }
            if (btn == 0 && Math.hypot(mx - wheelCx(), my - wheelCy()) <= WHEEL_R + 4) { drag = 1; updateDrag(mx, my); return true; }
            if (btn == 0 && in(mx, my, sqX(), sqY(), SQ, SQ)) { drag = 2; updateDrag(mx, my); return true; }
            if (!in(mx, my, popX(), popY(), POP_W, POP_H)) closePicker();
            return true; // popup is modal
        }

        if (super.mouseClicked(event, doubleClick)) return true;

        if (btn == 0 && in(mx, my, px + 14, py + 14, 34, 34)) { onClose(); return true; }

        if (btn == 0) {
            int ry = py + 64, i = 0;
            for (int rgb : ShockwaveClient.PRESETS.values()) {
                if (in(mx, my, px + 44 + i * 22, ry, 16, 16)) { Modules.setAll(rgb); return true; }
                i++;
            }
        }

        if (my >= listTop && my <= listBottom) {
            List<Modules.Module> list = visible();
            for (int n = 0; n < list.size(); n++) {
                Modules.Module m = list.get(n);
                int x = px + 16 + (n % 2) * (colW + 12);
                int y = listTop + (n / 2) * (CARD_H + GAP) - (int) scroll;
                if (!m.implemented() || !in(mx, my, x, y, colW, CARD_H)) continue;
                if (btn == 0) { Modules.toggle(m.id()); return true; }
                if (btn == 1) { openPicker(m.id()); return true; }
            }
        }
        return false;
    }

    private void closePicker() {
        pickerId = null;
        drag = 0;
        Modules.save();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (pickerId != null && drag != 0) { updateDrag(event.x(), event.y()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (drag != 0) { drag = 0; Modules.save(); return true; }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (pickerId != null) return true;
        scroll = Math.max(0, Math.min(scroll - sy * 24, maxScroll(visible().size())));
        return true;
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }
}
