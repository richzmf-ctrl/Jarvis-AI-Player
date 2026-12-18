package com.zmftechnologies.marvelai.ai;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.engines.language.Intent;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import com.zmftechnologies.marvelai.engines.universe.CharacterProfile;
import com.zmftechnologies.marvelai.engines.universe.Relationship;
import com.zmftechnologies.marvelai.engines.universe.UniverseState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;

/** ZMF AI SMP V1 — population management, spawning, respawning, chat and orders. */
public final class SmpService {
	private static final String[] NAMES = {"Alex", "Sam", "Riley", "Jordan", "Casey", "Morgan", "Taylor", "Jamie", "Quinn", "Avery", "Parker", "Rowan"};
	private final Map<String, Long> respawnAt = new HashMap<>();
	private final Map<String, AiPlayerEntity> live = new HashMap<>();

	public void onWorldReady(MinecraftServer server) {
		UniverseState u = MarvelRuntime.universe().state();
		Presets.SmpTemplate tpl = MarvelRuntime.presets().template(u.template).orElse(null);
		// Fill the cast up to the population target with generated fictional characters.
		int i = 0;
		List<String> cast = tpl == null ? List.of() : tpl.cast();
		while (u.characters.size() < u.populationTarget) {
			String hero = i < cast.size() ? cast.get(i) : (tpl != null && tpl.heroes() ? randomHero(i) : "");
			AiCharacterState c = newCharacter(u, hero, i++);
			u.characters.put(c.profile.id, c);
		}
		if (tpl != null) initialiseCast(u, tpl);
		for (AiCharacterState c : u.characters.values()) if (c.entityUuid.isEmpty()) { c.alive = false; respawnAt.put(c.profile.id, 0L); }
		MarvelRuntime.universe().markDirty();
	}

	private static String randomHero(int i) {
		List<String> ids = new ArrayList<>(MarvelRuntime.presets().heroes().keySet());
		ids.remove("god_emperor_doom");
		return ids.get(i % ids.size());
	}

	private AiCharacterState newCharacter(UniverseState u, String hero, int i) {
		AiCharacterState s = new AiCharacterState();
		CharacterProfile p = s.profile;
		Random r = new Random(u.seed + i * 7919L);
		HeroPreset h = MarvelRuntime.presets().hero(hero).orElse(null);
		String base = h != null ? h.name().replace(" ", "") : NAMES[(i + Math.abs((int) u.seed)) % NAMES.length];
		p.name = h != null ? h.name() : base;
		p.username = (base.length() > 12 ? base.substring(0, 12) : base) + "_" + (10 + r.nextInt(89));
		p.heroId = hero;
		p.slimModel = r.nextBoolean();
		for (String t : CharacterProfile.TRAITS) p.traits.put(t, 0.25 + r.nextDouble() * 0.5);
		if (h != null && h.personality() != null) p.traits.putAll(h.personality());
		p.skills.replaceAll((k, v) -> 0.4 + r.nextDouble() * 0.5);
		return s;
	}

	private void initialiseCast(UniverseState u, Presets.SmpTemplate tpl) {
		List<AiCharacterState> all = new ArrayList<>(u.characters.values());
		for (AiCharacterState c : all) {
			if (tpl.powers() && !c.profile.heroId.isEmpty() && c.powers.unlockedPowers.isEmpty()) {
				MarvelRuntime.presets().hero(c.profile.heroId).ifPresent(h -> {
					for (String id : h.signaturePowers()) c.powers.unlockedPowers.add(id);
				});
				for (String id : c.profile.startingPowers) if (MarvelRuntime.presets().powers().containsKey(id)) c.powers.unlockedPowers.add(id);
			}
			c.powers.heroId = c.profile.heroId;
			// Starting relationships: templates define the social fabric.
			for (AiCharacterState o : all) {
				if (o == c || c.relationships.containsKey(o.profile.id)) continue;
				Relationship.Type t = switch (tpl.id()) {
					case "avengers", "god_emperor_doom" -> Relationship.Type.TEAMMATE;
					case "friends_family" -> Relationship.Type.FRIEND;
					case "villains", "lifesteal" -> Relationship.Type.RIVAL;
					default -> Relationship.Type.NEUTRAL;
				};
				c.relationships.put(o.profile.id, new Relationship(t, t == Relationship.Type.RIVAL ? -30 : t == Relationship.Type.NEUTRAL ? 0 : 35));
			}
		}
	}

	/** Adds a character (from the launcher library or generated) to the running universe and spawns it. */
	public AiCharacterState add(MinecraftServer server, CharacterProfile profile) {
		UniverseState u = MarvelRuntime.universe().state();
		AiCharacterState s = new AiCharacterState();
		s.profile = profile;
		s.powers.heroId = profile.heroId;
		u.characters.put(profile.id, s);
		s.alive = false;
		respawnAt.put(profile.id, 0L);
		MarvelRuntime.universe().record("population", profile.username, profile.displayLabel() + " joined the universe");
		return s;
	}

	public AiCharacterState generate(MinecraftServer server, String hero) {
		UniverseState u = MarvelRuntime.universe().state();
		return add(server, newCharacter(u, hero, u.characters.size() + (int) (System.nanoTime() % 1000)).profile);
	}

	public void tick(MinecraftServer server) {
		ServerLevel level = server.overworld();
		long now = level.getGameTime();
		if (now % 20 != 0) return;
		UniverseState u = MarvelRuntime.universe().state();
		live.values().removeIf(e -> e.isRemoved());
		for (AiCharacterState c : u.characters.values()) {
			if (c.alive) continue;
			long at = respawnAt.computeIfAbsent(c.profile.id, k -> now + 200);
			if (now < at || server.getPlayerList().getPlayers().isEmpty()) continue;
			spawn(level, c);
		}
		// Passive powers for AI characters (attributes, regeneration, effects).
		for (AiPlayerEntity e : live.values()) {
			AiCharacterState s = e.state();
			if (s != null) MarvelRuntime.powerService().tickPassives(e, s.powers, now);
		}
	}

	private void spawn(ServerLevel level, AiCharacterState c) {
		BlockPos base;
		if (c.home != null) base = new BlockPos(c.home[0], c.home[1], c.home[2]);
		else {
			ServerPlayer anchor = level.getServer().getPlayerList().getPlayers().get(0);
			BlockPos sp = anchor.blockPosition();
			Random r = new Random();
			int x = sp.getX() + r.nextInt(17) - 8, z = sp.getZ() + r.nextInt(17) - 8;
			base = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
		}
		AiPlayerEntity e = MarvelRuntime.AI_PLAYER.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (e == null) return;
		e.snapTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5, level.getRandom().nextFloat() * 360, 0);
		e.bind(c);
		level.addFreshEntity(e);
		c.alive = true;
		live.put(c.profile.id, e);
		respawnAt.remove(c.profile.id);
		boolean first = c.lifetimeStats.getOrDefault("spawns", 0) == 0;
		c.stat("spawns", 1);
		if (first) {
			MarvelRuntime.universe().record("arrival", c.profile.username, c.profile.displayLabel() + " entered the universe");
			chat(e, first(c));
		}
		MarvelRuntime.universe().markDirty();
	}

	private static String first(AiCharacterState c) {
		return c.profile.trait("friendliness") > 0.6 ? "Hey everyone! Let's do this!" : "Alright. Time to get to work.";
	}

	public void track(AiPlayerEntity e) { if (!e.characterId().isEmpty()) live.put(e.characterId(), e); }

	public void onDeath(AiPlayerEntity e, AiCharacterState s, String cause) {
		live.remove(s.profile.id);
		respawnAt.put(s.profile.id, e.level().getGameTime() + 200);
		chat(e, new com.zmftechnologies.marvelai.engines.dialogue.DialogueEngine(e.getRandom().nextLong()).reactDeath(s, cause));
	}

	public Collection<AiPlayerEntity> live() { return live.values(); }

	public Optional<AiPlayerEntity> find(String nameOrUsername) {
		String q = nameOrUsername.toLowerCase(Locale.ROOT);
		return live.values().stream().filter(e -> e.state() != null && (e.username().toLowerCase(Locale.ROOT).equals(q)
				|| e.state().profile.name.toLowerCase(Locale.ROOT).equals(q))).findFirst();
	}

	/** PerformanceDNA: AI farther than the simulation radius from every player only maintains vitals. */
	public boolean withinSimulation(AiPlayerEntity e) {
		int r = MarvelRuntime.universe().state().rules.aiSimulationRadius;
		for (ServerPlayer p : e.level().getServer().getPlayerList().getPlayers()) if (p.distanceToSqr(e) < (double) r * r) return true;
		return false;
	}

	public void chat(AiPlayerEntity e, String text) {
		if (text == null || text.isBlank()) return;
		Component line = Component.literal("<" + e.username() + "> ").withColor(0x9AE6B4).append(Component.literal(text).withColor(0xFFFFFF));
		e.level().getServer().getPlayerList().broadcastSystemMessage(line, false);
	}

	/** The user spoke in chat: AI characters mentioned by name reply and may accept a validated order. */
	public void onUserChat(ServerPlayer from, String message) {
		String lower = message.toLowerCase(Locale.ROOT);
		for (AiPlayerEntity e : new ArrayList<>(live.values())) {
			AiCharacterState s = e.state();
			if (s == null) continue;
			boolean everyone = lower.startsWith("everyone") || lower.startsWith("all ") || lower.startsWith("team");
			if (!everyone && !lower.contains(s.profile.name.toLowerCase(Locale.ROOT)) && !lower.contains(e.username().toLowerCase(Locale.ROOT))) continue;
			Intent intent = MarvelRuntime.intentParser().parse(message);
			Relationship rel = s.relationshipWith(from.getUUID().toString());
			rel.interact(1, "chatted");
			switch (intent.type()) {
				case FOLLOW_ME -> { e.mind().setOrder("FOLLOW_ME", "", from.getUUID()); reply(e, "On my way!"); }
				case PROTECT -> { e.mind().setOrder("PROTECT", intent.argument(), from.getUUID()); reply(e, "I've got your back."); }
				case BUILD -> { e.mind().setOrder("BUILD", intent.argument(), from.getUUID()); reply(e, "Building " + intent.argument().replace('_', ' ') + "!"); }
				case HELP_VILLAGE -> { e.mind().setOrder("HELP_VILLAGE", "", from.getUUID()); reply(e, "Let's build a village together."); }
				case GATHER_RESOURCE -> { e.mind().setOrder("GATHER", intent.argument(), from.getUUID()); reply(e, "Going to get " + intent.argument() + "."); }
				case GATHER_CORES -> { e.mind().setOrder("GATHER_CORES", "", from.getUUID()); reply(e, "I'll gather resources for your Power Cores."); }
				case STOP, MANUAL_CONTROL -> { e.mind().clearOrder(); reply(e, "Okay, I'll do my own thing."); }
				default -> MarvelRuntime.localModel().ifPresentOrElse(
						m -> m.reply(e, s, from.getName().getString(), message),
						() -> reply(e, new com.zmftechnologies.marvelai.engines.dialogue.DialogueEngine(e.getRandom().nextLong()).greet(s, from.getName().getString(), rel)));
			}
			s.remember(from.getName().getString() + " said: " + message);
		}
	}

	public void reply(AiPlayerEntity e, String text) {
		e.level().getServer().execute(() -> chat(e, text));
	}

	public static boolean isAlly(LivingEntity a, net.minecraft.world.entity.Entity b) {
		if (a instanceof AiPlayerEntity x && b instanceof AiPlayerEntity y) {
			AiCharacterState sx = x.state();
			if (sx == null) return true;
			Relationship r = sx.relationships.get(y.characterId());
			return r == null || r.affinity > -25;
		}
		if (a instanceof AiPlayerEntity x && b instanceof ServerPlayer p) {
			AiCharacterState sx = x.state();
			Relationship r = sx == null ? null : sx.relationships.get(p.getUUID().toString());
			return r == null || r.affinity > -60;
		}
		if (a instanceof ServerPlayer && b instanceof AiPlayerEntity y) {
			AiCharacterState sy = y.state();
			Relationship r = sy == null ? null : sy.relationships.get(a.getUUID().toString());
			return r == null || r.affinity > -60;
		}
		return false;
	}
}
