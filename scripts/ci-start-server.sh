#!/usr/bin/env bash
# Starts a vanilla Minecraft Java 1.21.4 server (offline mode, flat, peaceful) for JARVIS integration tests.
# Running this workflow means you accept the Minecraft EULA: https://aka.ms/MinecraftEULA
set -euo pipefail
mkdir -p ci-server && cd ci-server
VERSION_URL=$(curl -fsSL https://piston-meta.mojang.com/mc/game/version_manifest_v2.json | jq -r '.versions[] | select(.id=="1.21.4") | .url')
SERVER_URL=$(curl -fsSL "$VERSION_URL" | jq -r '.downloads.server.url')
curl -fsSL -o server.jar "$SERVER_URL"
echo "eula=true" > eula.txt
cat > server.properties <<'PROPS'
online-mode=false
pause-when-empty-seconds=-1
enforce-secure-profile=false
level-type=minecraft\:flat
spawn-protection=0
view-distance=6
simulation-distance=4
difficulty=peaceful
spawn-monsters=false
motd=JARVIS CI Test Server
max-players=25
server-port=25565
PROPS
nohup java -Xmx2G -jar server.jar nogui > server.out 2>&1 &
for i in $(seq 1 150); do
  if grep -q "Done (" server.out; then break; fi
  sleep 2
done
grep "Done (" server.out || { tail -50 server.out; exit 1; }
