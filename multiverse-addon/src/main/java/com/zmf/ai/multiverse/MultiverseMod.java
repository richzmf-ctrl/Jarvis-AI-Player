package com.zmf.ai.multiverse;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.context.CommandContext;
import com.zmf.ai.marvel.MarvelMod;
import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.smp.CharacterProfile;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.marvel.universe.Universe;
import com.zmf.ai.multiverse.clone.CloneStore;
import com.zmf.ai.multiverse.clone.ClonedChunkGenerator;
import com.zmf.ai.multiverse.cosmos.PlanetGenerator;
import com.zmf.ai.multiverse.earth.EarthPrimeGenerator;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ZMF Multiverse: an addon to the Marvel AI runtime. Universes (dimensions) with their own
 * original casts, a 1:1 Earth, real-gravity planets, timelines that split on decisions, and
 * universes cloned from captured server chunks.
 */
public final class MultiverseMod implements ModInitializer {
    public static final String ID = "zmf_multiverse";
    public static final Identifier GRAVITY_ID = Identifier.fromNamespaceAndPath(ID, "planet_gravity");
    public static final Identifier FALL_ID = Identifier.fromNamespaceAndPath(ID, "planet_fall");
    public static final Identifier SAFE_FALL_ID = Identifier.fromNamespaceAndPath(ID, "planet_safe_fall");
    private static MultiverseMod instance;

    private MinecraftServer server;
    private MultiverseState state;
    private Path worldDir;
    private int ticks;
    public final List<String> log = new ArrayList<>();

    public static MultiverseMod get() { return instance; }
    public MultiverseState state() { return state; }
    public MinecraftServer server() { return server; }

    @Override
    public void onInitialize() {
        instance = this;
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, Identifier.fromNamespaceAndPath(ID, "earth_prime"), EarthPrimeGenerator.CODEC);
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, Identifier.fromNamespaceAndPath(ID, "planet"), PlanetGenerator.CODEC);
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, Identifier.fromNamespaceAndPath(ID, "cloned"), ClonedChunkGenerator.CODEC);
        Catalog.get();
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (state != null && worldDir != null) state.save(worldDir); server = null; state = null; });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        CommandRegistrationCallback.EVENT.register((d, ctx, sel) -> commands(d));
        MarvelServer.HISTORY_LISTENERS.add(this::onHistory);
    }

    void start(MinecraftServer s) {
        server = s;
        worldDir = s.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        state = MultiverseState.load(worldDir);
        state.save(worldDir);
        // 1:1 planet surfaces: each planet's world border is its real circumference (capped by Minecraft's 60M limit)
        for (Catalog.Planet p : Catalog.get().planets.values()) {
            ServerLevel l = level(p.dimension);
            if (l == null) continue;
            double size = Math.min(59_999_968, p.circumferenceBlocks());
            if (Math.abs(l.getWorldBorder().getSize() - size) > 1) l.getWorldBorder().setSize(size);
        }
        System.out.println("[ZMF-Multiverse] timeline '" + state.name + "' (depth " + state.depth + "), " + state.children.size() + " branches, dimensions: " + dimensionsPresent());
    }

    public List<String> dimensionsPresent() {
        List<String> out = new ArrayList<>();
        if (server == null) return out;
        for (ResourceKey<Level> k : server.levelKeys()) if (!k.identifier().getNamespace().equals("minecraft")) out.add(k.identifier().toString());
        return out;
    }

    public ServerLevel level(String dim) {
        if (server == null) return null;
        if (dim.equals("home") || dim.equals("minecraft:overworld")) return server.overworld();
        Identifier id = Identifier.tryParse(dim);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    // ------------------------------------------------------------------ tick

    void tick(MinecraftServer s) {
        if (state == null) return;
        ticks++;
        if (ticks % 20 == 0) {
            applyDivergence();
            for (ServerLevel l : s.getAllLevels()) {
                String dim = l.dimension().identifier().toString();
                Catalog.Planet planet = Catalog.get().planetByDimension(dim);
                for (ServerPlayer p : l.players()) gravity(p, planet);
                for (LivingEntity e : l.getEntities(MarvelMod.AI_PLAYER, e -> e.isAlive())) gravity(e, planet);
                Catalog.UniverseDef u = Catalog.get().byDimension(dim);
                if (u != null && !l.players().isEmpty()) {
                    state.universeVisits.merge(u.id, 1L, Long::sum);
                    if (!state.nativesSpawned.contains(u.id) && !u.cast.isEmpty() && MarvelServer.get().running()) spawnNatives(l, l.players().get(0), u);
                }
            }
        }
        if (ticks % 1200 == 0) state.save(worldDir);
    }

    /** Real gravity on planets: the GRAVITY attribute scaled to the planet's surface gravity, falls scaled with it. */
    static void gravity(LivingEntity e, Catalog.Planet planet) {
        AttributeInstance g = e.getAttribute(Attributes.GRAVITY), fall = e.getAttribute(Attributes.FALL_DAMAGE_MULTIPLIER), safe = e.getAttribute(Attributes.SAFE_FALL_DISTANCE);
        if (g == null) return;
        if (planet == null) {
            g.removeModifier(GRAVITY_ID);
            if (fall != null) fall.removeModifier(FALL_ID);
            if (safe != null) safe.removeModifier(SAFE_FALL_ID);
            return;
        }
        double k = planet.gravity;
        AttributeModifier m = g.getModifier(GRAVITY_ID);
        if (m == null || Math.abs(m.amount() - (k - 1)) > 1e-6) {
            g.addOrUpdateTransientModifier(new AttributeModifier(GRAVITY_ID, k - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (fall != null) fall.addOrUpdateTransientModifier(new AttributeModifier(FALL_ID, k - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (safe != null) safe.addOrUpdateTransientModifier(new AttributeModifier(SAFE_FALL_ID, 1 / k - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    void spawnNatives(ServerLevel l, ServerPlayer near, Catalog.UniverseDef u) {
        List<CharacterProfile> cast = new ArrayList<>();
        for (Catalog.CastMember m : u.cast) {
            CharacterProfile c = new CharacterProfile();
            c.id = u.id + "-" + m.id; c.name = m.name; c.username = m.id; c.skin = m.skin; c.ambition = m.ambition; c.alignment = m.alignment;
            c.startingPowers = new ArrayList<>(m.powers);
            c.traits.putAll(m.traits);
            c.heroIdentity = m.name;
            c.migrate();
            cast.add(c);
        }
        List<CharacterProfile> made = SmpManager.get().addNatives(l, near, cast, near.blockPosition(), u.name);
        state.nativesSpawned.add(u.id);
        state.save(worldDir);
        String names = String.join(", ", made.stream().map(CharacterProfile::displayName).toList());
        log.add("natives " + u.id + ": " + names);
        broadcast(Component.literal("[" + u.name + "] ").withStyle(ChatFormatting.LIGHT_PURPLE).append(Component.literal("You are not alone here: " + names).withStyle(ChatFormatting.GRAY)));
    }

    // ------------------------------------------------------------------ decisions and timelines

    void onHistory(Universe.Event e) {
        if (server == null || state == null) return;
        if (!e.type().equals("ascension") || e.characters().isEmpty()) return;
        CharacterProfile c = SmpManager.get().character(e.characters().get(0));
        if (c == null || "neutral".equals(c.alignment)) return;
        String other = c.alignment.equals("villain") ? "hero" : "villain";
        MutableComponent offer = Component.literal("[Multiverse] ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(c.displayName() + " chose to be a " + c.alignment + ". ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("[Split the timeline: what if they had become a " + other + "?]")
                        .withStyle(st -> st.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.RunCommand("/multiverse what_if " + c.id))));
        broadcast(offer);
        log.add("offered split for " + c.id);
    }

    public void split(String decision, MultiverseState.Divergence d, java.util.function.Consumer<String> report) {
        Branches.split(server, state, decision, d, r -> {
            if (r instanceof Branches.Result res) {
                log.add("branch " + res.levelId());
                MarvelServer.get().history("branch", "The timeline split: " + decision + " (new universe " + res.levelId() + ")", d == null || d.character.isEmpty() ? List.of() : List.of(d.character));
                report.accept("New universe created: '" + res.name() + "' (save folder " + res.levelId() + ", " + res.bytes() / 1024 + " KB). Open it from the Multiverse screen or the world list. This world is unchanged.");
            } else report.accept(String.valueOf(r));
        });
    }

    void applyDivergence() {
        MultiverseState.Divergence d = state.divergence;
        if (d == null || d.applied || !MarvelServer.get().running()) return;
        if (d.type.equals("alignment")) {
            CharacterProfile c = SmpManager.get().character(d.character);
            if (c == null) return; // characters load with the world; retry next second
            c.alignment = d.value; c.pathChosen = true;
            SmpManager.get().saveAll();
        }
        d.applied = true;
        state.save(worldDir);
        MarvelServer.get().history("divergence", "In this universe, " + d.decision, d.character.isEmpty() ? List.of() : List.of(d.character));
        broadcast(Component.literal("[Multiverse] ").withStyle(ChatFormatting.LIGHT_PURPLE).append(Component.literal("This is a branched universe: " + d.decision).withStyle(ChatFormatting.GRAY)));
        log.add("divergence applied " + d.character + " -> " + d.value);
    }

    // ------------------------------------------------------------------ travel

    public String travel(ServerPlayer p, String target, double[] latLon) {
        Catalog cat = Catalog.get();
        if (target.startsWith("clone:")) {
            String name = target.substring(6);
            ServerLevel l = level("zmf_clone:" + name);
            if (l == null) return "Universe clone '" + name + "' is not installed in this world yet: run /multiverse clone import " + name + ", then save, quit and reopen the world.";
            CloneStore.Meta m = CloneStore.meta(name);
            int[] s = m == null ? new int[]{0, 80, 0} : m.spawn;
            return teleport(p, l, s[0], s[2], s[1]);
        }
        Catalog.Planet planet = cat.planets.get(target);
        if (planet != null) {
            if (!canFlyToSpace(p)) return "Reaching " + planet.name + " needs Cosmic Flight (unlock it with Power Cores) or creative mode.";
            ServerLevel l = level(planet.dimension);
            if (l == null) return planet.name + " is not available in this world";
            String err = teleport(p, l, 0, 0, Integer.MIN_VALUE);
            if (err == null) p.sendSystemMessage(Component.literal(String.format(Locale.ROOT, "%s: %s km from Earth%s, gravity %.2f g, surface %,.0f blocks around (1:1).",
                    planet.name, String.format(Locale.ROOT, "%,.0f", planet.distanceFromEarthKm), planet.id.equals("mars") ? " on average" : "", planet.gravity, planet.circumferenceBlocks())).withStyle(ChatFormatting.GRAY));
            return err;
        }
        if (target.equals("home")) { BlockPos sp = server.overworld().getRespawnData().pos(); return teleport(p, server.overworld(), sp.getX(), sp.getZ(), Integer.MIN_VALUE); }
        Catalog.UniverseDef u = cat.universes.get(target);
        if (u == null || u.dimension == null) return "Unknown universe or planet: " + target;
        ServerLevel l = level(u.dimension);
        if (l == null) return u.name + " is not available in this world";
        if (u.kind.equals("earth_prime")) {
            double lat = latLon != null ? latLon[0] : u.spawn.lat, lon = latLon != null ? latLon[1] : u.spawn.lon;
            EarthPrimeGenerator g = (EarthPrimeGenerator) l.getChunkSource().getGenerator();
            return teleport(p, l, (int) Math.floor(g.proj.toX(lon)), (int) Math.floor(g.proj.toZ(lat)), Integer.MIN_VALUE);
        }
        return teleport(p, l, 0, 0, Integer.MIN_VALUE);
    }

    static boolean canFlyToSpace(ServerPlayer p) {
        if (p.gameMode() == GameType.CREATIVE || p.gameMode() == GameType.SPECTATOR) return true;
        PowerProfile prof = MarvelServer.get().running() ? MarvelServer.get().profileOf(p) : null;
        return prof != null && prof.unlocked.contains("cosmic_flight");
    }

    static String teleport(ServerPlayer p, ServerLevel l, int x, int z, int fallbackY) {
        // find dry ground near the target (never drop the player into a lava or water sea)
        int[] best = null;
        outer:
        for (int r = 0; r <= 256; r += 32) {
            for (int i = 0; i < (r == 0 ? 1 : 8); i++) {
                double a = i * Math.PI / 4;
                int cx = x + (int) Math.round(Math.cos(a) * r), cz = z + (int) Math.round(Math.sin(a) * r);
                l.getChunk(cx >> 4, cz >> 4); // generates the destination if needed
                int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz);
                if (y <= l.getMinY() + 1) continue;
                if (best == null) best = new int[]{cx, y, cz};
                if (l.getFluidState(new BlockPos(cx, y - 1, cz)).isEmpty()) { best = new int[]{cx, y, cz}; break outer; }
            }
        }
        if (best == null) best = new int[]{x, fallbackY != Integer.MIN_VALUE ? fallbackY : 100, z};
        p.teleportTo(l, best[0] + 0.5, best[1] + 0.1, best[2] + 0.5, Set.of(), p.getYRot(), p.getXRot(), true);
        return null;
    }

    // ------------------------------------------------------------------ clones

    /** Installs a capture as a dimension of this world through a world datapack (active after reopening). */
    public String importClone(String name) throws IOException {
        if (!CloneStore.validName(name) || CloneStore.meta(name) == null) return "No capture named " + name + " (see /multiverse clone list)";
        Path pack = worldDir.resolve("datapacks").resolve("zmf_clone_" + name);
        var fmt = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA);
        Files.createDirectories(pack.resolve("data/zmf_clone/dimension"));
        Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"description\":\"ZMF Multiverse universe clone '" + name + "'\",\"min_format\":[" + fmt.major() + "," + fmt.minor() + "],\"max_format\":[" + fmt.major() + "," + fmt.minor() + "]}}", StandardCharsets.UTF_8);
        Files.writeString(pack.resolve("data/zmf_clone/dimension/" + name + ".json"),
                "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"zmf_multiverse:cloned\",\"biome_source\":{\"type\":\"minecraft:fixed\",\"biome\":\"minecraft:plains\"},\"capture\":\"" + name + "\"}}", StandardCharsets.UTF_8);
        return null;
    }

    // ------------------------------------------------------------------ commands

    void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("multiverse")
                .executes(c -> say(c, overview()))
                .then(Commands.literal("list").executes(c -> say(c, overview())))
                .then(Commands.literal("tree").executes(c -> say(c, tree())))
                .then(Commands.literal("travel")
                        .then(Commands.literal("clone").then(Commands.argument("name", StringArgument.word())
                                .executes(c -> result(c, travel(c.getSource().getPlayerOrException(), "clone:" + StringArgument.getString(c, "name"), null)))))
                        .then(Commands.argument("target", StringArgument.word())
                        .executes(c -> result(c, travel(c.getSource().getPlayerOrException(), StringArgument.getString(c, "target"), null)))))
                .then(Commands.literal("earth")
                        .then(Commands.argument("lat", DoubleArgument.doubleArg(-85, 85)).then(Commands.argument("lon", DoubleArgument.doubleArg(-180, 180))
                                .executes(c -> result(c, travel(c.getSource().getPlayerOrException(), "earth_prime", new double[]{DoubleArgument.getDouble(c, "lat"), DoubleArgument.getDouble(c, "lon")})))))
                        .then(Commands.argument("place", StringArgument.word())
                                .executes(c -> {
                                    double[] ll = Catalog.get().universes.get("earth_prime").places.get(StringArgument.getString(c, "place"));
                                    return ll == null ? result(c, "Unknown place") : result(c, travel(c.getSource().getPlayerOrException(), "earth_prime", ll));
                                })))
                .then(Commands.literal("split").then(Commands.argument("decision", StringArgument.greedyString()).executes(c -> {
                    String dec = StringArgument.getString(c, "decision");
                    CommandSourceStack src = c.getSource();
                    src.sendSystemMessage(Component.literal("Splitting the timeline..."));
                    split(dec, null, msg -> src.sendSystemMessage(Component.literal(msg)));
                    return 1;
                })))
                .then(Commands.literal("what_if").then(Commands.argument("character", StringArgument.word()).executes(c -> {
                    CharacterProfile ch = SmpManager.get().character(StringArgument.getString(c, "character"));
                    if (ch == null || "neutral".equals(ch.alignment)) return result(c, "That character has not chosen a path yet");
                    MultiverseState.Divergence dv = new MultiverseState.Divergence();
                    dv.type = "alignment"; dv.character = ch.id; dv.value = ch.alignment.equals("villain") ? "hero" : "villain";
                    dv.decision = ch.displayName() + " became a " + dv.value + " instead of a " + ch.alignment;
                    CommandSourceStack src = c.getSource();
                    split("What if " + ch.name + " became a " + dv.value + "?", dv, msg -> src.sendSystemMessage(Component.literal(msg)));
                    return 1;
                })))
                .then(Commands.literal("clone")
                        .then(Commands.literal("list").executes(c -> say(c, clones())))
                        .then(Commands.literal("import").then(Commands.argument("name", StringArgument.word()).executes(c -> {
                            try {
                                String err = importClone(StringArgument.getString(c, "name"));
                                return result(c, err != null ? err : null, "Installed. Save and quit, reopen this world, then: /multiverse travel clone " + StringArgument.getString(c, "name"));
                            } catch (IOException e) { return result(c, "Could not install: " + e); }
                        })))));
    }

    List<String> targets() {
        List<String> t = new ArrayList<>(List.of("home"));
        Catalog.get().universes.values().forEach(u -> { if (u.dimension != null) t.add(u.id); });
        t.addAll(Catalog.get().planets.keySet());
        return t;
    }

    String overview() {
        StringBuilder b = new StringBuilder("Multiverse - timeline '" + state.name + "'" + (state.decision.isEmpty() ? "" : " (branched: " + state.decision + ")") + "\nUniverses:");
        for (Catalog.UniverseDef u : Catalog.get().universes.values())
            b.append("\n  ").append(u.name).append(u.dimension == null ? "" : " [" + u.id + "]").append(" - ").append(u.cast.size()).append(" natives").append(u.planets.isEmpty() ? "" : ", planets " + String.join("/", u.planets));
        b.append("\nTravel: /multiverse travel <universe|planet|home>, Earth-Prime places: /multiverse earth <place|lat lon>");
        b.append("\nBranches of this timeline: ").append(state.children.size());
        return b.toString();
    }

    String tree() {
        StringBuilder b = new StringBuilder("Timeline tree\n");
        if (!state.parentLevelId.isEmpty()) b.append("  parent: ").append(state.parentName).append(" (").append(state.parentLevelId).append(")\n");
        b.append("  * ").append(state.name).append(" <- you are here\n");
        for (MultiverseState.Child c : state.children) b.append("     - ").append(c.name).append(" (").append(c.levelId).append(")\n");
        return b.toString();
    }

    String clones() {
        List<String> l = CloneStore.list();
        if (l.isEmpty()) return "No universe clones captured yet. While playing on a server you own or have permission for: /zmfclone start <name> i-have-permission";
        StringBuilder b = new StringBuilder("Universe clones:");
        for (String n : l) { CloneStore.Meta m = CloneStore.meta(n); b.append("\n  ").append(n).append(" - ").append(m == null ? "?" : m.chunks + " chunks from " + m.source); }
        return b.toString();
    }

    void broadcast(Component c) { if (server != null) for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(c); }

    static int say(CommandContext<CommandSourceStack> c, String s) { c.getSource().sendSystemMessage(Component.literal(s)); return 1; }
    static int result(CommandContext<CommandSourceStack> c, String err) { return result(c, err, null); }
    static int result(CommandContext<CommandSourceStack> c, String err, String ok) {
        if (err != null) { c.getSource().sendFailure(Component.literal(err)); return 0; }
        if (ok != null) c.getSource().sendSystemMessage(Component.literal(ok));
        return 1;
    }
}
