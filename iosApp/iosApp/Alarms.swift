import Foundation
import SwiftUI
import Shared

#if canImport(AlarmKit)
import AlarmKit
import ActivityKit

/// What a Clockdown alarm carries (nothing extra: the title says it all).
@available(iOS 26.0, *)
struct ClockdownAlarm: AlarmMetadata {}

/// Loud alarms through AlarmKit (iOS 26): they ring like the Clock app, even on silent, with a Stop button.
@available(iOS 26.0, *)
final class AlarmKitScheduler: NSObject, AlarmScheduler {
    /// False once alarms are turned off for Clockdown, so its reminders fall back to notifications instead of being lost.
    func isAvailable() -> Bool { AlarmManager.shared.authorizationState != .denied }

    /// One fixed AlarmKit id per Clockdown reminder, so scheduling it again replaces it instead of ringing twice.
    private var ids: [String: UUID] = [:]
    /// The one permission request every reminder waits for (asking once per reminder at the same time loses the prompt).
    private var asking: Task<Void, Never>?
    /** How the last scheduling went, shown by Settings' "Test alarm". */
    private var last = "No alarm set yet."

    func status() -> String {
        let waiting = (try? AlarmManager.shared.alarms.count).map(String.init) ?? "unknown"
        return "Permission: \(AlarmManager.shared.authorizationState). Alarms waiting: \(waiting). \(last)"
    }

    func cancelAll() {
        for alarm in (try? AlarmManager.shared.alarms) ?? [] {
            try? AlarmManager.shared.cancel(id: alarm.id)
        }
    }

    func schedule(id: String, title: String, epochSeconds: Double, sound: String) {
        let uuid = ids[id] ?? UUID()
        ids[id] = uuid
        if AlarmManager.shared.authorizationState == .notDetermined && asking == nil {
            asking = Task { @MainActor in _ = try? await AlarmManager.shared.requestAuthorization() }
        }
        let ask = asking
        Task { @MainActor in
            await ask?.value
            let auth = AlarmManager.shared.authorizationState
            guard auth == .authorized else { self.last = "Not allowed (\(auth))."; print("Clockdown alarms: not allowed (\(auth))"); return }
            try? AlarmManager.shared.cancel(id: uuid)
            let alert = AlarmPresentation.Alert(
                title: LocalizedStringResource(stringLiteral: title),
                stopButton: AlarmButton(text: "Stop", textColor: .white, systemImageName: "stop.circle")
            )
            let attributes = AlarmAttributes<ClockdownAlarm>(presentation: AlarmPresentation(alert: alert), tintColor: .indigo)
            let config = AlarmManager.AlarmConfiguration<ClockdownAlarm>(
                schedule: .fixed(Date(timeIntervalSince1970: epochSeconds)), attributes: attributes, sound: .named(sound)
            )
            do {
                _ = try await AlarmManager.shared.schedule(id: uuid, configuration: config)
                self.last = "Set \(id) for \(Date(timeIntervalSince1970: epochSeconds).formatted(date: .omitted, time: .standard))."
            } catch {
                self.last = "Couldn't set \(id): \(error)"
                print("Clockdown alarms: couldn't set \(id): \(error)")
            }
        }
    }
}
#endif

/// AlarmKit when this iPhone has it (iOS 26 and an Xcode that knows it), otherwise none: reminders are then notifications.
func makeAlarmScheduler() -> AlarmScheduler? {
    #if canImport(AlarmKit)
    if #available(iOS 26.0, *) { return AlarmKitScheduler() }
    #endif
    return nil
}
