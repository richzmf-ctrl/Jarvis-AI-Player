import SwiftUI
import UniformTypeIdentifiers

struct SkinStudioView: View {
    @EnvironmentObject var store: AppStore
    @State private var selectedID: UUID?
    @State private var skin = SkinImage()
    @State private var color = Color.red
    @State private var eraser = false
    @State private var importing = false
    @State private var share: ShareItem?
    @State private var message: String?
    @State private var overlayMode = false

    private var profile: AIPlayerProfile? { store.players.first { $0.id == selectedID } ?? store.players.first }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if store.players.isEmpty {
                    ContentUnavailableView("Create an AI player first", systemImage: "person.badge.plus")
                } else {
                    Picker("Player", selection: Binding(get: { profile?.id ?? UUID() }, set: { selectedID = $0; load() })) {
                        ForEach(store.players) { Text($0.firstName).tag($0.id) }
                    }
                    .pickerStyle(.menu)
                    JCard(title: "3D preview", icon: "rotate.3d") {
                        SkinPreview3D(skin: skin).frame(height: 300)
                    }
                    JCard(title: "Wardrobe", icon: "tshirt.fill") {
                        if let p = profile {
                            Picker("Outfit", selection: Binding(get: { p.activeOutfit }, set: { o in var c = p; c.activeOutfit = o; try? store.save(c); load() })) {
                                ForEach(OutfitKind.allCases) { Text($0.title).tag($0) }
                            }
                            Picker("Body", selection: Binding(get: { p.skinModel }, set: { m in var c = p; c.skinModel = m; try? store.save(c); load() })) {
                                ForEach(SkinModel.allCases) { Text($0.title).tag($0) }
                            }
                            HStack {
                                Button("Procedural") {
                                    var c = p; c.skinSeed = UInt64.random(in: 1...UInt64.max); try? store.save(c)
                                    SkinStore.removeCustom(for: c); load()
                                }
                                Button("Duplicate → next player") { duplicate() }
                            }.buttonStyle(.bordered)
                        }
                    }
                    JCard(title: "Pixel painter (64×64 UV)", icon: "paintbrush.pointed.fill") {
                        HStack {
                            ColorPicker("Color", selection: $color)
                            Toggle("Eraser", isOn: $eraser).toggleStyle(.button)
                        }
                        SkinCanvas(skin: $skin, color: color, eraser: eraser)
                            .aspectRatio(1, contentMode: .fit)
                        Text("Tap or drag to paint. Top-left 32×16 is the head; overlay layers (hat, jacket, sleeves, pants) live in the transparent regions.")
                            .font(.caption2).foregroundStyle(.secondary)
                        HStack {
                            Button("Save skin") { save() }.buttonStyle(.borderedProminent)
                            Button("Import PNG") { importing = true }
                            Button("Export PNG") { if let p = profile, let u = SkinStore.exportURL(for: p) { share = ShareItem(urls: [u]) } }
                        }
                        if let message { Text(message).font(.caption) }
                    }
                    JCard(title: "Applying skins on servers", icon: "info.circle") {
                        Text("Offline-mode servers show default skins to other players unless a skin plugin (e.g. SkinsRestorer) or the JARVIS AI Player Bridge assigns them. JARVIS does not claim a custom skin is visible to every remote player.")
                            .font(.caption)
                    }
                }
            }
            .padding()
        }
        .navigationTitle("Skin Forge")
        .jarvisBackground()
        .onAppear { load() }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.png]) { result in
            guard case .success(let url) = result, let p = profile else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            if let d = try? Data(contentsOf: url), let img = SkinImage(png: d, model: p.skinModel) {
                skin = img
                message = "Imported \(url.lastPathComponent). Tap Save to keep it."
            } else {
                message = "Not a valid 64×64 or legacy 64×32 skin PNG."
            }
        }
        .sheet(item: $share) { ShareSheet(items: $0.urls) }
    }

    private func load() {
        guard let p = profile else { return }
        skin = SkinStore.skin(for: p)
    }

    private func save() {
        guard let p = profile else { return }
        do { try SkinStore.save(skin, for: p, outfit: p.activeOutfit); message = "Saved \(p.activeOutfit.title) skin for \(p.firstName)." }
        catch { message = error.localizedDescription }
    }

    private func duplicate() {
        guard let p = profile, let idx = store.players.firstIndex(where: { $0.id == p.id }), store.players.count > 1 else { return }
        let next = store.players[(idx + 1) % store.players.count]
        try? SkinStore.save(skin, for: next, outfit: next.activeOutfit)
        message = "Copied skin to \(next.firstName)."
    }
}

struct SkinCanvas: View {
    @Binding var skin: SkinImage
    let color: Color
    let eraser: Bool

    var body: some View {
        GeometryReader { geo in
            let cell = geo.size.width / 64
            Canvas { ctx, _ in
                for y in 0..<64 {
                    for x in 0..<64 {
                        let rect = CGRect(x: CGFloat(x) * cell, y: CGFloat(y) * cell, width: cell, height: cell)
                        let p = skin[x, y]
                        if p.3 == 0 {
                            ctx.fill(Path(rect), with: .color((x + y) % 2 == 0 ? Color.white.opacity(0.05) : Color.white.opacity(0.1)))
                        } else {
                            ctx.fill(Path(rect), with: .color(Color(red: Double(p.0) / 255, green: Double(p.1) / 255, blue: Double(p.2) / 255)))
                        }
                    }
                }
            }
            .gesture(DragGesture(minimumDistance: 0).onChanged { v in
                let x = Int(v.location.x / cell), y = Int(v.location.y / cell)
                guard x >= 0, y >= 0, x < 64, y < 64 else { return }
                if eraser { skin[x, y] = (0, 0, 0, 0) } else {
                    let c = RGB(UIColor(color))
                    skin[x, y] = (c.r, c.g, c.b, 255)
                }
            })
        }
        .background(Color.black.opacity(0.4))
    }
}
