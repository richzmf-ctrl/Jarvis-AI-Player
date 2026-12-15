# Vendored MindCraft source

These files are copied unmodified from https://github.com/mindcraft-bots/mindcraft at commit
`a678dd2a9a63a701b5b6de41af6f2fc021310947` (MIT License, Copyright (c) 2024 Kolby Nottingham; see LICENSE):

| File | Upstream path |
|---|---|
| src/agent/library/skills.js | src/agent/library/skills.js |
| src/agent/library/world.js | src/agent/library/world.js |
| src/agent/library/mobs.js | src/agent/library/mobs.js |
| src/utils/mcdata.js | src/utils/mcdata.js |
| src/utils/tick.js | src/utils/tick.js |
| src/agent/settings.js | src/agent/settings.js |

`settings.js` at this folder's root is a ZMF shim (MindCraft's skills import the project-root settings).
The dependency patches in `engine/patches/` come from MindCraft's `patches/` directory; the mineflayer
patch was rebased onto the pinned Minecraft 26.4 mineflayer fork (one import line).
