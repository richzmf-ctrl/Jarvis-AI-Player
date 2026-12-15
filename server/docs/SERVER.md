# ZMF One Block Earth {{VERSION}} — Server pack for Minecraft Java Edition 26.4

This package contains the **ZMF One Block Earth datapack** and an optional resource pack. It does
**not** contain Minecraft: the official server must be downloaded from Mojang (the installers do
this for you and check its SHA-1).

## What the datapack does (server-authoritative)

- Void world with **one regenerating source block** at 0 100 0; the world spawn is on top of it.
- **14 progression phases** (primitive survival → modern civilization), each with its own block
  weights, loot-chest table and mob spawns. Phases advance by blocks broken and, where set, by a
  real crafting statistic (for example, phase 3 needs someone to have crafted a hoe).
- Opening sequence that guarantees wood, leaves (saplings) and dirt so five players can survive.
- **Void rescue** (players who fall are returned to the block) and a **drop catcher** (items that
  slip off the block are put back on top). Both are configurable.
- **Chronos Ages**: the `limited_crafting` game rule is turned on, and entering an age unlocks its
  clothing and coin recipes (and earlier ages' clothing). Later ages stay locked.
- **Clothing** (ZMF Wardrobe Through Time, vanilla tier): dyed garments with no armour value,
  crafted from wool and a collection marker item. They use the four armour slots.
- **Coins** (ZMF Economy Earth): minted only by crafting from metal nuggets and the currency's
  stamp item. There is no command or shop that creates money.

## Installing

Use `ZMF-OneBlockEarth-Windows-Installer.zip` or `ZMF-OneBlockEarth-Linux-Installer.zip`, or by hand:

1. Install Java 25+, download the official 26.4 `server.jar` from minecraft.net, accept the EULA.
2. Copy `server.properties.example` to `server.properties` (void world, whitelist on, online mode).
3. Create `world/datapacks/` and copy `datapack/zmf_one_block_earth` into it **before the first start**.
4. Start the server and `whitelist add` each player.

## Admin functions (operators only)

- `/function zmf:oneblock/status` — counters (players can use `/trigger zmf.status`).
- `/function zmf:admin/next_age` — advance the current track by one age.
- `/function zmf:era/advance_to {track:"regency",index:2,name:"Regency Era"}` — jump to an age.
- `/data merge storage zmf:config {auto_advance:0b}` — stop automatic age advancement.
- `/data merge storage zmf:config {void_rescue:0b}` — turn void rescue off.

## Hosting services

The datapack needs no mods or plugins, so it works on hosts that accept datapacks. Check your
host's rules before running AI players: some hosts limit bots or idle players, and ZMF MindCraft
does not work around those limits (it does not restart Aternos servers or keep them awake).
