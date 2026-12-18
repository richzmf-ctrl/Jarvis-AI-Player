package com.zmftechnologies.marvelai.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.ai.AiPlayerEntity;
import com.zmftechnologies.marvelai.engines.architecture.Blueprint;
import com.zmftechnologies.marvelai.engines.architecture.BlueprintLibrary;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import com.zmftechnologies.marvelai.engines.economy.CoreLedger;
import com.zmftechnologies.marvelai.engines.economy.Economy;
import com.zmftechnologies.marvelai.engines.language.Intent;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.*;
import com.zmftechnologies.marvelai.power.PowerService;
import com.zmftechnologies.marvelai.universe.UniverseManager;
import com.zmftechnologies.marvelai.util.Fx;
import com.zmftechnologies.marvelai.util.Scheduler;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * /marvel — the in-game interface to every Marvel AI system. The client Power Wheel, HUD buttons and
 * AI Controller send these same commands, so every UI path goes through one validated server path.
 */
public final class MarvelCommands {
	private MarvelCommands() {}

	private static final int GOLD = 0xF2C14E, GREEN = 0x39FF6A, RED = 0xFF5555, GREY = 0xAAAAAA;

	private static final SuggestionProvider<CommandSourceStack> POWERS = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(MarvelRuntime.presets().powers().keySet(), b));
	private static final SuggestionProvider<CommandSourceStack> HEROES = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(MarvelRuntime.presets().heroes().keySet(), b));
	private static final SuggestionProvider<CommandSourceStack> EFFECTS = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(MarvelRuntime.presets().effects(), b));
	private static final SuggestionProvider<CommandSourceStack> BLUEPRINTS = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(BlueprintLibrary.ids(), b));
	private static final SuggestionProvider<CommandSourceStack> AIS = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(MarvelRuntime.smp().live().stream().map(AiPlayerEntity::username).toList(), b));
	private static final SuggestionProvider<CommandSourceStack> MODES = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(Arrays.stream(Economy.Mode.values()).map(m -> m.name().toLowerCase(Locale.ROOT)).toList(), b));
	private static final SuggestionProvider<CommandSourceStack> RULES = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(List.of("destructivePowers", "unlimitedEnergy", "cooldownsDisabled", "invulnerable", "unlimitedFlight", "maxStrength", "creativeInstantBuild", "aiPowers", "cinematics"), b));
	private static final SuggestionProvider<CommandSourceStack> CONTROL = net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(List.of("MANUAL", "ASSISTANT", "SHARED", "AUTONOMOUS", "OBSERVER", "ASCENSION"), b));

	/** Universe owner (singleplayer host) or an operator in a supported multiplayer environment. */
	private static boolean allowed(CommandSourceStack s) {
		if (MarvelRuntime.universeOrNull() == null) return false;
		ServerPlayer p = s.getPlayer();
		if (p != null && s.getServer().isSingleplayerOwner(p.nameAndId())) return true;
		return Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS).test(s);
	}

	public static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("marvel").requires(net.fabricmc.fabric.api.permission.v1.PermissionPredicates.custom(ctx -> {
					CommandSourceStack src = ctx.get(net.fabricmc.fabric.api.permission.v1.PermissionContext.COMMAND_SOURCE_STACK);
					return src != null && allowed(src);
				}, true))
				.executes(c -> status(c))
				.then(literal("status").executes(MarvelCommands::status))
				.then(literal("sacrifice")
						.executes(c -> sacrifice(c, null, -1))
						.then(literal("hand").executes(c -> sacrifice(c, null, -1)))
						.then(literal("all").executes(c -> sacrifice(c, "all", -1)))
						.then(literal("table").executes(MarvelCommands::sacrificeTable))
						.then(argument("item", StringArgument.string()).suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(MarvelRuntime.economy().economy().table().keySet().stream().map(k -> "\"" + k + "\"").toList(), b)))
								.executes(c -> sacrifice(c, StringArgument.getString(c, "item"), -1))
								.then(argument("count", IntegerArgument.integer(1)).executes(c -> sacrifice(c, StringArgument.getString(c, "item"), IntegerArgument.getInteger(c, "count"))))))
				.then(literal("xp")
						.then(literal("convert").executes(c -> xp(c, 0, 100))
								.then(argument("reserve", IntegerArgument.integer(0)).executes(c -> xp(c, IntegerArgument.getInteger(c, "reserve"), 100))
										.then(argument("percent", IntegerArgument.integer(1, 100)).executes(c -> xp(c, IntegerArgument.getInteger(c, "reserve"), IntegerArgument.getInteger(c, "percent"))))))
						.then(literal("auto").then(argument("on", BooleanArgument.bool()).executes(c -> autoXp(c, BooleanArgument.getBool(c, "on"), 0, 100))
								.then(argument("reserve", IntegerArgument.integer(0)).then(argument("percent", IntegerArgument.integer(1, 100))
										.executes(c -> autoXp(c, BooleanArgument.getBool(c, "on"), IntegerArgument.getInteger(c, "reserve"), IntegerArgument.getInteger(c, "percent")))))))
						.then(literal("history").executes(MarvelCommands::conversionHistory)))
				.then(literal("power")
						.then(literal("list").executes(MarvelCommands::powerList))
						.then(literal("unlock").then(argument("id", StringArgument.word()).suggests(POWERS).executes(c -> unlock(c, StringArgument.getString(c, "id")))))
						.then(literal("use").then(argument("id", StringArgument.word()).suggests(POWERS).executes(c -> use(c, StringArgument.getString(c, "id")))))
						.then(literal("wheel").then(argument("slot", IntegerArgument.integer(1, 8)).executes(c -> useSlot(c, IntegerArgument.getInteger(c, "slot")))
								.then(argument("id", StringArgument.word()).suggests(POWERS).executes(c -> setSlot(c, IntegerArgument.getInteger(c, "slot"), StringArgument.getString(c, "id"))))))
						.then(literal("fuse").then(argument("a", StringArgument.word()).suggests(POWERS).then(argument("b", StringArgument.word()).suggests(POWERS)
								.executes(c -> fuse(c, StringArgument.getString(c, "a"), StringArgument.getString(c, "b"))))))
						.then(literal("enable").then(argument("id", StringArgument.word()).suggests(POWERS).executes(c -> enable(c, StringArgument.getString(c, "id"), true))))
						.then(literal("disable").then(argument("id", StringArgument.word()).suggests(POWERS).executes(c -> enable(c, StringArgument.getString(c, "id"), false))))
						.then(literal("level").then(argument("id", StringArgument.word()).suggests(POWERS).then(argument("level", IntegerArgument.integer(1, 3))
								.executes(c -> level(c, StringArgument.getString(c, "id"), IntegerArgument.getInteger(c, "level")))))))
				.then(literal("effect")
						.then(literal("unlock").then(argument("id", StringArgument.word()).suggests(EFFECTS).executes(c -> effectUnlock(c, StringArgument.getString(c, "id"), 1))
								.then(argument("level", IntegerArgument.integer(1, 4)).executes(c -> effectUnlock(c, StringArgument.getString(c, "id"), IntegerArgument.getInteger(c, "level"))))))
						.then(literal("toggle").then(argument("id", StringArgument.word()).suggests(EFFECTS).executes(c -> effectToggle(c, StringArgument.getString(c, "id"))))))
				.then(literal("hero").then(argument("id", StringArgument.word()).suggests(HEROES).executes(c -> hero(c, StringArgument.getString(c, "id")))))
				.then(literal("doom").executes(c -> doom(c)))
				.then(literal("godmode").executes(c -> godmode(c, true)).then(argument("on", BooleanArgument.bool()).executes(c -> godmode(c, BooleanArgument.getBool(c, "on")))))
				.then(literal("mode").then(argument("mode", StringArgument.word()).suggests(MODES).executes(c -> mode(c, StringArgument.getString(c, "mode")))))
				.then(literal("rule").then(argument("rule", StringArgument.word()).suggests(RULES).then(argument("value", BooleanArgument.bool())
						.executes(c -> rule(c, StringArgument.getString(c, "rule"), BooleanArgument.getBool(c, "value"))))))
				.then(literal("control").then(argument("mode", StringArgument.word()).suggests(CONTROL).executes(c -> control(c, StringArgument.getString(c, "mode")))))
				.then(literal("ask").then(argument("text", StringArgument.greedyString()).executes(c -> ask(c, StringArgument.getString(c, "text")))))
				.then(literal("ai")
						.then(literal("list").executes(MarvelCommands::aiList))
						.then(literal("info").then(argument("name", StringArgument.word()).suggests(AIS).executes(c -> aiInfo(c, StringArgument.getString(c, "name")))))
						.then(literal("add").executes(c -> aiAdd(c, "")).then(argument("hero", StringArgument.word()).suggests(HEROES).executes(c -> aiAdd(c, StringArgument.getString(c, "hero")))))
						.then(literal("addprofile").then(argument("username", StringArgument.word())
								.suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(UniverseManager.libraryProfiles().stream().map(p -> p.username).toList(), b)))
								.executes(c -> aiAddProfile(c, StringArgument.getString(c, "username")))))
						.then(literal("order").then(argument("name", StringArgument.word()).suggests(AIS).then(argument("text", StringArgument.greedyString())
								.executes(c -> aiOrder(c, StringArgument.getString(c, "name"), StringArgument.getString(c, "text"))))))
						.then(literal("hero").then(argument("name", StringArgument.word()).suggests(AIS).then(argument("hero", StringArgument.word()).suggests(HEROES)
								.executes(c -> aiHero(c, StringArgument.getString(c, "name"), StringArgument.getString(c, "hero")))))))
				.then(literal("observe").then(literal("stop").executes(MarvelCommands::observeStop))
						.then(argument("name", StringArgument.word()).suggests(AIS).executes(c -> observe(c, StringArgument.getString(c, "name")))))
				.then(literal("build").then(argument("blueprint", StringArgument.word()).suggests(BLUEPRINTS).executes(c -> build(c, StringArgument.getString(c, "blueprint")))))
				.then(literal("history").executes(c -> history(c, 10)).then(argument("count", IntegerArgument.integer(1, 100)).executes(c -> history(c, IntegerArgument.getInteger(c, "count")))))
				.then(literal("collect").then(argument("name", StringArgument.word()).suggests(AIS).executes(c -> collect(c, StringArgument.getString(c, "name")))))
				.then(literal("collection").executes(MarvelCommands::collection))
				.then(literal("save").executes(c -> { MarvelRuntime.universe().forceSave(); ok(c, "Universe saved (with rotating backups)."); return 1; }))
				.then(literal("export").executes(MarvelCommands::export))
		);
	}

	// ------------------------------------------------------------ helpers

	private static ServerPlayer player(CommandContext<CommandSourceStack> c) throws CommandSyntaxException { return c.getSource().getPlayerOrException(); }
	private static PlayerRecord rec(ServerPlayer p) { return MarvelRuntime.record(p); }
	private static void ok(CommandContext<CommandSourceStack> c, String m) { c.getSource().sendSuccess(() -> Component.literal(m).withColor(GREEN), false); }
	private static int fail(CommandContext<CommandSourceStack> c, String m) { c.getSource().sendFailure(Component.literal(m)); return 0; }
	private static void line(CommandContext<CommandSourceStack> c, String m, int color) { c.getSource().sendSuccess(() -> Component.literal(m).withColor(color), false); }
	private static UniverseState u() { return MarvelRuntime.universe().state(); }
	private static void changed(ServerPlayer p) { MarvelRuntime.universe().markDirty(); MarvelRuntime.sync(p); }

	// ------------------------------------------------------------ status & economy

	private static int status(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		line(c, "=== MINECRAFT: MARVEL AI — " + u().name + " ===", GOLD);
		line(c, "Mode: " + u().mode + " | Hero: " + (r.heroId.isEmpty() ? "none" : MarvelRuntime.presets().hero(r.heroId).map(HeroPreset::name).orElse(r.heroId)) + " | Control: " + r.controlMode, 0xFFFFFF);
		line(c, "Power Cores: " + PowerService.fmt(r.cores()) + " | Energy: " + (int) r.energy + "/" + (int) PowerService.MAX_ENERGY + " | XP points: " + com.zmftechnologies.marvelai.economy.CoreEconomyService.heldXp(p), 0xFFE07A);
		line(c, "Powers unlocked: " + r.unlockedPowers.size() + "/" + MarvelRuntime.presets().powers().size() + " | AI inhabitants: " + MarvelRuntime.smp().live().size() + "/" + u().characters.size(), GREY);
		long simulated = MarvelRuntime.smp().live().stream().filter(MarvelRuntime.smp()::withinSimulation).count();
		line(c, String.format(Locale.ROOT, "Workload: server tick %.1f ms | AI simulated %d (radius %d, think every %d ticks)",
				p.level().getServer().getAverageTickTimeNanos() / 1_000_000.0, simulated, u().rules.aiSimulationRadius, u().rules.aiThinkIntervalTicks * 4), GREY);
		return 1;
	}

	private static int sacrifice(CommandContext<CommandSourceStack> c, String id, int count) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		var res = MarvelRuntime.economy().sacrifice(p, rec(p), id, count);
		if (res.cores() <= 0) return fail(c, "Nothing to sacrifice. Hold a sacrificable item or see /marvel sacrifice table");
		ok(c, "Sacrificed " + res.removed() + " for " + PowerService.fmt(res.cores()) + " Power Cores (balance " + PowerService.fmt(rec(p).cores()) + ")");
		changed(p);
		return 1;
	}

	private static int sacrificeTable(CommandContext<CommandSourceStack> c) {
		Economy.Mode m = Economy.Mode.parse(u().mode);
		line(c, "Sacrifice Chamber values (" + m + " x" + m.multiplier + "):", GOLD);
		MarvelRuntime.economy().economy().table().forEach((k, v) -> line(c, "  " + k + " = " + String.format(Locale.ROOT, "%.5f", v * m.multiplier) + " cores each", GREY));
		return 1;
	}

	private static int xp(CommandContext<CommandSourceStack> c, int reserve, int percent) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		double got = MarvelRuntime.economy().convertXp(p, rec(p), reserve, percent, false);
		if (got <= 0) return fail(c, "Not enough XP. " + MarvelRuntime.economy().economy().xpPointsPerUnit() + " XP points are needed per conversion.");
		changed(p);
		return 1;
	}

	private static int autoXp(CommandContext<CommandSourceStack> c, boolean on, int reserve, int percent) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		r.autoXp = on; r.xpReservePoints = reserve; r.xpPercent = percent;
		ok(c, "Automatic XP conversion " + (on ? "ON (keeping " + reserve + " XP, converting " + percent + "%)" : "OFF"));
		changed(p);
		return 1;
	}

	private static int conversionHistory(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		List<String> log = rec(player(c)).conversionLog;
		for (String s : log.subList(Math.max(0, log.size() - 15), log.size())) line(c, s, GREY);
		return 1;
	}

	// ------------------------------------------------------------ powers

	private static int powerList(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		PlayerRecord r = rec(player(c));
		String cat = "";
		for (PowerDef d : MarvelRuntime.presets().powers().values()) {
			if (!d.category().equals(cat)) { cat = d.category(); line(c, "-- " + cat.toUpperCase(Locale.ROOT) + " --", GOLD); }
			String state = r.hasPower(d.id()) ? (r.powerEnabled(d.id()) ? "[UNLOCKED]" : "[DISABLED]") : "[" + PowerService.fmt(d.cost()) + " cores]";
			line(c, String.format(Locale.ROOT, "%03d %s %s (%s) - %s", d.number(), d.name(), state, d.mode(), d.description()), r.hasPower(d.id()) ? GREEN : GREY);
		}
		return 1;
	}

	private static double costMultiplier() { return 1.0; }

	private static int unlock(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		PowerDef d = MarvelRuntime.presets().power(id).orElse(null);
		var res = PowerRules.unlock(r, d, costMultiplier());
		switch (res) {
			case UNLOCKED -> {
				ok(c, "Unlocked " + d.name() + "! Remaining: " + PowerService.fmt(r.cores()) + " Power Cores");
				MarvelRuntime.universe().record("power", p.getName().getString(), p.getName().getString() + " unlocked " + d.name());
				ServerLevel l = p.level();
				Fx.sphere(l, p.position().add(0, 1, 0), 1.2, PowerService.energyColor(r, GREEN), 60, 0);
				Fx.sound(l, p.position(), SoundEvents.PLAYER_LEVELUP, 1, 1.2f);
				changed(p);
				return 1;
			}
			case ALREADY_UNLOCKED -> { return fail(c, d.name() + " is already unlocked"); }
			case MISSING_PREREQUISITE -> { return fail(c, d.name() + " requires: " + d.unlockRequires()); }
			case NOT_ENOUGH_CORES -> { return fail(c, d.name() + " costs " + PowerService.fmt(d.cost()) + " cores; you have " + PowerService.fmt(r.cores())); }
			default -> { return fail(c, "Unknown power " + id); }
		}
	}

	private static int use(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		var r = MarvelRuntime.powerService().activate(p, rec(p), id, 1);
		p.sendSystemMessage(Component.literal(r.message()).withColor(r.outcome() == PowerService.Outcome.OK ? PowerService.energyColor(rec(p), GREEN) : RED), true);
		MarvelRuntime.sync(p);
		return r.outcome() == PowerService.Outcome.OK ? 1 : 0;
	}

	private static int useSlot(CommandContext<CommandSourceStack> c, int slot) throws CommandSyntaxException {
		PlayerRecord r = rec(player(c));
		if (slot > r.wheel.size()) return fail(c, "Power Wheel slot " + slot + " is empty");
		return use(c, r.wheel.get(slot - 1));
	}

	private static int setSlot(CommandContext<CommandSourceStack> c, int slot, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		if (!r.hasPower(id)) return fail(c, "Unlock " + id + " first");
		r.wheel.remove(id);
		while (r.wheel.size() < slot - 1) r.wheel.add(r.wheel.isEmpty() ? id : r.wheel.get(r.wheel.size() - 1));
		if (slot - 1 < r.wheel.size()) r.wheel.set(slot - 1, id); else r.wheel.add(id);
		ok(c, "Power Wheel slot " + slot + " = " + id);
		changed(p);
		return 1;
	}

	private static int fuse(CommandContext<CommandSourceStack> c, String a, String b) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		var r = MarvelRuntime.powerService().fuse(p, rec(p), a, b);
		if (r.outcome() != PowerService.Outcome.OK) return fail(c, r.message());
		ok(c, r.message());
		MarvelRuntime.sync(p);
		return 1;
	}

	private static int enable(CommandContext<CommandSourceStack> c, String id, boolean on) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		if (!r.hasPower(id)) return fail(c, id + " is not unlocked");
		if (on) r.disabledPowers.remove(id); else r.disabledPowers.add(id);
		ok(c, id + (on ? " enabled" : " disabled"));
		changed(p);
		return 1;
	}

	private static int level(CommandContext<CommandSourceStack> c, String id, int lvl) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		if (!r.hasPower(id)) return fail(c, id + " is not unlocked");
		r.powerLevels.put(id, lvl);
		ok(c, id + " power level set to " + lvl);
		changed(p);
		return 1;
	}

	private static int effectUnlock(CommandContext<CommandSourceStack> c, String id, int level) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		int max = MarvelRuntime.presets().effectMaxLevel(id);
		if (max == 0) return fail(c, "Unknown effect " + id);
		int lvl = Math.min(level, max);
		boolean god = "GOD_EMPEROR".equals(u().mode);
		CoreLedger l = r.ledger();
		if (!god && !l.trySpend(2.0 * lvl)) return fail(c, "Unlocking " + id + " " + lvl + " costs " + (2 * lvl) + " Power Cores");
		r.store(l);
		r.unlockedEffects.merge(id, lvl, Math::max);
		r.activeEffects.add(id);
		ok(c, "EffectDNA: " + id + " " + lvl + " permanently unlocked and active");
		changed(p);
		return 1;
	}

	private static int effectToggle(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		if (!r.unlockedEffects.containsKey(id)) return fail(c, id + " is not unlocked");
		if (!r.activeEffects.remove(id)) r.activeEffects.add(id);
		else PowerService.effectHolder(id).ifPresent(p::removeEffect);
		ok(c, id + (r.activeEffects.contains(id) ? " active" : " inactive"));
		changed(p);
		return 1;
	}

	// ------------------------------------------------------------ identity & ascension

	private static int hero(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		HeroPreset h = MarvelRuntime.presets().hero(id).orElse(null);
		if (h == null) return fail(c, "Unknown hero " + id);
		PlayerRecord r = rec(p);
		r.heroId = id;      // identity only: inventory, powers, XP and relationships are untouched
		for (String sig : h.recommendedPowers()) if (r.hasPower(sig) && !r.wheel.contains(sig) && r.wheel.size() < 8
				&& MarvelRuntime.presets().power(sig).map(PowerDef::isActive).orElse(false)) r.wheel.add(sig);
		ServerLevel l = p.level();
		Fx.shockwave(l, p.position(), 3, h.energyColorRgb());
		Fx.burst(l, Fx.dust(h.energyColorRgb(), 1.6f), p.position().add(0, 1, 0), 60, 0.6, 0.05);
		Fx.title(p, Component.literal(h.name().toUpperCase(Locale.ROOT)).withColor(h.energyColorRgb()), Component.literal(h.theme()).withColor(GREY), 5, 40, 10);
		MarvelRuntime.universe().record("identity", p.getName().getString(), p.getName().getString() + " became " + h.name());
		changed(p);
		return 1;
	}

	private static int doom(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		becomeGodEmperor(p, rec(p), "GOD_EMPEROR".equals(u().mode));
		return 1;
	}

	/** The featured action: BECOME GOD EMPEROR DOOM. */
	public static void becomeGodEmperor(ServerPlayer p, PlayerRecord r, boolean sandboxUnlock) {
		r.heroId = "god_emperor_doom";
		int added = sandboxUnlock ? MarvelRuntime.unlockAll(r) : 0;
		if (sandboxUnlock) {
			UniverseState.Rules rules = u().rules;
			rules.unlimitedEnergy = true; rules.cooldownsDisabled = true; rules.invulnerable = true; rules.unlimitedFlight = true; rules.maxStrength = true;
		}
		r.wheel.clear();
		for (String id : List.of("chaos_magic", "lightning_manipulation", "repulsor_blast", "reality_pulse", "teleportation", "life_force_absorption", "energy_pulse", "mystic_shield"))
			if (r.hasPower(id)) r.wheel.add(id);
		ServerLevel l = p.level();
		Vec3Holder at = new Vec3Holder(p);
		boolean full = u().rules.cinematics;
		Scheduler.repeat(0, full ? 80 : 10, t -> {
			if (t < 40) {
				Fx.sphere(l, at.p.position().add(0, 1, 0), 2.5 - t * 0.05, 0xFFFFFF, 40, t);
				Fx.burst(l, Fx.dust(0x39FF6A, 1.4f), at.p.getEyePosition(), 4, 0.15, 0.01);
				if (t % 10 == 0) Fx.sound(l, at.p.position(), SoundEvents.BEACON_AMBIENT, 1.5f, 0.5f + t / 80f);
			} else if (t == 40 || !full) {
				Fx.burst(l, net.minecraft.core.particles.ColorParticleOption.create(ParticleTypes.FLASH, 1f, 1f, 1f), at.p.position().add(0, 1, 0), 1, 0, 0);
				Fx.shockwave(l, at.p.position(), 10, 0xFFFFFF);
				Fx.shockwave(l, at.p.position(), 7, 0x39FF6A);
				Fx.sound(l, at.p.position(), SoundEvents.LIGHTNING_BOLT_THUNDER, 2, 0.6f);
				Fx.sound(l, at.p.position(), SoundEvents.END_PORTAL_SPAWN, 1, 1.4f);
				Fx.title(at.p, Component.literal("GOD EMPEROR DOOM").withColor(0xE6E6E6), Component.literal("Sovereign of Battleworld").withColor(0x39FF6A), 0, 60, 20);
				return false;
			}
			return true;
		});
		if (sandboxUnlock && !p.isCreative()) { p.getAbilities().mayfly = true; p.getAbilities().flying = true; p.onUpdateAbilities(); }
		p.sendSystemMessage(Component.literal(sandboxUnlock ? "God Emperor Mode: " + added + " powers unlocked, flight and invulnerability enabled. Use /marvel godmode false to return."
				: "God Emperor Doom identity selected. Enable God Emperor Mode (/marvel mode god_emperor) to unlock every power instantly.").withColor(0x39FF6A));
		MarvelRuntime.universe().record("ascension", p.getName().getString(), p.getName().getString() + " ascended as God Emperor Doom");
		changed(p);
	}

	private static final class Vec3Holder { final ServerPlayer p; Vec3Holder(ServerPlayer p) { this.p = p; } }

	private static int godmode(CommandContext<CommandSourceStack> c, boolean on) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		if (on) { u().mode = "GOD_EMPEROR"; becomeGodEmperor(p, rec(p), true); }
		else {
			UniverseState.Rules r = u().rules;
			r.unlimitedEnergy = false; r.cooldownsDisabled = false; r.invulnerable = false; r.unlimitedFlight = false; r.maxStrength = false;
			u().mode = "SURVIVAL";
			ok(c, "God Emperor Mode off. Unlocked powers are kept; energy, cooldowns and vulnerability are restored.");
			changed(p);
		}
		return 1;
	}

	private static int mode(CommandContext<CommandSourceStack> c, String m) throws CommandSyntaxException {
		Economy.Mode mode = Economy.Mode.parse(m);
		if (mode == Economy.Mode.GOD_EMPEROR) return godmode(c, true);
		u().mode = mode.name();
		ok(c, "AscensionDNA mode: " + mode + " (x" + mode.multiplier + " Power Core rewards)");
		MarvelRuntime.universe().record("rules", c.getSource().getTextName(), "Progression mode set to " + mode);
		changed(player(c));
		return 1;
	}

	private static int rule(CommandContext<CommandSourceStack> c, String rule, boolean v) throws CommandSyntaxException {
		UniverseState.Rules r = u().rules;
		switch (rule) {
			case "destructivePowers" -> r.destructivePowers = v;
			case "unlimitedEnergy" -> r.unlimitedEnergy = v;
			case "cooldownsDisabled" -> r.cooldownsDisabled = v;
			case "invulnerable" -> r.invulnerable = v;
			case "unlimitedFlight" -> r.unlimitedFlight = v;
			case "maxStrength" -> r.maxStrength = v;
			case "creativeInstantBuild" -> r.creativeInstantBuild = v;
			case "aiPowers" -> r.aiPowers = v;
			case "cinematics" -> r.cinematics = v;
			default -> { return fail(c, "Unknown rule " + rule); }
		}
		ok(c, rule + " = " + v);
		changed(player(c));
		return 1;
	}

	// ------------------------------------------------------------ AI controller

	private static int control(CommandContext<CommandSourceStack> c, String mode) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		String m = mode.toUpperCase(Locale.ROOT);
		if (!List.of("MANUAL", "ASSISTANT", "SHARED", "AUTONOMOUS", "OBSERVER", "ASCENSION").contains(m)) return fail(c, "Unknown control mode");
		PlayerRecord r = rec(p);
		if (!r.controlMode.equals(m)) MarvelRuntime.universe().record("control", p.getName().getString(), "Control mode: " + m);
		r.controlMode = m;
		changed(p);
		return 1;
	}

	/** Natural-language request from the AI Controller. Only validated intents are executed. */
	private static int ask(CommandContext<CommandSourceStack> c, String text) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		PlayerRecord r = rec(p);
		Intent i = MarvelRuntime.intentParser().parse(text);
		switch (i.type()) {
			case GOD_EMPEROR -> becomeGodEmperor(p, r, "GOD_EMPEROR".equals(u().mode));
			case BECOME_HERO -> { return hero(c, i.argument()); }
			case UNLOCK_ALL_POWERS, RESEARCH_POWERS -> {
				if ("GOD_EMPEROR".equals(u().mode)) { int n = MarvelRuntime.unlockAll(r); ok(c, "Unlocked " + n + " powers."); }
				else {
					int n = 0;
					PowerDef next;
					while ((next = PowerRules.cheapestLocked(r, MarvelRuntime.presets().powers().values()).orElse(null)) != null
							&& PowerRules.unlock(r, next, 1) == PowerRules.UnlockResult.UNLOCKED) n++;
					ok(c, "Unlocked " + n + " affordable powers. " + (r.unlockedPowers.size() < MarvelRuntime.presets().powers().size() ? "Gather more Power Cores for the rest." : "Every power is unlocked!"));
				}
				changed(p);
			}
			case BUILD -> { return build(c, i.argument()); }
			case MANUAL_CONTROL -> { return control(c, "MANUAL"); }
			case AUTONOMOUS -> { return control(c, "AUTONOMOUS"); }
			case GATHER_CORES, FIND_EQUIPMENT, GATHER_RESOURCE -> { control(c, "ASCENSION"); ok(c, "Autonomous Ascension engaged: " + i.type().name().toLowerCase(Locale.ROOT).replace('_', ' ')); }
			case PROTECT, FOLLOW_ME, HELP_VILLAGE -> {
				for (AiPlayerEntity ai : MarvelRuntime.smp().live()) ai.mind().setOrder(i.type() == Intent.Type.HELP_VILLAGE ? "HELP_VILLAGE" : i.type() == Intent.Type.PROTECT ? "PROTECT" : "FOLLOW_ME", i.argument(), p.getUUID());
				ok(c, "Your AI friends acknowledged: " + text);
			}
			case STOP -> { for (AiPlayerEntity ai : MarvelRuntime.smp().live()) ai.mind().clearOrder(); return control(c, "MANUAL"); }
			default -> { return fail(c, "I didn't understand that as a command. Try: \"Become Iron Man\", \"Build Castle Doom\", \"Protect my family\"."); }
		}
		return 1;
	}

	// ------------------------------------------------------------ AI SMP

	private static int aiList(CommandContext<CommandSourceStack> c) {
		line(c, "AI inhabitants of " + u().name + ":", GOLD);
		for (AiCharacterState s : u().characters.values()) {
			var live = MarvelRuntime.smp().find(s.profile.username);
			String where = live.map(e -> "HP " + (int) e.getHealth() + " food " + e.food + " @ " + e.blockPosition().toShortString()).orElse(s.alive ? "(unloaded)" : "(respawning)");
			line(c, "  " + s.profile.displayLabel() + " [" + s.profile.username + "] " + (s.profile.heroId.isEmpty() ? "" : "as " + s.profile.heroId + " ") + "- " + s.currentObjective + " - " + where, 0xFFFFFF);
		}
		return 1;
	}

	private static int aiInfo(CommandContext<CommandSourceStack> c, String name) {
		AiPlayerEntity e = MarvelRuntime.smp().find(name).orElse(null);
		if (e == null || e.state() == null) return fail(c, "No loaded AI named " + name);
		AiCharacterState s = e.state();
		line(c, "== " + s.profile.displayLabel() + " ==", GOLD);
		line(c, "Objective: " + s.currentObjective + " | Order: " + (e.mind().order.isEmpty() ? "none" : e.mind().order + " " + e.mind().orderArg), 0xFFFFFF);
		line(c, "Health " + (int) e.getHealth() + "/" + (int) e.getMaxHealth() + " | Food " + e.food + " | XP " + e.xpPoints + " | Cores " + PowerService.fmt(s.powers.cores()) + " | Deaths " + s.deaths, 0xFFFFFF);
		Map<String, Integer> inv = new TreeMap<>();
		for (int i = 0; i < e.inventory.getContainerSize(); i++) {
			var st = e.inventory.getItem(i);
			if (!st.isEmpty()) inv.merge(BuiltInRegistries.ITEM.getKey(st.getItem()).getPath(), st.getCount(), Integer::sum);
		}
		line(c, "Hand: " + e.getMainHandItem().getHoverName().getString() + " | Inventory: " + inv, GREY);
		line(c, "Powers: " + s.powers.unlockedPowers + " | Stats: " + s.lifetimeStats, GREY);
		StringJoiner rel = new StringJoiner(", ");
		s.relationships.forEach((k, v) -> {
			String who = u().characters.containsKey(k) ? u().characters.get(k).profile.username : u().players.containsKey(k) ? u().players.get(k).name : k.substring(0, Math.min(8, k.length()));
			rel.add(who + "=" + v.type + "(" + (int) v.affinity + ")");
		});
		line(c, "Relationships: " + rel, GREY);
		List<String> m = s.memories;
		line(c, "Recent memories: " + String.join(" | ", m.subList(Math.max(0, m.size() - 5), m.size())), GREY);
		return 1;
	}

	private static int aiAdd(CommandContext<CommandSourceStack> c, String hero) {
		if (u().characters.size() >= MarvelRuntime.maxPopulation()) return fail(c, "Population limit " + MarvelRuntime.maxPopulation() + " reached (Performance Center)");
		if (!hero.isEmpty() && MarvelRuntime.presets().hero(hero).isEmpty()) return fail(c, "Unknown hero " + hero);
		AiCharacterState s = MarvelRuntime.smp().generate(c.getSource().getServer(), hero);
		ok(c, s.profile.username + " will arrive in a moment.");
		return 1;
	}

	private static int aiAddProfile(CommandContext<CommandSourceStack> c, String username) {
		var p = UniverseManager.libraryProfiles().stream().filter(x -> x.username.equalsIgnoreCase(username)).findFirst().orElse(null);
		if (p == null) return fail(c, "No Character Creator profile named " + username + " in " + UniverseManager.configDir().resolve("characters"));
		if (u().characters.containsKey(p.id)) return fail(c, p.username + " already lives in this universe");
		if (u().characters.size() >= MarvelRuntime.maxPopulation()) return fail(c, "Population limit reached");
		MarvelRuntime.smp().add(c.getSource().getServer(), p);
		ok(c, p.displayLabel() + " will arrive in a moment.");
		return 1;
	}

	private static int aiOrder(CommandContext<CommandSourceStack> c, String name, String text) throws CommandSyntaxException {
		AiPlayerEntity e = MarvelRuntime.smp().find(name).orElse(null);
		if (e == null) return fail(c, "No loaded AI named " + name);
		MarvelRuntime.smp().onUserChat(player(c), e.username() + " " + text);
		return 1;
	}

	private static int aiHero(CommandContext<CommandSourceStack> c, String name, String hero) {
		AiPlayerEntity e = MarvelRuntime.smp().find(name).orElse(null);
		if (e == null || e.state() == null) return fail(c, "No loaded AI named " + name);
		if (MarvelRuntime.presets().hero(hero).isEmpty()) return fail(c, "Unknown hero " + hero);
		e.state().profile.heroId = hero;
		e.state().powers.heroId = hero;
		e.setHero(hero);
		ok(c, e.username() + " is now " + hero);
		MarvelRuntime.universe().markDirty();
		return 1;
	}

	private static int observe(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		AiPlayerEntity e = MarvelRuntime.smp().find(name).orElse(null);
		if (e == null) return fail(c, "No loaded AI named " + name);
		ObserverState.remember(p);
		p.setGameMode(GameType.SPECTATOR);
		p.setCamera(e);
		Fx.title(p, Component.literal(e.username()).withColor(GOLD), Component.literal(e.state() == null ? "" : e.state().currentObjective).withColor(GREY), 5, 40, 10);
		ok(c, "Cinematic Observer: following " + e.username() + ". /marvel observe stop to return.");
		return 1;
	}

	private static int observeStop(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		p.setCamera(p);
		ObserverState.restore(p);
		ok(c, "Observer ended.");
		return 1;
	}

	/** Restores the user's position and game mode after observing. */
	private static final class ObserverState {
		private static final Map<UUID, Object[]> SAVED = new HashMap<>();
		static void remember(ServerPlayer p) { SAVED.putIfAbsent(p.getUUID(), new Object[]{p.gameMode.getGameModeForPlayer(), p.position()}); }
		static void restore(ServerPlayer p) {
			Object[] s = SAVED.remove(p.getUUID());
			if (s == null) return;
			var pos = (net.minecraft.world.phys.Vec3) s[1];
			p.teleportTo(pos.x, pos.y, pos.z);
			p.setGameMode((GameType) s[0]);
		}
	}

	private static int build(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
		ServerPlayer p = player(c);
		Blueprint b = BlueprintLibrary.get(id).orElse(null);
		if (b == null) return fail(c, "Unknown blueprint " + id);
		boolean instant = u().rules.creativeInstantBuild || p.isCreative() || "GOD_EMPEROR".equals(u().mode);
		if (!instant) {
			// Survival: the nearest AI friend builds it for real, gathering and spending its own materials.
			AiPlayerEntity builder = MarvelRuntime.smp().live().stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(p))).orElse(null);
			if (builder == null) return fail(c, "No AI friend available to build. Enable creativeInstantBuild for instant construction in your universe.");
			builder.mind().setOrder("BUILD", id, p.getUUID());
			ok(c, builder.username() + " will build " + b.name + " with real materials.");
			return 1;
		}
		ServerLevel l = p.level();
		BlockPos base = p.blockPosition().relative(p.getDirection(), 3);
		BlockPos origin = new BlockPos(base.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.getX(), base.getZ()), base.getZ());
		List<Blueprint.Placement> list = b.placements();
		int[] idx = {0};
		Scheduler.repeat(0, 2000, t -> {     // animated construction, ~200 blocks per tick
			for (int n = 0; n < 200 && idx[0] < list.size(); n++, idx[0]++) {
				Blueprint.Placement pl = list.get(idx[0]);
				BlockPos at = origin.offset(pl.dx(), pl.dy(), pl.dz());
				Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(b.palette.get(pl.role())));
				l.setBlockAndUpdate(at, block.defaultBlockState());
			}
			if (t % 5 == 0 && idx[0] < list.size()) { var at = origin.offset(list.get(idx[0]).dx(), list.get(idx[0]).dy(), list.get(idx[0]).dz()); Fx.burst(l, ParticleTypes.END_ROD, net.minecraft.world.phys.Vec3.atCenterOf(at), 6, 0.5, 0.05); }
			return idx[0] < list.size();
		});
		MarvelRuntime.universe().record("construction", p.getName().getString(), p.getName().getString() + " constructed " + b.name + " at " + origin.toShortString());
		ok(c, "Constructing " + b.name + " (" + b.blockCount() + " blocks).");
		return 1;
	}

	// ------------------------------------------------------------ history & collection

	private static int history(CommandContext<CommandSourceStack> c, int n) {
		List<HistoryEvent> h = u().history;
		line(c, "Universe History — " + u().name + " (" + h.size() + " events)", GOLD);
		for (HistoryEvent e : h.subList(Math.max(0, h.size() - n), h.size()))
			line(c, String.format(Locale.ROOT, "Day %d  [%s] %s", e.gameTime() / 24000 + 1, e.type(), e.text()), 0xFFFFFF);
		return 1;
	}

	private static int collect(CommandContext<CommandSourceStack> c, String name) {
		AiCharacterState s = u().characters.values().stream().filter(x -> x.profile.username.equalsIgnoreCase(name) || x.profile.name.equalsIgnoreCase(name)).findFirst().orElse(null);
		if (s == null) return fail(c, "Unknown character " + name);
		CollectionRecord r = new CollectionRecord();
		r.originUniverseId = u().universeId;
		r.originUniverseName = u().name;
		r.profile = UniverseStore.gson().fromJson(UniverseStore.gson().toJson(s.profile), CharacterProfile.class);   // deep copy
		r.powers.addAll(s.powers.unlockedPowers);
		r.memories.addAll(s.memories.subList(Math.max(0, s.memories.size() - 50), s.memories.size()));
		s.relationships.forEach((k, v) -> r.relationships.put(u().characters.containsKey(k) ? u().characters.get(k).profile.username : k, v.type + ":" + (int) v.affinity));
		r.historicalSignificance = s.lifetimeStats.toString();
		u().collection.add(r);
		try {
			var dir = UniverseManager.configDir().resolve("collection");
			java.nio.file.Files.createDirectories(dir);
			java.nio.file.Files.writeString(dir.resolve(r.recordId + ".json"), UniverseStore.gson().toJson(r));
		} catch (Exception e) { MarvelRuntime.LOG.warn("Collection export failed", e); }
		MarvelRuntime.universe().record("collection", c.getSource().getTextName(), s.profile.username + " was added to the Character Collection");
		ok(c, s.profile.displayLabel() + " saved to your Character Collection (the original stays in this universe).");
		return 1;
	}

	private static int collection(CommandContext<CommandSourceStack> c) {
		line(c, "Character Collection (" + u().collection.size() + " in this universe)", GOLD);
		for (CollectionRecord r : u().collection) line(c, "  " + r.profile.displayLabel() + " from " + r.originUniverseName + " — powers " + r.powers.size(), 0xFFFFFF);
		return 1;
	}

	private static int export(CommandContext<CommandSourceStack> c) {
		try {
			var path = MarvelRuntime.universe().export();
			ok(c, "Exported to " + path);
			return 1;
		} catch (Exception e) { return fail(c, "Export failed: " + e.getMessage()); }
	}
}
