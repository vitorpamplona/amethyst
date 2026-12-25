import AmethystKit
import SwiftUI
import UIKit

/// The app's entry point. It only hosts the shared Kotlin UI (`MainViewController` in :iosApp),
/// the same AmethystApp that Android and the desktop run.
@main
struct AmethystIOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            SharedAppView()
                // The shared UI draws edge to edge and pads itself with the safe-area insets, as on Android.
                .ignoresSafeArea()
        }
    }
}

private struct SharedAppView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/// Runs before any window exists: the notification-center delegate has to be in place by the end of
/// launch, or a reminder tapped while the app was closed is not handed to it.
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        MainViewControllerKt.installLaunchHandlers()
        return true
    }
}
