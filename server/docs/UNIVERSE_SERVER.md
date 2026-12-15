# ZMF One Block Universe {{VERSION}} — Server pack for Minecraft Java Edition 26.4

ONE BLOCK UNIVERSE — SEASON 1 runs on the same datapack as One Block Earth (`zmf_one_block_earth`):
the One Block, the ages, clothing, coins and Earth construction are unchanged, and V0.3.0 adds the
universe layer. It does **not** contain Minecraft; download the official 26.4 server from Mojang.

## What V0.3.0 adds (all vanilla commands, recipes and worldgen)

- **The Moon** (`zmf:moon`): a regional test region with modelled terrain (accuracy class C:
  NASA radius and gravity, procedural regolith terrain, not real lunar topography). Players there
  get lunar gravity (gravity attribute × 0.165) and an oxygen meter. Habitats: standing on a copper
  grate (air vent) under a roof refills oxygen — a ZMF gameplay rule, not an airtightness model.
- **StarTravel**: a launch pad (lodestone ringed by eight iron blocks), a four-piece space suit
  and rocket propellant crafted from gunpowder and coal blocks (a ZMF recipe). `/trigger zmf.launch
  set 1` from the pad checks everything, consumes fuel, and lands the player at the Tranquility
  landing site; `set 2` returns from a pad on the Moon. Transit is accelerated (10 s, not 75 hours).
- **Future ages** (tech 28–37) are fictional and unlocked by milestones, e.g. a recorded Moon landing.

## Getting to the Moon

Spaceflight is locked until the Space Age is researched. For a test session an operator can run
`/function zmf:universe/enable_test_access` (and `disable_test_access` to lock it again).

## Speed control (Universal Chronos) and citizens

The ZMF app's speed controller and Civilization Citizens need **RCON on a server you administer**:
set `enable-rcon=true`, `rcon.port` and a strong `rcon.password` in `server.properties`, keep the
RCON port closed to the internet, and enter the password in the app (it is kept in the iPhone
Keychain or the runtime's encrypted store). Speed is applied with the vanilla `/tick rate` command;
while any human player is online the app holds the world at 1×.

## Hosting services

Aternos and similar free hosts do not offer RCON: speed control and citizens are unavailable there,
and the app never tries to work around a host's limits or keep a server artificially online.

## Fabric servers

`ZMF-OneBlockUniverse-MegaMod.jar` contains the same data and resources as a Fabric mod (no code).
Put it in `mods/` with Fabric API instead of using the datapack — never both.
