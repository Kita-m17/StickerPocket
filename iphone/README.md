# Sticker Pocket for iPhone

Save stickers from your TikTok messages and add them to WhatsApp as a pack. Early test version.

## Build it (no Mac needed)

1. Make a new **public** repository on GitHub, with nothing in it.
2. Choose **uploading an existing file** and drag in everything *inside* this folder, including `.github`. Commit.
3. Open the **Actions** tab. The build starts by itself and takes a while. A green tick means it worked.
4. Open the finished build and download **StickerPocket-iPhone** at the bottom. Unzip it to get `StickerPocket.ipa`.
   **pictures-and-logs** has screenshots of the app running on GitHub's test iPhone.

Upload only this folder. Never upload the main StickerPocket folder: it holds the private Android signing key.

## Put it on an iPhone from Windows

1. Install Sideloadly from sideloadly.io, plus the Apple software it asks for.
2. Connect the iPhone by cable and tap **Trust**.
3. Drop `StickerPocket.ipa` into Sideloadly, enter an Apple ID and press **Start**.
4. On the iPhone: Settings > General > VPN & Device Management, and trust that Apple ID.
5. Settings > Privacy & Security > Developer Mode, turn it on and restart.

With a free Apple ID the app stops opening after 7 days. Install it again the same way, without deleting it first.

## What is where

- `App/TikTokController.swift`: the TikTok tab
- `App/EditorController.swift`: the My stickers tab
- `App/WhatsApp.swift`: hands the pack to WhatsApp
- `web/picker.js`: finds stickers on TikTok's page and shows the chooser
- `web/` (everything else): a copy of the `website` folder's editor. Change it there, then copy it here.
- `project.yml` and `.github/workflows/build.yml`: how GitHub builds it
