import SwiftUI
import UIKit

enum JTheme {
    static let cyan = Color(red: 0.24, green: 0.78, blue: 1.0)
    static let deep = Color(red: 0.02, green: 0.05, blue: 0.12)
    static let panel = Color(red: 0.06, green: 0.12, blue: 0.24)
    static let grass = Color(red: 0.36, green: 0.68, blue: 0.24)
    static let warn = Color.orange
    static let bad = Color.red
    static let background = LinearGradient(colors: [Color(red: 0.02, green: 0.04, blue: 0.10), Color(red: 0.03, green: 0.10, blue: 0.22)],
                                           startPoint: .top, endPoint: .bottom)
}

struct JCard<Content: View>: View {
    var title: String?
    var icon: String?
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let title {
                Label(title.uppercased(), systemImage: icon ?? "cube.fill")
                    .font(.system(.caption, design: .monospaced).weight(.bold))
                    .foregroundStyle(JTheme.cyan)
            }
            content
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14).fill(JTheme.panel.opacity(0.85))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(JTheme.cyan.opacity(0.35), lineWidth: 1))
        )
    }
}

struct StatTile: View {
    let label: String
    let value: String
    var icon: String = "circle.fill"
    var tint: Color = JTheme.cyan

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Image(systemName: icon).foregroundStyle(tint)
            Text(value).font(.system(.title3, design: .rounded).weight(.bold)).lineLimit(1).minimumScaleFactor(0.6)
            Text(label).font(.caption2).foregroundStyle(.secondary).lineLimit(2)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 12).fill(Color.white.opacity(0.06)))
    }
}

enum ImplementationState: String, CaseIterable {
    case tested = "Implemented and tested"
    case notDeviceTested = "Implemented but not device-tested"
    case experimental = "Experimental"
    case blocked = "Blocked by platform restrictions"
    case notImplemented = "Not yet implemented"

    var color: Color {
        switch self {
        case .tested: return .green
        case .notDeviceTested: return JTheme.cyan
        case .experimental: return .yellow
        case .blocked: return .red
        case .notImplemented: return .gray
        }
    }
}

struct StateBadge: View {
    let state: ImplementationState
    var body: some View {
        Text(state.rawValue)
            .font(.caption2.weight(.semibold))
            .padding(.horizontal, 8).padding(.vertical, 3)
            .background(Capsule().fill(state.color.opacity(0.2)))
            .foregroundStyle(state.color)
    }
}

/// Renders RGB bytes (size x size) as a crisp pixel image.
struct PixelMapView: View {
    let rgb: [UInt8]
    var body: some View {
        if let img = PixelMapView.image(rgb) {
            Image(uiImage: img).interpolation(.none).resizable().aspectRatio(1, contentMode: .fit)
        } else {
            Rectangle().fill(Color.black.opacity(0.4)).aspectRatio(1, contentMode: .fit)
                .overlay(Text("No map yet").font(.caption).foregroundStyle(.secondary))
        }
    }

    static func image(_ rgb: [UInt8]) -> UIImage? {
        guard !rgb.isEmpty, let cg = SourceSession.mapImage(Data(rgb)) else { return nil }
        return UIImage(cgImage: cg)
    }
}

struct SkinFaceView: View {
    let profile: AIPlayerProfile
    var size: CGFloat = 44
    var body: some View {
        Group {
            if let face = SkinStore.face(for: profile) {
                Image(uiImage: UIImage(cgImage: face)).interpolation(.none).resizable()
            } else {
                Image(systemName: "person.crop.square.fill").resizable()
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: size * 0.12))
        .overlay(RoundedRectangle(cornerRadius: size * 0.12).stroke(JTheme.cyan.opacity(0.6), lineWidth: 1))
    }
}

/// UIActivityViewController wrapper for exporting files.
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

struct ShareItem: Identifiable {
    let id = UUID()
    let urls: [URL]
}

extension View {
    func jarvisBackground() -> some View {
        self.scrollContentBackground(.hidden).background(JTheme.background.ignoresSafeArea())
    }
}

func formatBytes(_ b: Int64) -> String { ByteCountFormatter.string(fromByteCount: b, countStyle: .file) }
