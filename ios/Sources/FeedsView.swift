import SwiftUI

/// Every camera at once. The chosen character's cameras come first.
struct FeedsView: View {
    @EnvironmentObject var client: DirectorClient
    let focus: String?
    @Binding var path: [Route]
    @State private var frames: [String: UIImage] = [:]
    @State private var showRecord = false
    @State private var showAutopilot = false

    private var cameras: [DCamera] {
        let all = client.state?.cameras ?? []
        guard let focus else { return all }
        return all.filter { $0.subject == focus } + all.filter { $0.subject != focus }
    }

    private let columns = [GridItem(.adaptive(minimum: 165), spacing: 6)]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                directorBar
                LazyVGrid(columns: columns, spacing: 6) {
                    ForEach(cameras) { cam in
                        Button { path.append(.camera(cam.id)) } label: { tile(cam) }
                            .buttonStyle(.plain)
                    }
                }
                if cameras.isEmpty {
                    Text("No cameras yet. Turn on Director mode (or press F8 in Minecraft) and stand near some AI players.")
                        .font(.footnote).foregroundStyle(.secondary).padding()
                }
            }
            .padding(8)
        }
        .background(Color.black)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button { path.append(.liveCamera("grid", "All cameras")) } label: {
                        Label("Record live on iPhone", systemImage: "iphone")
                    }
                    Button { path.append(.studio) } label: { Label("Record my PC screen", systemImage: "display") }
                    Button { showRecord = true } label: { Label("Clip from earlier", systemImage: "clock.arrow.circlepath") }
                } label: { Label("Record", systemImage: "record.circle") }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button { showAutopilot = true } label: { Label("Autopilot", systemImage: "steeringwheel") }
            }
        }
        .sheet(isPresented: $showRecord) {
            RecordSheet(cameraId: "grid", title: "All cameras").environmentObject(client)
        }
        .sheet(isPresented: $showAutopilot) { AutopilotView().environmentObject(client) }
        .task { await poll() }
    }

    private var title: String {
        if let focus, let s = client.state?.subjects.first(where: { $0.id == focus }) { return s.name }
        return "All cameras"
    }

    private var directorBar: some View {
        HStack {
            Toggle(isOn: Binding(get: { client.state?.director ?? false },
                                 set: { v in Task { await client.setDirector(on: v) } })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Director mode").font(.subheadline.bold())
                    Text("Your PC cycles through every camera. Best while you're away.")
                        .font(.caption2).foregroundStyle(.secondary)
                }
            }
        }
        .padding(12)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12))
    }

    private func tile(_ cam: DCamera) -> some View {
        ZStack(alignment: .bottomLeading) {
            Group {
                if let img = frames[cam.id] {
                    Image(uiImage: img).resizable().aspectRatio(16 / 9, contentMode: .fill)
                } else {
                    Rectangle().fill(Color.white.opacity(0.05)).aspectRatio(16 / 9, contentMode: .fill)
                        .overlay(ProgressView())
                }
            }
            .clipped()
            LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .center, endPoint: .bottom)
            HStack(spacing: 5) {
                if client.state?.hold == cam.id { Circle().fill(.red).frame(width: 7, height: 7) }
                Text(cam.label).font(.caption.bold()).lineLimit(1)
                Spacer()
                Text(age(cam.last)).font(.caption2).foregroundStyle(.white.opacity(0.7))
            }
            .padding(6)
        }
        .clipShape(RoundedRectangle(cornerRadius: 8))
    }

    private func age(_ ms: Double) -> String {
        guard ms > 0 else { return "" }
        let s = Int(Date().timeIntervalSince1970 - ms / 1000)
        return s < 3 ? "live" : s < 60 ? "\(s)s" : "\(s / 60)m"
    }

    private func poll() async {
        while !Task.isCancelled {
            await client.refresh()
            for cam in cameras {
                if let img = await client.frame(cam.id) { frames[cam.id] = img }
            }
            try? await Task.sleep(for: .seconds(2))
        }
    }
}
