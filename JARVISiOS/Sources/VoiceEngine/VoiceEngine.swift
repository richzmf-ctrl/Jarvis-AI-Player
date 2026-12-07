import Foundation
import AVFoundation
import Speech

/// JARVIS PROXIMITY VOICE V1 — local voice layer.
/// • Text-to-speech: AVSpeechSynthesizer with on-device voices; each AI player gets a distinct voice/pitch/rate.
/// • Speech-to-text: SFSpeechRecognizer with `requiresOnDeviceRecognition = true` (no cloud).
/// • Simple Voice Chat network protocol: not implemented in V0.1.0 (see SimpleVoiceChatBridge).
@MainActor
final class VoiceEngine: NSObject, ObservableObject {
    static let shared = VoiceEngine()

    @Published private(set) var isListening = false
    @Published private(set) var transcript = ""
    @Published var errorMessage: String?
    @Published var aiMuted = false
    @Published var micMuted = false
    @Published var playerVolumes: [UUID: Float] = [:]
    @Published var blockedPlayers: Set<String> = []
    @Published private(set) var onDeviceAvailable = false

    private let synth = AVSpeechSynthesizer()
    private let audioEngine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-US"))

    private override init() {
        super.init()
        onDeviceAvailable = recognizer?.supportsOnDeviceRecognition ?? false
    }

    static var englishVoices: [AVSpeechSynthesisVoice] {
        AVSpeechSynthesisVoice.speechVoices().filter { $0.language.hasPrefix("en") }.sorted { $0.identifier < $1.identifier }
    }

    func voice(for profile: AIPlayerProfile) -> AVSpeechSynthesisVoice? {
        if let id = profile.voice.voiceIdentifier, let v = AVSpeechSynthesisVoice(identifier: id) { return v }
        let voices = Self.englishVoices
        guard !voices.isEmpty else { return AVSpeechSynthesisVoice(language: "en-US") }
        let idx = Int(profile.skinSeed % UInt64(voices.count))
        return voices[idx]
    }

    func speak(_ text: String, as profile: AIPlayerProfile) {
        guard !aiMuted else { return }
        let u = AVSpeechUtterance(string: text)
        u.voice = voice(for: profile)
        u.pitchMultiplier = max(0.5, min(2.0, profile.voice.pitch))
        u.rate = max(AVSpeechUtteranceMinimumSpeechRate, min(AVSpeechUtteranceMaximumSpeechRate, profile.voice.rate))
        u.volume = playerVolumes[profile.id] ?? 1.0
        synth.speak(u)
    }

    func stopSpeaking() { synth.stopSpeaking(at: .immediate) }

    func requestPermissions() async -> Bool {
        let speech: Bool = await withCheckedContinuation { c in
            SFSpeechRecognizer.requestAuthorization { c.resume(returning: $0 == .authorized) }
        }
        let mic: Bool = await withCheckedContinuation { c in
            AVAudioApplication.requestRecordPermission { c.resume(returning: $0) }
        }
        return speech && mic
    }

    /// Push-to-talk: starts on-device transcription. `onFinal` receives the final transcript.
    func startListening(onFinal: @escaping (String) -> Void) {
        guard !micMuted else { errorMessage = "Microphone is muted."; return }
        guard let recognizer, recognizer.isAvailable else { errorMessage = "Speech recognition unavailable."; return }
        guard recognizer.supportsOnDeviceRecognition else {
            errorMessage = "On-device speech recognition isn't available for English on this device; JARVIS will not send audio to the cloud."
            return
        }
        stopListening()
        transcript = ""
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
            try session.setActive(true, options: .notifyOthersOnDeactivation)
            let req = SFSpeechAudioBufferRecognitionRequest()
            req.requiresOnDeviceRecognition = true
            req.shouldReportPartialResults = true
            request = req
            let input = audioEngine.inputNode
            let format = input.outputFormat(forBus: 0)
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in req.append(buffer) }
            audioEngine.prepare()
            try audioEngine.start()
            isListening = true
            task = recognizer.recognitionTask(with: req) { [weak self] result, error in
                let text = result?.bestTranscription.formattedString
                let isFinal = result?.isFinal ?? false
                Task { @MainActor in
                    guard let self else { return }
                    if let text { self.transcript = text }
                    if isFinal, let text { onFinal(text); self.stopListening() }
                    if error != nil { self.stopListening() }
                }
            }
        } catch {
            errorMessage = error.localizedDescription
            stopListening()
        }
    }

    /// Ends push-to-talk; the recognizer delivers the final result.
    func finishListening() {
        guard isListening else { return }
        audioEngine.stop()
        audioEngine.inputNode.removeTap(onBus: 0)
        request?.endAudio()
    }

    func stopListening() {
        if audioEngine.isRunning {
            audioEngine.stop()
            audioEngine.inputNode.removeTap(onBus: 0)
        }
        request?.endAudio()
        task?.cancel()
        task = nil
        request = nil
        isListening = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}
