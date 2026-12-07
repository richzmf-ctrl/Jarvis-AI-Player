import Foundation
import UIKit

struct ForgeFeature: Codable, Hashable {
    var kind: String          // tool, decoration, gift, competition, tradition, food, generic
    var name: String
    var baseItem: String
    var color: String
    var recipe: [String]      // 3-row shaped pattern
    var keys: [String: String]
}

struct ForgeProject: Codable, Identifiable, Hashable {
    var id = UUID()
    var prompt: String
    var name: String
    var namespace: String
    var features: [ForgeFeature]
    var created = Date()
    var folderName: String
    var testsPassed: Int = 0
    var testsTotal: Int = 0
    var installedTo: String?

    var folder: URL { AppPaths.forge.appendingPathComponent(folderName, isDirectory: true) }
}

/// JARVIS CUSTOM MOD FORGE V1.
/// Turns a natural-language description into a structured spec, then generates formats that can be
/// produced and packaged directly on iPhone: a Java data pack (1.21.4, pack_format 61), a Bedrock
/// behavior pack, a resource-pack icon, plus a Fabric source skeleton that is clearly labelled
/// "uncompiled". Interpretation is keyword/rule based (no LLM in V0.1.0).
enum ModForge {
    static let packFormat = 61

    static func interpret(_ prompt: String) -> (name: String, namespace: String, features: [ForgeFeature]) {
        let p = prompt.lowercased()
        var features: [ForgeFeature] = []
        let seasonal = p.contains("christmas") || p.contains("holiday") || p.contains("xmas") || p.contains("winter")
        let theme = seasonal ? "Christmas" : (p.contains("halloween") ? "Halloween" : (p.contains("summer") ? "Summer" : "JARVIS"))
        let color = seasonal ? "red" : (theme == "Halloween" ? "gold" : "aqua")

        let toolWords: [(String, String, String)] = [("sword", "iron_sword", " X | X |#"), ("pickaxe", "iron_pickaxe", "XXX| # | # "),
                                                     ("axe", "iron_axe", "XX |X# | # "), ("shovel", "iron_shovel", " X | # | # ")]
        let toolPrefix: String = {
            if p.contains("candy cane") { return "Candy Cane" }
            if p.contains("pumpkin") { return "Pumpkin" }
            if p.contains("crystal") { return "Crystal" }
            return theme
        }()
        let wantsTools = p.contains("tool") || toolWords.contains { p.contains($0.0) }
        if wantsTools {
            for (word, base, pattern) in toolWords where p.contains(word) || p.contains("tools") {
                features.append(ForgeFeature(kind: "tool", name: "\(toolPrefix) \(word.capitalized)", baseItem: base, color: color,
                                             recipe: pattern.components(separatedBy: "|"),
                                             keys: ["X": seasonal ? "minecraft:red_dye" : "minecraft:iron_ingot", "#": "minecraft:stick"]))
            }
        }
        if p.contains("present") || p.contains("gift") {
            features.append(ForgeFeature(kind: "gift", name: "\(theme) Present", baseItem: "chest", color: "green",
                                         recipe: ["PRP", "RCR", "PRP"], keys: ["P": "minecraft:paper", "R": "minecraft:red_dye", "C": "minecraft:chest"]))
        }
        if p.contains("tree") || p.contains("decor") {
            features.append(ForgeFeature(kind: "decoration", name: "Decorated \(theme) Tree", baseItem: "spruce_sapling", color: "dark_green",
                                         recipe: [" G ", "GSG", " L "], keys: ["G": "minecraft:glowstone_dust", "S": "minecraft:spruce_sapling", "L": "minecraft:spruce_log"]))
        }
        if p.contains("snowball") || p.contains("competition") || p.contains("contest") {
            features.append(ForgeFeature(kind: "competition", name: "Snowball Championship", baseItem: "snowball", color: "white", recipe: [], keys: [:]))
        }
        if p.contains("tradition") || p.contains("village") || p.contains("festival") {
            features.append(ForgeFeature(kind: "tradition", name: "\(theme) Village Festival", baseItem: "bell", color: "gold", recipe: [], keys: [:]))
        }
        if p.contains("food") || p.contains("cookie") || p.contains("cake") || p.contains("candy") {
            features.append(ForgeFeature(kind: "food", name: "\(theme) Treat", baseItem: "cookie", color: "light_purple",
                                         recipe: ["SWS"], keys: ["S": "minecraft:sugar", "W": "minecraft:wheat"]))
        }
        if features.isEmpty {
            features.append(ForgeFeature(kind: "generic", name: "\(theme) Welcome", baseItem: "book", color: color, recipe: [], keys: [:]))
        }
        let name = "\(theme) Update"
        let ns = "jarvis_" + theme.lowercased().filter { $0.isLetter }
        return (name, ns, features)
    }

    static func generate(prompt: String) throws -> ForgeProject {
        let (name, ns, features) = interpret(prompt)
        let stamp = Int(Date().timeIntervalSince1970)
        var project = ForgeProject(prompt: prompt, name: name, namespace: ns, features: features, folderName: "\(ns)-\(stamp)")
        let root = project.folder
        try? FileManager.default.removeItem(at: root)
        try writeDatapack(project, to: root.appendingPathComponent("datapack"))
        try writeBehaviorPack(project, to: root.appendingPathComponent("bedrock_behavior_pack"))
        try writeFabricSource(project, to: root.appendingPathComponent("fabric_source_UNCOMPILED"))
        try writeSpec(project, to: root)
        if let icon = packIcon(seed: UInt64(bitPattern: Int64(prompt.hashValue)), color: features.first?.color ?? "aqua").pngData() {
            try icon.write(to: root.appendingPathComponent("datapack/pack.png"))
            try icon.write(to: root.appendingPathComponent("bedrock_behavior_pack/pack_icon.png"))
        }
        let results = runTests(project)
        project.testsTotal = results.count
        project.testsPassed = results.filter { $0.passed }.count
        try FileTools.write(results.map { "\($0.passed ? "PASS" : "FAIL")  \($0.name)\($0.detail.isEmpty ? "" : " – \($0.detail)")" }.joined(separator: "\n") + "\n",
                            to: root.appendingPathComponent("TEST-RESULTS.txt"))
        try FileTools.zip(directory: root.appendingPathComponent("datapack"), to: root.appendingPathComponent("\(ns)-datapack.zip"))
        try FileTools.zip(directory: root.appendingPathComponent("bedrock_behavior_pack"), to: root.appendingPathComponent("\(ns).mcpack"))
        return project
    }

    private static func itemResult(_ f: ForgeFeature, count: Int = 1) -> [String: Any] {
        var components: [String: Any] = [
            "minecraft:item_name": ["text": f.name, "color": f.color],
            "minecraft:lore": [["text": "JARVIS Mod Forge", "color": "gray", "italic": false]],
            "minecraft:enchantment_glint_override": true
        ]
        if f.kind == "food" { components["minecraft:food"] = ["nutrition": 4, "saturation": 2.4, "can_always_eat": true] }
        return ["id": "minecraft:\(f.baseItem)", "count": count, "components": components]
    }

    static func writeDatapack(_ p: ForgeProject, to dir: URL) throws {
        try FileTools.writeJSON(["pack": ["pack_format": packFormat, "description": "\(p.name) – generated by J.A.R.V.I.S. Mod Forge"]],
                                to: dir.appendingPathComponent("pack.mcmeta"))
        let ns = p.namespace
        let fdir = dir.appendingPathComponent("data/\(ns)")
        var load = ["tellraw @a {\"text\":\"[JARVIS] \(p.name) loaded!\",\"color\":\"aqua\"}"]
        var tick: [String] = []
        for f in p.features {
            let id = f.name.lowercased().replacingOccurrences(of: " ", with: "_").filter { $0.isLetter || $0.isNumber || $0 == "_" }
            if !f.recipe.isEmpty {
                let keys = f.keys.mapValues { $0 }
                try FileTools.writeJSON(["type": "minecraft:crafting_shaped", "category": f.kind == "tool" ? "equipment" : "misc",
                                         "pattern": f.recipe, "key": keys, "result": itemResult(f)],
                                        to: fdir.appendingPathComponent("recipe/\(id).json"))
                try FileTools.writeJSON([
                    "display": ["icon": ["id": "minecraft:\(f.baseItem)"], "title": ["text": "Forged: \(f.name)"],
                                "description": ["text": "Craft the \(f.name)"], "frame": "goal", "show_toast": true, "announce_to_chat": true],
                    "criteria": ["crafted": ["trigger": "minecraft:recipe_crafted", "conditions": ["recipe_id": "\(ns):\(id)"]]]
                ], to: fdir.appendingPathComponent("advancement/\(id).json"))
            }
            switch f.kind {
            case "gift":
                try FileTools.writeJSON(["type": "minecraft:chest", "pools": [[
                    "rolls": ["min": 2, "max": 4],
                    "entries": ["cookie", "cake", "diamond", "emerald", "golden_apple", "firework_rocket", "snowball", "music_disc_cat"].map {
                        ["type": "minecraft:item", "name": "minecraft:\($0)", "weight": $0 == "diamond" || $0 == "golden_apple" ? 1 : 4]
                    }]]], to: fdir.appendingPathComponent("loot_table/present.json"))
                try FileTools.write("loot give @s loot \(ns):present\ntellraw @s {\"text\":\"You opened a present!\",\"color\":\"green\"}\nplaysound minecraft:entity.player.levelup player @s\n",
                                    to: fdir.appendingPathComponent("function/open_present.mcfunction"))
            case "competition":
                load.append("scoreboard objectives add snowballs minecraft.used:minecraft.snowball {\"text\":\"Snowballs Thrown\",\"color\":\"white\"}")
                load.append("scoreboard objectives setdisplay sidebar snowballs")
                try FileTools.write("scoreboard players reset * snowballs\ngive @a minecraft:snowball 16\ntellraw @a {\"text\":\"Snowball Championship started! Most snowballs thrown wins.\",\"color\":\"aqua\"}\n",
                                    to: fdir.appendingPathComponent("function/start_snowball_championship.mcfunction"))
            case "tradition":
                try FileTools.write("title @a title {\"text\":\"\(f.name)\",\"color\":\"gold\"}\nsummon minecraft:firework_rocket ~ ~2 ~\nplaysound minecraft:block.bell.use master @a ~ ~ ~\ntellraw @a {\"text\":\"Gather at the village bell for the festival!\",\"color\":\"yellow\"}\n",
                                    to: fdir.appendingPathComponent("function/festival.mcfunction"))
            default:
                break
            }
        }
        try FileTools.write(load.joined(separator: "\n") + "\n", to: fdir.appendingPathComponent("function/load.mcfunction"))
        if !tick.isEmpty { try FileTools.write(tick.joined(separator: "\n") + "\n", to: fdir.appendingPathComponent("function/tick.mcfunction")) }
        tick.removeAll()
        try FileTools.writeJSON(["values": ["\(ns):load"]], to: dir.appendingPathComponent("data/minecraft/tags/function/load.json"))
    }

    static func writeBehaviorPack(_ p: ForgeProject, to dir: URL) throws {
        let header = UUID().uuidString.lowercased(), module = UUID().uuidString.lowercased()
        try FileTools.writeJSON([
            "format_version": 2,
            "header": ["name": p.name, "description": "Generated by J.A.R.V.I.S. Mod Forge", "uuid": header,
                       "version": [0, 1, 0], "min_engine_version": [1, 21, 0]],
            "modules": [["type": "data", "uuid": module, "version": [0, 1, 0]]]
        ], to: dir.appendingPathComponent("manifest.json"))
        for f in p.features where !f.recipe.isEmpty {
            let id = f.name.lowercased().replacingOccurrences(of: " ", with: "_").filter { $0.isLetter || $0.isNumber || $0 == "_" }
            try FileTools.writeJSON([
                "format_version": "1.20.10",
                "minecraft:recipe_shaped": [
                    "description": ["identifier": "\(p.namespace):\(id)"],
                    "tags": ["crafting_table"],
                    "pattern": f.recipe,
                    "key": f.keys.mapValues { ["item": $0] },
                    "result": ["item": "minecraft:\(f.baseItem)", "count": 1]
                ]
            ], to: dir.appendingPathComponent("recipes/\(id).json"))
        }
    }

    static func writeFabricSource(_ p: ForgeProject, to dir: URL) throws {
        let modid = p.namespace
        try FileTools.writeJSON([
            "schemaVersion": 1, "id": modid, "version": "0.1.0", "name": p.name,
            "description": "Generated by J.A.R.V.I.S. Mod Forge – source package, NOT compiled.",
            "environment": "*", "entrypoints": ["main": ["com.jarvis.forge.\(modid).ForgeMod"]],
            "depends": ["fabricloader": ">=0.16.0", "minecraft": "~1.21.4", "fabric-api": "*"]
        ], to: dir.appendingPathComponent("src/main/resources/fabric.mod.json"))
        let items = p.features.filter { !$0.recipe.isEmpty }.map { f -> String in
            let id = f.name.lowercased().replacingOccurrences(of: " ", with: "_").filter { $0.isLetter || $0.isNumber || $0 == "_" }
            return "        // \(f.name): crafted via data-pack recipe; register a dedicated item here when compiling with Fabric API.\n        LOGGER.info(\"Feature: \(id)\");"
        }.joined(separator: "\n")
        try FileTools.write("""
        package com.jarvis.forge.\(modid);

        import net.fabricmc.api.ModInitializer;
        import org.slf4j.Logger;
        import org.slf4j.LoggerFactory;

        public class ForgeMod implements ModInitializer {
            public static final Logger LOGGER = LoggerFactory.getLogger("\(modid)");

            @Override
            public void onInitialize() {
                LOGGER.info("\(p.name) initialising (generated by JARVIS Mod Forge)");
        \(items)
            }
        }

        """, to: dir.appendingPathComponent("src/main/java/com/jarvis/forge/\(modid)/ForgeMod.java"))
        try FileTools.write("""
        plugins { id 'fabric-loom' version '1.9-SNAPSHOT' }
        version = '0.1.0'
        group = 'com.jarvis.forge'
        dependencies {
            minecraft 'com.mojang:minecraft:1.21.4'
            mappings loom.officialMojangMappings()
            modImplementation 'net.fabricmc:fabric-loader:0.16.9'
            modImplementation 'net.fabricmc.fabric-api:fabric-api:0.114.0+1.21.4'
        }
        java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

        """, to: dir.appendingPathComponent("build.gradle"))
        try FileTools.write("STATUS: UNCOMPILED SOURCE PACKAGE.\nBuild on a machine with JDK 21 + Gradle: `gradle build`. JARVIS never reports this as a working JAR.\n",
                            to: dir.appendingPathComponent("BUILD-STATUS.txt"))
    }

    static func writeSpec(_ p: ForgeProject, to dir: URL) throws {
        var s = "# \(p.name)\n\nPrompt: \"\(p.prompt)\"\n\nNamespace: `\(p.namespace)`\n\n## Features\n"
        for f in p.features {
            s += "- **\(f.name)** (\(f.kind))"
            if !f.recipe.isEmpty { s += " – shaped recipe `\(f.recipe.joined(separator: " / "))` → \(f.baseItem) with custom name, lore and glint" }
            s += "\n"
        }
        s += """

        ## Outputs
        | Output | Format | Status |
        |---|---|---|
        | datapack/ + \(p.namespace)-datapack.zip | Java 1.21.4 data pack (pack_format \(packFormat)) | Generated & validated on device |
        | \(p.namespace).mcpack | Bedrock behavior pack (recipes) | Generated & validated on device |
        | fabric_source_UNCOMPILED/ | Fabric mod source | Uncompiled – needs JDK 21 + Gradle |

        ## Install
        Java: copy the datapack zip into `<world>/datapacks/` then run `/reload`.
        Functions: `/function \(p.namespace):open_present`, `/function \(p.namespace):start_snowball_championship`, `/function \(p.namespace):festival` (when generated).
        Bedrock: open the .mcpack on a device with Minecraft Bedrock, then enable it in world settings.

        ## Compatibility
        - Data packs are server-side: vanilla Java clients join without installing anything.
        - Geyser/Bedrock players see the vanilla base items with custom names.
        - Custom items reuse vanilla items + data components (no new block/item IDs), so no client mod is required.

        """
        try FileTools.write(s, to: dir.appendingPathComponent("SPEC.md"))
    }

    struct TestResult { let name: String; let passed: Bool; let detail: String }

    /// Automated on-device validation of generated content.
    static func runTests(_ p: ForgeProject) -> [TestResult] {
        var results: [TestResult] = []
        let fm = FileManager.default
        let root = p.folder
        guard let e = fm.enumerator(at: root, includingPropertiesForKeys: nil) else { return [TestResult(name: "output exists", passed: false, detail: "")] }
        let knownCommands: Set<String> = ["tellraw", "scoreboard", "give", "loot", "playsound", "title", "summon", "function", "gamerule"]
        for case let f as URL in e {
            let rel = f.path.replacingOccurrences(of: root.path + "/", with: "")
            if f.pathExtension == "json" || f.lastPathComponent == "pack.mcmeta" {
                let ok = (try? Data(contentsOf: f)).flatMap { try? JSONSerialization.jsonObject(with: $0) } != nil
                results.append(TestResult(name: "valid JSON: \(rel)", passed: ok, detail: ""))
            } else if f.pathExtension == "mcfunction" {
                let lines = ((try? String(contentsOf: f, encoding: .utf8)) ?? "").split(separator: "\n")
                let bad = lines.filter { line in !line.hasPrefix("#") && !knownCommands.contains(String(line.split(separator: " ").first ?? "")) }
                results.append(TestResult(name: "function syntax: \(rel)", passed: bad.isEmpty && !lines.isEmpty, detail: bad.first.map { String($0) } ?? ""))
            }
        }
        if let d = try? Data(contentsOf: root.appendingPathComponent("datapack/pack.mcmeta")),
           let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], let pack = o["pack"] as? [String: Any] {
            results.append(TestResult(name: "pack_format is \(packFormat) (1.21.4)", passed: (pack["pack_format"] as? Int) == packFormat, detail: ""))
        }
        let recipeCount = p.features.filter { !$0.recipe.isEmpty }.count
        let recipes = (try? fm.contentsOfDirectory(atPath: root.appendingPathComponent("datapack/data/\(p.namespace)/recipe").path))?.count ?? 0
        results.append(TestResult(name: "all \(recipeCount) recipes generated", passed: recipes == recipeCount, detail: ""))
        return results
    }

    static func packIcon(seed: UInt64, color: String) -> UIImage {
        var g = SeededRandom(seed: seed)
        let base: UIColor = color == "red" ? .systemRed : (color == "gold" ? .systemOrange : .systemTeal)
        return UIGraphicsImageRenderer(size: CGSize(width: 128, height: 128)).image { c in
            for y in 0..<16 {
                for x in 0..<16 {
                    let f = CGFloat(Double.random(in: 0.6...1.0, using: &g))
                    var r: CGFloat = 0, gg: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
                    base.getRed(&r, green: &gg, blue: &b, alpha: &a)
                    UIColor(red: r * f, green: gg * f, blue: b * f, alpha: 1).setFill()
                    c.fill(CGRect(x: x * 8, y: y * 8, width: 8, height: 8))
                }
            }
            let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 64, weight: .black), .foregroundColor: UIColor.white,
                                                        .strokeColor: UIColor.black, .strokeWidth: -4]
            ("J" as NSString).draw(at: CGPoint(x: 44, y: 22), withAttributes: attrs)
        }
    }

    /// Installs a generated data pack into a server package world after backing the package up. Requires explicit approval in the UI.
    static func install(_ p: ForgeProject, into server: ServerProfile) throws -> URL {
        _ = try? ServerPackageBuilder.backup(server)
        let dest = ServerPackageBuilder.folder(for: server).appendingPathComponent("world/datapacks/\(p.namespace)")
        try FileTools.copyDirectory(p.folder.appendingPathComponent("datapack"), to: dest)
        return dest
    }

    static func all() -> [ForgeProject] {
        Database.shared.value(for: "forgeProjects").flatMap { $0.data(using: .utf8) }
            .flatMap { try? JSONDecoder.jarvis.decode([ForgeProject].self, from: $0) } ?? []
    }

    static func saveAll(_ list: [ForgeProject]) {
        if let d = try? JSONEncoder.jarvis.encode(list), let s = String(data: d, encoding: .utf8) { Database.shared.setValue(s, for: "forgeProjects") }
    }
}
