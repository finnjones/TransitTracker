import UIKit

/// The app's entry point. Everything on screen is Compose (TransitTrackerUi, built from
/// app/ui by the "Compile Kotlin framework" build phase); this shell only hosts it.
@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        UISceneConfiguration(name: "Default Configuration", sessionRole: connectingSceneSession.role)
    }
}
