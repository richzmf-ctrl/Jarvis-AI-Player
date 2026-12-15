// ZMF One Block Universe server module (datapack part): the Moon as a custom dimension with
// modelled terrain, lunar gravity, life support, and StarTravel launches between Earth and the
// Moon from player-built launch pads using propellant from the player's own inventory.
// Called by build-datapack.mjs with its file helpers.
import { readJSON } from '../../engine/src/content/index.js'

export const MOON_R = 1737400 // metres = blocks at 1:1

export function moonBlockFor ({ lat, lon }) {
  return { x: Math.round(MOON_R * lon * Math.PI / 180), z: Math.round(-MOON_R * lat * Math.PI / 180) }
}

export function buildUniverse ({ put, fn, checkItem, collidesWithVanilla, gridOf, fail, recipeIds, garments }) {
  const moon = readJSON('cosmos/moon.json')
  const g = moon.gameplay
  const site = moon.landingSites[0]
  const L = moonBlockFor(site)
  const recipes = [] // { id, minTech }

  // --- worldgen: dimension type, biome, noise settings, dimension --------------------------------
  put('data/zmf/dimension_type/lunar.json', {
    ambient_light: 0.0,
    attributes: {
      'minecraft:gameplay/bed_rule': { can_set_spawn: 'never', can_sleep: 'never', destroy_on_use: false, error_message: { text: 'You cannot sleep in a space suit on the lunar surface.' } },
      'minecraft:gameplay/respawn_anchor_works': false,
      'minecraft:visual/sky_color': '#000000',
      'minecraft:visual/fog_color': '#05060a',
      'minecraft:visual/cloud_color': '#00ffffff'
    },
    coordinate_scale: 1.0,
    default_clock: 'minecraft:overworld',
    has_ceiling: false,
    has_ender_dragon_fight: false,
    has_skylight: true,
    height: 256,
    infiniburn: '#minecraft:infiniburn_overworld',
    logical_height: 256,
    min_y: 0,
    monster_spawn_block_light_limit: 0,
    monster_spawn_light_level: 0,
    timelines: '#minecraft:in_overworld'
  })
  put('data/zmf/worldgen/biome/lunar_surface.json', {
    attributes: {
      'minecraft:gameplay/natural_mob_spawns': { argument: { spawn_costs: {}, spawns_by_category: {} }, modifier: 'override' },
      'minecraft:visual/sky_color': '#000000',
      'minecraft:visual/fog_color': '#05060a'
    },
    carvers: [],
    downfall: 0.0,
    effects: { water_color: '#3f76e4' },
    features: [],
    has_precipitation: false,
    temperature: 0.5
  })
  const noise = (n, xz, amp) => ({ type: 'minecraft:mul', left: amp, right: { type: 'minecraft:noise', noise: n, xz_scale: xz, y_scale: 0.0 } })
  put('data/zmf/worldgen/noise_settings/lunar.json', {
    debug_functions: [],
    default_fluid: 'minecraft:air',
    disable_mob_generation: true,
    legacy_random_source: false,
    material_rule: {
      type: 'minecraft:sequence',
      sequence: [
        'minecraft:bedrock_floor',
        // Regolith on the surface: darker "maria" in the lowlands, bright highlands above.
        { type: 'minecraft:condition', if_true: { type: 'minecraft:stone_depth', add_surface_depth: true, offset: 0, secondary_depth_range: 3, surface_type: 'floor' },
          then_run: { type: 'minecraft:sequence', sequence: [
            { type: 'minecraft:condition', if_true: { type: 'minecraft:y_above', add_stone_depth: false, anchor: { absolute: 74 }, surface_depth_multiplier: 0 }, then_run: { type: 'minecraft:block', result_state: 'minecraft:light_gray_concrete_powder' } },
            { type: 'minecraft:block', result_state: 'minecraft:gray_concrete_powder' }
          ] } },
        { type: 'minecraft:condition', if_true: { type: 'minecraft:y_above', add_stone_depth: false, anchor: { absolute: 30 }, surface_depth_multiplier: 0 }, then_run: { type: 'minecraft:block', result_state: 'minecraft:tuff' } },
        { type: 'minecraft:block', result_state: 'minecraft:basalt' }
      ]
    },
    noise: { height: 256, min_y: 0 },
    noise_router: {
      chunk_surface_level: 0.0, continents: 0.0, depth: 0.0, erosion: 0.0, ridges: 0.0, temperature: 0.0, vegetation: 0.0,
      final_density: {
        type: 'minecraft:upscale',
        input: {
          type: 'minecraft:add',
          left: { type: 'minecraft:gradient', axis: 'y', from_coordinate: 20, to_coordinate: 140, from_value: 1.5, to_value: -1.5 },
          right: { type: 'minecraft:add', left: noise('minecraft:continentalness', 0.35, 0.55), right: { type: 'minecraft:add', left: noise('minecraft:ridge', 1.2, 0.25), right: noise('minecraft:surface', 3.0, 0.04) } }
        },
        x: { cell_size: 4, mode: 'interpolate_linear' },
        y: { cell_size: 8, mode: 'interpolate_linear' },
        z: { cell_size: 4, mode: 'interpolate_linear' }
      }
    },
    sea_level: 0,
    spawn_target: []
  })
  put('data/zmf/dimension/moon.json', {
    type: 'zmf:lunar',
    generator: { type: 'minecraft:noise', biome_source: { type: 'minecraft:fixed', biome: 'zmf:lunar_surface' }, settings: 'zmf:lunar' }
  })
  put('data/zmf/tags/block/air_vents.json', { values: ['minecraft:copper_grate', 'minecraft:exposed_copper_grate', 'minecraft:weathered_copper_grate', 'minecraft:oxidized_copper_grate', 'minecraft:waxed_copper_grate', 'minecraft:waxed_exposed_copper_grate', 'minecraft:waxed_weathered_copper_grate', 'minecraft:waxed_oxidized_copper_grate'] })

  // --- propellant (fictional game recipe) ---------------------------------------------------------
  const prop = { shape: ['GCG'], key: { G: 'minecraft:gunpowder', C: 'minecraft:coal_block' } }
  for (const it of Object.values(prop.key)) checkItem(it, 'propellant')
  const clash = collidesWithVanilla(gridOf(prop.shape, prop.key))
  if (clash) fail(`propellant recipe collides with vanilla ${clash}`)
  put('data/zmf/recipe/startravel/propellant.json', {
    type: 'minecraft:crafting_shaped', category: 'misc', key: prop.key, pattern: prop.shape,
    result: { id: 'minecraft:fire_charge', count: 2, components: {
      'minecraft:item_name': g.fuel.itemName,
      'minecraft:lore': ['StarTravel launch fuel', 'Fictional game recipe'],
      'minecraft:custom_data': { zmf: { fuel: 'propellant' } }
    } }
  })
  recipeIds.push('zmf:startravel/propellant'); recipes.push({ id: 'zmf:startravel/propellant', minTech: 29 })

  const suitRecipes = garments.filter(x => x.collection === 'space_suits').map(x => `zmf:garment/${x.id.replace(/\./g, '/')}`)
  fn('universe/test_recipes', [...suitRecipes, 'zmf:startravel/propellant'].map(r => `recipe give @a ${r}`))
  fn('universe/enable_test_access', [
    '# Moon test access: launch pads, propellant and space suits are available in every age (for the',
    '# V0.3.0 test region). Turn off with zmf:universe/disable_test_access.',
    'data merge storage zmf:config {moon_test_access:1b}',
    'function zmf:universe/test_recipes',
    `tellraw @a ${JSON.stringify({ text: '[Universe] Moon test access is ON: spaceflight is available before the Advanced Automation Age (test region).', color: 'aqua' })}`
  ])
  fn('universe/disable_test_access', ['data merge storage zmf:config {moon_test_access:0b}', 'function zmf:era/resync'])

  // --- life support and gravity (every second) --------------------------------------------------
  const O = g.oxygen
  const suitPiece = slot => `items entity @s armor.${slot} *[minecraft:custom_data~{zmf:{collection:"space_suits"}}]`
  fn('universe/suit_check', [
    'scoreboard players set @s zmf.suit 0',
    `execute if ${suitPiece('head')} if ${suitPiece('chest')} if ${suitPiece('legs')} if ${suitPiece('feet')} run scoreboard players set @s zmf.suit 1`
  ])
  fn('universe/lunar_second', [
    `execute unless entity @s[tag=zmf.lunar] run attribute @s minecraft:gravity modifier add zmf:lunar_gravity ${(g.gravityMultiplier - 1).toFixed(4)} add_multiplied_total`,
    'execute unless entity @s[tag=zmf.lunar] run attribute @s minecraft:safe_fall_distance modifier add zmf:lunar_fall 15 add_value',
    'execute unless entity @s[tag=zmf.lunar] run scoreboard players set @s zmf.o2 ' + O.max,
    'tag @s add zmf.lunar',
    'execute if entity @s[gamemode=!survival,gamemode=!adventure] run return 0',
    'function zmf:universe/suit_check',
    'scoreboard players set @s zmf.hab 0',
    'execute if block ~ ~-1 ~ #zmf:air_vents unless block ~ ~2 ~ minecraft:air run scoreboard players set @s zmf.hab 1',
    'execute if block ~ ~-1 ~ #zmf:air_vents unless block ~ ~3 ~ minecraft:air run scoreboard players set @s zmf.hab 1',
    `execute if score @s zmf.hab matches 1 run scoreboard players add @s zmf.o2 ${O.habitatRefillPerSecond}`,
    `execute if score @s zmf.hab matches 0 if score @s zmf.suit matches 1 run scoreboard players remove @s zmf.o2 ${O.suitDrainPerSecond}`,
    `execute if score @s zmf.hab matches 0 if score @s zmf.suit matches 0 run scoreboard players remove @s zmf.o2 ${O.noSuitDrainPerSecond}`,
    `execute if score @s zmf.o2 matches ${O.max + 1}.. run scoreboard players set @s zmf.o2 ${O.max}`,
    'execute if score @s zmf.o2 matches ..0 run scoreboard players set @s zmf.o2 0',
    `execute if score @s zmf.o2 matches 0 run damage @s ${O.damageWhenEmpty} minecraft:drown`,
    `title @s actionbar ${JSON.stringify([{ text: 'O₂ ', color: 'aqua' }, { score: { name: '@s', objective: 'zmf.o2' }, color: 'white' }, { text: `/${O.max}`, color: 'gray' }, { text: '  ' }, { text: '(suit)', color: 'green' }])}`
  ])
  fn('universe/earth_second', [
    'attribute @s minecraft:gravity modifier remove zmf:lunar_gravity',
    'attribute @s minecraft:safe_fall_distance modifier remove zmf:lunar_fall',
    'tag @s remove zmf.lunar',
    `scoreboard players set @s zmf.o2 ${O.max}`
  ])
  fn('universe/second', [
    'scoreboard players set #sec zmf.tmp 0',
    'execute as @a at @s if dimension zmf:moon run function zmf:universe/lunar_second',
    'execute as @a[tag=zmf.lunar] at @s unless dimension zmf:moon run function zmf:universe/earth_second'
  ])

  // --- StarTravel: launches ------------------------------------------------------------------------
  const say = (t, color = 'yellow') => `tellraw @s ${JSON.stringify({ text: '[StarTravel] ' + t, color })}`
  const padChecks = ['~1 ~-1 ~', '~-1 ~-1 ~', '~ ~-1 ~1', '~ ~-1 ~-1', '~1 ~-1 ~1', '~1 ~-1 ~-1', '~-1 ~-1 ~1', '~-1 ~-1 ~-1']
  const fuelItem = '*[minecraft:custom_data~{zmf:{fuel:"propellant"}}]'
  // Checks shared by the request and the ignition; returns 1 when everything is in place.
  // Checks shared by the request and the ignition. Each failed check tells the player why and
  // returns a failure, so `execute store result` reads 0 (a tellraw alone would count as success).
  const check = (cond, msg) => [`execute ${cond} run ${say(msg, 'red')}`, `execute ${cond} run return fail`]
  fn('startravel/checks', [
    ...check('unless score #tech zmf.state matches 29.. unless data storage zmf:config {moon_test_access:1b}', 'Spaceflight is not researched yet: it unlocks in the Advanced Automation Age.'),
    ...check('if score @s zmf.dest matches 1 unless dimension minecraft:overworld', 'Launches to the Moon leave from Earth.'),
    ...check('if score @s zmf.dest matches 2 unless dimension zmf:moon', 'Return launches leave from the Moon.'),
    ...check('unless block ~ ~-1 ~ minecraft:lodestone', 'Stand on the lodestone in the middle of a launch pad (lodestone with 8 iron blocks around it).'),
    ...padChecks.flatMap(p => check(`unless block ${p} minecraft:iron_block`, 'The launch pad is incomplete: 8 iron blocks around the lodestone, same level.')),
    'function zmf:universe/suit_check',
    ...check('if score @s zmf.suit matches 0', 'Wear all four pieces of a space suit before launch.'),
    `execute store result score @s zmf.fuel run clear @s ${fuelItem} 0`,
    ...check(`if score @s zmf.dest matches 1 unless score @s zmf.fuel matches ${g.fuel.toMoon}..`, `Not enough propellant: ${g.fuel.toMoon} needed for Earth to Moon.`),
    ...check(`if score @s zmf.dest matches 2 unless score @s zmf.fuel matches ${g.fuel.toEarth}..`, `Not enough propellant: ${g.fuel.toEarth} needed for Moon to Earth.`),
    'return 1'
  ])
  fn('startravel/request', [
    'scoreboard players operation @s zmf.dest = @s zmf.launch',
    'scoreboard players set @s zmf.launch 0',
    'execute unless score @s zmf.dest matches 1..2 run return run ' + say('Use /trigger zmf.launch set 1 (to the Moon) or set 2 (back to Earth).'),
    'scoreboard players set @s zmf.ok 0',
    'execute store result score @s zmf.ok run function zmf:startravel/checks',
    'execute unless score @s zmf.ok matches 1 run return 0',
    `scoreboard players set @s zmf.flight ${g.transit.gameSeconds * 20 + 100}`,
    say('All checks passed. Ignition in 5 seconds: stay on the pad.', 'green')
  ])
  fn('startravel/ignite', [
    'scoreboard players set @s zmf.ok 0',
    'execute store result score @s zmf.ok run function zmf:startravel/checks',
    `execute unless score @s zmf.ok matches 1 run return run scoreboard players set @s zmf.flight 0`,
    `execute if score @s zmf.dest matches 1 run clear @s ${fuelItem} ${g.fuel.toMoon}`,
    `execute if score @s zmf.dest matches 2 run clear @s ${fuelItem} ${g.fuel.toEarth}`,
    'playsound minecraft:entity.firework_rocket.launch player @a ~ ~ ~ 4 0.5',
    'particle minecraft:campfire_signal_smoke ~ ~ ~ 0.6 0.2 0.6 0.02 80 force',
    'effect give @s minecraft:levitation 3 6 true',
    say(`Lift-off. Transit is accelerated: the real trip takes about ${Math.round(g.transit.realHours)} hours; here it takes ${g.transit.gameSeconds} seconds.`, 'aqua')
  ])
  fn('startravel/arrive', [
    `execute if score @s zmf.dest matches 1 in zmf:moon run spreadplayers ${L.x} ${L.z} 1 8 false @s`,
    'execute if score @s zmf.dest matches 1 run scoreboard players add @s zmf.landings 1',
    `execute if score @s zmf.dest matches 1 run ${say(`Landed: ${site.name} (${site.lat}° N, ${site.lon}° E). Terrain is modelled (Class C), not mapped.`, 'aqua')}`,
    'execute if score @s zmf.dest matches 2 run function zmf:startravel/home',
    'effect clear @s minecraft:levitation',
    'effect give @s minecraft:slow_falling 15 0 true',
    'scoreboard players set @s zmf.dest 0'
  ])
  fn('startravel/home', ['execute in minecraft:overworld run tp @s 0.5 101 0.5', say('Splashdown: back at the One Block on Earth.', 'aqua')])
  fn('startravel/flight', [
    'scoreboard players remove @s zmf.flight 1',
    `execute if score @s zmf.flight matches ${g.transit.gameSeconds * 20} run function zmf:startravel/ignite`,
    `execute if score @s zmf.flight matches ${g.transit.gameSeconds * 20 + 1}.. if score @s zmf.flight matches 20.. run title @s actionbar ${JSON.stringify({ text: 'Countdown', color: 'gold' })}`,
    'execute if score @s zmf.flight matches 1 run function zmf:startravel/arrive'
  ])

  return {
    objectives: ['zmf.launch trigger', 'zmf.dest dummy', 'zmf.flight dummy', 'zmf.fuel dummy', 'zmf.ok dummy', 'zmf.o2 dummy', 'zmf.suit dummy', 'zmf.hab dummy', 'zmf.landings dummy', 'zmf.mars_landings dummy'],
    tick: [
      'scoreboard players enable @a zmf.launch',
      'execute as @a[scores={zmf.launch=1..}] at @s run function zmf:startravel/request',
      'execute as @a[scores={zmf.flight=1..}] at @s run function zmf:startravel/flight',
      'scoreboard players add #sec zmf.tmp 1',
      'execute if score #sec zmf.tmp matches 20.. run function zmf:universe/second'
    ],
    eraLine: 'execute if data storage zmf:config {moon_test_access:1b} run function zmf:universe/test_recipes',
    recipes,
    landing: { ...site, block: L }
  }
}
