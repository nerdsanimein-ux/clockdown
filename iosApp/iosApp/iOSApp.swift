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
        // "-tab N" opens on a tab (used by the cloud screenshots).
        let args = ProcessInfo.processInfo.arguments
        let tab = args.firstIndex(of: "-tab").flatMap { i in i + 1 < args.count ? Int32(args[i + 1]) : nil } ?? 0
        return MainViewControllerKt.MainViewController(startTab: tab)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
