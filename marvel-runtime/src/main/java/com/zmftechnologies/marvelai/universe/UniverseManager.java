package com.zmftechnologies.marvelai.universe;

import com.google.gson.Gson;
import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.universe.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** ZMF UniverseDNA runtime: one persistent universe per world save, autosaved with backups. */
public final class UniverseManager {
	private static final Gson GSON = UniverseStore.gson();
	private final MinecraftServer server;
	private final UniverseStore store;
	private UniverseState state;
	private boolean dirty;
	private boolean freshlyCreated;
	private String loadMessage = "";

	public UniverseManager(MinecraftServer server) {
		this.server = server;
		this.store = new UniverseStore(server.getWorldPath(LevelResource.ROOT).resolve("zmf_marvel"), 5);
	}

	public static Path configDir() { return FabricLoader.getInstance().getGameDir().resolve("zmf-marvel"); }

	public void load() {
		try {
			var loaded = store.load();
			if (loaded.isPresent()) {
				state = loaded.get().state();
				loadMessage = loaded.get().message();
				if (loaded.get().recoveredFromBackup() || loaded.get().migrated()) MarvelRuntime.LOG.warn("[UniverseDNA] {}", loadMessage);
			} else {
				state = new UniverseState();
				state.name = server.getWorldData().getLevelName();
				state.seed = server.overworld().getSeed();
				applyPending();
				freshlyCreated = true;
				state.record(0, "universe", "UniverseDNA", "Universe \"" + state.name + "\" was born (" + state.template + ")");
				dirty = true;
				save();
			}
		} catch (IOException e) {
			// Never overwrite a damaged save: run this session on a temporary universe and warn loudly.
			MarvelRuntime.LOG.error("[UniverseDNA] Could not load universe; running without saving to protect the original", e);
			loadMessage = "ERROR: " + e.getMessage();
			state = new UniverseState();
			state.name = "Recovery Session (not saved)";
			readOnly = true;
		}
	}

	private boolean readOnly;

	/** Applies (and consumes) the launcher's pending universe config to a brand-new world. */
	private void applyPending() {
		Path pending = configDir().resolve("next-universe.json");
		if (!Files.exists(pending)) return;
		try {
			PendingUniverse p = GSON.fromJson(Files.readString(pending, StandardCharsets.UTF_8), PendingUniverse.class);
			state.name = p.name;
			state.template = p.template;
			state.mode = p.mode;
			state.populationTarget = Math.max(0, Math.min(p.population, MarvelRuntime.maxPopulation()));
			if (p.rules != null) state.rules = p.rules;
			for (CharacterProfile c : p.characters) {
				if (!c.validate().isEmpty()) continue;
				AiCharacterState s = new AiCharacterState();
				s.profile = c;
				state.characters.put(c.id, s);
			}
			pendingUserHero = p.userHero;
			pendingGodEmperor = p.godEmperorAtStart || "GOD_EMPEROR".equals(p.mode);
			Files.move(pending, configDir().resolve("applied-" + System.currentTimeMillis() + ".json"), StandardCopyOption.REPLACE_EXISTING);
			MarvelRuntime.LOG.info("[UniverseDNA] Applied launcher universe '{}' ({} characters)", p.name, p.characters.size());
		} catch (Exception e) {
			MarvelRuntime.LOG.error("[UniverseDNA] Ignoring unreadable next-universe.json", e);
		}
	}

	public String pendingUserHero = "";
	public boolean pendingGodEmperor;

	/** Character profiles created in the launcher's Character Creator. */
	public static List<CharacterProfile> libraryProfiles() {
		List<CharacterProfile> out = new ArrayList<>();
		Path dir = configDir().resolve("characters");
		if (!Files.isDirectory(dir)) return out;
		try (Stream<Path> s = Files.list(dir)) {
			s.filter(p -> p.toString().endsWith(".json")).forEach(p -> {
				try {
					CharacterProfile c = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), CharacterProfile.class);
					if (c != null && c.validate().isEmpty()) out.add(c);
				} catch (Exception ignored) { }
			});
		} catch (IOException ignored) { }
		return out;
	}

	public UniverseState state() { return state; }
	public boolean freshlyCreated() { return freshlyCreated; }
	public String loadMessage() { return loadMessage; }
	public void markDirty() { dirty = true; }

	public void record(String type, String actor, String text) {
		state.record(server.overworld().getGameTime(), type, actor, text);
		dirty = true;
	}

	public void save() {
		if (readOnly || state == null || !dirty) return;
		try {
			store.save(state);
			dirty = false;
		} catch (IOException e) {
			MarvelRuntime.LOG.error("[UniverseDNA] Save failed", e);
		}
	}

	public void forceSave() { dirty = true; save(); }

	/** Exports the universe (for the launcher's My Universes / History pages and manual backups). */
	public Path export() throws IOException {
		Path out = configDir().resolve("exports").resolve(state.universeId + ".json");
		Files.createDirectories(out.getParent());
		Files.writeString(out, GSON.toJson(state), StandardCharsets.UTF_8);
		return out;
	}
}
