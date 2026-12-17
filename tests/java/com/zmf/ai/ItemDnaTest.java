package com.zmf.ai;

import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemAnalyzer;
import com.zmf.ai.itemdna.ItemCategory;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ItemDnaTest {
    static ItemKnowledgeBase kb;

    @BeforeAll static void load() throws Exception {
        kb = VanillaData.kb();
        assumeTrue(kb != null, "Minecraft 26.4 client jar not available");
    }

    @Test @DisplayName("Acceptance 10 (core): vanilla registry analysed into categories, scores and abilities")
    void vanillaAnalysis() {
        assertTrue(kb.size() > 1000, "expected the full 26.4 item list, got " + kb.size());
        assertTrue(kb.recipeCount() > 1000);
        ItemRecord sword = kb.item("minecraft:netherite_sword");
        assertEquals(ItemCategory.WEAPON, sword.category);
        assertTrue(sword.combat > kb.item("minecraft:iron_sword").combat);
        ItemRecord chest = kb.item("minecraft:diamond_chestplate");
        assertEquals(ItemCategory.ARMOR, chest.category);
        assertEquals(EquipSlot.CHEST, chest.equipSlot);
        assertTrue(chest.hasVerifiedAbility("heavy_armor"));
        ItemRecord elytra = kb.item("minecraft:elytra");
        assertEquals(ItemCategory.MOBILITY, elytra.category);
        assertTrue(elytra.hasVerifiedAbility("glide"));
        ItemRecord trident = kb.item("minecraft:trident");
        assertTrue(trident.notes.stream().anyMatch(n -> n.contains("Channeling")));
        assertTrue(kb.item("minecraft:crossbow").acquisition.contains("crafting"));
        assertTrue(kb.item("minecraft:raw_iron").acquisition.contains("pickaxe tier>=2"));
    }

    @Test @DisplayName("Acceptance 11 (core): unfamiliar modded item recognised from registry data, abilities unverified")
    void moddedItemRecognised() {
        ItemRecord r = new ItemRecord("superheroes:mark_42_repulsor_gauntlet");
        r.displayName = "Mark 42 Repulsor Gauntlet";
        r.description.add("Fires an energy blast");
        r.attributes.put("attack_damage", 6.0);
        r.attributes.put("attack_speed", -2.0);
        ItemAnalyzer.analyze(r, kb);
        assertEquals(ItemCategory.WEAPON, r.category);
        assertTrue(r.hasAbility("energy_projection"));
        assertFalse(r.hasVerifiedAbility("energy_projection"), "keyword-inferred abilities must stay unverified");
        assertTrue(r.hasVerifiedAbility("melee_power"), "attribute-backed abilities are verified");
        assertTrue(r.notes.stream().anyMatch(n -> n.contains("UNVERIFIED")));

        ItemRecord armor = new ItemRecord("techmod:jetpack");
        armor.equipSlot = EquipSlot.CHEST;
        armor.attributes.put("armor", 3.0);
        ItemAnalyzer.analyze(armor, kb);
        assertEquals(ItemCategory.ARMOR, armor.category);
        assertTrue(armor.hasAbility("flight"));
        assertFalse(armor.hasVerifiedAbility("flight"));
    }

    @Test @DisplayName("Search and name resolution")
    void search() {
        assertEquals("minecraft:iron_pickaxe", kb.resolveItem("iron pickaxe"));
        assertEquals("minecraft:diamond", kb.resolveItem("diamonds"));
        assertFalse(kb.search("elytra", 5).isEmpty());
        assertFalse(kb.withAbility("lightning").isEmpty());
    }
}
