package com.zmf.ai;

import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.moddna.ModAdapterRegistry;
import com.zmf.ai.moddna.ModInfo;
import com.zmf.ai.moddna.ModSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModDnaTest {
    @Test @DisplayName("Common-tag adapter enriches items without concurrent modification (regression from in-game run)")
    void adapterDoesNotMutateWhileIterating() {
        ItemRecord shield = new ItemRecord("examplemod:vibranium_shield");
        shield.tags.add("c:tools/shield");
        shield.tags.add("minecraft:enchantable/durability");
        ItemRecord bow = new ItemRecord("examplemod:quantum_bow");
        bow.tags.add("c:tools/bow");
        ModInfo mod = new ModInfo("examplemod", "Example", "1.0", "");
        int n = new ModAdapterRegistry().apply(Map.of("examplemod", mod), List.of(shield, bow));
        assertEquals(2, n);
        assertTrue(shield.tags.contains("c:shields"));
        assertEquals(1.0, bow.attr("zmf:ranged"));
    }

    @Test @DisplayName("Mod set fingerprint changes when a mod is added or updated")
    void fingerprint() {
        var a = new ModInfo("a", "A", "1.0", "");
        var b = new ModInfo("b", "B", "2.0", "");
        String f1 = ModSet.fingerprint(List.of(a));
        String f2 = ModSet.fingerprint(List.of(a, b));
        String f3 = ModSet.fingerprint(List.of(b, a));
        var b2 = new ModInfo("b", "B", "2.1", "");
        assertNotEquals(f1, f2);
        assertEquals(f2, f3);
        assertNotEquals(f2, ModSet.fingerprint(List.of(a, b2)));
    }
}
