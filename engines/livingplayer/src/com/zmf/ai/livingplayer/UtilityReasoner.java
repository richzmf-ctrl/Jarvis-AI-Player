package com.zmf.ai.livingplayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Utility AI: scores every drive from the current player snapshot using response curves,
 * picks the highest, and keeps a short hysteresis bonus on the current drive so the
 * character doesn't flip-flop. Each decision carries a human-readable reason for the
 * live activity feed.
 */
public final class UtilityReasoner {
    public record Choice(Drive drive, double score, String reason) {}

    private Drive current = Drive.IDLE;
    private double hysteresis = 0.08;
    /** Personality: hero presets shift these (e.g. Hulk fights more, Black Widow flees less into the open). */
    public double aggression = 0.5;
    public double caution = 0.5;

    public List<Choice> scoreAll(PlayerSnapshot p, boolean hasMission) {
        List<Choice> c = new ArrayList<>();
        double hp = p.healthFraction();
        if (p.inLava || p.onFire || p.air < 60)
            c.add(new Choice(Drive.ESCAPE_HAZARD, 1.0, p.inLava ? "In lava - escaping immediately" : p.onFire ? "On fire - finding water or safe ground" : "Running out of air - surfacing"));
        if (p.hostilesNear > 0) {
            double threat = (0.5 + 0.5 * Math.min(1, p.hostilesNear / 4.0)) * (1 - Math.min(1, p.nearestHostile / 16.0));
            double proximity = 1 - Math.min(1, p.nearestHostile / 16.0);
            // Low health makes retreating more urgent, but only while a hostile is actually close.
            double flee = threat * (1 - hp) * (0.6 + caution) + (hp < 0.3 ? 0.5 * proximity : 0);
            double fight = threat * hp * (0.8 + aggression) * Math.min(1, 0.4 + p.weaponDamage / 8 + p.armorPoints / 20);
            c.add(new Choice(Drive.FLEE, clamp(flee), String.format("%d hostile(s), nearest %s at %.0fm, health %.0f%% - retreating", p.hostilesNear, p.nearestHostileType, p.nearestHostile, hp * 100)));
            c.add(new Choice(Drive.FIGHT, clamp(fight), String.format("Hostile %s at %.0fm - defending (weapon %.0f dmg, armor %.0f)", p.nearestHostileType, p.nearestHostile, p.weaponDamage, p.armorPoints)));
        }
        if (p.foodItems > 0) {
            double eat = p.food <= 6 ? 0.95 : p.food <= 14 ? 0.35 + (14 - p.food) * 0.06 : 0;
            // Hurt and not full: eat so natural regeneration (needs 18+ food) can heal us.
            if (hp < 0.6 && p.food < 20) eat = Math.max(eat, 0.4 + (0.6 - hp));
            c.add(new Choice(Drive.EAT, clamp(eat), "Hunger " + p.food + "/20 - eating"));
        } else {
            double find = p.food <= 8 ? 0.85 : p.food <= 14 ? 0.5 : 0.05;
            c.add(new Choice(Drive.FIND_FOOD, find, "No food in inventory, hunger " + p.food + "/20 - finding food"));
        }
        if (p.night && !p.inShelter && p.dimension.equals("minecraft:overworld")) {
            double vuln = 1 - Math.min(1, p.armorPoints / 12) * 0.6 - Math.min(1, p.weaponDamage / 7) * 0.3;
            c.add(new Choice(Drive.SHELTER, clamp(0.3 + 0.5 * vuln * (0.5 + caution)), "Night with weak gear - securing shelter"));
            if (p.bedKnown) c.add(new Choice(Drive.SLEEP, 0.55, "Night and a bed is known - sleeping to skip the night"));
        }
        if (p.lowestDurabilityFraction < 0.1)
            c.add(new Choice(Drive.REPAIR_GEAR, 0.6, "Equipment almost broken - replacing it"));
        if (p.freeSlots <= 2)
            c.add(new Choice(Drive.CLEAR_INVENTORY, 0.5, "Inventory nearly full - storing or discarding low-value items"));
        c.add(new Choice(Drive.MISSION, hasMission ? 0.45 : 0.0, "Working on the active mission"));
        c.add(new Choice(Drive.IDLE, 0.01, "Nothing to do"));
        return c;
    }

    public Choice decide(PlayerSnapshot p, boolean hasMission) {
        List<Choice> all = scoreAll(p, hasMission);
        Choice best = all.stream().max(Comparator.comparingDouble(ch -> ch.score() + (ch.drive() == current ? hysteresis : 0))).orElseThrow();
        current = best.drive();
        return best;
    }

    public Drive current() { return current; }
    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
}
