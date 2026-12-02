import TransitTrackerUi
import UIKit

/// One window, whose root is a [RootViewController] around the Kotlin app.
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = RootViewController(makeHost: Self.makeHost)
        window.makeKeyAndVisible()
        self.window = window
    }

    /// The demo graph; in debug builds `-ttShot <name>` opens one screenshot from the catalogue
    /// instead (iosApp/scripts/screenshots.sh uses it).
    private static func makeHost(onDarkTheme: @escaping (KotlinBoolean) -> Void) -> IosAppHost {
        #if DEBUG
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-ttShot"), i + 1 < args.count,
           let host = IosAppKt.makeShotHost(name: args[i + 1]) {
            return host
        }
        #endif
        return IosAppKt.makeDemoHost(onDarkTheme: onDarkTheme)
    }
}
