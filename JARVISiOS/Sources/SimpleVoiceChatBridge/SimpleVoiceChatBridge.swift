import Foundation

/// Simple Voice Chat integration status for V0.1.0.
///
/// Simple Voice Chat (by henkelmax) uses its own UDP protocol, negotiated through plugin channels
/// (`voicechat:*`) after the Minecraft login, with per-player secrets and Opus-encoded, AES-encrypted
/// audio packets. Implementing it natively requires an Opus codec build for iOS and protocol work that
/// is not part of this build. JARVIS therefore does NOT claim proximity voice inside Minecraft yet.
///
/// What IS implemented locally: per-player synthetic voices (VoiceEngine), on-device push-to-talk
/// transcription routed to AI players as commands, per-player volume, AI mute, mic mute, blocking,
/// and recording consent. Ordinary vanilla clients never receive Simple Voice Chat audio without
/// the Simple Voice Chat client mod (Java) or a voice bridge (Bedrock).
enum SimpleVoiceChatBridge {
    static let status = "Not yet implemented in V0.1.0"
    static let pluginChannelPrefix = "voicechat:"
    static let requirements = [
        "Server: Simple Voice Chat plugin/mod installed (UDP port 24454 open)",
        "Java players: Simple Voice Chat client mod",
        "Bedrock players: a compatible browser voice bridge",
        "JARVIS: Opus codec + SVC UDP protocol (planned)"
    ]
}
