package com.zmf.ai.herodna;

import com.zmf.ai.architecturedna.BlueprintCompiler;
import com.zmf.ai.architecturedna.BlueprintRegistry;

import java.nio.file.Path;

/**
 * CI entry point: validates every hero preset and blueprint and checks that each preset's
 * headquarters blueprint exists. Exits non-zero on any problem.
 */
public final class ContentValidator {
    public static void main(String[] args) {
        Path presets = Path.of(args.length > 0 ? args[0] : "presets/avengers");
        Path blueprints = Path.of(args.length > 1 ? args[1] : "blueprints");
        HeroRegistry heroes = new HeroRegistry();
        int h = heroes.loadDirectory(presets, "bundled");
        BlueprintRegistry bps = new BlueprintRegistry();
        int b = bps.loadDirectory(blueprints);
        int problems = heroes.errors().size() + bps.errors().size();
        heroes.errors().forEach(e -> System.out.println("PRESET ERROR  " + e));
        bps.errors().forEach(e -> System.out.println("BLUEPRINT ERROR  " + e));
        for (HeroPreset p : heroes.all()) {
            String bp = p.headquarters.blueprint;
            if (bp != null && !bp.isEmpty() && bps.get(bp) == null) { System.out.println("PRESET ERROR  " + p.id + ": headquarters blueprint '" + bp + "' not found"); problems++; }
            System.out.printf("preset   %-16s %-18s abilities=%d equivalents=%d modded=%d hq=%s%n", p.id, p.name, p.abilities.size(), p.vanillaEquivalents.size(), p.moddedPriorities.size(), bp);
        }
        for (var bpx : bps.all()) {
            System.out.printf("blueprint %-26s stages=%d blocks@min=%d blocks@max=%d%n", bpx.id, bpx.stages.size(),
                    BlueprintCompiler.compile(bpx, bpx.minScale).stream().filter(p -> !p.isClear()).count(),
                    BlueprintCompiler.compile(bpx, bpx.maxScale).stream().filter(p -> !p.isClear()).count());
        }
        System.out.println(h + " presets, " + b + " blueprints, " + problems + " problem(s)");
        if (problems > 0 || h == 0 || b == 0) System.exit(1);
    }
}
