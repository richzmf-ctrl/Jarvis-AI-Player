package com.zmf.ai.marvel.client;

import com.zmf.ai.marvel.MarvelData;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** ModuleDNA radial power wheel: point at a power and click to select it (V casts it). */
public final class PowerWheelScreen extends Screen {
    private int hover = -1;

    public PowerWheelScreen() { super(Component.literal("Power Wheel")); }

    private List<String> wheel() { return ClientState.list(ClientState.profile(), "wheel"); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        List<String> w = wheel();
        int cx = width / 2, cy = height / 2, r = Math.min(width, height) / 3;
        g.fill(0, 0, width, height, 0x60000000);
        double mx = g.mouseX() - cx, my = g.mouseY() - cy;
        hover = -1;
        if (!w.isEmpty() && Math.hypot(mx, my) > 18) {
            double a = Math.atan2(my, mx) + Math.PI / 2;
            if (a < 0) a += Math.PI * 2;
            hover = (int) Math.round(a / (Math.PI * 2 / w.size())) % w.size();
        }
        String sel = ClientState.str(ClientState.profile(), "selected");
        var cds = ClientState.obj("cooldowns");
        for (int i = 0; i < w.size(); i++) {
            double a = i * Math.PI * 2 / w.size() - Math.PI / 2;
            int x = cx + (int) (Math.cos(a) * r), y = cy + (int) (Math.sin(a) * r);
            var d = MarvelData.get().power(w.get(i));
            if (d == null) continue;
            int col = 0xFF000000 | d.color();
            boolean h = i == hover, s = d.id().equals(sel);
            int bw = Math.max(70, font.width(d.name()) + 12);
            g.fill(x - bw / 2 - 2, y - 13, x + bw / 2 + 2, y + 13, h ? col : 0xC0101828);
            g.outline(x - bw / 2 - 2, y - 13, bw + 4, 26, s ? 0xFFE8B23A : col);
            g.centeredText(font, d.name(), x, y - 8, h ? 0xFF000000 : 0xFFFFFFFF);
            String sub = cds.has(d.id()) ? (cds.get(d.id()).getAsInt() / 20 + 1) + "s" : d.energy() > 0 ? (int) d.energy() + " energy" : "ready";
            g.centeredText(font, sub, x, y + 2, h ? 0xFF202020 : 0xFFB8C0CC);
        }
        g.centeredText(font, w.isEmpty() ? "No active powers unlocked yet (Power Command Center)" : hover >= 0 ? "Click to select" : "Point at a power", cx, cy - 4, 0xFFE8B23A);
        g.centeredText(font, String.format("Energy %d/%d", (int) ClientState.num(ClientState.profile(), "energy"), (int) ClientState.num(ClientState.profile(), "maxEnergy")), cx, cy + 8, 0xFF6BC8FF);
        super.extractRenderState(g);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        List<String> w = wheel();
        if (hover >= 0 && hover < w.size()) ClientState.op("select", "id", w.get(hover));
        onClose();
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
