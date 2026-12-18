package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.architecturedna.Blueprint;
import com.zmf.ai.architecturedna.BlueprintCompiler;
import com.zmf.ai.architecturedna.MaterialResolver;
import com.zmf.ai.architecturedna.Placement;
import com.zmf.ai.architecturedna.SiteSelector;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ArchitectureDNA executor: chooses a site, resolves materials, gathers shortages stage by
 * stage and places every block of the blueprint itself. Progress is stored in MemoryDNA so a
 * build can resume after the app is closed.
 */
public final class BuildTask extends Task {
    private final Blueprint bp;
    private final int scale;
    private final String structureId;
    private final boolean markBase;
    private WorldMemory.Structure record;
    private List<Placement> placements;
    private MaterialResolver.Result materials;
    private int index;
    private int stage = -1;
    private Task sub;
    private int skipped;
    private BlockPos origin;
    private boolean climbed;
    private final java.util.Map<Placement, Integer> deferrals = new java.util.HashMap<>();
    private int travelFailures;
    private int repairPasses;

    /** A block counts as placed if it is the blueprint block or a placed form of it
     *  (a torch placed against a wall becomes minecraft:wall_torch, whose item is minecraft:torch). */
    static boolean matches(BlockState cur, String block) {
        if (Agent.id(cur).equals(block)) return true;
        var item = cur.getBlock().asItem();
        return item != net.minecraft.world.item.Items.AIR
            && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString().equals(block);
    }

    /** True if this position holds a non-clear block of the structure being built. */
    private boolean isStructure(BlockPos p) {
        if (placements == null) return false;
        for (Placement q : placements)
            if (!q.isClear() && origin.offset(q.dx(), q.dy(), q.dz()).equals(p)) return true;
        return false;
    }

    /** Placements whose block is not in the world right now (air placements must be clear). */
    private int missingBlocks(Agent a) {
        int n = 0;
        for (Placement q : placements) {
            BlockState cur = a.level().getBlockState(origin.offset(q.dx(), q.dy(), q.dz()));
            if (q.isClear()) { if (!cur.isAir() && cur.getFluidState().isEmpty() && !cur.canBeReplaced()) n++; continue; }
            String block = materials.roleToBlock().get(q.role());
            if (block != null && !matches(cur, block)) n++;
        }
        return n;
    }

    public BuildTask(Blueprint bp, int scale, String structureId, boolean markBase) {
        this.bp = bp; this.scale = Math.max(bp.minScale, Math.min(bp.maxScale, scale)); this.structureId = structureId; this.markBase = markBase;
    }

    @Override public String describe() {
        if (placements == null) return "Build " + bp.name;
        String st = stage >= 0 && stage < bp.stages.size() ? bp.stages.get(stage).name : "";
        return "Build " + bp.name + " - " + st + " (" + index + "/" + placements.size() + ")" + (sub != null ? ": " + sub.describe() : "");
    }

    @Override
    protected Status run(Agent a) {
        if (placements == null && sub == null && !climbed && TravelTask.underground(a)) {
            // Choose the site from the surface, not from inside a cave or mine.
            climbed = true;
            a.rt.feed().log("build", "Underground - climbing to the surface before choosing a site");
            sub = TravelTask.toSurface(a);
        }
        if (placements == null && sub == null && !setup(a)) return Status.FAILURE;
        if (sub != null) {
            Status s = sub.tick(a);
            if (s == Status.RUNNING) return s;
            sub.stop(a);
            if (s == Status.FAILURE) {
                if (sub instanceof ObtainWrapper) { Task t = sub; sub = null; return fail("could not gather materials: " + t.failure()); }
                if (sub instanceof TravelTask t && placements != null) { sub = null; if (++travelFailures > 3) return fail("cannot get back to the build site: " + t.failure()); return Status.RUNNING; }
                if (sub instanceof PlaceBlockTask && sub.failure().startsWith("nothing to place against") && index < placements.size()) {
                    // Overhangs (roofs): retry once neighbouring blocks of this stage are in place.
                    Placement q = placements.get(index);
                    int n = deferrals.merge(q, 1, Integer::sum);
                    if (n <= 3) {
                        int end = index + 1;
                        while (end < placements.size() && placements.get(end).stage() == q.stage()) end++;
                        if (end > index + 1) {
                            placements.remove(index);
                            placements.add(end - 1, q);
                            sub = null;
                            return Status.RUNNING;   // same index now holds the next placement
                        }
                    }
                }
                skipped++;
                a.rt.feed().log("build", "Skipped placement: " + sub.failure());
                if (skipped > Math.max(12, placements.size() / 4)) { sub = null; return fail("too many placements failed (" + skipped + ")"); }
            }
            if (!(sub instanceof ObtainWrapper) && !(sub instanceof TravelTask)) {
                if (Boolean.getBoolean("zmf.autotest")) System.out.println("[ZMF-BUILD] " + index + " " + s + " " + sub.describe() + " in " + sub.ticks + " ticks" + (s == Status.FAILURE ? " (" + sub.failure() + ")" : ""));
                index++; record.placementsDone = index;
            }
            sub = null;
            return Status.RUNNING;
        }
        if (index >= placements.size()) {
            int missing = missingBlocks(a);
            if (missing > 0 && repairPasses < 2) {
                // Repair pass: go over the whole plan again (from other positions) for what is missing.
                repairPasses++;
                a.rt.feed().log("build", "Repair pass " + repairPasses + ": " + missing + " block(s) still missing");
                index = 0; stage = -1; skipped = 0; deferrals.clear();
                return Status.RUNNING;
            }
            if (missing > 0) {
                saveRecord(a);
                return fail(missing + " of " + placements.size() + " blocks could not be placed - " + bp.name + " is not complete");
            }
            record.stagesCompleted = bp.stages.size();
            saveRecord(a);
            a.rt.feed().log("build", bp.name + " complete at " + origin.toShortString() + " - every block verified in the world");
            return Status.SUCCESS;
        }
        Placement p = placements.get(index);
        if (p.stage() != stage) {
            if (stage >= 0) { record.stagesCompleted = stage + 1; saveRecord(a); a.rt.feed().log("build", "Finished stage: " + bp.stages.get(stage).name); }
            stage = p.stage();
            // Gather what this stage still needs.
            Map<String, Integer> need = new LinkedHashMap<>();
            for (int i = index; i < placements.size() && placements.get(i).stage() == stage; i++) {
                Placement q = placements.get(i);
                if (q.isClear()) continue;
                String block = materials.roleToBlock().get(q.role());
                if (block == null) continue;
                BlockPos at = origin.offset(q.dx(), q.dy(), q.dz());
                if (Agent.id(a.level().getBlockState(at)).equals(block)) continue;
                need.merge(block, 1, Integer::sum);
            }
            Map<String, Integer> inv = a.inventory();
            List<Task> obtains = new ArrayList<>();
            for (var e : need.entrySet()) {
                int have = inv.getOrDefault(e.getKey(), 0);
                if (have < e.getValue()) obtains.add(new ObtainTask(e.getKey(), e.getValue()));
            }
            if (!obtains.isEmpty()) {
                a.rt.feed().log("build", "Stage '" + bp.stages.get(stage).name + "' needs materials: " + need);
                sub = new ObtainWrapper(new Sequence("Gather building materials", obtains));
                return Status.RUNNING;
            }
        }
        BlockPos at = origin.offset(p.dx(), p.dy(), p.dz());
        // Back from gathering (e.g. deep in a mine): return to the site before placing anything.
        BlockPos me = a.player().blockPosition();
        if (me.getY() < origin.getY() - 3 || me.distSqr(at) > 24 * 24) {
            sub = TravelTask.to(at.above(), 4, "the build site");
            return Status.RUNNING;
        }
        BlockState cur = a.level().getBlockState(at);
        if (p.isClear()) {
            if (cur.isAir() || !cur.getFluidState().isEmpty()) { index++; return Status.RUNNING; }
            sub = new MineBlockTask(at, true).protect(this::isStructure);
            return Status.RUNNING;
        }
        String block = materials.roleToBlock().get(p.role());
        if (block == null || matches(cur, block)) { index++; return Status.RUNNING; }
        if (!cur.canBeReplaced()) { sub = new MineBlockTask(at, true).protect(this::isStructure); return Status.RUNNING; }
        sub = new PlaceBlockTask(at, block);
        return Status.RUNNING;
    }

    private boolean setup(Agent a) {
        placements = new ArrayList<>(BlueprintCompiler.compile(bp, scale));
        var kb = a.rt.kb();
        materials = MaterialResolver.resolve(bp, placements, a::count,
                id -> kb.item(id) != null && (!kb.recipesFor(id).isEmpty() || !kb.gatherRulesFor(id).isEmpty()), Map.of());
        WorldMemory mem = a.rt.memory();
        if (mem != null) for (WorldMemory.Structure s : mem.structures) {
            if (s.id.equals(structureId) && s.blueprint.equals(bp.id)) { record = s; origin = new BlockPos(s.x, s.y, s.z); }
        }
        if (record != null && record.scale != scale) { record = null; origin = null; }
        if (origin == null) {
            int w = bp.width * scale, d = bp.depth * scale;
            SiteSelector.Site site = new SiteSelector(a.view()).find(a.feet(), 24, w, d, bp.siteType, 4);
            if (site == null) { failure = "no suitable building site in the loaded area"; return false; }
            origin = Agent.bp(site.origin());
            a.rt.feed().log("build", "Site for " + bp.name + ": " + origin.toShortString() + " (" + site.reason() + ")");
            record = new WorldMemory.Structure();
            record.id = structureId; record.blueprint = bp.id; record.scale = scale;
            record.dimension = a.level().dimension().identifier().toString();
            record.x = origin.getX(); record.y = origin.getY(); record.z = origin.getZ();
            record.totalStages = bp.stages.size();
            record.materials.putAll(materials.roleToBlock());
            if (mem != null) mem.structures.add(record);
        } else {
            // Re-check from the start: finished blocks are passed over in one tick each, and
            // anything skipped or broken since gets another try.
            index = 0;
            a.rt.feed().log("build", "Resuming " + bp.name + " (" + record.placementsDone + " placements done before) - re-checking every block");
        }
        if (markBase && mem != null) mem.base = new WorldMemory.Location(record.dimension, record.x, record.y, record.z, System.currentTimeMillis());
        if (!materials.notes().isEmpty()) a.rt.feed().log("build", "Material choices: " + materials.notes().values());
        saveRecord(a);
        return true;
    }

    private void saveRecord(Agent a) { a.rt.saveMemory(); }

    @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }

    /** Marks a material-gathering sequence so failures abort the build with a clear reason. */
    static final class ObtainWrapper extends Task {
        final Sequence seq;
        ObtainWrapper(Sequence s) { seq = s; }
        @Override protected Status run(Agent a) { Status s = seq.tick(a); if (s == Status.FAILURE) failure = seq.failure(); return s; }
        @Override public String describe() { return seq.describe(); }
        @Override public void stop(Agent a) { seq.stop(a); super.stop(a); }
    }
}
