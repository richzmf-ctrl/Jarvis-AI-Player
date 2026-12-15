import SwiftUI

@main
struct ZMFMindCraftApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(model.models)
                .environmentObject(model.map)
                .environmentObject(model.recorder)
                .environmentObject(model.pov)
                .task { await model.start() }
                .onChange(of: scenePhase) { _, phase in model.scenePhaseChanged(phase) }
                .preferredColorScheme(.dark)
        }
    }
}
