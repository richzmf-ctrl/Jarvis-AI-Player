# ZMF MindCraft V0.3.0 — One Block Universe: The Evolution of Existence

This is the **December 16, 2026 milestone** build. It is a regional test of the Universe vision, not the
whole of it: one playable planetary region (the Moon), one-to-one Earth patches, and the systems that
let a civilization grow on top of them. Everything listed as planned below is planned, not built.

## Artifacts

| File | What it is |
|---|---|
| `ZMFMindCraft-V0.3.0.ipa` | The iOS app, arm64, **unsigned**. It does not install on an iPhone until you sign it with your own Apple certificate and provisioning profile (docs/INSTALL.md). A `-signed` copy is included only if the repository owner configured signing secrets in GitHub. |
| `ZMF-OneBlockUniverse-26.4-Server.zip` | The ZMF datapack (One Block Earth + One Block Universe: Moon dimension, StarTravel, life support), resource pack, example `server.properties` with RCON settings, and the server guide. No Minecraft server jar. |
| `ZMF-OneBlockUniverse-26.4-Client.zip` | Client guide and the optional resource pack. The vanilla 26.4 client is enough. |
| `ZMF-OneBlockUniverse-MegaMod.jar` | Optional Fabric mod (resource-only) that carries the same datapack and resource pack for Fabric 26.4 servers and clients. Needs Fabric Loader and Fabric API. |
| `ZMF-CivilizationRuntime.exe` / `ZMF-CivilizationRuntime-Windows.zip` | The engine as a single Windows executable (Node single-executable application), for a PC that stays on. The zip adds the README and, when the official llama.cpp Windows build could be fetched, `llama-server`. |
| `ZMF-UniverseResourcePack.zip` | Original art (coins, banknotes, space items). Resource format 104. |
| `ZMF-EarthGeo-StarterData.zip` | Earth region blueprints at 1 block = 1 m with elevation attribution. |
| `ZMF-Cosmos-StarterCatalog.zip` | The solar-system catalog (20 bodies, data classes A–D, sources) and the Moon region definition. |
| `ZMF-Universe-Documentation.zip` | These docs, the server docs and the machine-readable test evidence. |
| `SHA256SUMS.txt` | Checksums of the files above. |

## What is new

**Preset.** ONE BLOCK UNIVERSE — SEASON 1 joins One Block Earth and Lifesteal. Creating it adds the five
founders' profiles (existing profiles are kept as you edited them) and a draft season; nothing launches
until you press Launch.

**Universal Chronos (speed).** Requested multipliers 0×, ¼×, ½×, 1×, 2×, 3×, 5×, 10×, 20×, 50×, 100× for
four subsystems: world ticks, construction pacing, AI deliberation and citizen schedules. Three modes:
Strict Survival (world up to 3×, builders at watchable pace), Engineering Survival (20× / 10×) and
Civilization Fast Forward (up to 100× requested). How it is kept honest:

- The world rate is applied with vanilla `/tick rate` over RCON, only on a server whose profile you
  marked as administered by you and whose RCON password is in the Keychain. Aternos has no RCON, so the
  world runs at normal speed there. AI players have no console access.
- The achieved rate is measured from the server's game clock and shown next to the request. If the
  server falls below 85 % three times in a row, the applied rate is lowered to what it reached; it steps
  back up after five comfortable samples.
- While a human player is online the world and construction are held at 1× (or the ¼× / ½× you choose),
  because Minecraft clients follow the server's tick rate.
- After a server crash or restart (vanilla resets `/tick rate`), the applied rate is sent again. A rate
  someone changes in the server console is adopted and shown, not overridden.
- Faster never creates anything: every placed block still comes from an inventory (tested at 10×).

**LifeDNA families and Civilization Citizens.** Founders (the AI accounts), humans and citizens are
counted separately. Households form only when every member agrees; AI players answer in game, humans in
the app. A household welcomes a child citizen only with a home that has a free bed (seen on the server)
and a food reserve taken from real stored food. Life stages follow server days (infant, child, teen,
adult, elder); children are students and never get dangerous work. Grown citizens can move out and start
their own household, so the family tree spans generations. Citizens have no account: when they must
answer a household proposal, the answer is derived from their traits and labelled as simulated. Tier A
citizens are vanilla mannequins (default skins, invulnerable) that count as rendered only after the
server confirms the entity; Tier B are saved records; Tier C is a head count. Founders are immortal by
default; a natural lifespan for citizens is opt-in.

**Cosmos and the Moon.** The atlas lists 20 bodies with NASA/JPL values, each marked class A (measured),
B (derived), C (modelled gameplay) or D (fiction). Only the Moon has a playable region: terrain generated
by the server on demand at 1 block = 1 m from the NASA mean radius, lunar gravity and oxygen with a
4-piece space suit. StarTravel launches need a pad built from inventory, a suit and propellant, and the
server moves the player. Colonies advance from Planned → Landed → Habitat → Settlement only on server
evidence (landing scores, a habitat an AI player inspected). Ion, fusion and warp travel are listed as
not available.

**Build While I'm at Work.** Choose hours, goals (gather, build, farm, sew, explore) and where it runs.
The Return Home report shows blocks placed, inventory changes, verified jobs, highlights and every
period without data, which is shown as a gap and credited with nothing.

**Windows runtime (Mode B).** `ZMF-CivilizationRuntime.exe` runs the same engine on a PC. It listens only
for the encrypted SecureLink protocol: a 32-byte pairing key (shown once as a `ZMF1-…` code), HKDF-SHA256
keys per connection, AES-256-GCM frames with strictly increasing counters, a rate limit on failed
handshakes. There is no unauthenticated endpoint. Inference runs in llama.cpp's `llama-server` on the
same PC (local only). The iPhone pairs with the code and then controls the PC's engine from every screen.

**App.** New Universe tab (civilization dashboard, universe map, speed, cosmos, families, Work Mode,
tailor studio, server tools, backups, home runtime). AI Players moved under More. The tailor studio
turns a prompt into a period-correct garment design (local model or keyword reader), has AI tailors sew
it on the server, saves outfits and syncs them to AI players (worn) and humans (delivered in game), and
runs the period shop with fictional currency.

**Safety and data.** V0.2.0 saves are backed up and migrated to schema 3 without losing anything. Backups
can be made any time. A restore needs explicit approval and the exact backup name; it refuses before
touching anything if either is missing, saves the current state as a `before-restore` backup first, and
reloads the engine on the restored files.

## Test status

See `docs/ACCEPTANCE_TESTS_V0.3.0.md` for each of tests 01–24, marked passed, failed or untested. The
server mechanics are tested against the official Minecraft Java 26.4 server with offline-mode test
clients. **No physical iPhone and no real Microsoft account were used.** The Windows executable was
built and self-tested on a GitHub Windows runner.

## Not in this release

- Interstellar travel, other planets' terrain, ion/fusion/warp drives, future ages beyond the catalog
  (planned; fictional where marked D).
- Citizens performing gameplay work themselves: they are mannequins and records. Only the five AI
  accounts act in the world.
- POV view through a citizen's eyes; clothing colours in the POV renderer.
- Running the Minecraft server on the iPhone (iOS has no Java runtime and suspends background apps).
