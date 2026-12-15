# Microsoft account sign-in

ZMF MindCraft signs AI players in the same way other third-party Minecraft clients do: with Microsoft
OAuth device-code flow → Xbox Live → Minecraft services. It uses `prismarine-auth`.

- You type your password only on Microsoft's page (`microsoft.com/link`). The app never sees or stores it.
- The resulting tokens are stored only in the **iOS Keychain** (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
  The engine reads and writes them through the host bridge, and only under keys that start with `zmf.auth.`.
- After sign-in, the engine checks that the account owns Minecraft Java Edition and has a Java profile.
  Accounts without it are refused.
- The same Minecraft UUID cannot be added twice. Every AI player needs its own account.
- Expired sessions are detected (*Verify*). Use *Sign in again*, which must return the same account.
- The IPA contains no credentials, client secrets or tokens.

## Client registration (required for the recommended mode)

Microsoft now requires third-party apps that use Minecraft services to have an approved Azure
application. ZMF does not ship a shared client ID. To use your own:

1. In the Microsoft Entra admin centre, register an application. Choose *Personal Microsoft accounts*
   and **Allow public client flows: Yes**. No client secret is needed.
2. Ask Microsoft for Minecraft services access for that application. Without this, the final
   Minecraft login step is refused. This is a Microsoft policy, and ZMF cannot work around it.
3. Copy the *Application (client) ID* into **Settings → Microsoft sign-in**.

## Upstream Prismarine client (optional)

The *Upstream Prismarine client* option uses the public client ID that the open-source Prismarine
libraries use by default. It is not a ZMF registration. Microsoft may limit or block it at any time,
and you choose to use it at your own discretion.
