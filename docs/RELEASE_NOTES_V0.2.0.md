# ZMF MindCraft V0.2.0 — One Block Earth: The Evolution of Humanity

## Artifacts

| File | What it is |
|---|---|
| `ZMFMindCraft-V0.2.0.ipa` | The iOS app, arm64, **unsigned** (sign it yourself: docs/INSTALL.md). A `-signed` copy is included only if the repository owner configured signing secrets. |
| `ZMF-OneBlockEarth-26.4-Server.zip` | The One Block Earth datapack, optional resource pack, example `server.properties` and setup guide. No Minecraft server jar. |
| `ZMF-OneBlockEarth-26.4-Client.zip` | Client guide and the optional resource pack. Players use the vanilla 26.4 client; no mod is needed. |
| `ZMF-OneBlockEarth-ResourcePack.zip` | Original coin and banknote art (resource format 104). Optional. |
| `ZMF-OneBlockEarth-Windows-Installer.zip` / `-Linux-Installer.zip` | Download the official server from Mojang (SHA-1 checked), ask you to accept the EULA, write a void-world `server.properties`, install the datapack. |
| `ZMF-OneBlockEarth-Blueprints.zip` | Farm blueprints and the ten Earth region blueprints (1 block = 1 m, elevation attribution included). |
| `ZMF-OneBlockEarth-HistoricalCatalog.zip` | Ages, tracks, clothing and currencies, with a readable catalogue. |
| `SHA256SUMS.txt` | Checksums of the files above. |

## What is new

- ONE BLOCK EARTH — SEASON 1: regenerating source block, 14 phases, void rescue, ages of history with
  era-gated recipes, all in a vanilla datapack on the server.
- InfiniteHarvest: how every item can be obtained in this preset, computed from the official 26.4 data.
- ResourceIQ: team stock from real inventories, reservations, shortages, a 7-step missing-resource check
  and a job board whose jobs are completed only on server evidence.
- Farms built from inventory and marked operational only after they produce.
- EarthBuilder: ten real regions, strict survival construction with a build ledger, milestones.
- Clothing through time, fictional currencies minted from real metal, elections and laws, the Chronicle.
- iOS: Earth tab (globe, regions, timeline, encyclopedia, farms, resources, economy, civilization,
  wardrobe, chronicle, population) and POV profiles (Eco, Balanced, Quality, Cinematic).
- V0.1.0 saves are backed up and migrated; the Lifesteal season is unchanged.

## Test status

See `docs/ACCEPTANCE_TESTS_V0.2.0.md`. In short: the server mechanics are tested against the official
26.4 server with five bot clients in offline mode (no Microsoft accounts in CI). The app is compiled and
simulator-tested. **No physical iPhone and no real Microsoft account were used.**
