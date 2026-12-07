import SwiftUI

struct VoiceChatView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @StateObject private var voice = VoiceEngine.shared
    @State private var log: [String] = []
    @State private var permitted = false

    var body: some View {
        List {
            Section("Push-to-talk to your AI players") {
                if !store.voiceConsent {
                    Toggle("I consent to on-device processing of my microphone audio", isOn: $store.voiceConsent)
                    Text("Audio never leaves the iPhone. JARVIS does not record other players' conversations.").font(.caption).foregroundStyle(.secondary)
                } else {
                    Text(voice.isListening ? "Listening… \(voice.transcript)" : "Hold the button and say e.g. “Ava, follow me” or “everyone explore”.")
                        .font(.callout)
                    Text(voice.onDeviceAvailable ? "On-device recognition available" : "On-device recognition unavailable on this device")
                        .font(.caption2).foregroundStyle(voice.onDeviceAvailable ? .green : .red)
                    Button {} label: {
                        Label(voice.isListening ? "Release to send" : "Hold to talk", systemImage: "mic.fill").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .simultaneousGesture(DragGesture(minimumDistance: 0)
                        .onChanged { _ in
                            if !voice.isListening {
                                Task {
                                    if !permitted { permitted = await voice.requestPermissions() }
                                    if permitted { voice.startListening(onFinal: route) }
                                }
                            }
                        }
                        .onEnded { _ in voice.finishListening() })
                    Toggle("Mute microphone", isOn: $voice.micMuted)
                }
                if let e = voice.errorMessage { Text(e).font(.caption).foregroundStyle(.red) }
                ForEach(log.reversed(), id: \.self) { Text($0).font(.caption.monospaced()) }
            }
            Section("AI voices") {
                Toggle("Speak AI chat aloud on this iPhone", isOn: $store.speakAloud)
                Toggle("Mute all AI voices", isOn: $voice.aiMuted)
                ForEach(store.players) { p in
                    VStack(alignment: .leading) {
                        HStack {
                            Text(p.firstName)
                            Spacer()
                            Button { voice.speak("Hey, it's \(p.firstName)!", as: p) } label: { Image(systemName: "speaker.wave.2.fill") }
                        }
                        Slider(value: Binding(get: { Double(voice.playerVolumes[p.id] ?? 1) }, set: { voice.playerVolumes[p.id] = Float($0) }), in: 0...1)
                    }
                }
            }
            Section("Simple Voice Chat (in-game proximity voice)") {
                StateBadge(state: .notImplemented)
                ForEach(SimpleVoiceChatBridge.requirements, id: \.self) { Text("• \($0)").font(.caption) }
                Text("Ordinary vanilla clients never receive Simple Voice Chat audio without the SVC client mod (Java) or a voice bridge (Bedrock).")
                    .font(.caption2).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Voice Chat")
        .jarvisBackground()
    }

    /// Routes a transcript to the AI players it addresses (by name) or to all of them.
    private func route(_ text: String) {
        let lower = text.lowercased()
        let owner = store.ownerName.isEmpty ? "Owner" : store.ownerName
        var targets = agents.activeIDs.filter { id in
            guard let p = store.player(id) else { return false }
            return lower.contains(p.firstName.lowercased()) || lower.contains(p.username.lowercased())
        }
        if targets.isEmpty && (lower.contains("everyone") || lower.contains("all") || lower.contains("jarvis")) { targets = agents.activeIDs }
        log.append("You: \(text) → \(targets.compactMap { store.player($0)?.firstName }.joined(separator: ", "))")
        for id in targets { agents.voiceCommand(id, from: owner, text: text) }
        if targets.isEmpty { log.append("No online AI player was named.") }
    }
}
