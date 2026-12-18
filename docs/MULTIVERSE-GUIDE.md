# ZMF Multiverse (V0.1.2 addon)

ZMF Multiverse is a **separate mod jar** (`ZMF-Multiverse-V0.1.2.jar`, id `zmf_multiverse`) that
is an addon to the Marvel AI runtime (`ZMF-Marvel-Runtime-V0.1.2.jar`). The launcher installs
both. Open the **Multiverse screen with U**, or use `/multiverse`.

## 1. Universes that exist before any decision

| Universe | Terrain | Native cast (original characters) |
|---|---|---|
| **Earth-Prime** | The real Earth at 1:1 (see section 2) | Maya Ortiz (hero), Dex Calloway (undecided), The Null (villain) |
| **Earth-Gifted** | Large-biome terrain | Headmistress Ilse Varga, Kai Tempest, Frostline (heroes), Ferrum (villain), Wisp (undecided) |
| **Earth-Frontier** | Amplified mountain terrain | Dr. Ren Aldous, Nova Aldous, Blaze Aldous, Granite (heroes), Overlord Kesh (villain) |
| **Sol Cosmos** | The Moon, Mars, plus Asterion and Kragg | - |

The casts are **new, original people**: they are not variants of the Avengers in your home
world. Earth-Gifted is *inspired by* mutant-academy stories, and Earth-Frontier is *inspired by*
cosmic-explorer family stories. All names are original. The first time you arrive in a universe,
its cast appears around you as real AI players. They use the same brain, the same powers engine
and the same rules as your home SMP, and they keep their own alignments and rivalries. They are
fictional AI simulations. The limit is five living AI players **per dimension**.

Travel: `/multiverse travel earth_gifted` (or `earth_frontier`, `earth_prime`, `home`).

## 2. Earth-Prime: the real Earth at 1:1

* **Terrain** comes from real elevation data: the open AWS/Mapzen "Terrarium" tiles. It has no
  account and no key. It is downloaded the first time an area generates, then cached in
  `zmf-multiverse/earth-cache/`.
  * 1 block = 1 metre, horizontally and vertically.
  * Oceans, ocean depth and coastlines are real.
  * The test run measured the following values from the downloaded data:
    * Everest summit 8,730 m
    * Dead Sea shore -412 m
    * Mariana Trench -10,446 m (from the coarser ocean tiles)
* **Buildings, roads and lakes** come from OpenStreetMap (© OpenStreetMap contributors, ODbL),
  fetched through the public Overpass API.
  * Buildings are extruded from their real footprints. The height comes from the OSM `height`
    or `building:levels` tags; otherwise a typical height is used. They get walls, windows,
    floors every 4 blocks and flat roofs.
  * Roads follow their real paths, with widths by road class.
* **Places:** `/multiverse earth new_york`, plus `london`, `paris`, `tokyo`, `sydney`, `rio`,
  `grand_canyon`, `everest`, `cairo` and `san_francisco`. Any coordinate works:
  `/multiverse earth 48.8584 2.2945`. F3 shows the latitude, longitude and real elevation.

Exact limits:

* **Vertical clipping.** A Minecraft dimension can be at most 4,064 blocks tall. With sea level at
  y=63, the dimension spans y=-511…2031:
  * Land above 1,968 m is flattened at y=2031 (high Alps, Himalaya, Andes, Denver is fine).
  * Ocean deeper than 574 m is floored at y=-511.
* **Projection.** The map is equirectangular and true 1:1 at 40° latitude (New York, Madrid,
  Beijing).
  * North–south distances are exact everywhere.
  * East–west distances are stretched toward the poles and shrunk toward the equator. The F3
    screen shows the factor.
  * The whole planet fits inside Minecraft's world: about 30.7 M × 20 M blocks.
* **Resolution.** Elevation tiles are about 3.7 m per pixel at 40°, interpolated.
* **Missing detail.** Trees, land cover and building interiors are not real data. Vanilla plains
  decoration adds grass and trees on grass. Big lakes and rivers drawn as OSM multipolygon
  relations are not drawn yet; only closed water ways are.
* **"2026".** The data is whatever OpenStreetMap and the elevation set contain when your device
  downloads them.
* **Offline.** Areas generated without a connection use gentle placeholder land, and those
  chunks stay that way. Delete the dimension folder `dimensions/zmf_multiverse/earth_prime` to
  regenerate them.
* **Untested parts.** The public Overpass server could not be reached from the test machine.
  Building and road generation was tested with a small synthetic OSM file (test M04). Live OSM
  download has **not** been tested.

## 3. Sol Cosmos: real planets, 1:1 surfaces, real gravity

| Planet | Universe | Gravity | 1:1 surface (world border) |
|---|---|---|---|
| The Moon | real | 0.165 g | 10,916 km around |
| Mars | real | 0.379 g | 21,297 km around |
| Asterion (crystal moon) | Earth-Gifted | 0.08 g | 2,639 km |
| Kragg (lava world) | Earth-Frontier | 1.35 g | 32,044 km |

* **Gravity.** It is the real Minecraft gravity attribute, scaled to the planet: you jump higher
  and fall slower on the Moon. Fall damage scales with it. Gravity resets when you leave.
* **Black sky.** The Moon and Asterion have a black sky with stars at night.
* **Reaching space** needs **Cosmic Flight** (earned with Power Cores), creative mode or
  operator rights: `/multiverse travel moon`.
* **Limits:**
  * The planets' surfaces are *procedural* (craters, dunes, lava seas), not real lunar or
    Martian elevation maps.
  * A world border cannot wrap around, so walking around a planet ends at the border instead of
    bringing you back.
  * Real distances between planets (384,400 km to the Moon, about 225 million km to Mars) are far
    larger than any Minecraft world, so travel is a jump between dimensions. There is no
    oxygen system yet.

## 4. Timelines that split on decisions

* **Offers.** When an AI player makes a life-defining decision (choosing the hero or villain
  path), chat offers **[Split the timeline: what if they had become a villain/hero?]**.
* **Splitting.** Clicking it saves the world and copies it into a new save next to it. In the
  copy, that character made the other choice. You can also split at any moment with
  `/multiverse split <your decision>`, or with **Split here** on the Multiverse screen.
* **Your world is safe.** The original world is never changed; only its list of children grows.
  Every branch records its parent, its decision and its depth (`/multiverse tree`).
* **Moving between timelines.** Enter any timeline of the same multiverse from the Multiverse
  screen. Each branch is also a normal world in the world list.
* **Storage limit.** Each branch is a full copy of the save, and a world can have at most 16
  branches.

## 5. Universe clones from servers ("download universe" engine)

* **Start:** `/zmfclone start <name> i-have-permission` while playing on a server **you own or
  have the owner's permission to copy**. Stop with `/zmfclone stop`.
* **What it records:** the blocks of every chunk your client receives, re-recorded every 10 s so
  later edits are kept, into `zmf-multiverse/captures/<name>/`.
* **What it never does:**
  * It never sends anything to the server and never moves you.
  * It never asks the server for extra chunks. **Only the areas you actually visit (within the
    server's view distance) are copied.** Downloading a server's "entire map" is therefore not
    possible, and the engine does not try.
  * It never captures without the confirmation word.
* **Not captured:** chest and container contents, sign text, entities and the server's
  plugins/rules. Your client never receives most of these.
* **Install:** `/multiverse clone import <name>` in a single-player world, then save, quit and
  reopen it. Then `/multiverse travel clone <name>`. Areas that were not captured are empty void.

Do not use this to copy servers whose rules forbid it. The permission confirmation is recorded in
the capture's `meta.json`.

## 6. Tests

`./gradlew :multiverse-addon:runMultiverseTest` runs the in-game acceptance suite (M01–M13) on a
desktop JVM. See TEST-REPORT.md for recorded results. No iPhone tests were performed.
