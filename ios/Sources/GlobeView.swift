import SwiftUI
import MapKit

/// The 3D Earth: live markers for you and every AI player. Pick one and the camera dives in, then the feeds open.
struct GlobeView: View {
    @EnvironmentObject var client: DirectorClient
    let onArrive: (DSubject) -> Void
    let onSettings: () -> Void
    var onRecorder: () -> Void = {}

    @State private var position: MapCameraPosition = .camera(MapCamera(
        centerCoordinate: CLLocationCoordinate2D(latitude: 30, longitude: -60), distance: 24_000_000, heading: 0, pitch: 0))
    @State private var diving: DSubject?
    @State private var showList = true
    @State private var spin = true
    @State private var showAutopilot = false

    private var subjects: [DSubject] { client.state?.subjects ?? [] }

    var body: some View {
        ZStack(alignment: .bottom) {
            Map(position: $position) {
                ForEach(subjects) { s in
                    Annotation(s.name, coordinate: s.coordinate, anchor: .center) {
                        Marker3D(subject: s, selected: diving?.id == s.id)
                            .onTapGesture { dive(to: s) }
                    }
                }
            }
            .mapStyle(.imagery(elevation: .realistic))
            .ignoresSafeArea()

            VStack(spacing: 0) {
                header
                Spacer()
                if showList && diving == nil { chooser }
                if let d = diving { divingBanner(d) }
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $showAutopilot) { AutopilotView().environmentObject(client) }
        .task { await poll() }
        .task { await idleSpin() }
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(client.state?.series ?? "THE OMNIVERSE")
                    .font(.system(size: 18, weight: .black, design: .serif)).kerning(3)
                Text(client.state.map { "\($0.world) · \($0.subjects.count) live" } ?? (client.lastError ?? "Connecting…"))
                    .font(.caption).foregroundStyle(.white.opacity(0.7)).lineLimit(2)
            }
            Spacer()
            Button { onArrive(subjects.first(where: { $0.player }) ?? subjects.first ?? placeholder) } label: {
                Image(systemName: "square.grid.3x3.fill").font(.title3)
            }
            .disabled(subjects.isEmpty)
            Button(action: onRecorder) { Image(systemName: "record.circle").font(.title3) }
                .padding(.leading, 12)
            Button { showAutopilot = true } label: { Image(systemName: "steeringwheel").font(.title3) }
                .padding(.leading, 12)
            Button(action: onSettings) { Image(systemName: "gearshape.fill").font(.title3) }
                .padding(.leading, 12)
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
        .background(.ultraThinMaterial)
    }

    private var chooser: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                ForEach(subjects) { s in
                    Button { dive(to: s) } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack(spacing: 6) {
                                Circle().fill(s.player ? Color.white : s.tint).frame(width: 8, height: 8)
                                Text(s.name).font(.subheadline.bold()).lineLimit(1)
                            }
                            Text(s.player ? (s.behavior == "autopilot" ? "You · Autopilot" : "You") : (s.stasis ? "In stasis" : "\(s.feeling.isEmpty ? "Calm" : s.feeling) · \((s.activity ?? "").isEmpty ? s.behavior : s.activity!)"))
                                .font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                        }
                        .padding(.horizontal, 12).padding(.vertical, 9)
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
        }
        .padding(.bottom, 24)
    }

    private func divingBanner(_ s: DSubject) -> some View {
        HStack {
            ProgressView().tint(.white)
            Text("Going to \(s.name)…").font(.subheadline.bold())
        }
        .padding(14)
        .background(.ultraThinMaterial, in: Capsule())
        .padding(.bottom, 30)
    }

    private var placeholder: DSubject {
        DSubject(id: "", uuid: "", name: "", player: true, x: 0, y: 0, z: 0, dim: "", lat: 0, lon: 0,
                 feeling: "", feelingColor: "", behavior: "", stasis: false, color: "white",
                 activity: nil, realBody: nil, hotbar: nil)
    }

    private func dive(to s: DSubject) {
        guard diving == nil else { return }
        diving = s
        spin = false
        Task {
            // pull back to see the planet, swing over the target, then drop in close and tilt
            withAnimation(.easeInOut(duration: 1.6)) {
                position = .camera(MapCamera(centerCoordinate: s.coordinate, distance: 9_000_000, heading: 0, pitch: 0))
            }
            try? await Task.sleep(for: .milliseconds(1700))
            withAnimation(.easeIn(duration: 2.2)) {
                position = .camera(MapCamera(centerCoordinate: s.coordinate, distance: 40_000, heading: 20, pitch: 30))
            }
            try? await Task.sleep(for: .milliseconds(2300))
            withAnimation(.easeOut(duration: 1.6)) {
                position = .camera(MapCamera(centerCoordinate: s.coordinate, distance: 700, heading: 45, pitch: 65))
            }
            try? await Task.sleep(for: .milliseconds(1800))
            onArrive(s)
            try? await Task.sleep(for: .milliseconds(600))
            diving = nil
        }
    }

    private func poll() async {
        while !Task.isCancelled {
            await client.refresh()
            try? await Task.sleep(for: .seconds(3))
        }
    }

    /// Slowly turns the globe while you're choosing.
    private func idleSpin() async {
        var lon = -60.0
        while !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(60))
            guard spin, diving == nil else { continue }
            lon += 0.12
            if lon > 180 { lon -= 360 }
            position = .camera(MapCamera(centerCoordinate: CLLocationCoordinate2D(latitude: 30, longitude: lon),
                                         distance: 24_000_000, heading: 0, pitch: 0))
        }
    }
}

struct Marker3D: View {
    let subject: DSubject
    let selected: Bool
    @State private var pulse = false

    var body: some View {
        ZStack {
            Circle()
                .stroke(subject.player ? Color.white : subject.tint, lineWidth: 2)
                .frame(width: 34, height: 34)
                .scaleEffect(pulse ? 1.6 : 0.8)
                .opacity(pulse ? 0 : 0.9)
            Circle()
                .fill(subject.player ? Color.white : subject.tint)
                .frame(width: selected ? 18 : 13, height: selected ? 18 : 13)
                .overlay(Circle().stroke(.black.opacity(0.6), lineWidth: 1.5))
                .shadow(color: (subject.player ? Color.white : subject.tint).opacity(0.9), radius: 6)
        }
        .onAppear {
            withAnimation(.easeOut(duration: 1.6).repeatForever(autoreverses: false)) { pulse = true }
        }
    }
}
