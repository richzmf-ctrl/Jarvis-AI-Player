import SwiftUI

/// One camera, big. "Show on PC" keeps the PC on this camera so it updates about twice a second.
struct CameraView: View {
    @EnvironmentObject var client: DirectorClient
    let cameraId: String
    @Binding var path: [Route]
    @State private var image: UIImage?
    @State private var showRecord = false

    private var cam: DCamera? { client.state?.cameras.first { $0.id == cameraId } }
    private var subject: DSubject? { client.state?.subjects.first { $0.id == cam?.subject } }
    private var holding: Bool { client.state?.hold == cameraId }

    var body: some View {
        VStack(spacing: 14) {
            ZStack {
                if let image {
                    Image(uiImage: image).resizable().aspectRatio(contentMode: .fit)
                } else {
                    Rectangle().fill(Color.white.opacity(0.05)).aspectRatio(16 / 9, contentMode: .fit).overlay(ProgressView())
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 10))

            if let s = subject, !s.player {
                HStack {
                    Circle().fill(Color.minecraft(s.feelingColor)).frame(width: 10, height: 10)
                    Text(s.stasis ? "In stasis" : "\(s.feeling.isEmpty ? "Calm" : s.feeling) · \((s.activity ?? "").isEmpty ? s.behavior : s.activity!)")
                        .font(.subheadline)
                    Spacer()
                    if s.realBody == true {
                        Menu {
                            ForEach(["Get diamonds", "Get iron", "Mine stone", "Gather wood", "Explore", "Stay here"], id: \.self) { g in
                                Button(g) { Task { await client.assign(subject: s.id, goal: g) } }
                            }
                            if let me = client.state?.subjects.first(where: { $0.player }) {
                                Button("Follow \(me.name)") { Task { await client.assign(subject: s.id, goal: "follow \(me.name)") } }
                            }
                        } label: { Label("Give a goal", systemImage: "flag.checkered") }
                    }
                }
            }

            HStack(spacing: 10) {
                Button {
                    Task { await client.setDirector(hold: holding ? "" : cameraId) }
                } label: {
                    Label(holding ? "Release PC" : "Show on PC", systemImage: holding ? "pause.circle" : "dot.radiowaves.left.and.right")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                Menu {
                    Button { path.append(.liveCamera(cameraId, cam?.label ?? "Camera")) } label: {
                        Label("Record live on iPhone", systemImage: "iphone")
                    }
                    Button { showRecord = true } label: {
                        Label("Clip from earlier", systemImage: "clock.arrow.circlepath")
                    }
                } label: {
                    Label("Record", systemImage: "record.circle").frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }
            if let s = subject {
                Button { path.append(.builds(s.id)) } label: {
                    Label("Builds around \(s.name) in 3D", systemImage: "cube.transparent").frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }
            Spacer()
        }
        .padding()
        .background(Color.black)
        .navigationTitle(cam?.label ?? "Camera")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showRecord) {
            RecordSheet(cameraId: cameraId, title: cam?.label ?? "Camera").environmentObject(client)
        }
        .task {
            while !Task.isCancelled {
                if let img = await client.frame(cameraId) { image = img }
                await client.refresh()
                try? await Task.sleep(for: .milliseconds(holding ? 600 : 1500))
            }
        }
    }
}
