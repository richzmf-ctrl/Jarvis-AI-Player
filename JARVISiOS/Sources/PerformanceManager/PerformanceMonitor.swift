import Foundation
import UIKit
import os

enum PerformanceProfile: String, Codable, CaseIterable, Identifiable {
    case batterySaver, balanced, maximum
    var id: String { rawValue }
    var title: String {
        switch self {
        case .batterySaver: return "Battery Saver"
        case .balanced: return "Balanced"
        case .maximum: return "Maximum Performance"
        }
    }
    /// Requested ceiling before measured limits are applied.
    var agentCeiling: Int {
        switch self { case .batterySaver: return 4; case .balanced: return 10; case .maximum: return JARVISLimits.maxRequestedSimultaneousPlayers }
    }
    var decisionMultiplier: Double {
        switch self { case .batterySaver: return 2.5; case .balanced: return 1.3; case .maximum: return 1.0 }
    }
}

struct PerformanceSample: Codable, Hashable {
    var time: Date
    var memoryMB: Double
    var availableMemoryMB: Double
    var cpuPercent: Double
    var thermal: String
    var batteryPercent: Int
    var activeAgents: Int
    var averageTickMs: Double
}

/// Live device monitoring + adaptive workload limits. Values are read from the OS, never estimated.
final class PerformanceMonitor: ObservableObject {
    static let shared = PerformanceMonitor()

    @Published private(set) var memoryMB: Double = 0
    @Published private(set) var availableMemoryMB: Double = 0
    @Published private(set) var cpuPercent: Double = 0
    @Published private(set) var thermalState: ProcessInfo.ThermalState = .nominal
    @Published private(set) var batteryLevel: Float = -1
    @Published private(set) var batteryState: UIDevice.BatteryState = .unknown
    @Published private(set) var freeStorageGB: Double = 0
    @Published private(set) var history: [PerformanceSample] = []
    @Published var profile: PerformanceProfile {
        didSet { Database.shared.setValue(profile.rawValue, for: "performanceProfile") }
    }
    @Published private(set) var throttleReason: String?
    var aiLatencyMs: Double = 0
    var activeAgentCount: () -> Int = { 0 }
    var averageTickMs: () -> Double = { 0 }

    private var timer: Timer?

    private init() {
        profile = Database.shared.value(for: "performanceProfile").flatMap(PerformanceProfile.init(rawValue:)) ?? .balanced
    }

    func start() {
        UIDevice.current.isBatteryMonitoringEnabled = true
        sample()
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.sample() }
    }

    /// Maximum agents allowed right now: profile ceiling reduced by thermal state and memory headroom.
    var recommendedMaxAgents: Int {
        var limit = profile.agentCeiling
        switch thermalState {
        case .serious: limit = max(1, limit / 2)
        case .critical: limit = 1
        default: break
        }
        if availableMemoryMB > 0 && availableMemoryMB < 600 { limit = min(limit, max(1, activeAgentCount() - 1)) }
        return max(1, limit)
    }

    var shouldShedLoad: Bool {
        thermalState == .critical || (availableMemoryMB > 0 && availableMemoryMB < 350)
    }

    var thermalLabel: String {
        switch thermalState {
        case .nominal: return "Nominal"
        case .fair: return "Fair"
        case .serious: return "Serious"
        case .critical: return "Critical"
        @unknown default: return "Unknown"
        }
    }

    func sample() {
        memoryMB = Double(Self.memoryFootprint()) / 1_048_576
        availableMemoryMB = Double(os_proc_available_memory()) / 1_048_576
        cpuPercent = Self.cpuUsage()
        thermalState = ProcessInfo.processInfo.thermalState
        batteryLevel = UIDevice.current.batteryLevel
        batteryState = UIDevice.current.batteryState
        if let values = try? URL(fileURLWithPath: NSHomeDirectory()).resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]),
           let cap = values.volumeAvailableCapacityForImportantUsage {
            freeStorageGB = Double(cap) / 1_073_741_824
        }
        if shouldShedLoad {
            throttleReason = thermalState == .critical ? "Device is critically hot" : "Low memory headroom"
        } else if thermalState == .serious {
            throttleReason = "Device is hot – reduced AI player limit"
        } else {
            throttleReason = nil
        }
        let s = PerformanceSample(time: Date(), memoryMB: memoryMB, availableMemoryMB: availableMemoryMB, cpuPercent: cpuPercent,
                                  thermal: thermalLabel, batteryPercent: batteryLevel < 0 ? -1 : Int(batteryLevel * 100),
                                  activeAgents: activeAgentCount(), averageTickMs: averageTickMs())
        history.append(s)
        if history.count > 300 { history.removeFirst(history.count - 300) }
    }

    static func memoryFootprint() -> UInt64 {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let kr = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        return kr == KERN_SUCCESS ? info.phys_footprint : 0
    }

    static func cpuUsage() -> Double {
        var threadList: thread_act_array_t?
        var threadCount = mach_msg_type_number_t(0)
        guard task_threads(mach_task_self_, &threadList, &threadCount) == KERN_SUCCESS, let threads = threadList else { return 0 }
        var total = 0.0
        for i in 0..<Int(threadCount) {
            var info = thread_basic_info()
            var count = mach_msg_type_number_t(THREAD_INFO_MAX)
            let kr = withUnsafeMutablePointer(to: &info) {
                $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                    thread_info(threads[i], thread_flavor_t(THREAD_BASIC_INFO), $0, &count)
                }
            }
            if kr == KERN_SUCCESS && (info.flags & TH_FLAGS_IDLE) == 0 {
                total += Double(info.cpu_usage) / Double(TH_USAGE_SCALE) * 100
            }
        }
        vm_deallocate(mach_task_self_, vm_address_t(UInt(bitPattern: threads)), vm_size_t(Int(threadCount) * MemoryLayout<thread_t>.stride))
        return total
    }
}
