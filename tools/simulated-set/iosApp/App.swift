import UIKit
import SimulatedSetKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {}

@objc(FixtureSceneDelegate)
final class FixtureSceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession,
               options connectionOptions: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = FixtureControllerKt.fixtureController()
        self.window = window
        window.makeKeyAndVisible()
    }
}
