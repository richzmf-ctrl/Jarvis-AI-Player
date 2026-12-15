import json
import os
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'content/farms/farms.json')
def box(x0,x1,y0,y1,z0,z1,block):
    return [[x,y,z,block] for x in range(x0,x1+1) for y in range(y0,y1+1) for z in range(z0,z1+1)]
# Cobblestone generator (verified on a real 26.4 server: cobble forms at (1,0,0) and regenerates).
cg=[]
cg+= [b for b in box(-1,6,-1,-1,-1,1,'minecraft:cobblestone') if not (b[0]==2 and b[2]==0)]
cg+= [[2,-2,-1,'minecraft:cobblestone'],[2,-2,0,'minecraft:cobblestone']]  # the first block supports the pit floor
cg+= box(-1,6,0,0,-1,-1,'minecraft:cobblestone')+box(-1,6,0,0,1,1,'minecraft:cobblestone')
cg+= [[-1,0,0,'minecraft:cobblestone'],[6,0,0,'minecraft:cobblestone']]
cobble={"id":"cobblestone_generator","name":"Cobblestone generator","category":"stone","status":"verified-26.4",
 "verifiedBy":"server/test/oneblock.real.test.mjs (test E) and a manual layout check on the official 26.4 server",
 "phase":"stone","era":"paleolithic",
 "layout":{"anchor":"lava source","size":[8,3,3],"blocks":cg,"fluids":[[0,0,0,"lava"],[5,0,0,"water"]],"keepClear":[[x,0,0] for x in range(0,6)]},
 "output":{"cell":[1,0,0],"block":"minecraft:cobblestone","perHour":360,"basis":"One block per 10 s of mining with a stone pickaxe; the cell refills in under a second."},
 "steps":["Build the 8 x 3 floor one block below the trench, leaving a hole at x=2 and closing it one block lower (the water pit), with one support block beside the pit floor so it can be placed.","Build the trench walls on both sides and both end caps.","Pour lava at x=0.","Pour water at x=5; it fills the pit and stops.","Mine cobblestone at x=1; it reforms."],
 "dependencies":["bucket (3 iron ingots)","lava bucket (One Block stone-phase chest)","water bucket or ice"],
 "space":"8 x 3 x 3 blocks, non-flammable surroundings",
 "conditions":["Overworld (water evaporates in the Nether)","Keep flammable blocks two blocks away from the lava"],
 "maintenance":["Replace the pickaxe","Re-pour water if the pit is broken"],
 "diagnostics":[{"symptom":"Obsidian instead of cobblestone at x=0","cause":"Water reached the lava source","fix":"Rebuild the pit at x=2 so the water stops; pour new lava."},{"symptom":"Nothing forms at x=1","cause":"Lava or water missing","fix":"Check both fluids are sources at x=0 and x=5."}]}
tree={"id":"tree_farm","name":"Oak tree farm (single cell, repeatable)","category":"wood","status":"verified-26.4",
 "verifiedBy":"server/test/oneblock.real.test.mjs (test E): sapling planted and grown with bone meal on the official 26.4 server","phase":"primitive","era":"paleolithic",
 "layout":{"anchor":"sapling","size":[5,7,5],"blocks":box(-2,2,-1,-1,-2,2,'minecraft:dirt'),"plants":[[0,0,0,"minecraft:oak_sapling"]]},
 "output":{"block":"minecraft:oak_log","perHour":30,"basis":"About 5 logs per tree; with bone meal, a tree every 10 minutes per cell including harvest. Without bone meal growth is random (tens of minutes)."},
 "steps":["Lay a 5 x 5 dirt pad.","Plant an oak sapling in the centre.","Use bone meal (optional) until it grows.","Fell the tree, collect saplings from the leaves, replant."],
 "dependencies":["oak sapling (leaves)","dirt"],"space":"5 x 7 x 5 clear above the pad","conditions":["Light level 9+ (daylight or torches)"],
 "maintenance":["Replant after every harvest","Keep spare saplings"],
 "diagnostics":[{"symptom":"Sapling does not grow","cause":"Too dark or no space","fix":"Add torches; clear 6 blocks above."}]}
wheat_blocks=box(-2,2,-1,-1,-2,2,'minecraft:dirt')
wheat={"id":"crop_farm_wheat","name":"Wheat farm (5 x 5, centre water)","category":"food","status":"verified-26.4",
 "verifiedBy":"server/test/oneblock.real.test.mjs (test E): tilled, planted and grown with bone meal on the official 26.4 server","phase":"agriculture","era":"neolithic",
 "layout":{"anchor":"centre water","size":[5,2,5],"blocks":[b for b in wheat_blocks if not (b[0]==0 and b[2]==0)]+[[1,-2,0,'minecraft:dirt'],[0,-2,0,'minecraft:dirt']],"fluids":[[0,-1,0,"water"]],
   "till":[[x,-1,z] for x in range(-2,3) for z in range(-2,3) if not (x==0 and z==0)],"plants":[[x,0,z,"minecraft:wheat_seeds"] for x in range(-2,3) for z in range(-2,3) if not (x==0 and z==0)]},
 "output":{"item":"minecraft:wheat","perHour":48,"basis":"24 plots; each fully grown about every 30 minutes on average with normal random ticks (bone meal makes it immediate)."},
 "steps":["Lay a 5 x 5 dirt pad with a hole in the centre, closed one block lower (place a support block beside the hole's floor first).","Pour water in the hole.","Till the 24 dirt blocks with a hoe.","Plant wheat seeds.","Harvest when fully grown (age 7) and replant."],
 "dependencies":["hoe","water bucket or ice","wheat seeds (grass / One Block chests)"],"space":"5 x 2 x 5","conditions":["Light level 9+","Water within 4 blocks of every plot"],
 "maintenance":["Do not walk on farmland (it turns back to dirt)","Replant after harvest"],
 "diagnostics":[{"symptom":"Farmland turns to dirt","cause":"Trampled or no water nearby","fix":"Re-till; check the centre water."}]}
cane={"id":"sugar_cane_farm","name":"Sugar cane farm (row beside water)","category":"food","status":"design-layout-checked",
 "note":"Layout follows vanilla growth rules (cane on sand or dirt next to water). Growth uses random ticks and was not timed in CI.","phase":"rivers","era":"neolithic",
 "layout":{"anchor":"first sand","size":[5,4,3],"blocks":box(0,4,-1,-1,0,0,'minecraft:sand')+box(0,4,-1,-1,1,1,'minecraft:dirt')+box(0,4,-2,-2,1,1,'minecraft:dirt')+box(-1,-1,-1,-1,0,1,'minecraft:dirt')+box(5,5,-1,-1,0,1,'minecraft:dirt'),"fluids":[[x,-1,1,"water"] for x in range(0,5)]},
 "output":{"item":"minecraft:sugar_cane","perHour":20,"basis":"5 plants growing to 3 tall; roughly one block per plant per 15-20 minutes."},
 "steps":["Place 5 sand in a row.","Dig a water channel beside it and fill it.","Plant sugar cane on the sand.","Harvest the top two blocks, leave the bottom one."],
 "dependencies":["sugar cane","sand (One Block chests)","water"],"space":"5 x 4 x 3","conditions":["Adjacent water"],"maintenance":["Harvest regularly"],
 "diagnostics":[{"symptom":"Cane breaks","cause":"No water touching the sand","fix":"Repair the channel."}]}
moss={"id":"moss_farm","name":"Moss farm (bone meal)","category":"building","status":"design-layout-checked","phase":"primitive","era":"mesolithic",
 "layout":{"anchor":"moss","size":[5,1,5],"blocks":box(-2,2,-1,-1,-2,2,'minecraft:stone')+[[0,-1,0,'minecraft:moss_block']]},
 "output":{"block":"minecraft:moss_block","perHour":200,"basis":"One bone meal on the centre moss converts nearby stone; limited by bone meal supply."},
 "steps":["Lay a 5 x 5 stone pad with moss in the centre.","Use bone meal on the moss.","Mine the new moss, keep the centre."],
 "dependencies":["moss block (One Block)","stone","bone meal"],"space":"5 x 2 x 5","conditions":["Open air above"],"maintenance":["Bone meal supply"],"diagnostics":[]}
designs=[cobble,tree,wheat,cane,moss]
for f in designs:
    mats={}
    for b in f['layout'].get('blocks',[]): mats[b[3]]=mats.get(b[3],0)+1
    for fl in f['layout'].get('fluids',[]): k='minecraft:'+fl[3]+'_bucket'; mats[k]=mats.get(k,0)+1
    for p in f['layout'].get('plants',[]): mats[p[3]]=mats.get(p[3],0)+1
    f['materials']=mats
# Catalogue entries for the other requested farms: described, NOT built or verified in V0.2.0.
todo=[("stone_generator","Stone generator","stone","Needs water flowing onto lava from above; same as cobblestone generator but water above the lava path."),
("basalt_generator","Basalt generator","nether","Lava meeting blue ice over soul soil; needs nether resources."),
("bamboo_farm","Bamboo farm","wood","Needs observer/piston harvesting or manual cutting."),
("cactus_farm","Cactus farm","food","Cactus on sand with breaking blocks beside; needs sand."),
("mushroom_farm","Mushroom farm","food","Low-light platform on mycelium or podzol."),
("iron_farm","Iron farm","metal","Villager panic mechanics; must be re-verified for 26.4 before building."),
("gold_farm","Gold farm","metal","Nether-roof zombified piglin design; needs 26.4 verification."),
("slime_farm","Slime farm","redstone","Slime chunk or swamp; One Block worlds have no slime chunks near spawn by default."),
("wool_farm","Wool farm","textile","Sheep pen with a grass block and shears (manual version is simple)."),
("honey_farm","Honey farm","food","Bee nest with flowers and campfire smoke."),
("hostile_mob_farm","Hostile mob farm","combat","Dark spawning platform; needs 26.4 spawn-rule verification."),
("experience_farm","Experience farm","combat","Usually combined with a mob farm."),
("villager_trading_hall","Villager trading hall","trade","Needs villagers (zombie villager cure); not reachable early in One Block."),
("food_production_facility","Food production facility","food","Combination of crop, animal and kelp farms with smokers."),
("automatic_furnaces","Automatic furnace array","industry","Hoppers and chests feeding furnaces; needs redstone verification."),
("kelp_farm","Kelp farm","food","Water column with kelp; harvesting by hand or pistons."),
("nether_resource_farms","Nether resource farms","nether","Nether wart, fungus and quartz sources."),
("end_resource_farms","End resource farms","end","Chorus fruit and enderman farms."),
("custom_sand","Custom sand production","building","Vanilla has no renewable sand except wandering traders and husks becoming drowned is not sand; One Block desert chests supply sand. A balanced custom recipe is not in V0.2.0."),
("custom_gravel","Custom gravel production","building","Gravel from One Block chests; a custom recipe is not in V0.2.0."),
("custom_clay","Custom clay production","building","Mud + pointed dripstone makes clay in vanilla; not built yet."),
("custom_minerals","Custom mineral production","metal","Not in V0.2.0.")]
catalog=[{"id":i,"name":n,"category":c,"status":"not-built-in-v0.2.0","note":note} for i,n,c,note in todo]
json.dump({"note":"Farm blueprints. 'verified-26.4' designs were built and checked on the official Minecraft 26.4 server; 'design-layout-checked' follows vanilla rules but its output was not measured; 'not-built-in-v0.2.0' entries are described only. Output rates are estimates for planning, not measurements.","farms":designs,"catalog":catalog},open(OUT,'w'),indent=1)
print([(f['id'],sum(f['materials'].values())) for f in designs])
