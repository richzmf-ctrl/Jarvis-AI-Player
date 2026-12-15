# Human players (Zachary and friends)

Humans join the same server with their own normal Minecraft client. ZMF never controls a human account.

- **Java Edition (PC/Mac/Linux):** connect to the server address as usual. Add your in-game name in
  **Settings → Human players** so the AI treats you as a person. Humans get priority replies and are
  never targeted by planning shortcuts.
- **Bedrock (phone, console, Windows):** the server owner can install
  [Geyser](https://geysermc.org/) (and optionally Floodgate) on the Java server. Bedrock players then
  join through Geyser's port. This is a server-side feature; ZMF has not tested it end to end.
- **Playing Minecraft on the same iPhone:** if you switch from ZMF MindCraft to the Minecraft app, iOS
  sends ZMF to the background. With the default setting, the AI players log out cleanly and come back
  when you return to ZMF. ZMF does not stay awake in the background (see
  [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md)). Running the AI on one device and playing on another
  (a PC, console or second phone) avoids this.
- AI players talk to humans in normal chat. They cannot use commands (`/`), cannot see your inventory
  or base unless they saw it in game or you told them, and cannot be given operator powers through ZMF.
