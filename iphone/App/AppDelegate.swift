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

/// The same tabs as the Android app: My stickers, Add, TikTok.
final class TabsController: UITabBarController, UITabBarControllerDelegate {
    private let tiktok = TikTokController()
    private let editor = EditorController()
    private let add = UIViewController() // never shown: tapping it opens the editor

    override func viewDidLoad() {
        super.viewDidLoad()
        let browser = UINavigationController(rootViewController: tiktok)
        browser.tabBarItem = UITabBarItem(title: "TikTok", image: UIImage(systemName: "bubble.left.and.bubble.right"), tag: 2)
        editor.tabBarItem = UITabBarItem(title: "My stickers", image: UIImage(systemName: "square.grid.2x2"), tag: 0)
        add.tabBarItem = UITabBarItem(title: "Add", image: UIImage(systemName: "plus"), tag: 1)
        viewControllers = [editor, add, browser]
        delegate = self

        tiktok.onStickers = { [weak self] files in
            self?.selectedIndex = 0
            self?.editor.take(files)
        }
        editor.onOpenTikTok = { [weak self] in self?.selectedIndex = 2 }
        editor.loadViewIfNeeded() // starts the editor now, so it is ready when stickers arrive
        // Opens on My stickers. The build starts the app with "-tab 0" to photograph TikTok.
        selectedIndex = UserDefaults.standard.string(forKey: "tab") == "0" ? 2 : 0
    }

    func tabBarController(_ tabs: UITabBarController, shouldSelect controller: UIViewController) -> Bool {
        guard controller === add else { return true }
        selectedIndex = 0
        editor.add()
        return false
    }
}

extension UIViewController {
    func tell(_ title: String, _ words: String) {
        let alert = UIAlertController(title: title, message: words, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        present(alert, animated: true)
    }
}
