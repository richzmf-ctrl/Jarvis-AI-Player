import SwiftUI

/// Administrator map. It combines what every AI client received and is visible only to the user:
/// agents never see it and only know locations from their own memory.
struct WorldMapView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var map: MapStore
    @State private var dim = "overworld"
    @State private var center = CGPoint.zero      // world x,z at screen centre
    @State private var scale: CGFloat = 2          // pixels per block
    @State private var dragStart: CGPoint?
    @State private var pinchStart: CGFloat?
    @State private var showTrails = true
    @State private var knownBases: [JSONValue] = []
    @State private var waypointName = ""

    var body: some View {
        VStack(spacing: 0) {
            Text("Admin view — AI players do not see this map.").font(.caption.bold()).foregroundStyle(.orange).padding(4)
            Picker("Dimension", selection: $dim) {
                Text("Overworld").tag("overworld"); Text("Nether").tag("the_nether"); Text("End").tag("the_end")
            }.pickerStyle(.segmented).padding(.horizontal)
            GeometryReader { geo in
                Canvas { ctx, size in
                    let half = CGPoint(x: size.width / 2, y: size.height / 2)
                    func screen(_ x: Double, _ z: Double) -> CGPoint {
                        CGPoint(x: half.x + (CGFloat(x) - center.x) * scale, y: half.y + (CGFloat(z) - center.y) * scale)
                    }
                    ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Color(white: 0.06)))
                    for t in map.tiles.values where dimMatches(t.dim) {
                        guard let img = t.image else { continue }
                        let p = screen(Double(t.cx * 16), Double(t.cz * 16))
                        let r = CGRect(x: p.x, y: p.y, width: 16 * scale, height: 16 * scale)
                        guard r.intersects(CGRect(origin: .zero, size: size)) else { continue }
                        ctx.draw(Image(decorative: img, scale: 1).interpolation(.none), in: r)
                    }
                    if showTrails {
                        for (pid, trail) in map.trails {
                            var path = Path()
                            for (i, pt) in trail.enumerated() where dimMatches(pt["dim"].string ?? "overworld") {
                                let s = screen(pt["x"].double ?? 0, pt["z"].double ?? 0)
                                if i == 0 { path.move(to: s) } else { path.addLine(to: s) }
                            }
                            ctx.stroke(path, with: .color(color(for: pid).opacity(0.6)), lineWidth: 1.5)
                        }
                    }
                    for m in map.markers where dimMatches(m["dim"].string ?? "overworld") {
                        let s = screen(m["x"].double ?? 0, m["z"].double ?? 0)
                        ctx.fill(Path(ellipseIn: CGRect(x: s.x - 4, y: s.y - 4, width: 8, height: 8)), with: .color(.yellow))
                        ctx.draw(Text(m["name"].text).font(.caption2).foregroundColor(.yellow), at: CGPoint(x: s.x, y: s.y - 10))
                    }
                    for p in map.positions where dimMatches(p["dim"].string ?? "overworld") {
                        let s = screen(p["x"].double ?? 0, p["z"].double ?? 0)
                        let c: Color = p["ai"].bool == true ? color(for: p["playerId"].string ?? "") : .white
                        ctx.fill(Path(ellipseIn: CGRect(x: s.x - 5, y: s.y - 5, width: 10, height: 10)), with: .color(c))
                        ctx.draw(Text(p["name"].text).font(.caption2.bold()).foregroundColor(c), at: CGPoint(x: s.x, y: s.y + 12))
                    }
                }
                .gesture(DragGesture().onChanged { v in
                    if dragStart == nil { dragStart = center }
                    center = CGPoint(x: dragStart!.x - v.translation.width / scale, y: dragStart!.y - v.translation.height / scale)
                }.onEnded { _ in dragStart = nil })
                .simultaneousGesture(MagnificationGesture().onChanged { m in
                    if pinchStart == nil { pinchStart = scale }
                    scale = min(16, max(0.25, pinchStart! * m))
                }.onEnded { _ in pinchStart = nil })
            }
            HStack {
                Toggle("Trails", isOn: $showTrails).fixedSize()
                Spacer()
                Menu {
                    ForEach(map.positions, id: \.self) { p in
                        Button(p["name"].text) { center = CGPoint(x: p["x"].double ?? 0, y: p["z"].double ?? 0); dim = normalized(p["dim"].string) }
                    }
                } label: { Label("Follow", systemImage: "location") }
                Text("\(map.tiles.count) chunks · \(String(format: "%.1f", scale))×").font(.caption2).foregroundStyle(.secondary)
            }.padding(.horizontal).padding(.top, 6)
            HStack {
                TextField("Waypoint at map centre", text: $waypointName)
                AsyncButton(action: {
                    await model.call("map.addWaypoint", ["name": .string(waypointName), "x": .number(Double(center.x)), "y": 64, "z": .number(Double(center.y)), "dim": .string(dim)])
                    waypointName = ""; await reload()
                }) { Image(systemName: "mappin.and.ellipse") }.disabled(waypointName.isEmpty)
            }.padding(.horizontal)
            if !knownBases.isEmpty {
                ScrollView(.horizontal) {
                    HStack {
                        ForEach(knownBases, id: \.self) { b in
                            Text("\(b["name"].text) (known by \(b["knownBy"].text))").font(.caption2)
                                .padding(4).background(Color.zmfCard, in: Capsule())
                                .onTapGesture { center = CGPoint(x: b["x"].double ?? 0, y: b["z"].double ?? 0) }
                        }
                    }.padding(.horizontal)
                }
            }
        }
        .padding(.bottom, 6)
        .navigationTitle("World Map")
        .navigationBarTitleDisplayMode(.inline)
        .task { await reload() }
    }

    private func dimMatches(_ d: String) -> Bool { normalized(d) == dim }
    private func normalized(_ d: String?) -> String {
        let s = (d ?? "overworld").replacingOccurrences(of: "minecraft:", with: "")
        if s.contains("nether") { return "the_nether" }
        if s.contains("end") { return "the_end" }
        return "overworld"
    }

    private func color(for id: String) -> Color {
        let palette: [Color] = [.red, .blue, .green, .purple, .orange, .pink, .teal, .mint]
        return palette[abs(id.hashValue) % palette.count]
    }

    private func reload() async {
        if let s = await model.call("map.state") { map.load(state: s) }
        if let p = map.positions.first, center == .zero { center = CGPoint(x: p["x"].double ?? 0, y: p["z"].double ?? 0) }
        let tiles = await model.call("map.tiles", ["dim": .string(dim), "x": .number(Double(center.x)), "z": .number(Double(center.y)), "radius": 24], timeout: 30)
        map.ingest(tiles: tiles?.array ?? [])
        knownBases = await model.call("map.knownBases")?.array ?? []
    }
}
