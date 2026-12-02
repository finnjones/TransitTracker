import TransitTrackerUi
import UIKit

/// Hosts the Compose app full screen (Compose keeps clear of the bars, the notch and the
/// keyboard itself, with `WindowInsets.safeDrawing`) and does the two things only UIKit can:
///
/// - the status bar icons follow the app's theme, light on Night and dark on Day, whatever the
///   system appearance is (Compose reports the theme through `onDarkTheme`);
/// - a swipe in from the left edge is system back, as on Android, where the on-screen chevron
///   on every page header is the other way back.
final class RootViewController: UIViewController {
    private let makeHost: (@escaping (KotlinBoolean) -> Void) -> IosAppHost
    private var host: IosAppHost?
    /// Night until the app says otherwise (the launch screen is the Night screen colour).
    private var dark = true

    init(makeHost: @escaping (@escaping (KotlinBoolean) -> Void) -> IosAppHost) {
        self.makeHost = makeHost
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(named: "LaunchBackground")
        let host = makeHost { [weak self] dark in self?.setDark(dark.boolValue) }
        self.host = host
        let child = host.viewController
        addChild(child)
        child.view.frame = view.bounds
        child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(child.view)
        child.didMove(toParent: self)

        let edge = UIScreenEdgePanGestureRecognizer(target: self, action: #selector(edgeSwipe(_:)))
        edge.edges = .left
        view.addGestureRecognizer(edge)
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { dark ? .lightContent : .darkContent }

    override var childForStatusBarStyle: UIViewController? { nil }

    private func setDark(_ value: Bool) {
        guard value != dark else { return }
        dark = value
        setNeedsStatusBarAppearanceUpdate()
    }

    @objc private func edgeSwipe(_ gesture: UIScreenEdgePanGestureRecognizer) {
        guard gesture.state == .ended else { return }
        // Back only for a deliberate swipe: a third of the way across, or a quick flick.
        let distance = gesture.translation(in: view).x
        let speed = gesture.velocity(in: view).x
        if distance > view.bounds.width / 3 || speed > 800 {
            _ = host?.back()
        }
    }
}
