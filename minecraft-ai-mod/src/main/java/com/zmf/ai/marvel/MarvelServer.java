package com.zmf.ai.marvel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zmf.ai.marvel.net.MarvelNet;
import com.zmf.ai.marvel.power.Fx;
import com.zmf.ai.marvel.power.PowerEngine;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.power.Progression;
import com.zmf.ai.marvel.smp.AiPlayerEntity;
import com.zmf.ai.marvel.smp.CharacterProfile;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.marvel.universe.Universe;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.LevelResource;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server-side hub of the Marvel runtime on the integrated (or a dedicated) server. Owns the
 * universe save, the power engine, Power Core progression and the AI SMP. Clients only send
 * requests; every request is validated here against the player's real state before anything
 * changes, so the client UI cannot grant itself cores, items or powers.
 */
public final class MarvelServer {
    private static final MarvelServer INSTANCE = new MarvelServer();
    public static MarvelServer get() { return INSTANCE; }

    private MinecraftServer server;
    private Universe universe;
    private PowerEngine engine;
    private Progression progression;
    private final List<Later> later = new ArrayList<>();
    private boolean reentry;
    private record Later(ServerLevel level, long at, Runnable run) {}

    public MinecraftServer server() { return server; }
    public Universe universe() { return universe; }
    public PowerEngine engine() { return engine; }
    public Progression progression() { return progression; }
    public boolean running() { return universe != null; }

    // ------------------------------------------------------------------ lifecycle

    public void start(MinecraftServer s) {
        server = s;
        universe = Universe.load(s.getWorldPath(LevelResource.ROOT), s.getWorldData().getLevelName(), s.overworld().getSeed());
        engine = new PowerEngine(this::profileOf, (e, msg, err) -> { if (e instanceof ServerPlayer p) p.sendSystemMessage(Component.literal(msg).withStyle(err ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GOLD), true); });
        progression = new Progression(this::later);
        SmpManager.get().load(universe);
        SmpManager.get().reloadAreas(s);
        if (universe.history.isEmpty()) history("universe", "Universe \"" + universe.info.name + "\" was created", List.of());
        else history("session", "Universe \"" + universe.info.name + "\" was reopened", List.of());
    }

    public void stop() {
        if (universe == null) return;
        SmpManager.get().updateCollection();
        SmpManager.get().unload();
        universe.saveAll();
        universe = null; engine = null; progression = null; server = null;
        later.clear();
    }

    public void onEntityLoad(Entity e) {
        Set<String> tags = e.entityTags();
        if (tags.contains(Progression.FX_TAG) && !tags.contains(Progression.SESSION_TAG)) e.discard();
    }

    public void tick(MinecraftServer s) {
        if (universe == null) return;
        for (ServerLevel l : s.getAllLevels()) {
            long t = l.getGameTime();
            List<Later> due = new ArrayList<>();
            for (Iterator<Later> it = later.iterator(); it.hasNext(); ) {
                Later x = it.next();
                if (x.level != l || x.at > t) continue;
                it.remove();
                due.add(x);
            }
            // Run after collecting: a step may schedule further steps.
            for (Later x : due) try { x.run.run(); } catch (RuntimeException ex) { System.err.println("[ZMF] scheduled step failed: " + ex); }
            engine.tickWorld(l);
            SmpManager.get().tick(l);
            for (AiPlayerEntity a : SmpManager.get().living(l)) {
                PowerProfile p = profileOf(a);
                if (p != null && !p.unlocked.isEmpty()) engine.tickEntity(a, p);
            }
        }
        int tc = s.getTickCount();
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            PowerProfile prof = profileOf(p);
            engine.tickEntity(p, prof);
            if (tc % 40 == 0 && prof.autoConvertXp) {
                int spare = Progression.points(p) - prof.xpReserve;
                if (spare >= 100) {
                    var r = progression.convertXp(p, prof, spare - spare % 100, "auto-" + tc, "auto XP conversion");
                    if (r.error() == null) history("xp", p.getName().getString() + " converted " + r.points() + " XP into " + Progression.fmt(r.cores()) + " Power Cores", List.of());
                }
            }
            if (tc % 20 == 0) sync(p);
        }
        if (tc % 1200 == 0) { universe.saveAll(); SmpManager.get().saveAll(); }
    }

    public void later(ServerLevel l, int ticks, Runnable r) { later.add(new Later(l, l.getGameTime() + ticks, r)); }

    /** Listeners for history events (the Multiverse addon uses these to offer timeline splits). */
    public static final List<java.util.function.Consumer<Universe.Event>> HISTORY_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void history(String type, String text, List<String> characters) {
        if (universe == null || server == null) return;
        Universe.Event e = universe.record(server.overworld().getGameTime(), type, text, characters);
        if (e != null && !HISTORY_LISTENERS.isEmpty()) {
            for (var lst : HISTORY_LISTENERS) { try { lst.accept(e); } catch (RuntimeException ex) { ex.printStackTrace(); } }
        }
    }

    /** Power profile for a player (per UUID, per universe) or an AI character. Other entities have none. */
    public PowerProfile profileOf(LivingEntity e) {
        if (universe == null) return null;
        if (e instanceof ServerPlayer p) return universe.profile("player-" + p.getUUID(), p.getName().getString());
        if (e instanceof AiPlayerEntity a) {
            CharacterProfile c = SmpManager.get().character(a.characterId());
            return c == null ? null : universe.profile("ai-" + c.id, c.displayName());
        }
        return null;
    }

    /** Fabric ALLOW_DAMAGE hook: applies shields, durability, immunity and strength impacts. */
    public boolean allowDamage(LivingEntity victim, DamageSource src, float amount) {
        if (reentry || engine == null || !(victim.level() instanceof ServerLevel l)) return true;
        float out = engine.modifyDamage(victim, src, amount);
        if (out == amount) return true;
        if (out <= 0) return false;
        reentry = true;
        try { victim.hurtServer(l, src, out); } finally { reentry = false; }
        return false;
    }

    // ------------------------------------------------------------------ permissions

    /** Host of a singleplayer/LAN world, or an operator on a dedicated server. */
    public boolean isAdmin(ServerPlayer p) {
        return server.isSingleplayerOwner(p.nameAndId()) || server.getPlayerList().isOp(p.nameAndId());
    }

    /** Multiplayer separation: changing progression rules needs admin rights when others are online. */
    private boolean mayChangeRules(ServerPlayer p) {
        return isAdmin(p) || (server.isSingleplayer() && server.getPlayerList().getPlayerCount() == 1);
    }

    public void setModeUnchecked(ServerPlayer p, String mode) {
        PowerProfile prof = profileOf(p);
        String old = prof.mode;
        prof.mode = mode;
        if (mode.equals("god_emperor")) {
            int n = engine.unlockAll(prof);
            prof.hero = "god_emperor_doom";
            ServerLevel l = (ServerLevel) p.level();
            Fx.spiral(l, Fx.dust(0x3CFF6B, 1.6f), p.position(), 1.2, 3.0, 3, 90, 0);
            Fx.burst(l, ParticleTypes.TOTEM_OF_UNDYING, p.position().add(0, 1, 0), 80, 0.8, 0.4);
            Fx.sound(l, p.position(), SoundEvents.WITHER_SPAWN, 0.6f, 1.2f);
            p.sendSystemMessage(Component.literal("GOD EMPEROR DOOM: " + n + " powers unlocked. Rules apply only to you.").withStyle(net.minecraft.ChatFormatting.GREEN), false);
        }
        engine.applyFlight(p, prof);
        history("mode", p.getName().getString() + " switched progression from " + old + " to " + mode, List.of());
        universe.saveProfile(prof);
    }

    // ------------------------------------------------------------------ requests from clients

    public void handle(ServerPlayer p, String json) {
        if (universe == null) return;
        JsonObject o;
        try { o = JsonParser.parseString(json).getAsJsonObject(); } catch (RuntimeException e) { return; }
        String op = str(o, "op");
        PowerProfile prof = profileOf(p);
        ServerLevel l = (ServerLevel) p.level();
        String err = null, ok = null;
        switch (op) {
            case "hello" -> { }
            case "unlock" -> { String id = str(o, "id"); err = engine.unlock(prof, id, l.getGameTime()); if (err == null) { ok = MarvelData.get().power(id).name() + " unlocked"; history("unlock", p.getName().getString() + " unlocked " + MarvelData.get().power(id).name(), List.of()); } }
            case "unlock_effect" -> { err = engine.unlockEffect(prof, str(o, "id")); if (err == null) ok = "Effect unlocked"; }
            case "toggle" -> err = engine.setEnabled(p, prof, str(o, "id"), bool(o, "on"));
            case "cast" -> {
                String id = str(o, "id").isEmpty() ? prof.selected : str(o, "id");
                if (id.isEmpty()) err = "No power selected: open the power wheel";
                else if ("power_fusion".equals(id)) err = engine.fusion(p, prof);
                else err = engine.cast(p, prof, id);
            }
            case "select" -> { String id = str(o, "id"); if (prof.unlocked.contains(id)) prof.selected = id; else err = "Locked"; }
            case "wheel" -> {
                List<String> w = new ArrayList<>();
                for (JsonElement e : o.getAsJsonArray("ids")) { String id = e.getAsString(); if (prof.unlocked.contains(id) && !w.contains(id) && w.size() < 12) w.add(id); }
                prof.wheel = w;
            }
            case "effect" -> {
                String id = str(o, "id");
                if (!prof.effectsUnlocked.contains(id)) err = "Effect locked";
                else {
                    var d = MarvelData.get().effects.get(id);
                    int max = prof.god() && prof.godNoLimits ? 9 : d.maxAmplifier();
                    prof.effectAmp.put(id, Math.max(0, Math.min(max, (int) num(o, "amp"))));
                    if (bool(o, "on")) prof.effectsOn.add(id); else { prof.effectsOn.remove(id); engine.removeEffectModule(p, id); }
                }
            }
            case "ai_use" -> prof.aiUse.put(str(o, "id"), bool(o, "on"));
            case "loadout" -> {
                String id = str(o, "id");
                if (!prof.unlocked.contains(id)) err = "Locked";
                else if (bool(o, "on")) { if (!prof.loadout.contains(id) && prof.loadout.size() < 8) prof.loadout.add(id); }
                else prof.loadout.remove(id);
            }
            case "sacrifice" -> {
                var r = progression.sacrifice(p, prof, str(o, "item"), (int) num(o, "count"), str(o, "nonce"), prof.skipCinematics);
                err = r.error();
                if (err == null) history("sacrifice", p.getName().getString() + " sacrificed " + r.removed() + "x " + str(o, "item") + " for " + Progression.fmt(r.cores()) + " Power Cores", List.of());
            }
            case "xp" -> {
                var r = progression.convertXp(p, prof, (int) num(o, "amount"), str(o, "nonce"), "XP Reactor");
                err = r.error();
                if (err == null) { ok = "+" + Progression.fmt(r.cores()) + " Power Cores from " + r.points() + " XP"; history("xp", p.getName().getString() + " converted " + r.points() + " XP into " + Progression.fmt(r.cores()) + " Power Cores", List.of()); }
            }
            case "auto_xp" -> prof.autoConvertXp = bool(o, "on");
            case "reserve" -> prof.xpReserve = Math.max(0, (int) num(o, "points"));
            case "skip_cinematics" -> prof.skipCinematics = bool(o, "on");
            case "mode" -> {
                String m = str(o, "mode");
                if (!List.of("survival", "enhanced", "cosmic", "ascension", "god_emperor").contains(m)) err = "Unknown mode";
                else if (!mayChangeRules(p)) err = "Only the world host or an operator can change progression rules here";
                else if (m.equals("god_emperor") && !bool(o, "confirm")) err = "God Emperor Mode needs confirmation";
                else { setModeUnchecked(p, m); ok = "Progression mode: " + m; }
            }
            case "god_toggle" -> {
                if (!prof.god()) err = "Only in God Emperor Mode";
                else switch (str(o, "key")) {
                    case "noCost" -> prof.godNoCost = bool(o, "on");
                    case "noEnergy" -> prof.godNoEnergy = bool(o, "on");
                    case "noCooldown" -> prof.godNoCooldown = bool(o, "on");
                    case "noLimits" -> prof.godNoLimits = bool(o, "on");
                    case "noDamage" -> prof.godNoDamage = bool(o, "on");
                    case "freeFlight" -> { prof.godFreeFlight = bool(o, "on"); engine.applyFlight(p, prof); }
                    default -> err = "Unknown toggle";
                }
            }
            case "hero" -> err = switchHero(p, prof, str(o, "id"));
            case "fx_scale" -> { if (mayChangeRules(p)) Fx.scale = Math.max(0.1, Math.min(1.5, num(o, "value"))); }
            case "smp_start" -> {
                if (!mayChangeRules(p)) err = "Only the host can create an AI SMP";
                else {
                    List<CharacterProfile> custom = new ArrayList<>();
                    if (o.has("characters")) for (JsonElement e : o.getAsJsonArray("characters")) {
                        for (CharacterProfile c : SmpManager.Collection.created()) if (c.id.equals(e.getAsString())) custom.add(c);
                    } else custom.addAll(SmpManager.Collection.created());
                    err = SmpManager.get().start(l, p, str(o, "preset"), custom);
                    if (err == null) ok = "AI SMP created";
                }
            }
            case "smp_dismiss" -> { if (!mayChangeRules(p)) err = "Only the host can do that"; else ok = SmpManager.get().dismiss(l) + " AI players left (profiles archived in the universe folder)"; }
            case "create_character" -> {
                CharacterProfile c;
                try { c = Universe.gson().fromJson(o.get("character"), CharacterProfile.class); } catch (RuntimeException e) { c = null; }
                if (c == null) err = "Invalid character";
                else { err = SmpManager.get().addCharacter(l, p, c, bool(o, "spawn")); if (err == null) ok = c.displayName() + " saved"; }
            }
            case "ai_order" -> {
                for (AiPlayerEntity a : SmpManager.get().living(l)) if (a.characterId().equals(str(o, "id")) && a.brain() != null) {
                    String reply = a.brain().command(l, p, str(o, "intent"));
                    if (reply == null) err = "Unknown order"; else a.brain().say(l, reply);
                }
            }
            default -> err = "Unknown request";
        }
        if (err != null) p.sendSystemMessage(Component.literal(err).withStyle(net.minecraft.ChatFormatting.RED), true);
        else if (ok != null) p.sendSystemMessage(Component.literal(ok).withStyle(net.minecraft.ChatFormatting.GOLD), true);
        universe.saveProfile(prof);
        sync(p);
    }

    /**
     * Instant character switching: changes the active hero identity and loadout. Progression (cores,
     * unlocks, XP history) belongs to the player, so switching never loses or duplicates it.
     */
    private String switchHero(ServerPlayer p, PowerProfile prof, String id) {
        MarvelData.HeroExt h = MarvelData.get().heroes.get(id);
        if (h == null) return "Unknown hero";
        if (id.equals("god_emperor_doom") && !prof.god()) return "God Emperor Doom is the God Emperor Mode sandbox: enable it first";
        // Save the current loadout under the old hero, restore (or derive) the new one.
        if (!prof.hero.isEmpty()) prof.heroLoadouts.put(prof.hero, new ArrayList<>(prof.enabled));
        for (String on : List.copyOf(prof.enabled)) engine.setEnabled(p, prof, on, false);
        List<String> load = prof.heroLoadouts.getOrDefault(id, h.suggestedPowers());
        int enabled = 0;
        for (String pw : load) {
            var d = MarvelData.get().power(pw);
            if (d == null || !prof.unlocked.contains(pw)) continue;
            if (d.sustained() && engine.setEnabled(p, prof, pw, true) == null) enabled++;
            if (d.active()) { prof.wheel.remove(pw); prof.wheel.add(0, pw); prof.selected = pw; }
        }
        String old = prof.hero;
        prof.hero = id;
        ServerLevel l = (ServerLevel) p.level();
        Fx.spiral(l, Fx.dust(h.theme(), 1.3f), p.position(), 0.9, 2.2, 2, 50, 0);
        Fx.sound(l, p.position(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), 0.8f, 1.0f);
        history("switch", p.getName().getString() + " switched from " + (old.isEmpty() ? "no hero" : old) + " to " + h.name(), List.of());
        p.sendSystemMessage(Component.literal("Now playing as " + h.name() + " (" + enabled + " powers active). Your Power Cores and unlocks are unchanged.").withStyle(net.minecraft.ChatFormatting.GOLD), true);
        return null;
    }

    // ------------------------------------------------------------------ sync to the client UI

    public void sync(ServerPlayer p) {
        if (!ServerPlayNetworking.canSend(p, MarvelNet.Sync.TYPE)) return;
        PowerProfile prof = profileOf(p);
        JsonObject o = new JsonObject();
        o.addProperty("v", 1);
        JsonObject pj = Universe.gson().toJsonTree(prof).getAsJsonObject();
        JsonArray earn = pj.getAsJsonArray("earnings");
        if (earn != null && earn.size() > 20) { JsonArray t = new JsonArray(); for (int i = earn.size() - 20; i < earn.size(); i++) t.add(earn.get(i)); pj.add("earnings", t); }
        pj.remove("recentNonces");
        o.add("profile", pj);
        o.add("status", Universe.gson().toJsonTree(PowerEngine.STATUS));
        o.addProperty("xpPoints", Progression.points(p));
        o.addProperty("multiplier", prof.multiplier());
        JsonObject cd = new JsonObject();
        for (String id : prof.unlocked) { long left = engine.cooldownLeft(p, prof, id); if (left > 0) cd.addProperty(id, left); }
        o.add("cooldowns", cd);
        Map<String, double[]> q = progression.quote(p, prof);
        o.add("quote", Universe.gson().toJsonTree(q));
        o.add("history", Universe.gson().toJsonTree(universe.recent(30)));
        JsonObject u = new JsonObject();
        u.addProperty("name", universe.info.name); u.addProperty("preset", universe.info.preset); u.addProperty("id", universe.info.id);
        u.addProperty("created", universe.info.created); u.addProperty("events", universe.history.size());
        o.add("universe", u);
        o.addProperty("admin", mayChangeRules(p));
        o.addProperty("fxScale", Fx.scale);
        JsonArray smp = new JsonArray();
        ServerLevel l = (ServerLevel) p.level();
        Map<String, AiPlayerEntity> alive = new LinkedHashMap<>();
        for (AiPlayerEntity a : SmpManager.get().living(l)) alive.put(a.characterId(), a);
        for (CharacterProfile c : SmpManager.get().characters.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", c.id); j.addProperty("name", c.displayName()); j.addProperty("hero", c.heroIdentity);
            j.addProperty("alignment", c.alignment); j.addProperty("skin", c.skin);
            AiPlayerEntity a = alive.get(c.id);
            j.addProperty("alive", a != null);
            if (a != null) {
                j.addProperty("activity", a.activity()); j.addProperty("health", a.getHealth()); j.addProperty("food", a.food);
                j.addProperty("x", a.getBlockX()); j.addProperty("y", a.getBlockY()); j.addProperty("z", a.getBlockZ());
                j.addProperty("entityId", a.getId());
                j.addProperty("decision", a.brain() == null ? "" : a.brain().lastDecision);
                JsonObject inv = new JsonObject();
                for (int i = 0; i < a.inventory.getContainerSize(); i++) {
                    var s = a.inventory.getItem(i);
                    if (!s.isEmpty()) { String k = s.getHoverName().getString(); inv.addProperty(k, (inv.has(k) ? inv.get(k).getAsInt() : 0) + s.getCount()); }
                }
                if (!a.getMainHandItem().isEmpty()) j.addProperty("hand", a.getMainHandItem().getHoverName().getString());
                j.add("inventory", inv);
            }
            var rel = c.relation("player-" + p.getUUID());
            j.addProperty("relation", rel.type); j.addProperty("affinity", Math.round(rel.affinity));
            JsonObject rels = new JsonObject();
            for (var e : c.relationships.entrySet()) if (!e.getKey().startsWith("player-")) rels.addProperty(e.getKey(), e.getValue().type + " " + Math.round(e.getValue().affinity));
            j.add("relations", rels);
            j.add("stats", Universe.gson().toJsonTree(c.stats));
            j.add("traits", Universe.gson().toJsonTree(c.traits));
            JsonArray mem = new JsonArray();
            for (int i = Math.max(0, c.memory.events.size() - 5); i < c.memory.events.size(); i++) mem.add(c.memory.events.get(i));
            j.add("memories", mem);
            JsonArray lessons = new JsonArray();
            for (int i = Math.max(0, c.memory.lessons.size() - 3); i < c.memory.lessons.size(); i++) lessons.add(c.memory.lessons.get(i));
            j.add("lessons", lessons);
            if (c.home != null) j.addProperty("home", c.home[0] + " " + c.home[1] + " " + c.home[2]);
            smp.add(j);
        }
        o.add("smp", smp);
        String s = o.toString();
        if (s.length() < MarvelNet.MAX) ServerPlayNetworking.send(p, new MarvelNet.Sync(s));
    }

    // ------------------------------------------------------------------ json helpers

    private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
    private static boolean bool(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean(); }
    private static double num(JsonObject o, String k) {
        try { return o.has(k) ? o.get(k).getAsDouble() : 0; } catch (RuntimeException e) { return 0; }
    }
}
