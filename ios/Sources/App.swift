import SwiftUI

@main
struct ZMFDirectorApp: App {
    @StateObject private var client = DirectorClient()
    @StateObject private var recorder = RecorderClient()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(client)
                .environmentObject(recorder)
                .preferredColorScheme(.dark)
                .tint(Color(red: 0.4, green: 1.0, blue: 0.6))
        }
    }
}

enum Route: Hashable {
    case feeds(focus: String?)
    case camera(String)
    case builds(String)
    case studio
    case liveCamera(String, String)
}

struct RootView: View {
    @EnvironmentObject var client: DirectorClient
    @EnvironmentObject var recorder: RecorderClient
    @AppStorage("recorderOnly") private var recorderOnly = false
    @State private var phase: Phase = .title
    @State private var path: [Route] = []

    enum Phase { case title, connect, globe, studio }

    var body: some View {
        ZStack {
            switch phase {
            case .title:
                TitleSequenceView(series: client.state?.series ?? "THE OMNIVERSE",
                                  subtitle: client.state?.subtitle ?? "Celestial Genesis") {
                    withAnimation(.easeInOut(duration: 0.8)) {
                        if recorderOnly && recorder.configured { phase = .studio }
                        else { phase = client.configured ? .globe : .connect }
                    }
                }
                .task { if client.configured && !recorderOnly { await client.refresh() } }
            case .connect:
                ConnectView(onConnected: {
                    recorderOnly = false
                    withAnimation { phase = .globe }
                }, onRecorderOnly: {
                    recorderOnly = true
                    withAnimation { phase = .studio }
                })
            case .globe:
                NavigationStack(path: $path) {
                    GlobeView(onArrive: { subject in path.append(.feeds(focus: subject.id)) },
                              onSettings: { withAnimation { phase = .connect } },
                              onRecorder: { path.append(.studio) })
                        .navigationDestination(for: Route.self) { route in
                            switch route {
                            case .feeds(let focus): FeedsView(focus: focus, path: $path)
                            case .camera(let id): CameraView(cameraId: id, path: $path)
                            case .builds(let subject): BuildsView(subjectId: subject)
                            case .studio: StudioView()
                            case .liveCamera(let id, let label): StudioView(source: .camera(id: id, label: label))
                            }
                        }
                }
            case .studio:
                NavigationStack {
                    StudioView(onSettings: { withAnimation { phase = .connect } })
                }
            }
        }
        .background(Color.black.ignoresSafeArea())
        .onOpenURL { link in
            // zmfdirector://pair?... from the QR code on the PC
            guard recorder.pair(with: link) else { return }
            if phase == .globe {
                if path.last != .studio { path.append(.studio) }
            } else {
                recorderOnly = !client.configured
                withAnimation { phase = client.configured && !recorderOnly ? .globe : .studio }
                if phase == .globe { path = [.studio] }
            }
        }
    }
}
