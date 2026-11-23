import GeoIPHubTraffic
import SwiftUI

@main
struct SampleApp: App {
    @StateObject private var model = SampleModel()

    init() {
        let env = ProcessInfo.processInfo.environment
        var o = GeoIPHubOptions()
        o.logLevel = .debug
        o.inline = InlineOptions(hosts: ["api.example.com"])
        o.modules.touchBehaviour = true
        if let e = env["GH_ENDPOINT"], let u = URL(string: e) { o.endpoint = u }
        GeoIPHub.start(appKey: env["GH_APP_KEY"] ?? "ak_test_SampleAppKeyForSimulat01", options: o)
    }

    var body: some Scene {
        WindowGroup {
            ContentView(model: model)
        }
    }
}
