# ZMF One Block Earth {{VERSION}} — Server installer

- **Windows 10/11**: double-click `install-windows.cmd` (or run `install-windows.ps1` in PowerShell).
- **Linux**: `./install-linux.sh` (needs bash, curl, sha1sum).

Both installers: check for Java 25+, ask you to accept the Minecraft EULA, download the official
26.4 server from Mojang and verify its SHA-1, write a void-world `server.properties` (online mode,
whitelist on), back up the world before updating an existing ZMF datapack, install the datapack and
write a start script. They do not install Java, change firewall rules, or create services that
restart the server automatically.

Options: `--dir/-Dir`, `--port/-Port`, `--memory/-Memory`, `--accept-eula/-AcceptEula`.
`--offline-lan-test/-OfflineLanTest` exists only for automated tests: it binds to 127.0.0.1 in
offline mode and must never be used for a real server.

Tested: the Linux installer on Ubuntu 24.04 (real Mojang download, server started with the
datapack). The Windows installer was run with PowerShell 7 on Linux; it has not yet been run on
Windows itself.
