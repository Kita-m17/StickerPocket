import UIKit
import WebKit

/// The same sticker editor as the website, opened from files inside the app.
final class EditorController: UIViewController, WKNavigationDelegate, WKScriptMessageHandler {
    var onOpenTikTok: (() -> Void)?

    private static let start = URL(string: "stickerpocket://app/index.html")!
    private var web: WKWebView!
    private var ready = false
    private var waiting: [[String: String]] = []

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.setURLSchemeHandler(BundledFiles(), forURLScheme: "stickerpocket")
        config.userContentController.add(self, name: "pocket")
        web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = self
        web.isOpaque = false
        web.backgroundColor = .systemBackground
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: safe.topAnchor),
            web.leadingAnchor.constraint(equalTo: safe.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: safe.trailingAnchor),
            web.bottomAnchor.constraint(equalTo: safe.bottomAnchor),
        ])
        web.load(URLRequest(url: Self.start))
    }

    /// Stickers from the TikTok tab. They go straight into the open pack.
    func take(_ files: [[String: String]]) {
        waiting += files
        guard ready, !waiting.isEmpty else { return }
        let now = waiting
        waiting = []
        web.callAsyncJavaScript("window.takeFromPhone(files)", arguments: ["files": now], in: nil, in: .page) { [weak self] result in
            if case .failure(let error) = result { self?.tell("Those stickers didn't open", error.localizedDescription) }
        }
    }

    /// The Add tab: the editor's own page for photos and videos, with the picker open where iOS allows it.
    func add() {
        web.evaluateJavaScript("document.getElementById('go-edit').click(); document.getElementById('open').click(); true",
                               in: nil, in: .page, completionHandler: nil)
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        ready = true
        take([])
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        ready = false
        webView.reload()
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
        guard let url = action.request.url else { return .cancel }
        if url.scheme == "stickerpocket" { return .allow }
        if url.scheme == "https" { _ = await UIApplication.shared.open(url) } // links open in Safari
        return .cancel
    }

    // MARK: - Messages from the editor (see phoneApp in app.js)

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let m = message.body as? [String: Any], let type = m["type"] as? String else { return }
        switch type {
        case "tiktok":
            onOpenTikTok?()
        case "theme":
            let mode = m["mode"] as? String
            view.window?.overrideUserInterfaceStyle = mode == "dark" ? .dark : mode == "light" ? .light : .unspecified
        case "whatsapp":
            guard let pack = m["pack"] as? [String: Any] else { return }
            if let problem = WhatsApp.send(pack) { tell("That didn't reach WhatsApp", problem) }
        case "save":
            guard let name = m["name"] as? String, let text = m["data"] as? String, let data = Data(base64Encoded: text) else { return }
            share(data, named: name)
        default:
            break
        }
    }

    private func share(_ data: Data, named name: String) {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent((name as NSString).lastPathComponent)
        do { try data.write(to: file) } catch { return tell("That didn't save", error.localizedDescription) }
        let sheet = UIActivityViewController(activityItems: [file], applicationActivities: nil)
        sheet.popoverPresentationController?.sourceView = view // iPads need to know where to point
        sheet.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        present(sheet, animated: true)
    }
}

/// Serves the files in the web folder to the editor.
final class BundledFiles: NSObject, WKURLSchemeHandler {
    private static let types = ["html": "text/html", "js": "text/javascript", "png": "image/png",
                                "webmanifest": "application/manifest+json"]

    func webView(_ webView: WKWebView, start task: WKURLSchemeTask) {
        guard let url = task.request.url,
              let file = Bundle.main.resourceURL?.appendingPathComponent("web").appendingPathComponent(url.lastPathComponent),
              let data = try? Data(contentsOf: file),
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: [
                  "Content-Type": (Self.types[url.pathExtension] ?? "application/octet-stream") + "; charset=utf-8",
                  "Content-Length": String(data.count)]) else {
            task.didFailWithError(URLError(.fileDoesNotExist))
            return
        }
        task.didReceive(response)
        task.didReceive(data)
        task.didFinish()
    }

    func webView(_ webView: WKWebView, stop task: WKURLSchemeTask) {}
}
