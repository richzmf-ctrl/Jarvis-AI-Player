import SwiftUI

extension Color {
    static let zmfAccent = Color(red: 0.98, green: 0.36, blue: 0.29)
    static let zmfCard = Color(white: 0.11)
}

struct Card<Content: View>: View {
    var title: String?
    var systemImage: String?
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title {
                Label(title, systemImage: systemImage ?? "square.grid.2x2").font(.headline)
            }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.zmfCard, in: RoundedRectangle(cornerRadius: 14))
    }
}

struct StatusDot: View {
    let state: String
    var color: Color {
        switch state {
        case "spawned", "running", "active", "online", "ok", "primary": return .green
        case "connecting", "authenticating", "configuring", "reconnecting", "starting", "upstream", "draft": return .yellow
        case "kicked", "banned", "failed", "expired", "error", "unsupported", "eliminated": return .red
        default: return .gray
        }
    }
    var body: some View { Circle().fill(color).frame(width: 9, height: 9) }
}

/// Marks a feature that is not functional in this build, so no control pretends to work.
struct UnavailableBadge: View {
    var text = "Not available in V0.3.0"
    var body: some View {
        Text(text).font(.caption2.bold()).padding(.horizontal, 6).padding(.vertical, 3)
            .background(Color.orange.opacity(0.2), in: Capsule()).foregroundStyle(.orange)
    }
}

struct KeyValueRow: View {
    let key: String
    let value: String
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(key).foregroundStyle(.secondary)
            Spacer()
            Text(value).multilineTextAlignment(.trailing).textSelection(.enabled)
        }.font(.callout)
    }
}

struct HeartsView: View {
    let hearts: Double?
    var body: some View {
        if let hearts {
            HStack(spacing: 2) {
                Image(systemName: "heart.fill").foregroundStyle(.red)
                Text(hearts.rounded() == hearts ? "\(Int(hearts))" : String(format: "%.1f", hearts)).monospacedDigit()
            }
        } else {
            Text("hearts unknown").font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// Runs an async engine action from a button with a progress indicator.
struct AsyncButton<Label: View>: View {
    var role: ButtonRole?
    let action: () async -> Void
    @ViewBuilder var label: Label
    @State private var running = false
    var body: some View {
        Button(role: role) {
            guard !running else { return }
            running = true
            Task { await action(); running = false }
        } label: {
            HStack(spacing: 6) {
                if running { ProgressView().controlSize(.small) }
                label
            }
        }.disabled(running)
    }
}

func relativeTime(_ ms: Double?) -> String {
    guard let ms else { return "—" }
    let f = RelativeDateTimeFormatter()
    f.unitsStyle = .short
    return f.localizedString(for: Date(timeIntervalSince1970: ms / 1000), relativeTo: Date())
}

func clockTime(_ ms: Double?) -> String {
    guard let ms else { return "—" }
    return Date(timeIntervalSince1970: ms / 1000).formatted(date: .omitted, time: .standard)
}
