# Power Guide — V0.1.1

All powers are server-side game mechanics (damage, attributes, abilities, effects, movement), with particle and sound effects.
They need no vanilla items. Every power below was activated and measured on its own by the V10 in-game test (see TEST-REPORT.md).

**Status:** *implemented* means it works as described. *partial* means it works within the stated limitation. *unavailable* means it is not offered.
No power is listed as working unless it was tested.

## Earning Power Cores

* **Sacrifice Chamber**: items are removed from your inventory and Power Cores are credited once. The same request replayed is rejected.
* **XP Reactor**: 100 experience points = 5 Power Cores. The XP is deducted exactly. Auto-convert and an XP reserve are optional.
* **Progression modes**: 1×, 5×, 25×, 100× multiply the cores earned. **God Emperor Mode** asks for confirmation, then unlocks every implemented power and the God Emperor Doom preset. Its toggles (no cooldown, no energy cost, no damage, free flight, no limits) are server-side and only apply in worlds where you may change the rules.

Sacrifice values (Power Cores per item): `minecraft:dirt` 0.00390625, `minecraft:diamond` 5, `minecraft:emerald` 2, `minecraft:netherite_ingot` 25, `minecraft:nether_star` 100, `minecraft:dragon_egg` 250, `minecraft:iron_ingot` 0.125, `minecraft:gold_ingot` 0.25, `#minecraft:logs` 0.015625, `minecraft:cobblestone` 0.00390625, `minecraft:stone` 0.00390625, `minecraft:coal` 0.02, `minecraft:copper_ingot` 0.05, `minecraft:redstone` 0.02, `minecraft:lapis_lazuli` 0.05, `minecraft:quartz` 0.05, `minecraft:diamond_block` 45, `minecraft:emerald_block` 18, `minecraft:iron_block` 1.125, `minecraft:gold_block` 2.25, `minecraft:netherite_block` 225, `minecraft:ancient_debris` 6, `minecraft:netherite_scrap` 6. Other items are valued by rarity.

## The 30 powers

| # | Power | Inspired by | Type | Cost | Energy | Cooldown | AI may use | Status | Limitation |
|---|---|---|---|---|---|---|---|---|---|
| 1 | **Super Strength** (`super_strength`) | Hulk / Thor | passive | 2 | 0 | 0s | always | implemented | — |
| 2 | **Super Speed** (`super_speed`) | Captain America / Quicksilver | passive | 2 | 0 | 0s | always | implemented | — |
| 3 | **Super Jump** (`super_jump`) | Hulk | passive | 3 | 0 | 0s | always | implemented | — |
| 4 | **Superhuman Durability** (`durability`) | Captain America / Thor | passive | 5 | 0 | 0s | always | implemented | — |
| 5 | **Regeneration** (`regeneration`) | Wolverine-style healing factor | passive | 3 | 0 | 0s | always | implemented | — |
| 6 | **Gamma Transformation** (`gamma`) | Hulk | toggle | 10 | 4 | 10s | combat | partial | Uses Minecraft's SCALE attribute for the larger body; no custom Hulk model in V0.1.1. |
| 7 | **Superhuman Flight** (`flight`) | Thor / Captain Marvel | toggle | 5 | 0 | 0s | travel | implemented | Uses Minecraft's creative-style flight (double-jump to fly). |
| 8 | **Cosmic Flight** (`cosmic_flight`) | Captain Marvel / Silver Surfer | toggle | 10 | 0 | 0s | travel | implemented | Same flight controls as Superhuman Flight, faster, with energy trails. |
| 9 | **Teleportation** (`teleport`) | Doctor Strange / Nightcrawler | active | 5 | 20 | 3s | travel | implemented | Teleports to the block you are looking at (up to the range) if there is room to stand. |
| 10 | **Water Walking** (`water_walking`) | Mystic | toggle | 3 | 0 | 0s | travel | partial | Handled by the client: works in your own game, keeps you on top of still or flowing water unless you sneak. |
| 11 | **Water Breathing** (`water_breathing`) | Namor | passive | 2 | 0 | 0s | always | implemented | — |
| 12 | **Repulsor Blast** (`repulsor`) | Iron Man | active | 3 | 10 | 0.6s | combat | implemented | — |
| 13 | **Unibeam** (`unibeam`) | Iron Man | active | 8 | 35 | 5s | combat | implemented | — |
| 14 | **Energy Shield** (`energy_shield`) | Iron Man / Captain America | toggle | 5 | 3 | 0s | combat | implemented | Reduces all incoming damage by its strength (default 60%) while active and blocks projectiles. |
| 15 | **Energy Pulse** (`energy_pulse`) | Captain Marvel | active | 5 | 25 | 4s | combat | implemented | — |
| 16 | **Energy Absorption** (`energy_absorption`) | Captain Marvel | passive | 10 | 0 | 0s | always | implemented | Absorbs fire, lightning, magic and explosion damage and turns it into energy. |
| 17 | **Lightning Manipulation** (`lightning`) | Thor | active | 5 | 20 | 2s | combat | implemented | — |
| 18 | **Fire Manipulation** (`fire`) | Human Torch | active | 5 | 12 | 0.8s | combat | implemented | — |
| 19 | **Ice Manipulation** (`ice`) | Iceman | active | 5 | 12 | 0.8s | combat | implemented | — |
| 20 | **Water Manipulation** (`water`) | Namor | active | 8 | 15 | 1.5s | combat | partial | Water attack (damage, knockback, extinguish) and clearing nearby fire; it does not move water blocks. |
| 21 | **Wind Manipulation** (`wind`) | Storm | active | 5 | 12 | 1.5s | combat | implemented | — |
| 22 | **Chaos Magic** (`chaos_magic`) | Scarlet Witch | active | 10 | 18 | 0.7s | combat | implemented | — |
| 23 | **Telekinesis** (`telekinesis`) | Jean Grey / Scarlet Witch | active | 10 | 20 | 2s | utility | partial | Lifts the creature you look at for 5 seconds and then throws it; blocks are not moved. |
| 24 | **Mystic Shield** (`mystic_shield`) | Doctor Strange | toggle | 5 | 3 | 0s | combat | implemented | Reduces incoming damage by 50% and blocks projectiles while active. |
| 25 | **Life-Force Absorption** (`life_drain`) | Rogue / Scarlet Witch | active | 15 | 25 | 3s | combat | implemented | Only drains hostile mobs (and AI characters marked as enemies). |
| 26 | **Magical Flight** (`magic_flight`) | Doctor Strange | toggle | 10 | 0 | 0s | travel | implemented | Same flight controls as Superhuman Flight with rune effects. |
| 27 | **Reality Pulse** (`reality_pulse`) | Scarlet Witch / Doom | active | 20 | 50 | 15s | combat | partial | For 15 seconds hostile mobs in range are slowed, weakened, made glowing and lifted off the ground. Weather and time are never changed. |
| 28 | **Invisibility** (`invisibility`) | Invisible Woman | toggle | 3 | 1 | 0s | stealth | implemented | — |
| 29 | **Immortality** (`immortality`) | God Emperor Doom | toggle | 25 | 0 | 0s | danger | implemented | Blocks all damage except falling into the void and /kill. |
| 30 | **Power Fusion** (`power_fusion`) | God Emperor Doom | active | 25 | 0 | 2s | utility | implemented | Activates your saved loadout of up to 6 unlocked powers at once; incompatible powers (two flights, two shields) are resolved by keeping the strongest. |

Totals: 25 implemented, 5 partial

## Effects (13)

Real Minecraft status effects bought with Power Cores, up to the listed amplifier.

| # | Effect | Minecraft effect | Cost | Max level |
|---|---|---|---|---|
| 1 | Strength | `minecraft:strength` | 2 | 5 |
| 2 | Speed | `minecraft:speed` | 2 | 5 |
| 3 | Resistance | `minecraft:resistance` | 2 | 5 |
| 4 | Regeneration | `minecraft:regeneration` | 2 | 5 |
| 5 | Night Vision | `minecraft:night_vision` | 1 | 5 |
| 6 | Water Breathing | `minecraft:water_breathing` | 2 | 5 |
| 7 | Fire Resistance | `minecraft:fire_resistance` | 2 | 5 |
| 8 | Jump Boost | `minecraft:jump_boost` | 2 | 5 |
| 9 | Invisibility | `minecraft:invisibility` | 2 | 5 |
| 10 | Slow Falling | `minecraft:slow_falling` | 1 | 5 |
| 11 | Absorption | `minecraft:absorption` | 2 | 5 |
| 12 | Haste | `minecraft:haste` | 2 | 5 |
| 13 | Luck | `minecraft:luck` | 1 | 5 |

## Using powers

* **M**: Power Command Center. Unlock, toggle, select, use, set whether the AI may use a power, and build the Power Fusion loadout.
* **R**: radial power wheel. **V**: use the selected power. The HUD shows Power Cores, energy, the selected power and its cooldown.
* **Power Fusion** enables your saved loadout together. If two abilities conflict (the flight types), the stronger one is kept and the other is reported as skipped. Nothing is silently dropped.
* The effect scale (particles) follows the performance preset: Battery Saver 0.25, Balanced 0.6, Cinematic 1.0, Hollywood Ultra 1.5.
* On multiplayer servers, powers only work where the ZMF runtime is installed on the server. Rule changes (modes, God Emperor) are limited to the world owner or operators.
