package com.zmftechnologies.marvelai.engines.architecture;

import com.zmftechnologies.marvelai.engines.architecture.Blueprint.Role;

import java.util.*;
import java.util.function.Supplier;

/** The initial headquarters blueprints plus the survival shelter. Original designs, procedurally generated. */
public final class BlueprintLibrary {
	private static final Map<String, Supplier<Blueprint>> ALL = new LinkedHashMap<>();
	static {
		ALL.put("shelter", BlueprintLibrary::shelter);
		ALL.put("stark_tower", BlueprintLibrary::starkTower);
		ALL.put("avengers_hq", BlueprintLibrary::avengersHq);
		ALL.put("asgardian_palace", BlueprintLibrary::asgardianPalace);
		ALL.put("gamma_lab", BlueprintLibrary::gammaLab);
		ALL.put("black_widow_facility", BlueprintLibrary::widowFacility);
		ALL.put("hawkeye_farmhouse", BlueprintLibrary::farmhouse);
		ALL.put("castle_doom", BlueprintLibrary::castleDoom);
	}

	private BlueprintLibrary() {}
	public static Set<String> ids() { return ALL.keySet(); }
	public static Optional<Blueprint> get(String id) { return Optional.ofNullable(ALL.get(id)).map(Supplier::get); }

	private static Map<Role, String> palette(String foundation, String wall, String floor, String glass, String roof, String accent, String light) {
		Map<Role, String> m = new EnumMap<>(Role.class);
		m.put(Role.FOUNDATION, foundation); m.put(Role.WALL, wall); m.put(Role.FLOOR, floor); m.put(Role.GLASS, glass);
		m.put(Role.ROOF, roof); m.put(Role.ACCENT, accent); m.put(Role.LIGHT, light); m.put(Role.FARMLAND, "minecraft:farmland");
		m.put(Role.WATER, "minecraft:water"); m.put(Role.DOOR_GAP, "minecraft:air");
		return m;
	}

	private static void door(Blueprint b, int x, int z, int y0) { b.put(x, y0, z, Role.DOOR_GAP); b.put(x, y0 + 1, z, Role.DOOR_GAP); }

	static Blueprint shelter() {
		Blueprint b = new Blueprint("shelter", "Survival Shelter", 5, 5, 4,
				palette("minecraft:cobblestone", "minecraft:oak_planks", "minecraft:oak_planks", "minecraft:glass", "minecraft:oak_planks", "minecraft:oak_log", "minecraft:torch"));
		door(b, 2, 0, 1);
		b.box(0, 0, 0, 4, 0, 4, Role.FLOOR).walls(0, 1, 0, 4, 3, 4, Role.WALL, 0).box(0, 4, 0, 4, 4, 4, Role.ROOF);
		b.put(2, 2, 3, Role.LIGHT);
		return b;
	}

	static Blueprint starkTower() {
		Blueprint b = new Blueprint("stark_tower", "Stark Tower", 11, 11, 32,
				palette("minecraft:smooth_stone", "minecraft:iron_block", "minecraft:smooth_quartz", "minecraft:light_blue_stained_glass", "minecraft:smooth_quartz", "minecraft:red_concrete", "minecraft:sea_lantern"));
		door(b, 5, 0, 1);
		b.box(0, 0, 0, 10, 0, 10, Role.FOUNDATION);
		for (int y = 1; y <= 30; y++) {
			int inset = y > 22 ? 2 : 0;
			for (int x = inset; x <= 10 - inset; x++) for (int z = inset; z <= 10 - inset; z++) {
				boolean edge = x == inset || x == 10 - inset || z == inset || z == 10 - inset;
				boolean corner = (x == inset || x == 10 - inset) && (z == inset || z == 10 - inset);
				if (edge) b.put(x, y, z, corner ? Role.WALL : (y % 5 == 0 ? Role.ACCENT : Role.GLASS));
				else if (y % 5 == 0) b.put(x, y, z, Role.FLOOR);
			}
		}
		b.box(2, 31, 2, 8, 31, 8, Role.ROOF);
		b.box(4, 32, 4, 6, 32, 6, Role.ACCENT); b.put(5, 33, 5, Role.LIGHT);
		for (int y = 6; y <= 30; y += 5) b.put(5, y - 1, 5, Role.LIGHT);
		return b;
	}

	static Blueprint avengersHq() {
		Blueprint b = new Blueprint("avengers_hq", "Avengers Headquarters", 25, 15, 12,
				palette("minecraft:smooth_stone", "minecraft:white_concrete", "minecraft:polished_andesite", "minecraft:glass", "minecraft:light_gray_concrete", "minecraft:blue_concrete", "minecraft:sea_lantern"));
		door(b, 12, 0, 1);
		b.box(0, 0, 0, 24, 0, 14, Role.FOUNDATION).walls(0, 1, 0, 24, 9, 14, Role.WALL, 3);
		b.box(1, 5, 1, 23, 5, 13, Role.FLOOR).box(0, 10, 0, 24, 10, 14, Role.ROOF);
		b.box(10, 11, 5, 14, 11, 9, Role.ACCENT);                 // helipad
		for (int x = 3; x < 24; x += 5) { b.put(x, 4, 7, Role.LIGHT); b.put(x, 9, 7, Role.LIGHT); }
		return b;
	}

	static Blueprint asgardianPalace() {
		Blueprint b = new Blueprint("asgardian_palace", "Asgardian Palace", 21, 21, 26,
				palette("minecraft:polished_deepslate", "minecraft:smooth_sandstone", "minecraft:gold_block", "minecraft:yellow_stained_glass", "minecraft:gold_block", "minecraft:gold_block", "minecraft:glowstone"));
		door(b, 10, 0, 1);
		int y = 0;
		for (int tier = 0; tier < 4; tier++) {
			int i = tier * 3, h = 5;
			b.box(i, y, i, 20 - i, y, 20 - i, tier == 0 ? Role.FOUNDATION : Role.FLOOR);
			b.walls(i, y + 1, i, 20 - i, y + h, 20 - i, Role.WALL, 3);
			b.put(10, y + 3, 10, Role.LIGHT);
			y += h + 1;
		}
		for (int s = 0; s < 4; s++) b.box(10, y + s, 10, 10, y + s, 10, Role.ACCENT);  // spire
		return b;
	}

	static Blueprint gammaLab() {
		Blueprint b = new Blueprint("gamma_lab", "Gamma Research Laboratory", 15, 15, 10,
				palette("minecraft:polished_andesite", "minecraft:light_gray_concrete", "minecraft:smooth_stone", "minecraft:lime_stained_glass", "minecraft:lime_stained_glass", "minecraft:green_concrete", "minecraft:sea_lantern"));
		door(b, 7, 0, 1);
		b.box(0, 0, 0, 14, 0, 14, Role.FOUNDATION).walls(0, 1, 0, 14, 4, 14, Role.WALL, 2);
		for (int y = 5; y <= 9; y++) {           // stepped glass dome
			int i = y - 4;
			b.walls(i, y, i, 14 - i, y, 14 - i, Role.GLASS, 0);
		}
		b.box(6, 9, 6, 8, 9, 8, Role.ROOF);
		b.box(6, 1, 6, 8, 1, 8, Role.ACCENT); b.put(7, 2, 7, Role.LIGHT);
		return b;
	}

	static Blueprint widowFacility() {
		Blueprint b = new Blueprint("black_widow_facility", "Black Widow Intelligence Facility", 17, 13, 8,
				palette("minecraft:deepslate_tiles", "minecraft:black_concrete", "minecraft:polished_blackstone", "minecraft:tinted_glass", "minecraft:black_concrete", "minecraft:red_concrete", "minecraft:redstone_lamp"));
		door(b, 8, 0, 1);
		b.box(0, 0, 0, 16, 0, 12, Role.FOUNDATION).walls(0, 1, 0, 16, 6, 12, Role.WALL, 4).box(0, 7, 0, 16, 7, 12, Role.ROOF);
		b.box(7, 7, 5, 9, 7, 7, Role.ACCENT);
		b.put(4, 6, 6, Role.LIGHT); b.put(12, 6, 6, Role.LIGHT);
		return b;
	}

	static Blueprint farmhouse() {
		Blueprint b = new Blueprint("hawkeye_farmhouse", "Hawkeye Farmhouse", 21, 11, 9,
				palette("minecraft:cobblestone", "minecraft:spruce_planks", "minecraft:oak_planks", "minecraft:glass_pane", "minecraft:dark_oak_planks", "minecraft:stripped_spruce_log", "minecraft:lantern"));
		door(b, 4, 0, 1);
		b.box(0, 0, 0, 9, 0, 10, Role.FOUNDATION).walls(0, 1, 0, 9, 4, 10, Role.WALL, 3);
		for (int i = 0; i <= 4; i++) b.box(i, 5 + i, 0, 9 - i, 5 + i, 10, Role.ROOF);
		b.put(4, 4, 5, Role.LIGHT);
		b.box(12, 0, 1, 20, 0, 9, Role.FARMLAND);
		b.box(16, 0, 1, 16, 0, 9, Role.WATER);
		return b;
	}

	static Blueprint castleDoom() {
		Blueprint b = new Blueprint("castle_doom", "Castle Doom", 29, 29, 24,
				palette("minecraft:deepslate_bricks", "minecraft:stone_bricks", "minecraft:polished_deepslate", "minecraft:green_stained_glass", "minecraft:deepslate_tiles", "minecraft:emerald_block", "minecraft:sea_lantern"));
		door(b, 14, 0, 1); door(b, 14, 1, 1);
		b.box(0, 0, 0, 28, 0, 28, Role.FOUNDATION).walls(0, 1, 0, 28, 10, 28, Role.WALL, 4);
		for (int x = 0; x <= 28; x += 2) { b.put(x, 11, 0, Role.WALL); b.put(x, 11, 28, Role.WALL); }
		for (int z = 0; z <= 28; z += 2) { b.put(0, 11, z, Role.WALL); b.put(28, 11, z, Role.WALL); }
		int[][] towers = {{0, 0}, {22, 0}, {0, 22}, {22, 22}};
		for (int[] t : towers) {
			b.walls(t[0], 1, t[1], t[0] + 6, 18, t[1] + 6, Role.WALL, 3);
			b.box(t[0], 19, t[1], t[0] + 6, 19, t[1] + 6, Role.ROOF);
			b.box(t[0] + 2, 20, t[1] + 2, t[0] + 4, 21, t[1] + 4, Role.ACCENT);
			b.put(t[0] + 3, 18, t[1] + 3, Role.LIGHT);
		}
		b.walls(9, 1, 9, 19, 16, 19, Role.WALL, 2).box(9, 17, 9, 19, 17, 19, Role.ROOF);    // keep
		b.box(10, 8, 10, 18, 8, 18, Role.FLOOR);
		b.box(13, 18, 13, 15, 22, 15, Role.ACCENT); b.put(14, 23, 14, Role.LIGHT);
		return b;
	}
}
