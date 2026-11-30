import SwiftUI
import Shared

/// The whole app is the shared Compose UI (shared/), shown full screen.
@main
struct iOSApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        // Launch arguments, used by the cloud screenshots: "-tab N", "-demo" (made-up data), "-signin", "-settings".
        let args = ProcessInfo.processInfo.arguments
        let tab = args.firstIndex(of: "-tab").flatMap { i in i + 1 < args.count ? Int32(args[i + 1]) : nil } ?? 0
        return MainViewControllerKt.MainViewController(
            startTab: tab, demo: args.contains("-demo"), signIn: args.contains("-signin"), settings: args.contains("-settings"),
            alarms: makeAlarmScheduler()
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
