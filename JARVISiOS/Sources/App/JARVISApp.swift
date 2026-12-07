import SwiftUI

@main
struct JARVISApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var store = AppStore.shared
    @StateObject private var agents = AgentManager.shared
    @StateObject private var perf = PerformanceMonitor.shared
    @StateObject private var studio = CreatorStudio.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .environmentObject(agents)
                .environmentObject(perf)
                .environmentObject(studio)
                .preferredColorScheme(.dark)
                .tint(JTheme.cyan)
                .onAppear {
                    perf.start()
                    agents.startScheduler()
                    UIApplication.shared.isIdleTimerDisabled = false
                }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .background: agents.appDidEnterBackground()
            case .active: agents.appDidBecomeActive()
            default: break
            }
        }
    }
}
