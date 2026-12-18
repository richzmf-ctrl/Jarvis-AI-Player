package com.zmftechnologies.marvelai.engines.brain;

/** Platform-independent view of an AI player's situation, built by the game runtime each think cycle. */
public record Snapshot(
		int food, float healthRatio, int edibleItems, boolean hostileNear, double hostileDistance,
		boolean allyInDanger, int logs, int planks, int sticks, int toolTier, boolean hasSword,
		int cobblestone, int rawIron, int ironIngots, int coal, int fuel, boolean hasFurnace,
		boolean hasShelter, boolean hasHeadquarters, boolean night, int friendsNearby,
		int ticksSinceSocial, double cores, double cheapestLockedPowerCost, boolean hasOrder,
		int animalsNear, int buildingBlocks) {

	/** 0 none, 1 wood, 2 stone, 3 iron, 4 diamond, 5 netherite. */
	public boolean needsTools() { return toolTier < 2 || (toolTier < 3 && ironIngots >= 3); }
}
