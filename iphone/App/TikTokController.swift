import UIKit
import WebKit

/// TikTok's own website in a small browser. You sign in on TikTok's page; the app never reads your password.
/// web/picker.js runs beside the page, finds the stickers on screen and lets you choose which to save.
final class TikTokController: UIViewController, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandlerWithReply {
    var onStickers: (([[String: String]]) -> Void)?

    private static let messages = URL(string: "https://www.tiktok.com/messages")!
    /// TikTok only shows Messages to computers, so the page is asked for as Safari on a Mac.
    private static let desktopAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
        + "(KHTML, like Gecko) Version/18.5 Safari/605.1.15"
    private static let mediaHosts = "(^|\\.)(tiktokcdn[a-z-]*\\.com|tiktokv\\.(com|us)|ibyteimg\\.com|byteimg\\.com"
        + "|ibytedtos\\.com|byteoversea\\.com|muscdn\\.com|tiktok\\.com|giphy\\.com)$"
    private static let widths: [CGFloat] = [380, 460, 560, 660, 760, 920, 1100, 1280]

    /// A separate world: TikTok's page can't see or call the app's script.
    private let world = WKContentWorld.world(name: "pocket")
    private var web: WKWebView!
    private let save = UIButton(type: .system)
    private let chat = UIButton(type: .system)
    private let progress = UIProgressView(progressViewStyle: .bar)
    private var watching: NSKeyValueObservation?
    private var basket: [[String: String]] = []
    private var actionsHeight: NSLayoutConstraint!
    private var chatOnly = false
    private var desktop = true
    private var zoom = 3
    private var chatZoom = 1

    // MARK: - Screen

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        title = "TikTok"

        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.userContentController.addScriptMessageHandler(self, contentWorld: world, name: "pocket")
        if let url = Bundle.main.url(forResource: "picker", withExtension: "js", subdirectory: "web"),
           let source = try? String(contentsOf: url, encoding: .utf8) {
            config.userContentController.addUserScript(
                WKUserScript(source: source, injectionTime: .atDocumentEnd, forMainFrameOnly: true, in: world))
        }
        web = WKWebView(frame: .zero, configuration: config)
        web.customUserAgent = Self.desktopAgent
        web.navigationDelegate = self
        web.uiDelegate = self
        web.allowsBackForwardNavigationGestures = true
        zoom = view.bounds.width < 600 ? 3 : 6

        navigationItem.leftBarButtonItem = UIBarButtonItem(image: UIImage(systemName: "chevron.left"),
            primaryAction: UIAction(title: "Back", image: UIImage(systemName: "chevron.left")) { [weak self] _ in self?.web.goBack() })
        let refresh = UIBarButtonItem(primaryAction: UIAction(title: "Refresh",
            image: UIImage(systemName: "arrow.clockwise")) { [weak self] _ in self?.web.reload() })
        let more = UIBarButtonItem(title: "More", image: UIImage(systemName: "ellipsis.circle"), menu: menu())
        navigationItem.rightBarButtonItems = [more, refresh]

        var filled = UIButton.Configuration.filled()
        filled.title = "Save stickers"
        save.configuration = filled
        save.isHidden = true
        save.addAction(UIAction { [weak self] _ in self?.run("pocket.open()") }, for: .touchUpInside)
        var plain = UIButton.Configuration.gray()
        plain.title = "Chat only"
        chat.configuration = plain
        chat.isHidden = true
        chat.addAction(UIAction { [weak self] _ in
            self?.chatOnly.toggle()
            self?.run("pocket.tick()")
        }, for: .touchUpInside)

        let actions = UIStackView(arrangedSubviews: [chat, save])
        actions.spacing = 10
        actions.distribution = .fillEqually
        for part in [web, progress, actions] as [UIView] {
            part.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(part)
        }
        let safe = view.safeAreaLayoutGuide
        actionsHeight = actions.heightAnchor.constraint(equalToConstant: 0)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: safe.topAnchor),
            web.leadingAnchor.constraint(equalTo: safe.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: safe.trailingAnchor),
            web.bottomAnchor.constraint(equalTo: actions.topAnchor, constant: -8),
            progress.topAnchor.constraint(equalTo: safe.topAnchor),
            progress.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            progress.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            actions.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: 14),
            actions.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -14),
            actions.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -8),
            actionsHeight,
        ])
        watching = web.observe(\.estimatedProgress) { [weak self] web, _ in
            DispatchQueue.main.async { [weak self] in
                self?.progress.progress = Float(web.estimatedProgress)
                self?.progress.isHidden = web.estimatedProgress >= 1
            }
        }
        web.load(URLRequest(url: Self.messages))
    }

    private func menu() -> UIMenu {
        func item(_ title: String, _ icon: String, _ work: @escaping (TikTokController) -> Void) -> UIAction {
            UIAction(title: title, image: UIImage(systemName: icon)) { [weak self] _ in
                if let self { work(self) }
            }
        }
        return UIMenu(children: [
            item("Messages", "bubble.left") { $0.web.load(URLRequest(url: Self.messages)) },
            item("Bigger text", "plus.magnifyingglass") { $0.resize(-1) },
            item("Smaller text", "minus.magnifyingglass") { $0.resize(1) },
            item("Switch phone or desktop site", "iphone") {
                $0.desktop.toggle()
                $0.web.customUserAgent = $0.desktop ? Self.desktopAgent : nil
                $0.web.reload()
            },
            item("Copy problem report", "doc.on.doc") { $0.report() },
            item("How this works", "questionmark.circle") {
                $0.tell("Saving TikTok stickers", "1. In the TikTok app, send the stickers you want to a chat.\n\n"
                    + "2. Sign in here with your phone number, email or username, and open that chat.\n\n"
                    + "3. Scroll past the stickers, tap Save stickers and choose the ones you want.")
            },
            item("Sign out", "rectangle.portrait.and.arrow.right") { $0.signOut() },
        ])
    }

    private func resize(_ step: Int) {
        if chatOnly { chatZoom = min(3, max(0, chatZoom + step)) }
        else { zoom = min(Self.widths.count - 1, max(1, zoom + step)) }
        run("pocket.tick()")
    }

    private func run(_ script: String) {
        web.evaluateJavaScript("typeof pocket === 'object' && void " + script, in: nil, in: world, completionHandler: nil)
    }

    /// Media types and server names only: no messages, names or sign-in details.
    private func report() {
        web.evaluateJavaScript("typeof pocket === 'object' ? pocket.report() : 'no picker on this page'", in: nil, in: world) { [weak self] result in
            UIPasteboard.general.string = (try? result.get()) as? String ?? "no answer"
            self?.tell("Report copied", "Paste it in your chat with Claude.")
        }
    }

    private func signOut() {
        let store = WKWebsiteDataStore.default(), types = WKWebsiteDataStore.allWebsiteDataTypes()
        store.fetchDataRecords(ofTypes: types) { records in
            // Only TikTok's data: the editor's packs are kept in the same place.
            store.removeData(ofTypes: types, for: records.filter { $0.displayName.contains("tiktok") }) { [weak self] in
                self?.web.load(URLRequest(url: Self.messages))
            }
        }
    }

    // MARK: - Messages from picker.js

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) async -> (Any?, String?) {
        guard message.frameInfo.isMainFrame, let m = message.body as? [String: Any], let type = m["type"] as? String else {
            return (nil, "Not understood")
        }
        switch type {
        case "state":
            let count = m["count"] as? Int ?? 0, inChat = m["chat"] as? Bool ?? false
            let messages = m["messages"] as? Bool ?? false
            let signedIn = await isSignedIn()
            if !messages { chatOnly = false }
            save.isHidden = !(messages && signedIn)
            save.configuration?.title = count > 0 ? "Save stickers (\(count))" : "Save stickers"
            chat.configuration?.title = chatOnly ? "All chats" : "Chat only"
            chat.isHidden = !(chatOnly || inChat && view.bounds.width < 600)
            actionsHeight.constant = save.isHidden && chat.isHidden ? 0 : 46
            let screen = web.bounds.width
            let width = desktop ? max(screen, Self.widths[chatOnly ? chatZoom : zoom]) : 0
            return (["screen": Double(screen), "width": Double(width), "chatOnly": chatOnly], nil)
        case "start":
            basket = []
            return (true, nil)
        case "sticker":
            if let data = m["data"] as? String, data.hasPrefix("data:") {
                basket.append(["data": data])
                return (true, nil)
            }
            guard let text = m["url"] as? String, let url = URL(string: text), let file = await download(url) else { return (false, nil) }
            basket.append(["data": file])
            return (true, nil)
        case "done":
            let files = basket
            basket = []
            if !files.isEmpty { onStickers?(files) }
            return (true, nil)
        default:
            return (nil, "Not understood")
        }
    }

    /// Only whether TikTok's sign-in cookie is there; its value is never used.
    private func isSignedIn() async -> Bool {
        await web.configuration.websiteDataStore.httpCookieStore.allCookies()
            .contains { $0.name == "sessionid" && !$0.value.isEmpty && $0.domain.hasSuffix("tiktok.com") }
    }

    /// Fetches one sticker from TikTok's media servers, as a data: address the editor can open.
    private func download(_ url: URL) async -> String? {
        guard Self.isMedia(url) else { return nil }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 20
        for cookie in await web.configuration.websiteDataStore.httpCookieStore.allCookies() {
            config.httpCookieStorage?.setCookie(cookie) // only sent to the sites they belong to
        }
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }
        var request = URLRequest(url: url)
        request.setValue(Self.desktopAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("https://www.tiktok.com/", forHTTPHeaderField: "Referer")
        request.setValue("image/webp,image/png,image/gif,video/mp4,*/*;q=0.5", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode),
              !data.isEmpty, data.count < 20_000_000 else { return nil }
        let kind = http.mimeType ?? ""
        guard kind.hasPrefix("image/") || kind.hasPrefix("video/") || kind == "application/octet-stream" else { return nil }
        return "data:\(kind);base64," + data.base64EncodedString()
    }

    private static func isMedia(_ url: URL) -> Bool {
        guard url.scheme == "https", let host = url.host else { return false }
        return host.range(of: mediaHosts, options: .regularExpression) != nil
    }

    // MARK: - Staying on TikTok

    private static func isTikTok(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", let host = url.host else { return false }
        return host == "tiktok.com" || host.hasSuffix(".tiktok.com")
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
        guard let url = action.request.url else { return .cancel }
        if action.targetFrame?.isMainFrame == false { // parts inside the page, such as a puzzle check
            return ["https", "about", "blob", "data"].contains(url.scheme ?? "") ? .allow : .cancel
        }
        if Self.isTikTok(url) || url.scheme == "about" { return .allow }
        if url.scheme == "https" { // other schemes are only "open the TikTok app" buttons
            tell("Only TikTok opens here", "Sign in with your phone number, email or username instead.")
        }
        return .cancel
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if Self.isTikTok(action.request.url) { web.load(action.request) }
        return nil
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { webView.reload() }
}
