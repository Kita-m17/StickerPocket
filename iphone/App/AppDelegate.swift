import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        true
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.tintColor = UIColor(red: 0x1f / 255, green: 0x5f / 255, blue: 0xd6 / 255, alpha: 1)
        window.rootViewController = TabsController()
        window.makeKeyAndVisible()
        self.window = window
    }
}

/// The two tabs: TikTok, and the sticker editor with your packs.
final class TabsController: UITabBarController {
    private let tiktok = TikTokController()
    private let editor = EditorController()

    override func viewDidLoad() {
        super.viewDidLoad()
        let browser = UINavigationController(rootViewController: tiktok)
        browser.tabBarItem = UITabBarItem(title: "TikTok", image: UIImage(systemName: "bubble.left.and.bubble.right"), tag: 0)
        editor.tabBarItem = UITabBarItem(title: "My stickers", image: UIImage(systemName: "square.grid.2x2"), tag: 1)
        viewControllers = [browser, editor]

        tiktok.onStickers = { [weak self] files in
            self?.selectedIndex = 1
            self?.editor.take(files)
        }
        editor.onOpenTikTok = { [weak self] in self?.selectedIndex = 0 }
        editor.loadViewIfNeeded() // starts the editor now, so it is ready when stickers arrive
        selectedIndex = UserDefaults.standard.integer(forKey: "tab") // the build uses this to photograph each tab
    }
}

extension UIViewController {
    func tell(_ title: String, _ words: String) {
        let alert = UIAlertController(title: title, message: words, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        present(alert, animated: true)
    }
}
