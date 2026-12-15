import SwiftUI
import SceneKit

struct SceneKitView: UIViewRepresentable {
    let renderer: POVRenderer
    var fps = 30
    var showStats = false
    func makeUIView(context: Context) -> SCNView {
        let v = SCNView()
        v.scene = renderer.scene
        v.pointOfView = renderer.cameraNode
        v.antialiasingMode = .multisampling2X
        v.preferredFramesPerSecond = fps
        v.showsStatistics = showStats
        v.rendersContinuously = true
        v.backgroundColor = .black
        return v
    }
    func updateUIView(_ v: SCNView, context: Context) {
        if v.pointOfView !== renderer.cameraNode { v.pointOfView = renderer.cameraNode }
        if v.preferredFramesPerSecond != fps { v.preferredFramesPerSecond = fps }
        if v.showsStatistics != showStats { v.showsStatistics = showStats }
    }
}

struct LivePOVView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var pov: POVRenderer
    @EnvironmentObject var recorder: RecordingStudio
    @State private var selected: String?
    @State private var radius = 20.0
    @State private var dirty = true
    @State private var lastMeshAt = Date.distantPast
    @State private var meshError: String?
    @State private var profile: JSONValue = .null
    @State private var showStats = false

    var online: [JSONValue] {
        model.players.filter { ["spawned"].contains(model.clientStates[$0["id"].string ?? ""]?["state"].string ?? "") }
    }

    var body: some View {
        VStack(spacing: 0) {
            Picker("Player", selection: $selected) {
                Text("Select a player").tag(String?.none)
                ForEach(model.players, id: \.self) { p in
                    Text(p["characterName"].text).tag(p["id"].string)
                }
            }.pickerStyle(.menu).padding(.horizontal)
            ZStack(alignment: .topLeading) {
                SceneKitView(renderer: pov, fps: profile["targetFps"].int ?? 30, showStats: showStats).ignoresSafeArea(edges: .horizontal)
                hud
                if selected == nil || pov.meshOrigin == nil {
                    VStack(spacing: 8) {
                        Image(systemName: "eye.slash").font(.largeTitle)
                        Text(selected == nil ? "Choose an AI player to watch." : (meshError ?? "Waiting for this player's world data…"))
                            .multilineTextAlignment(.center)
                        Text("The view is drawn only from blocks and entities this player's client received from the server.")
                            .font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
                    }.padding().frame(maxWidth: .infinity, maxHeight: .infinity).background(.black.opacity(0.6))
                }
            }
            controls
        }
        .navigationTitle("Live POV")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            model.povFrameHandler = { [weak pov] f in pov?.applyFrame(f) }
            model.povBlockHandler = { _ in dirty = true }
            if selected == nil { selected = online.first?["id"].string }
        }
        .onChange(of: selected) { _, id in
            pov.reset()
            dirty = true
            Task { await model.call("pov.select", ["playerId": JSONValue(id)]) }
        }
        .task(id: selected) { await meshLoop() }
        .task(id: model.settings["povProfile"]) { await loadProfile() }
    }

    /// Applies the selected POV profile (Settings): view distance and target frame rate.
    private func loadProfile() async {
        guard let r = await model.call("pov.profiles") else { return }
        let p = r["profiles"][r["selected"].string ?? "BALANCED"]
        profile = p
        if let m = p["meshRadius"].double { radius = m; dirty = true }
    }

    private var hud: some View {
        let c = pov.camera
        return VStack(alignment: .leading, spacing: 4) {
            if !c.isNull {
                HStack(spacing: 10) {
                    Label("\(Int(c["health"].double ?? 0))", systemImage: "heart.fill").foregroundStyle(.red)
                    Label("\(c["food"].int ?? 0)", systemImage: "fork.knife").foregroundStyle(.orange)
                    Text(c["dimension"].text).foregroundStyle(.secondary)
                }.font(.caption.bold())
                Text(String(format: "XYZ %.1f / %.1f / %.1f", c["x"].double ?? 0, (c["y"].double ?? 0) - 1.62, c["z"].double ?? 0)).font(.caption2.monospaced())
                if let id = selected, let a = model.agentStatus[id] {
                    Text(a["action"]["name"].string.map { "Doing: \($0)" } ?? "Idle").font(.caption2)
                    if let t = a["lastDecision"]["thought"].string { Text("“\(t)”").font(.caption2).italic().lineLimit(2) }
                }
                HStack(spacing: 3) {
                    ForEach(0..<9, id: \.self) { i in
                        let item = c["hotbar"][i].string
                        Text(item.map { String($0.replacingOccurrences(of: "_", with: " ").prefix(6)) } ?? "")
                            .font(.system(size: 8)).frame(width: 34, height: 30)
                            .background(i == c["quickBarSlot"].int ? Color.white.opacity(0.35) : Color.black.opacity(0.4))
                            .border(Color.white.opacity(0.3))
                    }
                }
            }
        }.padding(8).foregroundStyle(.white)
    }

    private var controls: some View {
        VStack(spacing: 6) {
            HStack {
                Text("View distance \(Int(radius))").font(.caption)
                Slider(value: $radius, in: 8...40, step: 4, onEditingChanged: { _ in dirty = true })
            }
            HStack {
                Text("\(pov.blockCount) blocks · \(pov.faceCount) faces · \(pov.entityCount) entities").font(.caption2).foregroundStyle(.secondary)
                Spacer()
                Toggle("FPS", isOn: $showStats).toggleStyle(.button).font(.caption2)
                if let at = pov.lastFrameAt { Text("frame \(at.formatted(date: .omitted, time: .standard))").font(.caption2).foregroundStyle(.secondary) }
            }
            HStack {
                Button { dirty = true } label: { Label("Refresh world", systemImage: "arrow.clockwise") }.buttonStyle(.bordered)
                Spacer()
                if recorder.isRecording {
                    AsyncButton(role: .destructive, action: stopRecording) { Label(String(format: "Stop %.0fs", recorder.elapsed), systemImage: "stop.circle.fill") }
                        .buttonStyle(.borderedProminent).tint(.red)
                } else {
                    AsyncButton(action: startRecording) { Label("Record", systemImage: "record.circle") }
                        .buttonStyle(.bordered).disabled(selected == nil || pov.meshOrigin == nil)
                }
            }
            Text("\(profile["name"].string ?? "Balanced") profile, target \(profile["targetFps"].text) fps (a target, not a guarantee; FPS shows the measured rate). Blocks use ZMF's flat colour palette; Mojang textures are not included. In-app resource-pack textures: not available in V0.2.0.")
                .font(.caption2).foregroundStyle(.secondary)
        }.padding()
    }

    /// Re-fetches the visible block mesh when the player moves away from the mesh origin or blocks change.
    private func meshLoop() async {
        guard let id = selected else { return }
        while !Task.isCancelled {
            let c = pov.camera
            var needs = dirty || pov.meshOrigin == nil
            if let o = pov.meshOrigin, let x = c["x"].double, let y = c["y"].double, let z = c["z"].double {
                let d = max(abs(x - Double(o.x)), abs(z - Double(o.z)), abs(y - Double(o.y)))
                if d > max(4, radius / 4) { needs = true }
            }
            if needs && Date().timeIntervalSince(lastMeshAt) > 0.8 {
                dirty = false
                lastMeshAt = Date()
                do {
                    let mesh = try await model.bridge.call("pov.mesh", ["playerId": .string(id), "radius": JSONValue(Int(radius))], timeout: 20)
                    let t0 = Date()
                    let built = await Task.detached(priority: .userInitiated) { POVRenderer.build(mesh: mesh) }.value
                    if let built, selected == id { pov.apply(built, buildMs: Date().timeIntervalSince(t0) * 1000); meshError = nil }
                    if pov.camera.isNull, let f = try? await model.bridge.call("pov.frame", ["playerId": .string(id)]) { pov.applyFrame(f, animated: false) }
                } catch {
                    meshError = error.localizedDescription
                }
            }
            try? await Task.sleep(nanoseconds: 400_000_000)
        }
    }

    private func startRecording() async {
        guard let id = selected else { return }
        let name = model.playerName(id)
        let r = await model.call("recording.start", ["playerId": .string(id)])
        recorder.start(renderer: pov, player: name, playerId: id, seasonId: model.activeSeason?["id"].string, replayFile: r?["replayFile"].string) { [weak model, weak pov] in
            guard let pov else { return [] }
            let c = pov.camera
            var lines = ["ZMF MindCraft · \(name) POV", "♥ \(Int(c["health"].double ?? 0))  🍖 \(c["food"].int ?? 0)  \(c["dimension"].text)"]
            if let a = model?.agentStatus[id]?["action"]["name"].string { lines.append("Doing: \(a)") }
            return lines
        }
    }

    private func stopRecording() async {
        await recorder.stop()
        await model.call("recording.stop")
    }
}
