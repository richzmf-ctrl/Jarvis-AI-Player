package com.zmf.ai.livingplayer;

import java.util.HashMap;
import java.util.Map;

/** Everything the brain needs to know about the player this tick. Filled by the platform adapter. */
public final class PlayerSnapshot {
    public double x, y, z;
    public String dimension = "minecraft:overworld";
    public float health = 20, maxHealth = 20;
    public int food = 20;
    public float saturation = 5;
    public int air = 300;
    public boolean night;
    public boolean raining, thundering;
    public int lightLevel = 15;
    public int hostilesNear;
    public double nearestHostile = Double.MAX_VALUE;
    public String nearestHostileType = "";
    public int freeSlots = 36;
    public double armorPoints;
    public double weaponDamage = 1;
    public int foodItems;
    public double lowestDurabilityFraction = 1.0;
    public boolean inShelter;
    public boolean bedKnown;
    public boolean onFire, inLava, inWater;
    public Map<String, Integer> inventory = new HashMap<>();
    public long gameTime;

    public int count(String id) { return inventory.getOrDefault(id, 0); }
    public double healthFraction() { return maxHealth <= 0 ? 0 : health / maxHealth; }
}
