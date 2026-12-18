package com.zmftechnologies.marvelai.engines.architecture;

import java.util.*;

/**
 * ZMF ArchitectureDNA V1 — a scalable construction plan. Blocks are stored by <em>role</em> so a
 * survival AI can substitute whatever suitable material it actually owns, while creative instant
 * construction uses the preferred palette.
 */
public final class Blueprint {
	public enum Role { FOUNDATION, WALL, FLOOR, GLASS, ROOF, ACCENT, LIGHT, DOOR_GAP, FARMLAND, WATER }
	public record Placement(int dx, int dy, int dz, Role role) {}

	public final String id;
	public final String name;
	public final int width, depth, height;
	public final Map<Role, String> palette;
	private final List<Placement> placements = new ArrayList<>();
	private final Set<Long> occupied = new HashSet<>();

	public Blueprint(String id, String name, int width, int depth, int height, Map<Role, String> palette) {
		this.id = id; this.name = name; this.width = width; this.depth = depth; this.height = height;
		this.palette = new EnumMap<>(palette);
	}

	private static long key(int x, int y, int z) { return ((long) (x + 512) << 40) | ((long) (y + 512) << 20) | (z + 512); }

	public Blueprint put(int x, int y, int z, Role r) {
		if (occupied.add(key(x, y, z))) placements.add(new Placement(x, y, z, r));
		return this;
	}

	public Blueprint box(int x0, int y0, int z0, int x1, int y1, int z1, Role r) {
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) put(x, y, z, r);
		return this;
	}

	/** Hollow walls of a rectangle, windows every {@code windowEvery} blocks on rows windowRow (0 = none). */
	public Blueprint walls(int x0, int y0, int z0, int x1, int y1, int z1, Role r, int windowEvery) {
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
			boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
			if (!edge) continue;
			boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
			boolean window = windowEvery > 0 && !corner && (y - y0) % 4 == 2 && ((x + z) % windowEvery == 0);
			put(x, y, z, window ? Role.GLASS : r);
		}
		return this;
	}

	public List<Placement> placements() {
		List<Placement> sorted = new ArrayList<>(placements);
		sorted.sort(Comparator.comparingInt(Placement::dy).thenComparingInt(Placement::dx).thenComparingInt(Placement::dz));
		return sorted;
	}

	/** Materials needed per role (door gaps excluded). */
	public Map<Role, Integer> materials() {
		Map<Role, Integer> m = new EnumMap<>(Role.class);
		for (Placement p : placements) if (p.role() != Role.DOOR_GAP) m.merge(p.role(), 1, Integer::sum);
		return m;
	}

	public int blockCount() { return materials().values().stream().mapToInt(Integer::intValue).sum(); }
}
