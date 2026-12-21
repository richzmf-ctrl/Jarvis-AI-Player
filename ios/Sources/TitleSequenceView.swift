import SwiftUI

/// Opening title card: starfield, the universe name resolving out of the dark, then hand-off to the globe.
struct TitleSequenceView: View {
    let series: String
    let subtitle: String
    let onDone: () -> Void

    @State private var stars: [CGPoint] = (0..<220).map { _ in CGPoint(x: .random(in: 0...1), y: .random(in: 0...1)) }
    @State private var titleIn = false
    @State private var subIn = false
    @State private var glow = false
    @State private var finished = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            TimelineView(.animation) { ctx in
                Canvas { g, size in
                    let t = ctx.date.timeIntervalSinceReferenceDate
                    for (i, p) in stars.enumerated() {
                        let tw = 0.45 + 0.55 * abs(sin(t * (0.6 + Double(i % 7) * 0.15) + Double(i)))
                        let drift = CGFloat((t * 6).truncatingRemainder(dividingBy: Double(size.width)))
                        let x = (p.x * size.width + drift * (CGFloat(i % 3) * 0.3)).truncatingRemainder(dividingBy: size.width)
                        let r = CGFloat(i % 11 == 0 ? 1.8 : 1.0)
                        g.fill(Path(ellipseIn: CGRect(x: x, y: p.y * size.height, width: r, height: r)),
                               with: .color(.white.opacity(tw)))
                    }
                }
            }
            .ignoresSafeArea()
            RadialGradient(colors: [Color(red: 0.1, green: 0.5, blue: 0.3).opacity(glow ? 0.45 : 0.0), .clear],
                           center: .center, startRadius: 10, endRadius: 380)
                .ignoresSafeArea()
            VStack(spacing: 14) {
                let words = series.split(separator: " ").map(String.init)
                HStack(spacing: 14) {
                    ForEach(Array(words.enumerated()), id: \.offset) { i, w in
                        Text(w)
                            .font(.system(size: i == words.count - 1 ? 46 : 30, weight: .black, design: .serif))
                            .kerning(i == words.count - 1 ? 8 : 4)
                            .foregroundStyle(i == words.count - 1
                                             ? AnyShapeStyle(LinearGradient(colors: [Color(red: 0.55, green: 1, blue: 0.7), Color(red: 0.1, green: 0.7, blue: 0.4)], startPoint: .top, endPoint: .bottom))
                                             : AnyShapeStyle(Color.white))
                    }
                }
                .minimumScaleFactor(0.4)
                .lineLimit(1)
                .scaleEffect(titleIn ? 1 : 1.25)
                .blur(radius: titleIn ? 0 : 14)
                .opacity(titleIn ? 1 : 0)
                .shadow(color: Color.green.opacity(glow ? 0.7 : 0), radius: 18)
                Text(subtitle.uppercased())
                    .font(.system(size: 13, weight: .semibold, design: .rounded))
                    .kerning(6)
                    .foregroundStyle(.white.opacity(0.75))
                    .opacity(subIn ? 1 : 0)
                    .offset(y: subIn ? 0 : 10)
                Text("A ZMF TECHNOLOGIES PRODUCTION")
                    .font(.system(size: 10, weight: .medium))
                    .kerning(3)
                    .foregroundStyle(.white.opacity(0.4))
                    .opacity(subIn ? 1 : 0)
                    .padding(.top, 30)
            }
            .padding(.horizontal, 20)
        }
        .contentShape(Rectangle())
        .onTapGesture { finish() }
        .task {
            try? await Task.sleep(for: .milliseconds(500))
            withAnimation(.easeOut(duration: 2.0)) { titleIn = true }
            withAnimation(.easeInOut(duration: 2.4).delay(0.6)) { glow = true }
            try? await Task.sleep(for: .milliseconds(1700))
            withAnimation(.easeOut(duration: 1.0)) { subIn = true }
            try? await Task.sleep(for: .milliseconds(2300))
            finish()
        }
    }

    private func finish() {
        guard !finished else { return }
        finished = true
        onDone()
    }
}
