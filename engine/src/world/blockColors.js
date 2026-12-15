// Flat block colours for BlockRender and the World Map. ZMF does not ship Mojang textures; these are
// original colour approximations chosen by name. A user-supplied resource pack can replace them in a
// later version (see docs/RENDERING.md).
const EXACT = {
  air: null, cave_air: null, void_air: null, light: null, barrier: null, structure_void: null,
  grass_block: [95, 159, 53], dirt: [134, 96, 67], coarse_dirt: [119, 85, 59], rooted_dirt: [144, 103, 76], podzol: [91, 63, 24], mycelium: [111, 99, 105], farmland: [111, 70, 38], dirt_path: [148, 121, 65], mud: [60, 57, 60],
  stone: [125, 125, 125], cobblestone: [110, 110, 110], mossy_cobblestone: [100, 118, 92], deepslate: [80, 80, 82], cobbled_deepslate: [77, 77, 80], tuff: [108, 109, 102], calcite: [223, 224, 220],
  granite: [149, 103, 85], diorite: [188, 188, 188], andesite: [136, 136, 136], bedrock: [85, 85, 85], gravel: [131, 127, 126], clay: [160, 166, 179],
  sand: [219, 207, 163], red_sand: [190, 102, 33], sandstone: [216, 203, 155], red_sandstone: [186, 99, 29], snow: [249, 254, 254], snow_block: [249, 254, 254], ice: [145, 183, 253], packed_ice: [141, 180, 250], blue_ice: [116, 167, 253],
  water: [63, 118, 228], lava: [207, 92, 15], obsidian: [20, 18, 29], crying_obsidian: [32, 10, 60], netherrack: [97, 38, 38], soul_sand: [81, 62, 50], soul_soil: [75, 57, 46], glowstone: [171, 131, 84], basalt: [80, 81, 86], blackstone: [42, 36, 41],
  end_stone: [219, 222, 158], purpur_block: [169, 125, 169], crafting_table: [119, 85, 47], furnace: [110, 110, 110], chest: [161, 116, 47], bookshelf: [117, 94, 59], torch: [255, 210, 80], glass: [200, 220, 230],
  short_grass: [104, 167, 61], tall_grass: [104, 167, 61], fern: [96, 150, 58], seagrass: [40, 120, 60], kelp: [60, 120, 40], vine: [70, 120, 40], lily_pad: [32, 128, 48], cactus: [85, 127, 43], sugar_cane: [148, 192, 101],
  pumpkin: [198, 118, 24], melon: [111, 145, 30], hay_block: [166, 136, 38], bricks: [150, 97, 83], tnt: [219, 68, 26], spawner: [36, 46, 62], bed: [180, 30, 30]
}
const KEYWORDS = [
  [/_leaves$/, [60, 130, 40]], [/_log$|_wood$|_stem$|_hyphae$/, [109, 85, 50]], [/_planks$|_slab$|_stairs$|_fence|_door$|_trapdoor$|_sign$/, [162, 130, 78]],
  [/diamond/, [90, 220, 210]], [/emerald/, [40, 200, 90]], [/gold/, [230, 200, 60]], [/iron/, [200, 180, 170]], [/copper/, [190, 110, 80]], [/redstone/, [180, 20, 20]], [/lapis/, [40, 70, 170]], [/coal/, [50, 50, 50]], [/quartz/, [235, 230, 225]], [/amethyst/, [140, 100, 200]],
  [/white_/, [234, 236, 237]], [/orange_/, [241, 118, 20]], [/magenta_/, [190, 69, 180]], [/light_blue_/, [58, 175, 217]], [/yellow_/, [249, 198, 40]], [/lime_/, [112, 185, 26]], [/pink_/, [238, 141, 172]], [/light_gray_/, [142, 142, 135]], [/gray_/, [63, 68, 72]], [/cyan_/, [21, 138, 145]], [/purple_/, [122, 42, 173]], [/blue_/, [53, 57, 157]], [/brown_/, [114, 72, 41]], [/green_/, [85, 110, 28]], [/red_/, [161, 39, 35]], [/black_/, [21, 21, 26]],
  [/flower|tulip|poppy|dandelion|orchid|allium|bluet|daisy|cornflower|lily|rose/, [200, 70, 90]], [/mushroom/, [150, 110, 90]], [/glass/, [200, 220, 230]], [/stone|brick/, [120, 120, 120]], [/deepslate/, [80, 80, 82]], [/nether/, [100, 40, 40]], [/sand/, [215, 200, 150]], [/terracotta/, [152, 94, 67]], [/concrete/, [130, 130, 130]], [/wool|carpet/, [220, 220, 220]], [/coral/, [200, 90, 140]], [/moss/, [90, 110, 45]]
]
const TRANSPARENT = /(_leaves$|glass|water|ice$|^ice|torch|short_grass|tall_grass|^fern|flower|tulip|poppy|dandelion|sapling|vine|lily_pad|seagrass|kelp|rail|_sign$|button|lever|carpet|snow$|redstone_wire|mushroom$|sugar_cane|bush|_fence|_pane|ladder|scaffolding|chain|lantern|_door$|_trapdoor$|cobweb|^light$|banner|head$|skull)/
const LIQUID = /^(water|lava|bubble_column)$/

const cache = new Map()
export function colorOf (name) {
  if (cache.has(name)) return cache.get(name)
  let c = Object.prototype.hasOwnProperty.call(EXACT, name) ? EXACT[name] : undefined
  if (c === undefined) c = KEYWORDS.find(([re]) => re.test(name))?.[1] || [150, 150, 150]
  cache.set(name, c)
  return c
}
export const isTransparent = name => TRANSPARENT.test(name)
export const isLiquid = name => LIQUID.test(name)
export const isAir = name => colorOf(name) === null
