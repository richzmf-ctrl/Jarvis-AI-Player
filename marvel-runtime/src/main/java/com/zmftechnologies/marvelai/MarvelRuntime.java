package com.zmftechnologies.marvelai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zmftechnologies.marvelai.ai.AiPlayerEntity;
import com.zmftechnologies.marvelai.ai.LocalModelBridge;
import com.zmftechnologies.marvelai.ai.SmpService;
import com.zmftechnologies.marvelai.command.MarvelCommands;
import com.zmftechnologies.marvelai.economy.CoreEconomyService;
import com.zmftechnologies.marvelai.engines.architecture.BlueprintLibrary;
import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.engines.economy.Economy;
import com.zmftechnologies.marvelai.engines.language.IntentParser;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;
import com.zmftechnologies.marvelai.engines.universe.RuntimeSettings;
import com.zmftechnologies.marvelai.engines.universe.LauncherRequest;
import com.zmftechnologies.marvelai.engines.universe.UniverseStore;
import com.zmftechnologies.marvelai.net.StatePayload;
import com.zmftechnologies.marvelai.power.PowerService;
import com.zmftechnologies.marvelai.universe.UniverseManager;
import com.zmftechnologies.marvelai.util.Fx;
import com.zmftechnologies.marvelai.util.Scheduler;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Optional;

/** Minecraft: Marvel AI — ZMF Marvel Runtime V0.1.1 (Avengers Evolved: Definitive Edition). */
public final class MarvelRuntime implements ModInitializer {
	public static final String MOD_ID = "zmf_marvel";
	public static final Logger LOG = LoggerFactory.getLogger("ZMF Marvel Runtime");
	public static final ResourceKey<EntityType<?>> AI_PLAYER_KEY = ResourceKey.create(Registries.ENTITY_TYPE, id("ai_player"));
	public static EntityType<AiPlayerEntity> AI_PLAYER;

	private static Presets presets;
	private static CoreEconomyService economy;
	private static IntentParser intentParser;
	private static final PowerService POWERS = new PowerService();
	private static final SmpService SMP = new SmpService();
	private static UniverseManager universe;
	private static LocalModelBridge localModel;
	private static RuntimeSettings settings = new RuntimeSettings();

	public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }

	/** Settings written by the Windows launcher (Performance Center / Local AI). */

	@Override
	public void onInitialize() {
		try {
			presets = Presets.fromClasspath();
		} catch (Exception e) {
			throw new IllegalStateException("ZMF Marvel Runtime: preset data is missing or invalid", e);
		}
		economy = new CoreEconomyService(new Economy(presets));
		intentParser = new IntentParser(presets.heroes().keySet(), BlueprintLibrary.ids());
		loadSettings();

		AI_PLAYER = Registry.register(BuiltInRegistries.ENTITY_TYPE, AI_PLAYER_KEY,
				EntityType.Builder.of(AiPlayerEntity::new, MobCategory.MISC).sized(0.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10).build(AI_PLAYER_KEY));
		FabricDefaultAttributeRegistry.register(AI_PLAYER, AiPlayerEntity.createAttributes());

		PayloadTypeRegistry.clientboundPlay().register(StatePayload.TYPE, StatePayload.CODEC);
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> MarvelCommands.register(dispatcher));

		ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			if (universe != null) universe.forceSave();
			Scheduler.clear();
			universe = null;
		});
		ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> { if (universe != null) universe.forceSave(); });
		ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> { if (entity instanceof AiPlayerEntity ai) SMP.track(ai); });
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> onJoin(handler.player));

		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (universe == null || !(entity instanceof ServerPlayer p)) return true;
			return !POWERS.tryPreventDeath(p, record(p));
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (universe != null && entity instanceof ServerPlayer p) POWERS.onDamaged(record(p), taken);
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (universe == null) return;
			Entity killer = source.getEntity();
			if (killer instanceof ServerPlayer p && (entity instanceof Enemy || entity instanceof AiPlayerEntity))
				if (entity.getMaxHealth() >= 100) universe.record("battle", p.getName().getString(), p.getName().getString() + " defeated " + entity.getName().getString());
			if (entity instanceof ServerPlayer p) universe.record("death", p.getName().getString(), p.getName().getString() + " died: " + source.getLocalizedDeathMessage(p).getString());
		});
		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
			if (universe != null) SMP.onUserChat(sender, message.signedContent());
		});
		LOG.info("ZMF Marvel Runtime {} loaded: {} powers, {} heroes, {} blueprints", version(), presets.powers().size(), presets.heroes().size(), BlueprintLibrary.ids().size());
	}

	private static void loadSettings() {
		try {
			var f = UniverseManager.configDir().resolve("runtime.json");
			if (Files.exists(f)) settings = UniverseStore.gson().fromJson(Files.readString(f, StandardCharsets.UTF_8), RuntimeSettings.class);
		} catch (Exception e) { LOG.warn("Ignoring unreadable runtime.json", e); }
		Fx.density = switch (settings.performancePreset) {
			case "POTATO" -> 0.25; case "PERFORMANCE" -> 0.6; case "BALANCED" -> 1.0; case "CINEMATIC" -> 1.5; case "HOLLYWOOD_ULTRA" -> 2.0; default -> 0.6;
		};
		localModel = settings.localModelEnabled ? new LocalModelBridge(settings.localModelUrl) : null;
	}

	private void onServerStarted(MinecraftServer server) {
		universe = new UniverseManager(server);
		universe.load();
		var rules = universe.state().rules;
		if ("POTATO".equals(settings.performancePreset)) rules.aiThinkIntervalTicks = Math.max(20, rules.aiThinkIntervalTicks);
		if (settings.aiSimulationRadius > 0) rules.aiSimulationRadius = Math.max(32, Math.min(256, settings.aiSimulationRadius));
		if (settings.aiThinkIntervalTicks > 0) rules.aiThinkIntervalTicks = Math.max(5, Math.min(100, settings.aiThinkIntervalTicks));
		SMP.onWorldReady(server);
		LOG.info("[UniverseDNA] Universe '{}' ready ({} AI characters, template {})", universe.state().name, universe.state().characters.size(), universe.state().template);
	}

	private void onJoin(ServerPlayer p) {
		if (universe == null) return;
		PlayerRecord rec = record(p);
		if (universe.pendingGodEmperor && server(p).isSingleplayerOwner(p.nameAndId())) {
			universe.pendingGodEmperor = false;
			universe.state().mode = "GOD_EMPEROR";
			MarvelCommands.becomeGodEmperor(p, rec, true);
		}
		if (!universe.pendingUserHero.isEmpty()) { rec.heroId = universe.pendingUserHero; universe.pendingUserHero = ""; }
		if (server(p).isSingleplayerOwner(p.nameAndId())) applyLauncherRequest(p, rec);
		if (universe.loadMessage().startsWith("ERROR") || universe.loadMessage().contains("restored")) p.sendSystemMessage(net.minecraft.network.chat.Component.literal("[Marvel AI] " + universe.loadMessage()).withColor(0xFF5555));
		sync(p);
	}

	private static MinecraftServer server(ServerPlayer p) { return p.level().getServer(); }

	/** Applies (once) an action the user confirmed in the launcher, e.g. the featured "Become God Emperor Doom". */
	private static void applyLauncherRequest(ServerPlayer p, PlayerRecord rec) {
		var f = UniverseManager.configDir().resolve("request.json");
		if (!Files.exists(f)) return;
		try {
			LauncherRequest r = UniverseStore.gson().fromJson(Files.readString(f, StandardCharsets.UTF_8), LauncherRequest.class);
			Files.delete(f);
			if (r == null || r.isEmpty() || r.expired(System.currentTimeMillis())) return;
			if (r.switchHero != null && !r.switchHero.isBlank() && presets.hero(r.switchHero).isPresent()) {
				rec.heroId = r.switchHero;
				universe.record("identity", p.getName().getString(), "Became " + presets.hero(r.switchHero).get().name() + " (launcher)");
			}
			if (r.controlMode != null && !r.controlMode.isBlank()) rec.controlMode = r.controlMode;
			if (r.becomeGodEmperor) {
				universe.state().mode = "GOD_EMPEROR";
				MarvelCommands.becomeGodEmperor(p, rec, true);
			}
			universe.markDirty();
		} catch (Exception e) { LOG.warn("Ignoring unreadable launcher request.json", e); }
	}

	private void onServerTick(MinecraftServer server) {
		Scheduler.tick();
		if (universe == null) return;
		long t = server.overworld().getGameTime();
		SMP.tick(server);
		if (t % 10 == 0) {
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				PlayerRecord rec = record(p);
				POWERS.tickPassives(p, rec, t);
				if (rec.autoXp && t % 100 == 0) economy.convertXp(p, rec, rec.xpReservePoints, rec.xpPercent, true);
				sync(p);
			}
		}
		if (t % 6000 == 0) universe.forceSave();     // 5-minute autosave with rotating backups
	}

	/** Sends the client HUD / Power Wheel / Command Center its state. */
	public static void sync(ServerPlayer p) {
		if (universe == null || !ServerPlayNetworking.canSend(p, StatePayload.TYPE)) return;
		PlayerRecord rec = record(p);
		JsonObject o = new JsonObject();
		o.addProperty("cores", rec.cores());
		o.addProperty("energy", rec.energy);
		o.addProperty("maxEnergy", PowerService.MAX_ENERGY);
		o.addProperty("hero", rec.heroId);
		o.addProperty("mode", universe.state().mode);
		o.addProperty("control", rec.controlMode);
		o.addProperty("universe", universe.state().name);
		o.addProperty("xp", CoreEconomyService.heldXp(p));
		o.add("unlocked", strings(rec.unlockedPowers));
		o.add("disabled", strings(rec.disabledPowers));
		o.add("toggles", strings(rec.activeToggles));
		o.add("wheel", strings(rec.wheel));
		JsonObject cd = new JsonObject();
		for (String id : rec.wheel) { long c = POWERS.cooldownRemaining(p, id); if (c > 0) cd.addProperty(id, c); }
		o.add("cooldowns", cd);
		JsonArray ai = new JsonArray();
		for (var e : SMP.live()) {
			var s = e.state();
			if (s == null) continue;
			JsonObject a = new JsonObject();
			a.addProperty("name", e.username());
			a.addProperty("objective", s.currentObjective);
			a.addProperty("health", e.getHealth());
			a.addProperty("food", e.food);
			ai.add(a);
		}
		o.add("ai", ai);
		ServerPlayNetworking.send(p, new StatePayload(o.toString()));
	}

	private static JsonArray strings(Iterable<String> it) { JsonArray a = new JsonArray(); it.forEach(a::add); return a; }

	public static PlayerRecord record(ServerPlayer p) { return universe.state().player(p.getUUID().toString(), p.getName().getString()); }

	public static boolean isAlly(LivingEntity a, Entity b) { return SmpService.isAlly(a, b); }

	public static Presets presets() { return presets; }
	public static CoreEconomyService economy() { return economy; }
	public static IntentParser intentParser() { return intentParser; }
	public static PowerService powerService() { return POWERS; }
	public static SmpService smp() { return SMP; }
	public static UniverseManager universe() {
		if (universe == null) throw new IllegalStateException("No universe loaded");
		return universe;
	}
	public static UniverseManager universeOrNull() { return universe; }
	public static Optional<LocalModelBridge> localModel() { return Optional.ofNullable(localModel); }
	public static int maxPopulation() { return Math.max(0, Math.min(16, settings.maxPopulation)); }
	public static String version() { return "0.1.1"; }

	/** God Emperor Mode helper used by commands and world creation. */
	public static int unlockAll(PlayerRecord rec) { return PowerRules.unlockAll(rec, presets.powers().values()); }
}
