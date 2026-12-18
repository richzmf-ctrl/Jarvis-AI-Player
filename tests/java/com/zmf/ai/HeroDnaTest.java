package com.zmf.ai;

import com.zmf.ai.herodna.HeroBlend;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.herodna.HeroValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HeroDnaTest {
    @Test void bundledPresetsLoadAndResolveByAlias() {
        HeroRegistry r = new HeroRegistry();
        assertEquals(11, r.loadBundled(getClass().getClassLoader(), "avengers"), r.errors().toString());
        assertEquals("iron_man", r.find("Tony Stark").id);
        assertEquals("captain_america", r.find("cap").id);
        assertEquals("hulk", r.find("hulk using the items available in this modpack").id);
        assertEquals("black_widow", r.find("Natasha Romanoff").id);
    }

    @Test void rejectsImpossibleEnchantmentCombo() {
        HeroPreset p = new HeroPreset();
        p.id = "bad_thor"; p.name = "Bad";
        HeroPreset.Ability a = new HeroPreset.Ability(); a.id = "x"; a.tags = List.of("lightning"); p.abilities.add(a);
        HeroPreset.Equivalent e = new HeroPreset.Equivalent(); e.item = "minecraft:trident"; e.slot = "ranged";
        e.enchantments = List.of("minecraft:riptide", "minecraft:loyalty"); p.vanillaEquivalents.add(e);
        assertTrue(HeroValidator.validate(p).stream().anyMatch(s -> s.contains("mutually exclusive")));
    }

    @Test void userPresetRoundTripAndImport(@TempDir Path dir) throws Exception {
        HeroRegistry r = new HeroRegistry();
        HeroPreset p = new HeroPreset();
        p.id = "doctor_doom"; p.name = "Doctor Doom"; p.alignment = "villain";
        HeroPreset.Ability a = new HeroPreset.Ability(); a.id = "armor"; a.tags = List.of("heavy_armor", "magic", "technology"); p.abilities.add(a);
        r.saveUserPreset(p, dir.resolve("user"));
        HeroRegistry r2 = new HeroRegistry();
        assertEquals(1, r2.loadDirectory(dir.resolve("user"), "user"));
        assertEquals("villain", r2.get("doctor_doom").alignment);
        Path ext = dir.resolve("loki.json");
        Files.writeString(ext, "{\"schemaVersion\":1,\"id\":\"loki\",\"name\":\"Loki\",\"alignment\":\"villain\",\"abilities\":[{\"id\":\"illusion\",\"tags\":[\"stealth\",\"magic\"],\"weight\":1}]}");
        assertNotNull(r2.importPreset(ext, dir.resolve("user")));
        assertTrue(Files.exists(dir.resolve("user/loki.json")));
    }

    @Test void blendsMultipleInspirations() {
        HeroRegistry r = new HeroRegistry();
        r.loadBundled(getClass().getClassLoader(), "avengers");
        HeroPreset b = HeroBlend.blend(List.of(r.get("iron_man"), r.get("thor")), List.of(2.0, 1.0));
        assertTrue(HeroValidator.validate(b).isEmpty(), HeroValidator.validate(b).toString());
        assertTrue(b.abilities.size() >= 10);
        assertTrue(b.name.contains("Iron Man") && b.name.contains("Thor"));
    }
}
