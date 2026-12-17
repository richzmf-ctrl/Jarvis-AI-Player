package com.zmf.ai;

import com.zmf.ai.actiondna.BlockInfo;
import com.zmf.ai.actiondna.GridWorld;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.architecturedna.Blueprint;
import com.zmf.ai.architecturedna.BlueprintCompiler;
import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.architecturedna.MaterialResolver;
import com.zmf.ai.architecturedna.Placement;
import com.zmf.ai.architecturedna.SiteSelector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ArchitectureTest {
    static BlueprintRegistry bps() { BlueprintRegistry r = new BlueprintRegistry(); r.loadBundled(ArchitectureTest.class.getClassLoader()); return r; }

    @Test void allHeadquartersCompileAtAllScales() {
        BlueprintRegistry r = bps();
        assertTrue(r.errors().isEmpty(), r.errors().toString());
        assertEquals(8, r.all().size());
        for (Blueprint b : r.all()) {
            List<Placement> small = BlueprintCompiler.compile(b, b.minScale);
            List<Placement> big = BlueprintCompiler.compile(b, b.maxScale);
            assertFalse(small.isEmpty(), b.id);
            assertTrue(big.size() >= small.size(), b.id);
            // bottom-up ordering within each stage
            for (int i = 1; i < small.size(); i++)
                if (small.get(i).stage() == small.get(i - 1).stage()) assertTrue(small.get(i).dy() >= small.get(i - 1).dy());
        }
    }

    @Test void materialsAdaptToWhatIsAvailable() {
        Blueprint stark = bps().get("stark_tower");
        List<Placement> ps = BlueprintCompiler.compile(stark, 1);
        // world without iron blocks/quartz/concrete -> fallback stone bricks
        MaterialResolver.Result res = MaterialResolver.resolve(stark, ps, id -> 0, id -> id.equals("minecraft:stone_bricks") || id.equals("minecraft:cobblestone") || id.equals("minecraft:glass") || id.equals("minecraft:torch") || id.equals("minecraft:chest") || id.equals("minecraft:crafting_table") || id.equals("minecraft:ladder"), Map.of());
        assertEquals("minecraft:stone_bricks", res.roleToBlock().get("frame"));
        assertTrue(res.shortages().get("minecraft:stone_bricks") > 50);
        // preferred material in inventory wins
        MaterialResolver.Result rich = MaterialResolver.resolve(stark, ps, id -> id.equals("minecraft:iron_block") ? 10_000 : 0, id -> true, Map.of());
        assertEquals("minecraft:iron_block", rich.roleToBlock().get("frame"));
        assertFalse(rich.shortages().containsKey("minecraft:iron_block"));
    }

    @Test void siteSelectorPrefersFlatDryLand() {
        GridWorld w = new GridWorld(63);
        // a hill to the west, a lake to the north
        for (int x = -40; x < -5; x++) for (int z = -10; z < 10; z++) w.fill(x, 64, z, x, 64 + ((x + z) & 7), z, BlockInfo.solid("minecraft:dirt", 0.5f));
        for (int x = -10; x < 10; x++) for (int z = -40; z < -5; z++) w.set(x, 63, z, BlockInfo.waterBlock());
        SiteSelector.Site s = new SiteSelector(w).find(new Pos(0, 64, 0), 32, 9, 9, "surface", 4);
        assertNotNull(s);
        assertTrue(s.origin().x() > -12, "should avoid the hill: " + s);
        assertTrue(s.origin().z() > -12, "should avoid the lake: " + s);
        assertEquals(0, s.cutBlocks() + s.fillBlocks(), s.reason());
    }
}
