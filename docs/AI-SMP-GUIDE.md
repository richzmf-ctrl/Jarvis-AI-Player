# AI SMP Guide — V0.1.1

An AI SMP is your single-player world with **five AI players** living in it at the same time. Each one is a real entity in the world (`zmf_marvel:ai_player`) with its own body, inventory, hunger, health, experience, memory and relationships. All of this is computed by the mod on your device. There is no server, account or subscription, and no language model output is ever run as code: chat is mapped to a fixed set of validated orders.

## Starting one

Menu (**M**) → **Create AI SMP**, then pick a preset:

| Preset | Cast | Starting powers | Mode |
|---|---|---|---|
| Original Survival SMP | Ava Stone, Leo Hart, Mia Cruz, Noah Reed, Zoe Park | none | 1× |
| Avengers SMP | Iron Man, Captain America, Thor, Hulk, Black Widow | each hero's suggested powers | 5× |
| Friends and Family SMP | your own characters from the Character Creator (at most 5) | none | 1× |
| Superpowered Lifesteal SMP | the survivors | yes | 25× — killing an AI character takes one of its hearts, dying costs one (AI characters only) |
| Villains SMP | Vex, Morrow, Kestrel, Grimm, Nyx (original villains, rival relationships) | yes | 5× |
| God Emperor Doom SMP | the Avengers; you start as God Emperor Doom | everything implemented | God Emperor (asks for confirmation) |
| Custom Cinematic Universe | Hawkeye, Falcon, War Machine, Ava Stone, Leo Hart | yes | 5× |

A world holds one SMP at a time. **Dismiss all** (AI Players page) removes the AI players from the world. Their profiles are moved to an archive folder (`characters-archived-<time>`), never deleted. Starting an SMP never replaces or deletes an existing world.

## What the AI players actually do

Every second, each AI picks a goal from its needs and its personality: hunger, health, danger, tools, night, home, the people near it, and recent failures. It then does the work with the same rules as a player:

* **Gather**: walks to trees and stone and breaks them at survival speed. Blocks drop only when the correct tool is used.
* **Craft**: sticks, crafting table, wooden and stone pickaxe/axe/sword, and furnace, using vanilla recipe costs taken from its own inventory.
* **Food**: eats from its inventory, harvests ripe crops and berries, and hunts animals.
* **Shelter**: builds a 5×5 cabin (walls, doorway, roof = 55 blocks) from blocks it carries, then remembers it as home.
* **Fight / flee**: fights hostile mobs in melee and with powers the AI is allowed to use. It retreats when its health is low.
* **Explore, follow, stay, socialize**: small talk is based on its real state (what it holds, what it is doing, how hungry it is).
* **Recovery**: a failed task (no tree reachable, path blocked, stuck) is reported in chat. The AI then cools down on that goal and tries something else. If it dies, it drops its items and respawns about 5 seconds later.

The AI players only act while the game is running in the foreground. On iOS nothing happens while the app is suspended.

## Talking to them

Type in normal chat. Name a character (`Thor, follow me`) or address everyone (`everyone`, `team`, `avengers`):

| Say | Order |
|---|---|
| follow / come here | follow you |
| protect / guard / help me | stay close and fight what threatens you |
| stay / wait / stop / hold on | stay in place |
| wood / chop / trees | gather wood |
| mine / stone / cobble | mine stone |
| build / house / shelter / base | build a shelter |
| hungry / hunt / find food / farm | find food |
| status / how are you | report health, food, items and current goal |
| free / carry on / cancel | back to their own goals |
| give me … | hand over matching items it really has |

The replies are written from the character's real state and personality. Lines are also written to `zmf-ai/speech.jsonl`. The iOS launcher reads them aloud with on-device voices, using the character's voice pitch and rate.

## Characters, personality and relationships

* **Character Creator** (menu): name, age, skin, personality text, interests, appearance, relation to you, ambition, alignment, voice pitch, starting power, and 12 traits (friendliness, courage, ambition, loyalty, curiosity, humor, creativity, patience, independence, competitiveness, cooperation, cautiousness). Invalid profiles are rejected with the reason.
* If you mark a character as inspired by a real person, it is always shown as **"(AI simulation)"**. It is a fictional character. Nothing it says represents that person's real thoughts or feelings. Use reference photos only with the person's consent. Voice cloning is not available in V0.1.1: characters speak with the built-in device voices (pitch and rate adjustable), and a profile asking for a cloned voice is rejected.
* Relationships (affinity –100…100 plus a relationship type such as friend, sibling or rival) change through shared fights, gifts, help and harm. They are saved with the world.
* **Character Collection** lists every character you created or met, with deaths, kills, and blocks mined/placed (`zmf-ai/collection.json`).

## Watching

* **AI Players** page: health, food, activity, inventory count, and Follow / Stay / Free / Watch.
* **Cinematic Observer**: the camera follows an AI player, with a letterbox and title card. Press **M** or Esc to return.
* **Universe History** records real events only: joins, deaths, builds, crafts, sacrifices, unlocks, mode changes and switches.

## Multiplayer

The runtime works on a server where it is installed. Each real player has their own Power Cores, unlocks and loadouts. Only the world owner (single-player) or an operator can start or dismiss an SMP, change progression modes or enable God Emperor Mode. The mod never grants itself permissions and never runs server commands for you.

## Known limits (V0.1.1)

* The AI players use vanilla skins (Steve, Alex, Ari, Efe, Kai, Makena, Noor, Sunny, Zuri). Custom PNG skins and hero suit textures are not included yet.
* Crafting covers the tools listed above. No iron tools, armour, smelting, farming replant, enchanting or Nether travel for AI players yet. (The LivingPlayer AI that drives *your* player does more; see COMPATIBILITY.md.)
* Pathfinding is local. AI players can get stuck in complex caves and will then report it and choose another goal.
* At most 5 AI players per world.
