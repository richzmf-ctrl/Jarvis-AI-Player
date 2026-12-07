import SwiftUI

struct PlayersView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @State private var error: String?

    var body: some View {
        List {
            Section {
                Text("\(store.players.count)/\(JARVISLimits.maxSavedPlayers) saved AI players").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(store.players) { p in
                NavigationLink { PlayerDetailView(profileID: p.id) } label: { PlayerRow(profile: p) }
            }
            .onDelete { idx in
                for i in idx {
                    let p = store.players[i]
                    agents.stop(p.id)
                    store.delete(p)
                }
            }
        }
        .navigationTitle("AI Players")
        .jarvisBackground()
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    NavigationLink { PlayerEditorView(profile: nil) } label: { Label("Create AI player", systemImage: "person.badge.plus") }
                    Button {
                        do { try store.save(PlayerRandomizer.make(existing: store.players)) } catch { self.error = error.localizedDescription }
                    } label: { Label("Randomize new player", systemImage: "dice.fill") }
                } label: { Image(systemName: "plus.circle.fill") }
                .disabled(!store.canAddPlayer)
            }
        }
        .alert("AI Players", isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })) {
            Button("OK") { error = nil }
        } message: { Text(error ?? "") }
        .overlay {
            if store.players.isEmpty {
                ContentUnavailableView("No AI players yet", systemImage: "person.3",
                                       description: Text("Tap + to create or randomize up to 20 JARVIS AI players."))
            }
        }
    }
}

struct PlayerRow: View {
    let profile: AIPlayerProfile
    @EnvironmentObject var agents: AgentManager
    var body: some View {
        HStack(spacing: 12) {
            SkinFaceView(profile: profile)
            VStack(alignment: .leading, spacing: 2) {
                Text(profile.displayName).font(.headline)
                Text("\(profile.username) · \(profile.preset.title)").font(.caption).foregroundStyle(.secondary)
                if let s = agents.snapshots[profile.id], agents.isActive(profile.id) {
                    Text("\(s.status) · \(s.activity)").font(.caption2).foregroundStyle(JTheme.cyan).lineLimit(1)
                }
            }
            Spacer()
            Image(systemName: profile.preset.icon).foregroundStyle(JTheme.cyan)
        }
    }
}

struct PlayerDetailView: View {
    let profileID: UUID
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @State private var chat = ""
    @State private var memories: [Memory] = []
    @State private var relationships: [Relationship] = []
    @State private var share: ShareItem?

    var body: some View {
        if let p = store.player(profileID) {
            List {
                Section {
                    HStack(spacing: 16) {
                        SkinFaceView(profile: p, size: 72)
                        VStack(alignment: .leading) {
                            Text(p.displayName).font(.title2.bold())
                            Text(p.preset.title).foregroundStyle(JTheme.cyan)
                            Text("\(p.pronouns) · age \(p.fictionalAge) · \(p.skillLevel.rawValue.capitalized)").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    Text(p.preset.summary).font(.callout)
                }
                controls(p)
                if let s = agents.snapshots[p.id], agents.isActive(p.id) {
                    Section("Live") {
                        LabeledContent("Status", value: s.status)
                        LabeledContent("Activity", value: s.activity)
                        LabeledContent("Health / Food", value: "\(Int(s.health))/20 · \(s.food)/20")
                        LabeledContent("Position", value: "\(Int(s.position.x)), \(Int(s.position.y)), \(Int(s.position.z))")
                        NavigationLink("Open live POV monitor") { LiveMonitorView(profileID: p.id) }
                        HStack {
                            TextField("Say in chat as \(p.firstName)…", text: $chat)
                            Button("Send") { agents.say(p.id, chat); chat = "" }.disabled(chat.isEmpty)
                        }
                    }
                }
                Section("Traits") {
                    traitRow("Humor", p.traits.humor); traitRow("Loyalty", p.traits.loyalty); traitRow("Creativity", p.traits.creativity)
                    traitRow("Leadership", p.traits.leadership); traitRow("Risk tolerance", p.traits.riskTolerance)
                    traitRow("Social confidence", p.traits.socialConfidence); traitRow("Combat ability", p.traits.combatAbility)
                }
                Section("Profile") {
                    LabeledContent("Favorite activities", value: p.favoriteActivities.joined(separator: ", "))
                    LabeledContent("Building style", value: p.buildingStyle)
                    LabeledContent("Preferred biome", value: p.preferredBiome)
                    LabeledContent("Favorite blocks", value: p.favoriteBlocks.joined(separator: ", "))
                    LabeledContent("YouTube style", value: p.youtubeStyle)
                    LabeledContent("Goals", value: p.personalGoals.joined(separator: "; "))
                    LabeledContent("Routine", value: p.dailyRoutine)
                    LabeledContent("Schedule", value: "\(p.schedule.mode.title) · \(p.schedule.startHour):00–\(p.schedule.endHour):00")
                    LabeledContent("Episodes", value: "\(p.episodeCount)")
                }
                Section("Friendships & rivalries (\(relationships.count))") {
                    ForEach(relationships) { r in
                        LabeledContent(r.other, value: "\(r.label) · \(String(format: "%+.2f", r.affinity)) · \(r.interactions) interactions")
                    }
                }
                Section("Memories (\(memories.count) most recent)") {
                    ForEach(memories) { m in
                        VStack(alignment: .leading) {
                            Text(m.text).font(.callout)
                            Text("\(m.kind.rawValue) · \(m.created.formatted(date: .abbreviated, time: .shortened))\(m.server.map { " · \($0)" } ?? "")")
                                .font(.caption2).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle(p.firstName)
            .jarvisBackground()
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink("Edit") { PlayerEditorView(profile: p) }
                }
            }
            .task(id: agents.snapshots[p.id]?.decisions ?? 0) {
                memories = MemoryStore.shared.recent(p.id, limit: 60)
                relationships = MemoryStore.shared.relationships(p.id)
            }
            .sheet(item: $share) { ShareSheet(items: $0.urls) }
        } else {
            ContentUnavailableView("Player not found", systemImage: "person.slash")
        }
    }

    @ViewBuilder private func controls(_ p: AIPlayerProfile) -> some View {
        let active = agents.isActive(p.id)
        let snap = agents.snapshots[p.id]
        Section("Controls") {
            if !active {
                Button { agents.start(p) } label: { Label("Join now", systemImage: "play.fill") }
                Button { agents.start(p, record: true) } label: { Label("Join & record", systemImage: "record.circle") }
            } else {
                Button(role: .destructive) { agents.stop(p.id) } label: { Label("Leave now", systemImage: "stop.fill") }
                Button { agents.setPaused(p.id, snap?.activity != "paused by you") } label: {
                    Label(snap?.activity == "paused by you" ? "Resume AI" : "Pause AI", systemImage: "pause.circle")
                }
                Button { agents.followOwner(p.id) } label: { Label("Follow me", systemImage: "figure.walk") }
                if snap?.recording == true {
                    Button { agents.stopRecording(p.id) } label: { Label("Finish recording", systemImage: "stop.circle") }
                } else {
                    Button { agents.startRecording(p.id) } label: { Label("Begin recording", systemImage: "record.circle") }
                }
            }
            Picker("Availability", selection: Binding(get: { p.schedule.mode }, set: { m in
                var c = p; c.schedule.mode = m; try? store.save(c)
            })) {
                ForEach(ScheduleMode.allCases) { Text($0.title).tag($0) }
            }
            Button { if let u = SkinStore.exportURL(for: p) { share = ShareItem(urls: [u]) } } label: {
                Label("Export skin PNG", systemImage: "square.and.arrow.up")
            }
        }
    }

    private func traitRow(_ name: String, _ v: Double) -> some View {
        HStack {
            Text(name).frame(width: 130, alignment: .leading)
            ProgressView(value: v).tint(JTheme.cyan)
            Text("\(Int(v * 100))").font(.caption.monospacedDigit()).frame(width: 32)
        }
    }
}

struct PlayerEditorView: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var p: AIPlayerProfile
    @State private var error: String?
    private let isNew: Bool
    @State private var activitiesText = ""
    @State private var blocksText = ""
    @State private var goalsText = ""

    @MainActor init(profile: AIPlayerProfile?) {
        let initial = profile ?? PlayerRandomizer.make(existing: AppStore.shared.players)
        _p = State(initialValue: initial)
        isNew = profile == nil
        _activitiesText = State(initialValue: initial.favoriteActivities.joined(separator: ", "))
        _blocksText = State(initialValue: initial.favoriteBlocks.joined(separator: ", "))
        _goalsText = State(initialValue: initial.personalGoals.joined(separator: "; "))
    }

    var body: some View {
        Form {
            Section {
                HStack {
                    SkinFaceView(profile: p, size: 64)
                    VStack(alignment: .leading) {
                        Text(p.displayName).font(.headline)
                        Button {
                            let r = PlayerRandomizer.make(existing: store.players.filter { $0.id != p.id })
                            let keepID = p.id
                            p = r; p.id = keepID
                            activitiesText = r.favoriteActivities.joined(separator: ", ")
                            blocksText = r.favoriteBlocks.joined(separator: ", ")
                            goalsText = r.personalGoals.joined(separator: "; ")
                        } label: { Label("Randomize everything", systemImage: "dice.fill") }
                    }
                }
            }
            Section("Identity") {
                TextField("First name", text: $p.firstName)
                TextField("Minecraft username (3–16, A-Z 0-9 _)", text: $p.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                TextField("Nickname", text: $p.nickname)
                Stepper("Fictional age: \(p.fictionalAge)", value: $p.fictionalAge, in: 8...99)
                Picker("Pronouns", selection: $p.pronouns) { ForEach(PlayerRandomizer.pronouns, id: \.self) { Text($0) } }
            }
            Section("Personality") {
                Picker("Preset", selection: $p.preset) {
                    ForEach(PersonalityPreset.allCases) { Label($0.title, systemImage: $0.icon).tag($0) }
                }
                Text(p.preset.summary).font(.caption).foregroundStyle(.secondary)
                slider("Humor", $p.traits.humor); slider("Loyalty", $p.traits.loyalty); slider("Creativity", $p.traits.creativity)
                slider("Leadership", $p.traits.leadership); slider("Risk tolerance", $p.traits.riskTolerance)
                slider("Social confidence", $p.traits.socialConfidence); slider("Combat ability", $p.traits.combatAbility)
                Picker("Gameplay skill", selection: $p.skillLevel) { ForEach(SkillLevel.allCases) { Text($0.rawValue.capitalized).tag($0) } }
            }
            Section("Preferences") {
                TextField("Favorite activities (comma separated)", text: $activitiesText)
                TextField("Favorite building style", text: $p.buildingStyle)
                Picker("Preferred biome", selection: $p.preferredBiome) { ForEach(PlayerRandomizer.biomes, id: \.self) { Text($0) } }
                TextField("Favorite blocks (comma separated)", text: $blocksText)
                Picker("YouTube presentation", selection: $p.youtubeStyle) { ForEach(PlayerRandomizer.ytStyles, id: \.self) { Text($0) } }
                TextField("Personal goals (; separated)", text: $goalsText)
                TextField("Daily routine", text: $p.dailyRoutine, axis: .vertical)
            }
            Section("Voice") {
                Picker("Voice style", selection: $p.voice.styleName) { ForEach(["Bright", "Warm", "Calm", "Excited", "Deep"], id: \.self) { Text($0) } }
                VStack(alignment: .leading) { Text("Pitch \(String(format: "%.2f", p.voice.pitch))"); Slider(value: $p.voice.pitch, in: 0.5...2.0) }
                VStack(alignment: .leading) { Text("Rate \(String(format: "%.2f", p.voice.rate))"); Slider(value: $p.voice.rate, in: 0.3...0.65) }
                Button { VoiceEngine.shared.speak("Hi, I'm \(p.firstName). \(p.preset.summary)", as: p) } label: { Label("Preview voice", systemImage: "speaker.wave.2.fill") }
            }
            Section("Skin") {
                Picker("Body format", selection: $p.skinModel) { ForEach(SkinModel.allCases) { Text($0.title).tag($0) } }
                Picker("Active outfit", selection: $p.activeOutfit) { ForEach(OutfitKind.allCases) { Text($0.title).tag($0) } }
                Button { p.skinSeed = UInt64.random(in: 1...UInt64.max) } label: { Label("New procedural skin", systemImage: "wand.and.stars") }
            }
            Section("Online availability") {
                Picker("Mode", selection: $p.schedule.mode) { ForEach(ScheduleMode.allCases) { Text($0.title).tag($0) } }
                Stepper("From \(p.schedule.startHour):00", value: $p.schedule.startHour, in: 0...23)
                Stepper("Until \(p.schedule.endHour):00", value: $p.schedule.endHour, in: 0...23)
                Stepper("Typical session: \(p.schedule.averageSessionMinutes) min", value: $p.schedule.averageSessionMinutes, in: 5...240, step: 5)
                slider("Randomness", $p.schedule.randomness)
                Text("Schedules only run while JARVIS is open in the foreground; iOS suspends network play in the background.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle(isNew ? "Create AI Player" : "Edit \(p.firstName)")
        .jarvisBackground()
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    p.favoriteActivities = split(activitiesText, ",")
                    p.favoriteBlocks = split(blocksText, ",")
                    p.personalGoals = split(goalsText, ";")
                    do { try store.save(p); dismiss() } catch { self.error = error.localizedDescription }
                }
            }
        }
        .alert("Can't save", isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })) {
            Button("OK") { error = nil }
        } message: { Text(error ?? "") }
    }

    private func split(_ s: String, _ sep: Character) -> [String] {
        s.split(separator: sep).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }

    private func slider(_ name: String, _ v: Binding<Double>) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("\(name): \(Int(v.wrappedValue * 100))").font(.caption)
            Slider(value: v, in: 0...1)
        }
    }
}
