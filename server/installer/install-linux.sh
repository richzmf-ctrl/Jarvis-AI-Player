#!/usr/bin/env bash
# ZMF One Block Earth - server installer for Linux (Minecraft Java Edition 26.4).
#
# Downloads the OFFICIAL Minecraft server from Mojang (it is never bundled), verifies its SHA-1,
# asks you to accept the Minecraft EULA, writes a void-world server.properties and installs the
# ZMF One Block Earth datapack. It does not install system packages, open firewall ports, or set
# up automatic restarts.
#
#   ./install-linux.sh [--dir ./zmf-oneblock-earth] [--port 25565] [--memory 4G] [--accept-eula]
#                      [--offline-lan-test]   (testing only: offline mode, bound to 127.0.0.1)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
DIR="./zmf-oneblock-earth"; PORT=25565; MEM=4G; ACCEPT=0; OFFLINE_TEST=0; MCVER=26.4
while [ $# -gt 0 ]; do
  case "$1" in
    --dir) DIR="$2"; shift 2;; --port) PORT="$2"; shift 2;; --memory) MEM="$2"; shift 2;;
    --accept-eula) ACCEPT=1; shift;; --offline-lan-test) OFFLINE_TEST=1; shift;;
    -h|--help) sed -n '2,12p' "$0"; exit 0;; *) echo "unknown option $1" >&2; exit 2;;
  esac
done
say() { printf '\033[1;33m[ZMF]\033[0m %s\n' "$*"; }
die() { printf '\033[1;31m[ZMF] %s\033[0m\n' "$*" >&2; exit 1; }

# 1. Java 25 or newer (Minecraft 26.4 requirement).
JAVA="${JAVA:-java}"
command -v "$JAVA" >/dev/null 2>&1 || die "Java not found. Install Java 25 or newer (for example: sudo apt install openjdk-25-jre-headless, or https://adoptium.net) and run again."
JV=$("$JAVA" -version 2>&1 | grep -oE 'version "[0-9]+' | grep -oE '[0-9]+$' || echo 0)
[ "$JV" -ge 25 ] || die "Java $JV found; Minecraft $MCVER needs Java 25 or newer. Set JAVA=/path/to/java25 or install it."
command -v curl >/dev/null || die "curl is required."
command -v sha1sum >/dev/null || die "sha1sum is required."

# 2. Minecraft EULA.
if [ "$ACCEPT" != 1 ]; then
  echo "Running a Minecraft server requires accepting the Minecraft End User License Agreement:"
  echo "  https://aka.ms/MinecraftEULA"
  read -r -p "Do you accept the Minecraft EULA? [y/N] " ans
  case "$ans" in y|Y|yes|YES) ;; *) die "EULA not accepted - nothing installed.";; esac
fi

mkdir -p "$DIR" && cd "$DIR"
# 3. Official server jar from Mojang's launcher manifest, verified by SHA-1.
say "Looking up Minecraft $MCVER in Mojang's version manifest..."
MANIFEST=$(curl -fsSL https://piston-meta.mojang.com/mc/game/version_manifest_v2.json | tr -d '\n ')
VURL=$(printf '%s' "$MANIFEST" | grep -oE "\{\"id\":\"$MCVER\",[^}]*\}" | grep -oE '"url":"[^"]+"' | head -1 | cut -d'"' -f4)
[ -n "$VURL" ] || die "Minecraft $MCVER is not in Mojang's manifest."
VJSON=$(curl -fsSL "$VURL" | tr -d '\n ')
SERVER=$(printf '%s' "$VJSON" | grep -oE '"server":\{[^}]*\}')
SURL=$(printf '%s' "$SERVER" | grep -oE '"url":"[^"]+"' | cut -d'"' -f4)
SSHA=$(printf '%s' "$SERVER" | grep -oE '"sha1":"[^"]+"' | cut -d'"' -f4)
if [ ! -f server.jar ] || [ "$(sha1sum server.jar | cut -d' ' -f1)" != "$SSHA" ]; then
  say "Downloading the official server jar..."
  curl -fsSL "$SURL" -o server.jar.part && mv server.jar.part server.jar
fi
[ "$(sha1sum server.jar | cut -d' ' -f1)" = "$SSHA" ] || die "SHA-1 check failed for server.jar"
echo "eula=true" > eula.txt

# 4. server.properties (kept if it already exists).
if [ ! -f server.properties ]; then
  ONLINE=true; IP=""
  if [ "$OFFLINE_TEST" = 1 ]; then ONLINE=false; IP=127.0.0.1; say "TEST MODE: offline, loopback only. Never use this for a real server."; fi
  cat > server.properties <<PROPS
motd=ZMF One Block Earth (Minecraft $MCVER)
online-mode=$ONLINE
server-ip=$IP
server-port=$PORT
level-type=minecraft\:flat
generator-settings={"layers"\:[{"block"\:"minecraft\:air","height"\:1}],"biome"\:"minecraft\:the_void"}
spawn-protection=0
white-list=true
enforce-whitelist=true
max-players=32
difficulty=normal
view-distance=8
simulation-distance=6
PROPS
else
  say "Keeping your existing server.properties."
fi

# 5. Datapack (back up the world before replacing an older ZMF datapack).
SRC="$HERE/datapack/zmf_one_block_earth"
[ -d "$SRC" ] || SRC="$HERE/../dist/datapack/zmf_one_block_earth"
[ -d "$SRC" ] || die "ZMF datapack not found next to the installer."
if [ -d world/datapacks/zmf_one_block_earth ]; then
  B="backups/world-$(date +%Y%m%d-%H%M%S).tar.gz"; mkdir -p backups
  say "Backing up the world to $B before updating the datapack..."; tar -czf "$B" world
  rm -rf world/datapacks/zmf_one_block_earth
fi
mkdir -p world/datapacks && cp -r "$SRC" world/datapacks/
if [ -d "$HERE/resourcepack" ]; then mkdir -p resourcepack && cp -r "$HERE/resourcepack/." resourcepack/; fi

cat > start.sh <<START
#!/usr/bin/env bash
cd "\$(dirname "\$0")"
exec "$JAVA" -Xmx$MEM -jar server.jar nogui
START
chmod +x start.sh
say "Installed in $(pwd)"
cat <<NEXT

Next steps
  1. Start the server:            ./start.sh
  2. Allow each player (the five AI accounts and your own) in the server console:
       whitelist add <MinecraftName>
  3. In ZMF MindCraft, add this server with the address of this machine and port $PORT,
     and confirm that you own it and allow AI players on it.
  4. Optional: give players the resource pack in resourcepack/ (coin icons), or serve it with
     the resource-pack setting in server.properties.
The server does not restart itself and is not kept awake by the app.
NEXT
