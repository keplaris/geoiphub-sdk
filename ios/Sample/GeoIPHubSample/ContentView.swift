import GeoIPHubTraffic
import SwiftUI
import UIKit

struct ContentView: View {
    @ObservedObject var model: SampleModel
    @State private var account = ""

    var body: some View {
        NavigationView {
            List {
                Section("Session") {
                    row("Decision", model.decision.state.rawValue)
                    row("Mode", model.decision.mode.rawValue)
                    row("Decided", model.decision.decided?.rawValue ?? "none")
                    row("Verdict", model.decision.verdict?.rawValue ?? "none")
                    row("Session", model.sessionId.map { String($0.prefix(8)) } ?? "none")
                    if model.decision.failOpen {
                        row("Failed open", model.decision.error?.code.rawValue ?? "yes")
                    }
                }
                Section("Check") {
                    ForEach(["login", "payment", "test_block", "test_scam_high", "test_timeout"], id: \.self) { a in
                        Button("check(\"\(a)\")") { model.check(a) }
                            .disabled(model.busy)
                    }
                    if let r = model.lastCheck {
                        row("Action", r.action.rawValue)
                        row("Verdict", r.verdict?.rawValue ?? "none")
                        row("Score", r.score.map(String.init) ?? "none")
                        row("Scam risk", r.scamRisk.rawValue)
                        row("Token", r.token == nil ? "none" : "received")
                        if let e = r.error { row("Error", e.code.rawValue) }
                    }
                }
                Section("Account and privacy") {
                    TextField("Internal user id", text: $account)
                        .textInputAutocapitalization(.never)
                        .disableAutocorrection(true)
                    Button("Identify") { GeoIPHub.identify(account.isEmpty ? nil : account) }
                    Toggle("Consent", isOn: Binding(get: { model.consent }, set: { model.setConsent($0) }))
                    SensitiveField(placeholder: "Amount (marked sensitive)")
                }
                Section("Tokens") {
                    Button("Link token") { model.requestLink() }
                    if let t = model.linkToken { row("Link", String(t.prefix(16)) + "…") }
                    Button("Sign API request") { model.sign() }
                    row("GeoIPHub-Proof", model.signedHeaders["GeoIPHub-Proof"] == nil ? "none" : "added")
                }
                Section {
                    Button("Show block screen", role: .destructive) { GeoIPHub.showBlockScreen() }
                }
                if let e = model.lastError {
                    Section("Last error") { row(e.code.rawValue, e.message) }
                }
            }
            .navigationTitle("GeoIPHub \(GeoIPHub.version)")
        }
        .navigationViewStyle(.stack)
    }

    private func row(_ k: String, _ v: String) -> some View {
        HStack {
            Text(k)
            Spacer()
            Text(v).foregroundColor(.secondary).font(.body.monospaced())
        }
    }
}

struct SensitiveField: UIViewRepresentable {
    let placeholder: String

    func makeUIView(context: Context) -> UITextField {
        let f = UITextField()
        f.placeholder = placeholder
        f.keyboardType = .decimalPad
        GeoIPHub.markSensitive(f)
        return f
    }

    func updateUIView(_ view: UITextField, context: Context) {}
}
