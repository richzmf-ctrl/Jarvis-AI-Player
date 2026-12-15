# Installing ZMF MindCraft V0.1.0

## 1. Get the IPA

Every CI run of `.github/workflows/build-ios.yml` uploads the artifact **ZMFMindCraft-V0.1.0-ipa**.
It contains `dist/ZMFMindCraft-V0.1.0.ipa` and `reports/BUILD_REPORT.md`. The IPA is **unsigned**: iOS
will not install it until it is signed with your identity.

## 2. Sign it

Pick one of these:

- **Sideloading tool (free Apple ID).** Tools such as AltStore or Sideloadly re-sign the IPA with your
  Apple ID. Free accounts give 7-day certificates, after which you must sign again.
- **Your Apple Developer account.** In Xcode, open the generated project, set your team, and
  run on your device. Or re-sign the IPA yourself.
- **CI signing with GitHub Secrets.** Add these repository secrets. The workflow then also uploads a
  signed IPA in `dist/signed/`:
  - `IOS_CERTIFICATE_P12_BASE64`: your Apple Development or Distribution certificate (.p12), base64-encoded.
  - `IOS_CERTIFICATE_PASSWORD`: its password.
  - `IOS_PROVISIONING_PROFILE_BASE64`: a provisioning profile for `com.zmftechnologies.mindcraft`
    (or change the bundle ID in `ios/project.yml`) that includes your device.

Never commit certificates, private keys, profiles or tokens to the repository.

## 3. First launch

1. **Model Manager**: import a GGUF model from Files, or download one of the listed models after
   accepting its licence. Start with a 1–1.5B Q4 model. Without a model, players run on the rule-based
   planner and do not chat.
2. **Settings → Microsoft sign-in**: enter your Azure application (client) ID. See
   [MICROSOFT_AUTH.md](MICROSOFT_AUTH.md).
3. **Microsoft Accounts**: add one Minecraft Java account per AI player. Assign each to a player.
4. **Servers**: add the server, confirm that the owner and host permit AI players, then press *Save & test*.
5. **SMP Seasons**: create LIFESTEAL SMP — SEASON 1, then press *Launch season*.

## Requirements

- iPhone with iOS 17 or later; 8 GB RAM recommended (iPhone 15 Pro / 16 Pro class). The target device
  is the iPhone 16 Pro; no device testing has been done yet (see [PERFORMANCE.md](PERFORMANCE.md)).
- About 1–3 GB of free space for a model, plus about 250 MB for the app.
- A Minecraft Java Edition server reachable from the phone, running 26.4 or a version listed in
  [COMPATIBILITY.md](COMPATIBILITY.md), with `online-mode=true`.
