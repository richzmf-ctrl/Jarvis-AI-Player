import SwiftUI

struct ConnectView: View {
    @EnvironmentObject var client: DirectorClient
    @EnvironmentObject var recorder: RecorderClient
    let onConnected: () -> Void
    var onRecorderOnly: () -> Void = {}

    @State private var host = ""
    @State private var port = "8765"
    @State private var key = ""
    @State private var recPort = "8766"
    @State private var recKey = ""
    @State private var testing = false
    @State private var testingRecorder = false
    @State private var message: String?
    @State private var recMessage: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Label("Scan the QR code that ZMF Companion shows on your PC with the iPhone Camera. The app fills everything in for you.",
                          systemImage: "qrcode.viewfinder")
                        .font(.footnote)
                } header: {
                    Text("Quick setup")
                }

                Section {
                    TextField("PC address, e.g. my-pc or 100.101.102.103", text: $host)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                    TextField("Access key", text: $key)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .font(.system(.body, design: .monospaced))
                } header: {
                    Text("Your PC")
                } footer: {
                    Text("The access key shows in green in Minecraft chat when you join a world, and in the ZMF Companion window.")
                }

                Section {
                    TextField("Port", text: $port).keyboardType(.numberPad)
                    Button {
                        Task { await test() }
                    } label: {
                        HStack {
                            Text(testing ? "Connecting…" : "Connect to Minecraft")
                            Spacer()
                            if testing { ProgressView() }
                        }
                    }
                    .disabled(testing || host.isEmpty || key.count < 8)
                    if let message {
                        Text(message).font(.footnote).foregroundStyle(.orange)
                    }
                } header: {
                    Text("Minecraft (ZMF Omniverse mod)")
                }

                Section {
                    TextField("Recorder port", text: $recPort).keyboardType(.numberPad)
                    TextField("Recorder key (blank = same key)", text: $recKey)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .font(.system(.body, design: .monospaced))
                    Button {
                        Task { await openRecorder() }
                    } label: {
                        HStack {
                            Label(testingRecorder ? "Checking…" : "Record my PC", systemImage: "record.circle")
                            Spacer()
                            if testingRecorder { ProgressView() }
                        }
                    }
                    .disabled(testingRecorder || host.isEmpty || (key.count < 8 && recKey.count < 8))
                    if let recMessage {
                        Text(recMessage).font(.footnote).foregroundStyle(.orange)
                    }
                } header: {
                    Text("Record your PC (ZMF Companion)")
                } footer: {
                    Text("ZMF Companion streams your PC's screen and sound live. This iPhone does the recording and saves the video to Photos for CapCut. Works with any game, not just Minecraft.")
                }

                Section("Use it from anywhere") {
                    Label("Install Tailscale (free) on your PC and this iPhone, and sign in to the same account on both.", systemImage: "1.circle")
                    Label("Keep Tailscale switched on in the iPhone's Tailscale app. It works over mobile data and any Wi-Fi.", systemImage: "2.circle")
                    Label("Leave the PC on with ZMF Companion open. For Minecraft, press F3+P so the game keeps running when the window isn't focused.", systemImage: "3.circle")
                    Link(destination: URL(string: "https://apps.apple.com/app/tailscale/id1470499037")!) {
                        Label("Get Tailscale for iPhone", systemImage: "arrow.down.app")
                    }
                }
                .font(.footnote)
            }
            .navigationTitle("Connect")
            .onAppear(perform: load)
            .onChange(of: recorder.host) { _, _ in load() }
        }
    }

    private func load() {
        host = client.host
        port = String(client.port)
        key = client.key
        recPort = String(recorder.port)
        recKey = recorder.recKey
    }

    private func save() {
        client.host = host.trimmingCharacters(in: .whitespacesAndNewlines)
        client.port = Int(port) ?? 8765
        client.key = key.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        recorder.port = Int(recPort) ?? 8766
        recorder.recKey = recKey.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    private func test() async {
        testing = true
        defer { testing = false }
        save()
        if await client.refresh() != nil {
            message = nil
            onConnected()
        } else {
            message = client.lastError
        }
    }

    private func openRecorder() async {
        testingRecorder = true
        defer { testingRecorder = false }
        save()
        if let err = await recorder.test() {
            recMessage = err
        } else {
            recMessage = nil
            onRecorderOnly()
        }
    }
}
