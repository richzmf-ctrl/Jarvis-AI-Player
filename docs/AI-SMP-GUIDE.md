# AI SMP Guide

An AI SMP is a normal Minecraft world (integrated server) where autonomous, player-like AI characters live beside you. They aren't villagers and they don't use Minecraft accounts. Each one is a server-side entity (`zmf_marvel:ai_player`) with:

- a real **36-slot inventory**: it picks items up, drops them on death, crafts and smelts;
- **hunger and saturation**: it eats the best food it carries, regenerates when fed and starves when not;
- **XP**: it collects experience and can convert it into Power Cores;
- **armor and tools**: it equips the best armor it has and selects the right tool for each block.

## Creating one
Launcher → **Create AI SMP**: choose a name, template, population, ascension mode, your hero, rules, and friends or family from your Character Creator library. Press **Create**. In Minecraft the Create World screen opens; the settings apply to that new world. Existing worlds are never changed.

| Template | Default cast | Notes |
|---|---|---|
| Original Survival SMP | 5 generated players | No heroes; powers off |
| Avengers SMP | Iron Man, Captain America, Thor, Hulk, Black Widow | Teammates |
| Friends and Family SMP | Your library characters, then generated players | |
| Superpowered Lifesteal SMP | Heroes in Cosmic mode | Rival relationships. **Heart-stealing rules aren't implemented in V0.1.1** |
| Villains SMP | Heroes in Enhanced mode | Rival relationships |
| God Emperor Doom SMP | Avengers cast | You start as God Emperor Doom |
| Custom Cinematic Universe | Your choice | |

Population presets: solo 0, small 2, standard 5, expanded 10. The cap is set by your Performance preset (3 on Potato, up to 12 on Hollywood Ultra).

## What AI players do (ZMF LivingPlayer AI)
Every few ticks each AI scores its options with a utility brain. Survival instincts come first, then progression and social goals, weighted by personality and by what has worked for it before (StrategyMemory).

| Objective | Behaviour |
|---|---|
| SURVIVE_EAT / HUNT_FOOD | Eats carried food; hunts animals and cooks meat when a furnace is available |
| RETREAT_HEAL / DEFEND | Backs off when hurt; fights hostile mobs with its best weapon and keeps away from creepers |
| PROTECT_ALLY | Helps friends, family and you when they are attacked |
| GATHER_WOOD → CRAFT_GEAR | Chops trees, crafts planks, sticks, a crafting table, then wooden, stone and iron tools |
| MINE_STONE / MINE_ORE / SMELT | Mines with real dig time, scans for remembered ores or digs staircases, smelts iron in a real furnace |
| BUILD_SHELTER / BUILD_HEADQUARTERS | Builds block by block from blueprints, substitutes materials and resumes unfinished projects after restarts |
| SOCIALIZE | Visits others, chats, shares food; relationships evolve (friend, best friend, rival, …) |
| EXPLORE | Wanders to new biomes and records discoveries |
| PURSUE_POWER | Converts XP into Power Cores and unlocks the cheapest affordable power (if AI powers are allowed) |

A **task watchdog** abandons stalled tasks, such as unreachable blocks, and blacklists targets that fail twice. AI players more than *simulation radius* blocks from every player pause to save CPU. The radius is 96–160 blocks depending on the preset.

## Talking to them
Type in chat, for example "Tony, follow me", "everyone build Stark Tower" or "protect my family". A deterministic intent parser turns your words into orders. An optional local llama.cpp model (Settings → Free local AI) can write their conversational replies. **Model output is only ever displayed as text and is never executed.**

Commands: `/marvel ai list`, `/marvel ai info <name>`, `/marvel ai add`, `/marvel ai addprofile <username>`, `/marvel ai order <name> <text>`, `/marvel ai hero <name> <hero>`, `/marvel observe <name>`, `/marvel collect <name>`.

## Persistence
Characters, memories (the last 300), relationships, strategy statistics, power progress, homes and unfinished projects are saved with the world in `zmf_marvel/universe.json`. Autosave runs every 5 minutes and on world save, with rotating backups. Closing and reopening the world brings them back. They respawn about 10 seconds after death and are told what happened.

## Not in V0.1.1
- Simulation while the world is closed (no offline catch-up).
- Voice chat and text-to-speech.
- Heart-stealing lifesteal rules.
