ZMF Civilization Runtime (Windows home runtime, Mode B)
=======================================================

What it is
  The ZMF engine running headless on this PC so your AI players can keep playing while your
  iPhone is locked or away. You control it from the ZMF MindCraft app (Settings > Home runtime).
  It plays only on servers you configure, with the Microsoft accounts you sign in from the app.

Start
  1. Keep this folder together: ZMF-CivilizationRuntime.exe loads the engine from app\engine.
  2. Run ZMF-CivilizationRuntime.exe. On first start it prints a pairing code (ZMF1-...).
     Enter that code once in the iPhone app. Keep it private: it is the key to this runtime.
     ZMF-CivilizationRuntime.exe --show-pairing prints it again.
  3. Local AI: start llama-server (llama.cpp) on the same PC with a GGUF model you have chosen, e.g.
       llama\llama-server.exe -m C:\models\your-model.gguf --host 127.0.0.1 --port 8080
     (llama\ is included when the build found the official llama.cpp Windows CPU release; otherwise
     download it from github.com/ggml-org/llama.cpp/releases). No model is included. The runtime
     only talks to a model server on 127.0.0.1; nothing is sent to cloud AI services.

Network and security
  - Listens on port 47615 (change with --listen 0.0.0.0:PORT). Every message is encrypted and
    authenticated with your pairing key (AES-256-GCM, HKDF-SHA256 keys); there is no open endpoint.
  - Do not forward this port to the internet. Outside your home, use a private VPN to your network.
  - Secrets (Microsoft tokens, RCON passwords) are encrypted on disk in
    %LOCALAPPDATA%\ZMF\CivilizationRuntime\secrets with a local key file. They are protected by your
    Windows user account's file permissions, not by Windows DPAPI.
  - The executable is not code-signed; Windows SmartScreen may warn on first start.

Limits
  It runs only while this PC is awake and the runtime is open. Speed control and citizens need
  RCON on a server you administer. Aternos does not offer RCON and its servers stop when empty;
  ZMF never keeps a server online artificially.

Self-test
  ZMF-CivilizationRuntime.exe --selftest
