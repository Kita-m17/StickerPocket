import UIKit

/// Hands a finished pack to WhatsApp the way WhatsApp's own sample app does:
/// the pack goes on the clipboard in WhatsApp's format, then WhatsApp opens and asks to add it.
@MainActor
enum WhatsApp {
    /// Returns what went wrong, or nil if WhatsApp is opening.
    static func send(_ pack: [String: Any]) -> String? {
        guard let app = URL(string: "whatsapp://stickerPack"), UIApplication.shared.canOpenURL(app) else {
            return "WhatsApp isn't installed on this phone."
        }
        guard let stickers = pack["stickers"] as? [[String: Any]], (3...30).contains(stickers.count) else {
            return "A pack needs 3 to 30 stickers."
        }
        guard JSONSerialization.isValidJSONObject(pack), let data = try? JSONSerialization.data(withJSONObject: pack) else {
            return "The pack couldn't be prepared."
        }
        UIPasteboard.general.setItems([["net.whatsapp.third-party.sticker-pack": data]],
                                      options: [.localOnly: true, .expirationDate: Date().addingTimeInterval(60)])
        UIApplication.shared.open(app)
        return nil
    }
}
