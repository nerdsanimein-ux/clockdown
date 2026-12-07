import SwiftUI
import UIKit
import Shared
import UserNotifications
import BackgroundTasks

/// The whole app is the shared Compose UI (shared/), shown full screen.
@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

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

/// Shows notifications while the app is open (iOS hides them otherwise), and runs background refresh when iOS allows it.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    static let refreshTask = "com.rishabh.clockdown.refresh"

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        BGTaskScheduler.shared.register(forTaskWithIdentifier: AppDelegate.refreshTask, using: nil) { task in
            AppDelegate.askForRefresh() // the next one; iOS picks the actual time
            var finished = false
            func finish(_ ok: Bool) { if !finished { finished = true; task.setTaskCompleted(success: ok) } }
            task.expirationHandler = { DispatchQueue.main.async { finish(false) } }
            MainViewControllerKt.backgroundRefresh { ok in finish(ok.boolValue) }
        }
        AppDelegate.askForRefresh()
        return true
    }

    /// Asks iOS for a background refresh in an hour at the earliest. iOS decides if and when, based on how the app is used.
    static func askForRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 3600)
        try? BGTaskScheduler.shared.submit(request)
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    /// A tap on a notification (it opens the right screen) or its "Snooze 5 min" button.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let content = response.notification.request.content
        if response.actionIdentifier == "snooze" {
            IosReminders.shared.snooze(title: content.title, body: content.body)
        } else if response.actionIdentifier == UNNotificationDefaultActionIdentifier, let open = content.userInfo["open"] as? String {
            IosOpen.shared.request(target: open)
        }
        completionHandler()
    }
}
