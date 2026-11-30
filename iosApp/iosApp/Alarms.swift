import Foundation
import SwiftUI
import Shared

#if canImport(AlarmKit)
import AlarmKit

/// What a Clockdown alarm carries (nothing extra: the title says it all).
@available(iOS 26.0, *)
struct ClockdownAlarm: AlarmMetadata {}

/// Loud alarms through AlarmKit (iOS 26): they ring like the Clock app, even on silent, with a Stop button.
@available(iOS 26.0, *)
final class AlarmKitScheduler: NSObject, AlarmScheduler {
    func isAvailable() -> Bool { true }

    func cancelAll() {
        for alarm in (try? AlarmManager.shared.alarms) ?? [] {
            try? AlarmManager.shared.cancel(id: alarm.id)
        }
    }

    func schedule(id: String, title: String, epochSeconds: Double) {
        Task {
            guard (try? await AlarmManager.shared.requestAuthorization()) == .authorized else { return }
            let alert = AlarmPresentation.Alert(
                title: LocalizedStringResource(stringLiteral: title),
                stopButton: AlarmButton(text: "Stop", textColor: .white, systemImageName: "stop.circle")
            )
            let attributes = AlarmAttributes<ClockdownAlarm>(presentation: AlarmPresentation(alert: alert), tintColor: .indigo)
            let config = AlarmManager.AlarmConfiguration<ClockdownAlarm>(
                schedule: .fixed(Date(timeIntervalSince1970: epochSeconds)), attributes: attributes
            )
            _ = try? await AlarmManager.shared.schedule(id: UUID(), configuration: config)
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
