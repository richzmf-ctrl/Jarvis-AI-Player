import SwiftUI

/// Hand your character to the AI: a goal, your rules, and a live checklist of how it plans to get there.
struct AutopilotView: View {
    @EnvironmentObject var client: DirectorClient
    @Environment(\.dismiss) private var dismiss
    @State private var ap: AutopilotState?
    @State private var goal = ""
    @State private var rules: [String] = []
    @State private var newRule = ""
    @State private var editing = false

    private let quickGoals = ["Get diamonds", "Get iron", "Mine stone", "Gather wood", "Explore", "Stay here"]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Toggle(isOn: Binding(get: { ap?.on ?? false },
                                         set: { v in Task { ap = await client.setAutopilot(on: v, goal: goal.isEmpty ? nil : goal, rules: rules) } })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Autopilot").font(.headline)
                            Text(ap?.doing ?? "Connecting…").font(.caption).foregroundStyle(.secondary).lineLimit(2)
                        }
                    }
                } footer: {
                    Text("The AI plays your character the human way: it only uses what it can see, mines for real, and follows your rules. F9 toggles it in game.")
                }

                Section("Goal") {
                    TextField("e.g. get diamonds", text: $goal, onEditingChanged: { editing = $0 })
                        .onSubmit { Task { ap = await client.setAutopilot(goal: goal) } }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(quickGoals, id: \.self) { g in
                                Button(g) { goal = g; Task { ap = await client.setAutopilot(goal: g) } }
                                    .buttonStyle(.bordered).font(.caption)
                            }
                        }
                    }
                }

                if let ap, !ap.checklist.isEmpty {
                    Section("Plan") {
                        ForEach(ap.checklist, id: \.self) { item in
                            HStack(spacing: 10) {
                                Image(systemName: item.done ? "checkmark.circle.fill" : item.current ? "arrow.right.circle.fill" : "circle")
                                    .foregroundStyle(item.done ? .green : item.current ? .yellow : .secondary)
                                Text(item.text)
                                    .foregroundStyle(item.later ? .secondary : .primary)
                                    .fontWeight(item.current ? .semibold : .regular)
                            }
                        }
                    }
                }

                Section {
                    ForEach(rules, id: \.self) { r in Text(r) }
                        .onDelete { idx in
                            rules.remove(atOffsets: idx)
                            Task { ap = await client.setAutopilot(rules: rules) }
                        }
                    HStack {
                        TextField("Add a rule, e.g. never attack Juniper", text: $newRule)
                            .onSubmit(addRule)
                        Button("Add", action: addRule).disabled(newRule.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } header: {
                    Text("Rules")
                } footer: {
                    Text("Examples: don't take Sovereign form · never attack Rook · stay within 200 blocks · don't break blocks near home · don't sprint")
                }

                if let ap, !ap.understood.isEmpty {
                    Section("How the AI understood them") {
                        ForEach(ap.understood, id: \.self) { u in
                            Label(u, systemImage: u.hasPrefix("Noted") ? "text.bubble" : "checkmark.shield").font(.footnote)
                        }
                    }
                }

                if let ap, !ap.log.isEmpty {
                    Section("Recent") {
                        ForEach(Array(ap.log.suffix(12).reversed().enumerated()), id: \.offset) { _, line in
                            Text(line).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle("Autopilot")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .task {
                if let s = await client.autopilot() {
                    ap = s
                    goal = s.goalText
                    rules = s.rules
                }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(2))
                    if let s = await client.autopilot() {
                        ap = s
                        if !editing && goal.isEmpty { goal = s.goalText }
                    }
                }
            }
        }
    }

    private func addRule() {
        let r = newRule.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !r.isEmpty else { return }
        rules.append(r)
        newRule = ""
        Task { ap = await client.setAutopilot(rules: rules) }
    }
}
