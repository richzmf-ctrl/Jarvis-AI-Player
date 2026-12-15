import Foundation
import NodeMobile

/// Starts the embedded nodejs-mobile runtime with the MindCraft Mobile engine.
///
/// node_start() can run only once per process and never returns while the engine runs, so it lives
/// on its own thread with a large stack. libuv expects argv in one contiguous block of memory, so the
/// arguments are packed into a single buffer (as in the nodejs-mobile iOS sample).
final class NodeRuntime {
    static let shared = NodeRuntime()
    private var thread: Thread?
    private(set) var started = false

    /// The engine folder bundled into the app by scripts/bundle-ios.sh.
    static var projectURL: URL? {
        Bundle.main.url(forResource: "nodejs-project", withExtension: nil)
    }

    static var dataDirectory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("MindCraftEngine", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        // Engine data holds memories and journals, not secrets (tokens live in the Keychain),
        // but it is user content: keep it in backups.
        return dir
    }

    enum StartError: LocalizedError {
        case missingProject, alreadyStarted
        var errorDescription: String? {
            switch self {
            case .missingProject: return "The engine bundle (nodejs-project) is missing from the app. Rebuild with scripts/bundle-ios.sh."
            case .alreadyStarted: return "The engine is already running."
            }
        }
    }

    func start(bridgePort: UInt16, token: String) throws {
        guard !started else { throw StartError.alreadyStarted }
        guard let project = NodeRuntime.projectURL else { throw StartError.missingProject }
        let main = project.appendingPathComponent("main.js").path
        let args = [
            "node",
            "--jitless",                 // iOS forbids JIT pages for third-party apps
            "--max-old-space-size=768",  // keep the JS heap bounded alongside the model
            main,
            "--bridge-port", String(bridgePort),
            "--bridge-token", token,
            "--data-dir", NodeRuntime.dataDirectory.path
        ]
        started = true
        let t = Thread {
            NodeRuntime.runNode(args)
        }
        t.name = "zmf.node"
        t.stackSize = 8 * 1024 * 1024
        t.qualityOfService = .userInitiated
        thread = t
        t.start()
    }

    private static func runNode(_ args: [String]) {
        let total = args.reduce(0) { $0 + $1.utf8.count + 1 }
        let block = UnsafeMutablePointer<CChar>.allocate(capacity: total)
        let argv = UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>.allocate(capacity: args.count + 1)
        var offset = 0
        for (i, a) in args.enumerated() {
            let bytes = Array(a.utf8CString) // includes NUL
            bytes.withUnsafeBufferPointer { src in
                (block + offset).update(from: src.baseAddress!, count: bytes.count)
            }
            argv[i] = block + offset
            offset += bytes.count
        }
        argv[args.count] = nil
        let code = node_start(Int32(args.count), argv)
        // Only reached if the engine exits; the app keeps running and shows the failure.
        NotificationCenter.default.post(name: .zmfEngineExited, object: nil, userInfo: ["code": code])
    }
}

extension Notification.Name {
    static let zmfEngineExited = Notification.Name("zmf.engineExited")
}
