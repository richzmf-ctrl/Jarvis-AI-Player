package com.zmf.ai.marvel.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Base for the Marvel menu pages: a scrollable list of text rows, each with optional buttons that
 * send real requests to the server. Pages rebuild when fresh server state arrives (once a second),
 * so every number shown comes from the server, not from the UI.
 */
public abstract class RowScreen extends Screen {
    public static final int GOLD = 0xFFE8B23A, RED = 0xFFB11313, WHITE = 0xFFFFFFFF, GREY = 0xFFB8C0CC, GREEN = 0xFF6BE36B, BLUE = 0xFF6BC8FF, BG = 0xE0101828;

    public record Btn(String label, int w, Runnable run, boolean active) {}

    public static final class Row {
        final String text; final int color; final List<Btn> btns = new ArrayList<>();
        public Row(String text, int color) { this.text = text; this.color = color; }
        public Row btn(String label, Runnable r) { return btn(label, Math.max(40, 12 + label.length() * 6), r, true); }
        public Row btn(String label, int w, Runnable r, boolean active) { btns.add(new Btn(label, w, r, active)); return this; }
    }

    protected final Screen parent;
    private int scroll;
    private long seenVersion = -1;
    private String signature = "";
    private List<Row> current = List.of();
    protected static final int ROW_H = 21, TOP = 34;

    protected RowScreen(String title, Screen parent) { super(Component.literal(title)); this.parent = parent; }

    /** Rows to show, built from {@link ClientState}. */
    protected abstract List<Row> rows();

    /** Optional subtitle under the title. */
    protected String subtitle() { return ""; }

    @Override
    protected void init() {
        current = rows();
        signature = sig(current);
        int visible = (height - TOP - 32) / ROW_H;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, current.size() - visible)));
        for (int i = 0; i < visible && i + scroll < current.size(); i++) {
            Row r = current.get(i + scroll);
            int x = width - 10, y = TOP + i * ROW_H;
            for (int b = r.btns.size() - 1; b >= 0; b--) {
                Btn bt = r.btns.get(b);
                x -= bt.w();
                Button button = Button.builder(Component.literal(bt.label()), x0 -> { bt.run().run(); }).bounds(x, y, bt.w(), 18).build();
                button.active = bt.active();
                addRenderableWidget(button);
                x -= 3;
            }
        }
        addRenderableWidget(Button.builder(Component.literal("< Back"), b -> minecraft.gui.setScreen(parent)).bounds(10, height - 26, 70, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(width - 80, height - 26, 70, 20).build());
        extraWidgets();
    }

    protected void extraWidgets() {}

    private static String sig(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        for (Row r : rows) { sb.append(r.text).append('|'); for (Btn b : r.btns) sb.append(b.label()).append(b.active()).append(','); sb.append('\n'); }
        return sb.toString();
    }

    @Override
    public void tick() {
        if (ClientState.version != seenVersion) {
            seenVersion = ClientState.version;
            if (!sig(rows()).equals(signature)) rebuildWidgets();
        }
    }

    protected void refresh() { rebuildWidgets(); }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int before = scroll;
        scroll = Math.max(0, scroll - (int) Math.signum(sy) * 2);
        if (scroll != before) rebuildWidgets();
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, height, BG);
        g.fill(0, 0, width, 2, RED);
        g.centeredText(font, title.getString(), width / 2, 8, GOLD);
        String sub = subtitle();
        if (!sub.isEmpty()) g.centeredText(font, sub, width / 2, 20, GREY);
        if (!ClientState.available()) g.centeredText(font, "This server does not run the Marvel runtime: requests are disabled here.", width / 2, height - 40, RED);
        int visible = (height - TOP - 32) / ROW_H;
        for (int i = 0; i < visible && i + scroll < current.size(); i++) {
            Row r = current.get(i + scroll);
            int btnW = 0;
            for (Btn b : r.btns) btnW += b.w() + 3;
            String t = r.text;
            int maxW = width - 24 - btnW;
            if (font.width(t) > maxW) { while (t.length() > 3 && font.width(t + "...") > maxW) t = t.substring(0, t.length() - 1); t += "..."; }
            g.text(font, t, 12, TOP + i * ROW_H + 5, r.color, true);
        }
        if (current.size() > visible) g.text(font, (scroll + 1) + "-" + Math.min(current.size(), scroll + visible) + " / " + current.size() + "  (scroll)", width / 2 - 40, height - 20, GREY, false);
        super.extractRenderState(g);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    protected static Row header(String s) { return new Row("== " + s + " ==", GOLD); }
    protected static Row line(String s) { return new Row(s, WHITE); }
    protected static Row grey(String s) { return new Row(s, GREY); }
    protected static String pct(double v) { return Math.round(v * 100) + "%"; }
    protected static String f1(double v) { return v >= 100 ? String.valueOf(Math.round(v)) : String.format("%.1f", v); }
}
