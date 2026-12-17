package com.zmf.ai.mod.ui;

import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.mod.LivingPlayerMod;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Compact Avengers-styled status panel: mode, hero, mission, current action and recent activity. */
public final class Hud implements HudElement {
    private static final int RED = 0xFFB11313, GOLD = 0xFFE8B23A, WHITE = 0xFFFFFFFF, GREY = 0xFFB8C0CC, BG = 0xA0101828;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        var rt = LivingPlayerMod.runtime();
        var brain = LivingPlayerMod.brain();
        Minecraft mc = Minecraft.getInstance();
        if (rt == null || brain == null || !rt.config.showHud || mc.player == null || mc.gui.hud.isHidden()) return;
        var font = mc.font;
        ControlMode mode = rt.mode();
        HeroPreset hero = rt.heroes().get(rt.activeHero());
        String l1 = "ZMF AI  " + mode.name() + (hero != null ? "  |  " + hero.name : "");
        String l2 = trim(font, brain.status(), 220);
        var m = rt.activeMission();
        String l3 = m == null ? "" : trim(font, m.title + "  " + Math.round(m.progress() * 100) + "%", 220);
        var recent = rt.feed().recent(3);
        int x = 4, y = 4, w = 230, lines = 2 + (l3.isEmpty() ? 0 : 1) + recent.size();
        g.fill(x - 2, y - 2, x + w, y + lines * 10 + 2, BG);
        g.fill(x - 2, y - 2, x, y + lines * 10 + 2, mode.aiControlsInput ? RED : GOLD);
        g.text(font, l1, x + 3, y, GOLD, true); y += 10;
        g.text(font, l2, x + 3, y, WHITE, true); y += 10;
        if (!l3.isEmpty()) { g.text(font, l3, x + 3, y, GREY, true); y += 10; }
        for (var e : recent) { g.text(font, trim(font, e.message(), 220), x + 3, y, GREY, false); y += 10; }
    }

    private static String trim(net.minecraft.client.gui.Font f, String s, int w) {
        if (f.width(s) <= w) return s;
        while (s.length() > 3 && f.width(s + "...") > w) s = s.substring(0, s.length() - 1);
        return s + "...";
    }
}
