# Power Guide

Powers are **permanent and item-independent**. Once unlocked they belong to your character in that universe. Switching hero identity keeps them.

## Power Cores
| Source | Rate (Survival ×1) |
|---|---|
| Sacrifice Chamber | 64 dirt = 0.25 · 32 logs = 0.5 · 16 iron ingots = 2 · 16 gold ingots = 4 · diamond = 5 · emerald = 2 · netherite ingot = 25 · nether star = 100 · dragon egg = 250 |
| XP Reactor | 100 XP points = 5 Power Cores; partial units stay in your XP bar |

Ascension modes multiply income: **Survival ×1, Enhanced ×5, Cosmic ×25, Ascension ×100, God Emperor ×100** (plus the God Emperor rules).

Balances use fixed-point arithmetic (10⁻⁸ core precision), so fractions such as 0.25 are exact. A sacrifice removes the real items first and credits cores only for what was actually removed. The XP Reactor removes real experience points, checks the result and refunds if the numbers don't match.

**In game:** `/marvel sacrifice` (held stack) · `/marvel sacrifice all` · `/marvel sacrifice item "minecraft:diamond" 3` · `/marvel sacrifice table` · `/marvel xp convert [reserve] [percent]` · `/marvel xp auto true|false [reserve] [percent]` · K → Cores tab.

## The 30 powers
| # | Power | Id | Category | Cost | Energy | Cooldown | Type | Effect |
|---|---|---|---|---|---|---|---|---|
| 1 | Super Strength | `super_strength` | physical | 2 | 0 | 0 s | passive | Attack damage +4 per strength level, faster mining |
| 2 | Super Speed | `super_speed` | physical | 2 | 0 | 0 s | passive | Movement speed +40% per level |
| 3 | Super Jump | `super_jump` | physical | 3 | 0 | 0 s | passive | Jump strength boost and no fall damage up to 20 blocks |
| 4 | Superhuman Durability | `superhuman_durability` | physical | 5 | 0 | 0 s | passive | +8 armor, +4 toughness, knockback resistance |
| 5 | Regeneration | `regeneration` | physical | 3 | 0 | 0 s | passive | Heals 1 heart every 2 seconds |
| 6 | Gamma Transformation | `gamma_transformation` | physical | 10 | 40 | 60 s | toggle | Grows to 1.8x size with massive strength and durability |
| 7 | Superhuman Flight | `superhuman_flight` | movement | 5 | 0 | 0 s | passive | Creative-style flight in integrated worlds |
| 8 | Cosmic Flight | `cosmic_flight` | movement | 10 | 0 | 0 s | passive | Fast flight, 3x flying speed — requires superhuman_flight |
| 9 | Teleportation | `teleportation` | movement | 5 | 15 | 2 s | active | Teleports to the block you are looking at |
| 10 | Water Walking | `water_walking` | movement | 3 | 0 | 0 s | passive | Walk on water and lava surfaces while not sneaking |
| 11 | Water Breathing | `water_breathing` | movement | 2 | 0 | 0 s | passive | Permanent water breathing |
| 12 | Repulsor Blast | `repulsor_blast` | energy | 3 | 10 | 0.5 s | active | Hitscan energy blast |
| 13 | Unibeam | `unibeam` | energy | 8 | 40 | 5 s | active | Piercing chest beam that damages every entity in a line |
| 14 | Energy Shield | `energy_shield` | energy | 5 | 25 | 15 s | active | Absorption IV and Resistance II for 15 s |
| 15 | Energy Pulse | `energy_pulse` | energy | 5 | 20 | 4 s | active | Radial shockwave that damages and knocks back |
| 16 | Energy Absorption | `energy_absorption` | energy | 10 | 0 | 0 s | passive | Converts 50% of damage taken into energy |
| 17 | Lightning Manipulation | `lightning_manipulation` | elemental | 5 | 20 | 2 s | active | Calls lightning on the target |
| 18 | Fire Manipulation | `fire_manipulation` | elemental | 5 | 15 | 1.5 s | active | Ignites targets and launches a fire charge |
| 19 | Ice Manipulation | `ice_manipulation` | elemental | 5 | 15 | 1.5 s | active | Freezes targets and turns nearby water to ice |
| 20 | Water Manipulation | `water_manipulation` | elemental | 8 | 15 | 2 s | active | Extinguishes fire and pushes entities with a water wave |
| 21 | Wind Manipulation | `wind_manipulation` | elemental | 5 | 10 | 1.5 s | active | Cone gust with strong knockback; boosts you upward when looking down |
| 22 | Chaos Magic | `chaos_magic` | mystic | 10 | 20 | 1 s | active | Red chaos sphere projectile with a cinematic shockwave |
| 23 | Telekinesis | `telekinesis` | mystic | 10 | 10 | 1 s | active | Pulls the target toward you and lifts it |
| 24 | Mystic Shield | `mystic_shield` | mystic | 5 | 20 | 15 s | active | Resistance III and projectile deflection for 10 s |
| 25 | Life-Force Absorption | `life_force_absorption` | mystic | 15 | 25 | 3 s | active | Drains health from the target to heal you |
| 26 | Magical Flight | `magical_flight` | mystic | 10 | 0 | 0 s | passive | Flight with a mystic particle trail |
| 27 | Reality Pulse | `reality_pulse` | mystic | 20 | 60 | 10 s | active | Massive pulse; with destruction enabled transmutes nearby stone — requires energy_pulse |
| 28 | Invisibility | `invisibility` | special | 3 | 0 | 0 s | toggle | Toggle true invisibility |
| 29 | Immortality | `immortality` | special | 25 | 0 | 0 s | passive | Fatal damage is cancelled and you are restored once per 60 s |
| 30 | Power Fusion | `power_fusion` | special | 25 | 30 | 5 s | fusion | Fire two compatible active powers together at 1.5x strength |

Energy regenerates over time; max 100, or unlimited with the rule. Passive powers apply real attribute modifiers such as attack damage, speed and armor. Toggles switch on and off. Actives use energy and have cooldowns.

## Controls
- **V** radial power wheel (8 slots, `/marvel power wheel <slot> <id>`) · **R** use the selected power · **K** Power Command Center.
- `/marvel power list|unlock|use|enable|disable|level <id>` · `/marvel effect unlock|toggle <effect>` (13 EffectDNA effects: strength, speed, resistance, regeneration, fire resistance, water breathing, night vision, invisibility, jump boost, slow falling, haste, absorption, luck; 2 cores per level).

## Power Fusion
`/marvel power fuse <a> <b>` fires two powers together at 1.5× strength. Fusion is validated:
- Power Fusion itself must be unlocked.
- Both powers must be different, unlocked, enabled and active-type (attack or shield).
- Fusing two destructive powers needs `destructivePowers` on.

## God Emperor Doom
Use the launcher's featured **BECOME GOD EMPEROR DOOM** button (it asks for confirmation first), `/marvel doom`, or say "Become God Emperor Doom". This:
- sets your identity to God Emperor Doom;
- switches the universe to God Emperor mode;
- unlocks every implemented power;
- enables unlimited energy, no cooldowns, invulnerability, unlimited flight and maximum strength (each can be turned off with `/marvel rule <name> false`);
- fills the power wheel with the God Emperor loadout;
- plays the skippable transformation cinematic.

## Universe rules
`/marvel rule <destructivePowers|unlimitedEnergy|cooldownsDisabled|invulnerable|unlimitedFlight|maxStrength|creativeInstantBuild|aiPowers|cinematics> <true|false>`.
Destructive powers never break blocks unless `destructivePowers` is on.

## Visual effects (HollywoodDNA)
Beams, rings, shockwaves, spheres, lightning, auras and titles are built from Minecraft particles and sounds. They are synchronised by the server, so every player sees them. Their density follows the performance preset (×0.25 on Potato to ×2 on Hollywood Ultra).
