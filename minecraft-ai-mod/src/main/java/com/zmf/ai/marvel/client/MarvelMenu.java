package com.zmf.ai.marvel.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.livingplayer.PerformanceSettings;
import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.marvel.universe.Universe;
import com.zmf.ai.mod.LivingPlayerMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Marvel AI main menu (16 entries plus BECOME GOD EMPEROR DOOM) and its pages. */
public final class MarvelMenu extends Screen {
    public static final String[] ITEMS = {"Continue Universe", "Create AI SMP", "My Universes", "Character Creator", "AI Players", "Hero Presets",
            "Power Command Center", "Sacrifice Chamber", "XP Reactor", "Character Collection", "RealitySKIN", "AI Controller",
            "Cinematic Observer", "Universe History", "Multiplayer", "Settings"};

    public MarvelMenu() { super(Component.literal("MINECRAFT: MARVEL AI - AVENGERS EVOLVED")); }

    public static Screen page(String name, Screen parent) {
        return switch (name) {
            case "Continue Universe" -> new ContinuePage(parent);
            case "Create AI SMP" -> new SmpPage(parent);
            case "My Universes" -> new UniversesPage(parent);
            case "Character Creator" -> new CreatorScreen(parent);
            case "AI Players" -> new AiPlayersPage(parent);
            case "Hero Presets" -> new HeroesPage(parent);
            case "Power Command Center" -> new PowersPage(parent);
            case "Sacrifice Chamber" -> new SacrificePage(parent);
            case "XP Reactor" -> new XpPage(parent);
            case "Character Collection" -> new CollectionPage(parent);
            case "RealitySKIN" -> new RealitySkinPage(parent);
            case "AI Controller" -> new ControllerPage(parent);
            case "Cinematic Observer" -> new ObserverPage(parent);
            case "Universe History" -> new HistoryPage(parent);
            case "Multiplayer" -> new MultiplayerPage(parent);
            default -> new SettingsPage(parent);
        };
    }

    @Override
    protected void init() {
        int cols = width > 520 ? 4 : 2, bw = Math.min(150, (width - 40) / cols - 6), bh = 20;
        int total = cols * (bw + 6) - 6, x0 = (width - total) / 2, y0 = 40;
        for (int i = 0; i < ITEMS.length; i++) {
            String n = ITEMS[i];
            int x = x0 + (i % cols) * (bw + 6), y = y0 + (i / cols) * (bh + 5);
            addRenderableWidget(Button.builder(Component.literal((i + 1) + ". " + n), b -> minecraft.gui.setScreen(page(n, this))).bounds(x, y, bw, bh).build());
        }
        int rows = (ITEMS.length + cols - 1) / cols;
        int gy = y0 + rows * (bh + 5) + 8;
        Button god = Button.builder(Component.literal("BECOME GOD EMPEROR DOOM"), b -> confirmGod(this)).bounds(width / 2 - 110, gy, 220, 22).build();
        god.active = ClientState.available() && ClientState.bool(ClientState.sync, "admin") && !"god_emperor".equals(ClientState.str(ClientState.profile(), "mode"));
        addRenderableWidget(god);
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(width / 2 - 40, height - 26, 80, 20).build());
    }

    static void confirmGod(Screen back) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new ConfirmScreen(yes -> {
            if (yes) ClientState.op("mode", "mode", "god_emperor", "confirm", true);
            mc.gui.setScreen(back);
        }, Component.literal("Become God Emperor Doom?"),
                Component.literal("This unlocks every implemented power in this world for you and lets you turn off costs, cooldowns, energy, damage and limits. It is a sandbox: it does not affect other players and you can switch back to a normal mode at any time in the Power Command Center.")));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        g.fill(0, 0, width, height, RowScreen.BG);
        g.fill(0, 0, width, 2, RowScreen.RED);
        g.centeredText(font, title.getString(), width / 2, 10, RowScreen.GOLD);
        JsonObject p = ClientState.profile();
        String sub = !ClientState.available() ? "Marvel runtime not active on this server" :
                p == null ? "Connecting..." : String.format("Power Cores %.2f  |  Mode %s  |  Hero %s  |  Universe %s", ClientState.num(p, "cores"),
                        ClientState.str(p, "mode"), ClientState.str(p, "hero").isEmpty() ? "-" : ClientState.str(p, "hero"), ClientState.str(ClientState.obj("universe"), "name"));
        g.centeredText(font, sub, width / 2, 24, RowScreen.GREY);
        super.extractRenderState(g);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    // ================================================================== pages

    static final class ContinuePage extends RowScreen {
        ContinuePage(Screen p) { super("Continue Universe", p); }
        protected List<Row> rows() {
            JsonObject u = ClientState.obj("universe");
            List<Row> r = new ArrayList<>();
            r.add(header("Current universe"));
            r.add(line("Name: " + ClientState.str(u, "name")));
            r.add(line("SMP preset: " + (ClientState.str(u, "preset").isEmpty() ? "none yet (Create AI SMP)" : ClientState.str(u, "preset"))));
            r.add(line("Recorded events: " + (long) ClientState.num(u, "events")));
            r.add(line("AI players: " + ClientState.arr("smp").size()));
            r.add(new Row("Resume playing", GREEN).btn("Resume", () -> Minecraft.getInstance().gui.setScreen(null)));
            return r;
        }
    }

    static final class SmpPage extends RowScreen {
        SmpPage(Screen p) { super("Create AI SMP", p); }
        protected String subtitle() { return "Five autonomous AI players join this world. Existing worlds are never replaced."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            int existing = ClientState.arr("smp").size();
            if (existing > 0) r.add(new Row("This world already has " + existing + " AI players. Dismiss them in AI Players to start another preset.", RED));
            boolean admin = ClientState.bool(ClientState.sync, "admin");
            int created = SmpManager.Collection.created().size();
            int i = 1;
            for (MarvelData.SmpPreset p : MarvelData.get().smpPresets.values()) {
                String extra = p.characters().equals("custom") ? " [" + created + " created characters]" : "";
                r.add(new Row(i++ + ". " + p.name() + " - " + p.description() + extra, WHITE)
                        .btn("Start", 50, () -> { ClientState.op("smp_start", "preset", p.id()); Minecraft.getInstance().gui.setScreen(null); }, admin && existing == 0));
            }
            return r;
        }
    }

    static final class UniversesPage extends RowScreen {
        UniversesPage(Screen p) { super("My Universes", p); }
        protected String subtitle() { return "Worlds on this device with Marvel AI universe data. Open them from Singleplayer."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            Path saves = FabricLoader.getInstance().getGameDir().resolve("saves");
            try (var s = Files.list(saves)) {
                for (Path w : (Iterable<Path>) s::iterator) {
                    Universe.Info i = Universe.readJson(w.resolve("zmf-universe").resolve("universe.json"), Universe.Info.class);
                    if (i == null) continue;
                    int chars = 0;
                    try (var c = Files.list(w.resolve("zmf-universe").resolve("characters"))) { chars = (int) c.filter(x -> x.toString().endsWith(".json")).count(); } catch (Exception ignored) { }
                    r.add(line(i.name + "  |  preset " + (i.preset.isEmpty() ? "-" : i.preset) + "  |  " + chars + " AI characters  |  created " + new SimpleDateFormat("yyyy-MM-dd").format(new Date(i.created))));
                }
            } catch (Exception e) { r.add(grey("No saves folder yet.")); }
            if (r.isEmpty()) r.add(grey("No universes yet: open any world with the Marvel runtime to create one."));
            r.add(grey("Multiverse links (variants, crossovers) are reserved in the save format for a later version."));
            return r;
        }
    }

    static final class AiPlayersPage extends RowScreen {
        AiPlayersPage(Screen p) { super("AI Players", p); }
        protected String subtitle() { return "Live state from the server: what each character is really doing."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            JsonArray smp = ClientState.arr("smp");
            if (smp.isEmpty()) r.add(grey("No AI players in this world. Use Create AI SMP or the Character Creator."));
            for (JsonElement e : smp) {
                JsonObject c = e.getAsJsonObject();
                String id = ClientState.str(c, "id");
                boolean alive = ClientState.bool(c, "alive");
                r.add(new Row(ClientState.str(c, "name") + (alive ? "" : " (respawning or unloaded)"), ClientState.str(c, "alignment").equals("villain") ? 0xFFB070FF : GOLD)
                        .btn("Follow", 46, () -> ClientState.op("ai_order", "id", id, "intent", "follow"), alive)
                        .btn("Stay", 36, () -> ClientState.op("ai_order", "id", id, "intent", "stay"), alive)
                        .btn("Free", 36, () -> ClientState.op("ai_order", "id", id, "intent", "cancel"), alive)
                        .btn("Watch", 42, () -> Observer.start((int) ClientState.num(c, "entityId"), ClientState.str(c, "name")), alive));
                if (alive) {
                    r.add(line("   " + ClientState.str(c, "activity") + "  |  HP " + Math.round(ClientState.num(c, "health")) + "/20  food " + (int) ClientState.num(c, "food") + "/20  at "
                            + (int) ClientState.num(c, "x") + " " + (int) ClientState.num(c, "y") + " " + (int) ClientState.num(c, "z")));
                    StringBuilder inv = new StringBuilder("   Holds: " + (ClientState.str(c, "hand").isEmpty() ? "" : "[" + ClientState.str(c, "hand") + "] "));
                    for (var en : c.getAsJsonObject("inventory").entrySet()) inv.append(en.getValue().getAsInt()).append(' ').append(en.getKey()).append(", ");
                    r.add(grey(inv.toString()));
                }
                r.add(grey("   With you: " + ClientState.str(c, "relation") + " (" + (long) ClientState.num(c, "affinity") + ")  |  home: " + (ClientState.str(c, "home").isEmpty() ? "none yet" : ClientState.str(c, "home"))
                        + "  |  last decision: " + ClientState.str(c, "decision")));
                StringBuilder rel = new StringBuilder("   Relationships: ");
                for (var en : c.getAsJsonObject("relations").entrySet()) rel.append(en.getKey()).append(' ').append(en.getValue().getAsString()).append("; ");
                r.add(grey(rel.toString()));
                JsonObject st = c.getAsJsonObject("stats");
                r.add(grey("   Mined " + (int) ClientState.num(st, "blocksMined") + ", placed " + (int) ClientState.num(st, "blocksPlaced") + ", crafted " + (int) ClientState.num(st, "itemsCrafted")
                        + ", kills " + (int) ClientState.num(st, "mobsKilled") + ", deaths " + (int) ClientState.num(st, "deaths") + ", failures " + (int) ClientState.num(st, "failures") + ", recoveries " + (int) ClientState.num(st, "recoveries")));
                List<String> mem = ClientState.list(c, "memories");
                if (!mem.isEmpty()) r.add(grey("   Remembers: " + String.join(" / ", mem)));
            }
            if (!smp.isEmpty()) r.add(new Row("Talk to them in chat by name (\"Tony, follow me\", \"everyone gather wood\").", BLUE)
                    .btn("Dismiss all", 80, () -> Minecraft.getInstance().gui.setScreen(new ConfirmScreen(y -> { if (y) ClientState.op("smp_dismiss"); Minecraft.getInstance().gui.setScreen(this); },
                            Component.literal("Dismiss all AI players?"), Component.literal("They leave this world. Their profiles are archived in the universe folder and stay in the Character Collection."))), ClientState.bool(ClientState.sync, "admin")));
            return r;
        }
    }

    static final class HeroesPage extends RowScreen {
        HeroesPage(Screen p) { super("Hero Presets", p); }
        protected String subtitle() { return "Switching changes identity and loadout. Power Cores and unlocks always stay yours."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            String cur = ClientState.str(ClientState.profile(), "hero");
            for (MarvelData.HeroExt h : MarvelData.get().heroes.values()) {
                int have = 0;
                for (String pw : h.suggestedPowers()) if (ClientState.unlocked(pw)) have++;
                boolean god = h.id().equals("god_emperor_doom");
                r.add(new Row(h.number() + " " + h.name() + (h.id().equals(cur) ? "  [ACTIVE]" : "") + "  -  " + h.combatPreference() + "  |  powers unlocked " + have + "/" + h.suggestedPowers().size(), h.id().equals(cur) ? GREEN : WHITE)
                        .btn(god ? "Sandbox" : "Switch", 56, () -> { if (god && !"god_emperor".equals(ClientState.str(ClientState.profile(), "mode"))) confirmGod(this); else ClientState.op("hero", "id", h.id()); }, !h.id().equals(cur)));
                List<String> names = new ArrayList<>();
                for (String pw : h.suggestedPowers()) { var d = MarvelData.get().power(pw); names.add((d == null ? pw : d.name()) + (ClientState.unlocked(pw) ? "" : " (locked)")); }
                r.add(grey("     " + String.join(", ", names) + "  |  HQ: " + h.headquarters()));
            }
            r.add(grey("Planned for V0.1.2: " + String.join(", ", MarvelData.get().plannedHeroes)));
            return r;
        }
    }

    static final class PowersPage extends RowScreen {
        PowersPage(Screen p) { super("Power Command Center", p); }
        protected String subtitle() {
            JsonObject p = ClientState.profile();
            return String.format("Power Cores %.2f  |  Energy %d/%d  |  Mode %s (x%s)", ClientState.num(p, "cores"), (int) ClientState.num(p, "energy"), (int) ClientState.num(p, "maxEnergy"),
                    ClientState.str(p, "mode"), f1(ClientState.num(ClientState.sync, "multiplier")));
        }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            JsonObject p = ClientState.profile();
            if (p == null) { r.add(grey("Waiting for the server...")); return r; }
            boolean admin = ClientState.bool(ClientState.sync, "admin");
            String mode = ClientState.str(p, "mode");
            Row modes = new Row("Progression: " + mode, GOLD);
            for (String m : List.of("survival", "enhanced", "cosmic", "ascension")) modes.btn(m.substring(0, 1).toUpperCase() + m.substring(1), 62, () -> ClientState.op("mode", "mode", m), admin && !m.equals(mode));
            modes.btn("God", 40, () -> confirmGod(this), admin && !mode.equals("god_emperor"));
            r.add(modes);
            if (mode.equals("god_emperor")) {
                Row t = new Row("God Emperor toggles", 0xFF3CFF6B);
                for (String[] k : new String[][]{{"noCost", "godNoCost", "Cost"}, {"noEnergy", "godNoEnergy", "Energy"}, {"noCooldown", "godNoCooldown", "Cooldown"}, {"noLimits", "godNoLimits", "Limits"}, {"noDamage", "godNoDamage", "Damage"}, {"freeFlight", "godFreeFlight", "Flight"}}) {
                    boolean on = ClientState.bool(p, k[1]);
                    t.btn((k[0].equals("freeFlight") ? "Free " : "No ") + k[2] + (on ? ": ON" : ": off"), 82, () -> ClientState.op("god_toggle", "key", k[0], "on", !on), true);
                }
                r.add(t);
            }
            r.add(new Row("Power Fusion activates your fusion loadout (" + ClientState.list(p, "loadout").size() + " powers; conflicting ones are skipped)", BLUE).btn("Fuse", 44, () -> ClientState.op("cast", "id", "power_fusion"), ClientState.unlocked("power_fusion")));
            JsonObject cds = ClientState.obj("cooldowns");
            String cat = "";
            for (MarvelData.PowerDef d : MarvelData.get().powers.values()) {
                if (!d.category().equals(cat)) { cat = d.category(); r.add(header(cat)); }
                String st = ClientState.status(d.id());
                boolean un = ClientState.unlocked(d.id()), on = ClientState.enabled(d.id());
                int color = st.equals("unavailable") ? GREY : un ? (on ? GREEN : WHITE) : 0xFFCCCCCC;
                String cd = cds.has(d.id()) ? "  cooldown " + (cds.get(d.id()).getAsInt() / 20 + 1) + "s" : "";
                Row row = new Row(String.format("%02d %s [%s] %s - %.0f cores%s%s", d.num(), d.name(), st, d.kind(), d.cost(), d.energy() > 0 ? ", " + f1(d.energy()) + " energy" : "", cd), color);
                if (!un) row.btn("Unlock", 50, () -> ClientState.op("unlock", "id", d.id()), !st.equals("unavailable") && (ClientState.num(p, "cores") + 1e-9 >= d.cost() || mode.equals("god_emperor")));
                else if (d.active()) row.btn("Cast", 40, () -> { ClientState.op("cast", "id", d.id()); Minecraft.getInstance().gui.setScreen(null); }, true).btn("Select", 46, () -> ClientState.op("select", "id", d.id()), !d.id().equals(ClientState.str(p, "selected")));
                else row.btn(on ? "Turn off" : "Turn on", 56, () -> ClientState.op("toggle", "id", d.id(), "on", !on), true);
                if (un) { boolean ai = !(p.has("aiUse") && p.getAsJsonObject("aiUse").has(d.id()) && !p.getAsJsonObject("aiUse").get(d.id()).getAsBoolean());
                    row.btn(ai ? "AI: yes" : "AI: no", 48, () -> ClientState.op("ai_use", "id", d.id(), "on", !ai), true);
                    boolean fl = ClientState.list(p, "loadout").contains(d.id());
                    if (!d.id().equals("power_fusion")) row.btn(fl ? "Fuse -" : "Fuse +", 46, () -> ClientState.op("loadout", "id", d.id(), "on", !fl), true); }
                r.add(row);
                if (!d.limitation().isEmpty() && !st.equals("implemented")) r.add(grey("     Limitation: " + d.limitation()));
            }
            r.add(header("EffectDNA effects"));
            for (MarvelData.EffectDef e : MarvelData.get().effects.values()) {
                boolean un = ClientState.list(p, "effectsUnlocked").contains(e.id()), on = ClientState.list(p, "effectsOn").contains(e.id());
                int amp = p.has("effectAmp") && p.getAsJsonObject("effectAmp").has(e.id()) ? p.getAsJsonObject("effectAmp").get(e.id()).getAsInt() : 0;
                Row row = new Row(e.name() + " - " + f1(e.cost()) + " cores" + (un ? "  level " + (amp + 1) : ""), un ? (on ? GREEN : WHITE) : GREY);
                if (!un) row.btn("Unlock", 50, () -> ClientState.op("unlock_effect", "id", e.id()), ClientState.num(p, "cores") >= e.cost() || mode.equals("god_emperor"));
                else row.btn("-", 20, () -> ClientState.op("effect", "id", e.id(), "on", on, "amp", amp - 1), amp > 0).btn("+", 20, () -> ClientState.op("effect", "id", e.id(), "on", on, "amp", amp + 1), true)
                        .btn(on ? "Turn off" : "Turn on", 56, () -> ClientState.op("effect", "id", e.id(), "on", !on, "amp", amp), true);
                r.add(row);
            }
            return r;
        }
    }

    static final class SacrificePage extends RowScreen {
        SacrificePage(Screen p) { super("Sacrifice Chamber", p); }
        protected String subtitle() { return String.format("Power Cores %.2f  |  items are removed from your inventory before cores are added", ClientState.num(ClientState.profile(), "cores")); }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            JsonObject q = ClientState.obj("quote");
            boolean skip = ClientState.bool(ClientState.profile(), "skipCinematics");
            r.add(new Row("Cinematic altar sequence: " + (skip ? "skipped" : "on"), GREY).btn(skip ? "Show cinematic" : "Skip cinematic", 96, () -> ClientState.op("skip_cinematics", "on", !skip), true));
            if (q.size() == 0) r.add(grey("Your inventory is empty."));
            for (var en : q.entrySet()) {
                JsonArray a = en.getValue().getAsJsonArray();
                int count = (int) a.get(0).getAsDouble();
                double each = a.get(1).getAsDouble();
                String id = en.getKey();
                var item = BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id));
                String name = new ItemStack(item).getHoverName().getString();
                r.add(new Row(String.format("%s x%d  -  %.3f cores each, %.2f for all", name, count, each, each * count), each > 0 ? WHITE : GREY)
                        .btn("x1", 30, () -> { ClientState.op("sacrifice", "item", id, "count", 1, "nonce", ClientState.nonce()); Minecraft.getInstance().gui.setScreen(null); }, each > 0)
                        .btn("All " + count, 56, () -> { ClientState.op("sacrifice", "item", id, "count", count, "nonce", ClientState.nonce()); Minecraft.getInstance().gui.setScreen(null); }, each > 0));
            }
            JsonArray earn = ClientState.profile() == null ? new JsonArray() : ClientState.profile().getAsJsonArray("earnings");
            if (earn != null && earn.size() > 0) {
                r.add(header("Recent earnings"));
                for (int i = earn.size() - 1; i >= Math.max(0, earn.size() - 8); i--) { JsonObject e = earn.get(i).getAsJsonObject(); r.add(grey(String.format("%+.3f  %s", ClientState.num(e, "cores"), ClientState.str(e, "source")))); }
            }
            return r;
        }
    }

    static final class XpPage extends RowScreen {
        XpPage(Screen p) { super("XP Reactor", p); }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            JsonObject p = ClientState.profile();
            int pts = (int) ClientState.num(ClientState.sync, "xpPoints"), reserve = (int) ClientState.num(p, "xpReserve");
            double mult = ClientState.num(ClientState.sync, "multiplier");
            int spare = Math.max(0, pts - reserve);
            r.add(line("Experience: " + pts + " points (" + (Minecraft.getInstance().player == null ? 0 : Minecraft.getInstance().player.experienceLevel) + " levels)"));
            r.add(line("Rate: 100 XP points = " + f1(5 * mult) + " Power Cores (mode multiplier x" + f1(mult) + ")"));
            r.add(new Row("Reserve kept for enchanting: " + reserve + " points", WHITE)
                    .btn("-100", 40, () -> ClientState.op("reserve", "points", Math.max(0, reserve - 100)), reserve > 0)
                    .btn("+100", 40, () -> ClientState.op("reserve", "points", reserve + 100), true));
            int hundred = Math.min(100, spare);
            r.add(new Row("Convert " + hundred + " points -> " + f1(hundred / 100.0 * 5 * mult) + " cores", GREEN).btn("Convert", 60, () -> ClientState.op("xp", "amount", hundred, "nonce", ClientState.nonce()), hundred > 0));
            r.add(new Row("Convert all spare (" + spare + ") -> " + f1(spare / 100.0 * 5 * mult) + " cores", GREEN).btn("Convert all", 76, () -> ClientState.op("xp", "amount", spare, "nonce", ClientState.nonce()), spare > 0));
            boolean auto = ClientState.bool(p, "autoConvertXp");
            r.add(new Row("Automatic conversion above the reserve: " + (auto ? "ON" : "off"), WHITE).btn(auto ? "Turn off" : "Turn on", 60, () -> ClientState.op("auto_xp", "on", !auto), true));
            r.add(grey("XP is deducted from your real experience bar before cores are credited."));
            return r;
        }
    }

    static final class CollectionPage extends RowScreen {
        CollectionPage(Screen p) { super("Character Collection", p); }
        protected String subtitle() { return "Every character created or met on this device, across universes."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            Map<String, SmpManager.Collection.Entry> m = SmpManager.Collection.load();
            if (m.isEmpty()) r.add(grey("Empty. Characters are recorded when an AI SMP starts or you create one."));
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
            for (var e : m.values()) r.add(line(e.name + (e.hero == null || e.hero.isEmpty() ? "" : " (" + e.hero + ")") + "  |  universes: " + String.join(", ", e.universes)
                    + "  |  first seen " + f.format(new Date(e.firstSeen)) + "  |  mined " + e.blocksMined + ", kills " + e.mobsKilled + ", deaths " + e.deaths));
            return r;
        }
    }

    /** RealitySKIN V1: detects the real armor you wear and maps its tier to the active hero's suit. */
    static final class RealitySkinPage extends RowScreen {
        RealitySkinPage(Screen p) { super("RealitySKIN", p); }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            var pl = Minecraft.getInstance().player;
            if (pl == null) return r;
            Map<EquipmentSlot, String> tiers = RealitySkin.detect(pl);
            r.add(header("Detected armor (live)"));
            for (EquipmentSlot s : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
                ItemStack st = pl.getItemBySlot(s);
                r.add(line(s.getName() + ": " + (st.isEmpty() ? "nothing" : st.getHoverName().getString()) + "  ->  tier " + tiers.getOrDefault(s, "none")));
            }
            String tier = RealitySkin.overall(tiers);
            String hero = ClientState.str(ClientState.profile(), "hero");
            MarvelData.HeroExt h = MarvelData.get().heroes.get(hero);
            r.add(header("Suit"));
            r.add(new Row("Overall tier: " + tier + (h == null ? "  (pick a hero in Hero Presets)" : "  ->  " + h.name() + ": " + h.realitySkin().getOrDefault(tier, "civilian clothes")), GOLD));
            if (h != null) for (var e : h.realitySkin().entrySet()) r.add(grey("   " + e.getKey() + ": " + e.getValue()));
            r.add(grey("V0.1.1 shows the suit name and tints the HUD; custom suit textures are not included yet."));
            return r;
        }
    }

    static final class ControllerPage extends RowScreen {
        ControllerPage(Screen p) { super("AI Controller", p); }
        protected String subtitle() { return "LivingPlayer AI: an AI that can play as you, using only legitimate inputs."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            var rt = LivingPlayerMod.runtime();
            var br = LivingPlayerMod.brain();
            if (rt == null) { r.add(grey("Join a world first.")); return r; }
            r.add(line("Mode: " + rt.mode().name() + "  |  " + (br == null ? "" : br.status())));
            Row modes = new Row("Control mode", GOLD);
            for (ControlMode m : ControlMode.values()) modes.btn(m.name().charAt(0) + m.name().substring(1).toLowerCase(), 70, () -> rt.setMode(m), m != rt.mode());
            r.add(modes);
            r.add(new Row("Give the AI a goal in plain language", WHITE).btn("Prompt...", 70, () -> Minecraft.getInstance().setScreenAndShow(new ChatScreen("@ai ", false)), true));
            r.add(new Row("Autonomous Ascension: gather, sacrifice and unlock powers on its own", WHITE)
                    .btn("Ascend", 60, () -> { rt.submitPrompt("ascend"); Minecraft.getInstance().gui.setScreen(null); }, rt.automationAllowed()));
            r.add(new Row("Emergency stop (also: J key)", RED).btn("STOP", 50, () -> { if (br != null) br.emergencyStop("menu"); }, br != null));
            var m = rt.activeMission();
            if (m != null) r.add(line("Mission: " + m.title + " " + Math.round(m.progress() * 100) + "%"));
            for (var e : rt.feed().recent(6)) r.add(grey(e.message()));
            return r;
        }
    }

    static final class ObserverPage extends RowScreen {
        ObserverPage(Screen p) { super("Cinematic Observer", p); }
        protected String subtitle() { return "Watch an AI player's real view. Press M (or the menu) to return to yourself."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            for (JsonElement e : ClientState.arr("smp")) {
                JsonObject c = e.getAsJsonObject();
                boolean alive = ClientState.bool(c, "alive");
                r.add(new Row(ClientState.str(c, "name") + "  -  " + ClientState.str(c, "activity"), WHITE)
                        .btn("Watch", 50, () -> Observer.start((int) ClientState.num(c, "entityId"), ClientState.str(c, "name")), alive));
            }
            if (r.isEmpty()) r.add(grey("No AI players to observe."));
            Row fov = new Row("Observer field of view: " + Observer.fov, WHITE);
            for (int f : new int[]{50, 70, 90, 110}) fov.btn(String.valueOf(f), 34, () -> { Observer.fov = f; refresh(); }, Observer.fov != f);
            r.add(fov);
            r.add(new Row("Stop observing", WHITE).btn("Return", 54, Observer::stop, Observer.active()));
            return r;
        }
    }

    static final class HistoryPage extends RowScreen {
        HistoryPage(Screen p) { super("Universe History", p); }
        protected String subtitle() { return "Real events recorded by the server (newest first)."; }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            JsonArray h = ClientState.arr("history");
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm");
            for (int i = h.size() - 1; i >= 0; i--) {
                JsonObject e = h.get(i).getAsJsonObject();
                r.add(line(f.format(new Date((long) ClientState.num(e, "time"))) + "  [" + ClientState.str(e, "type") + "]  " + ClientState.str(e, "text")));
            }
            if (r.isEmpty()) r.add(grey("Nothing recorded yet."));
            return r;
        }
    }

    static final class MultiplayerPage extends RowScreen {
        MultiplayerPage(Screen p) { super("Multiplayer", p); }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            var mc = Minecraft.getInstance();
            boolean sp = mc.getSingleplayerServer() != null;
            r.add(line(sp ? "You are in your own world (integrated server)." : "You are on a server: " + (mc.getCurrentServer() == null ? "unknown" : mc.getCurrentServer().ip)));
            r.add(line("Marvel runtime on this server: " + (ClientState.available() ? "yes" : "no")));
            r.add(grey("Vanilla and other servers keep working normally. Powers, Power Cores and AI players only exist where the server runs the runtime."));
            r.add(grey("The LivingPlayer AI does not automate input on public servers unless the server allows it (see Settings in the ZMF dashboard)."));
            r.add(grey("Open to LAN shares your world; progression rules can then only be changed by the host."));
            r.add(grey("To join a server, use Multiplayer on the Minecraft title screen."));
            return r;
        }
    }

    static final class SettingsPage extends RowScreen {
        SettingsPage(Screen p) { super("Settings", p); }
        protected List<Row> rows() {
            List<Row> r = new ArrayList<>();
            String cur = Perf.current;
            Row perf = new Row("Performance preset: " + cur, GOLD);
            for (String n : Perf.NAMES) perf.btn(n, 84, () -> { Perf.apply(n); refresh(); }, !n.equals(cur));
            r.add(perf);
            r.add(grey("   Changes the effect particle budget (now " + pct(ClientState.num(ClientState.sync, "fxScale")) + "), the AI planning budget, render distance and particle setting."));
            boolean tts = Perf.tts;
            r.add(new Row("AI voices (on-device speech): " + (tts ? "on" : "off"), WHITE).btn(tts ? "Turn off" : "Turn on", 60, () -> { Perf.tts = !Perf.tts; SmpManager.get().ttsEnabled = Perf.tts; refresh(); }, true));
            var rt = LivingPlayerMod.runtime();
            if (rt != null) r.add(line("LivingPlayer HUD: " + (rt.config.showHud ? "shown" : "hidden") + " (H)"));
            r.add(header("Keys"));
            r.add(grey("M menu  |  R power wheel  |  V cast selected power  |  K AI prompt  |  N AI mode  |  J emergency stop"));
            return r;
        }
    }

    /** PerformanceDNA presets: each one changes real workloads. */
    static final class Perf {
        static final String[] NAMES = {"Battery Saver", "Balanced", "Cinematic", "Hollywood Ultra"};
        static String current = "Balanced";
        static boolean tts = true;
        static void apply(String n) {
            current = n;
            double fx = switch (n) { case "Battery Saver" -> 0.25; case "Cinematic" -> 1.0; case "Hollywood Ultra" -> 1.5; default -> 0.6; };
            ClientState.op("fx_scale", "value", fx);
            var rt = LivingPlayerMod.runtime();
            if (rt != null) rt.setPerformance(switch (n) { case "Battery Saver" -> PerformanceSettings.Mode.EFFICIENCY; case "Balanced" -> PerformanceSettings.Mode.BALANCED; default -> PerformanceSettings.Mode.ADVANCED; });
            var o = Minecraft.getInstance().options;
            o.renderDistance().set(switch (n) { case "Battery Saver" -> 6; case "Balanced" -> 10; case "Cinematic" -> 12; default -> 16; });
            o.particles().set(n.equals("Battery Saver") ? net.minecraft.server.level.ParticleStatus.DECREASED : net.minecraft.server.level.ParticleStatus.ALL);
            o.save();
        }
    }

    /** Cinematic Observer: switches the camera to an AI player's entity. */
    public static final class Observer {
        static Entity target;
        static String name = "";
        static int fov = 70, savedFov = -1;
        static long started;
        public static boolean active() { return target != null; }
        static void start(int entityId, String n) {
            var mc = Minecraft.getInstance();
            if (mc.level == null) return;
            Entity e = mc.level.getEntity(entityId);
            if (e == null) return;
            target = e; name = n; started = System.currentTimeMillis();
            if (savedFov < 0) savedFov = mc.options.fov().get();
            mc.options.fov().set(fov);
            mc.setCameraEntity(e);
            mc.gui.setScreen(null);
        }
        public static void stop() {
            var mc = Minecraft.getInstance();
            target = null;
            if (mc.player != null) mc.setCameraEntity(mc.player);
            if (savedFov > 0) { mc.options.fov().set(savedFov); savedFov = -1; }
        }
        public static void tick() { if (target != null && (target.isRemoved() || !target.isAlive())) stop(); }
        public static void hud(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font) {
            if (target == null) return;
            long age = System.currentTimeMillis() - started;
            if (age < 3500) {
                int a = (int) (255 * Math.min(1, Math.min(age / 600.0, (3500 - age) / 600.0)));
                g.fill(0, g.guiHeight() / 2 - 22, g.guiWidth(), g.guiHeight() / 2 + 22, (a / 2) << 24);
                g.centeredText(font, name.toUpperCase(), g.guiWidth() / 2, g.guiHeight() / 2 - 8, (a << 24) | 0xE8B23A);
            }
            g.fill(0, 0, g.guiWidth(), 18, 0xFF000000);
            g.fill(0, g.guiHeight() - 18, g.guiWidth(), g.guiHeight(), 0xFF000000);
            String act = "";
            for (JsonElement e : ClientState.arr("smp")) if (ClientState.num(e.getAsJsonObject(), "entityId") == target.getId()) act = ClientState.str(e.getAsJsonObject(), "activity");
            g.centeredText(font, "Observing " + name + " - " + act + "   (M to return)", g.guiWidth() / 2, g.guiHeight() - 13, 0xFFB8C0CC);
        }
    }

    /** Armor tier detection for RealitySKIN. */
    public static final class RealitySkin {
        static final List<String> ORDER = List.of("leather", "copper", "chainmail", "iron", "gold", "diamond", "netherite");
        public static Map<EquipmentSlot, String> detect(net.minecraft.world.entity.LivingEntity e) {
            Map<EquipmentSlot, String> out = new LinkedHashMap<>();
            for (EquipmentSlot s : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
                ItemStack st = e.getItemBySlot(s);
                if (st.isEmpty()) continue;
                String id = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
                String t = id.startsWith("golden_") ? "gold" : id.contains("_") ? id.substring(0, id.indexOf('_')) : id;
                if (ORDER.contains(t)) out.put(s, t);
            }
            return out;
        }
        /** The tier worn on the most slots (ties go to the higher tier); "none" without armor. */
        public static String overall(Map<EquipmentSlot, String> tiers) {
            if (tiers.isEmpty()) return "none";
            Map<String, Integer> n = new LinkedHashMap<>();
            for (String t : tiers.values()) n.merge(t, 1, Integer::sum);
            String best = null; int bn = 0;
            for (String t : ORDER) { int c = n.getOrDefault(t, 0); if (c > 0 && c >= bn) { bn = c; best = t; } }
            return best;
        }
    }
}
