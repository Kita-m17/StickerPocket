package com.stickerpocket.app;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** The content provider WhatsApp reads packs from (see github.com/WhatsApp/stickers). */
public class StickerProvider extends ContentProvider {
    static final String AUTHORITY = "com.stickerpocket.app.stickers";

    private static final String[] PACK_COLUMNS = {
        "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
        "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
        "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
        "sticker_pack_license_agreement_website", "image_data_version",
        "whatsapp_will_not_cache_stickers", "animated_sticker_pack"};

    @Override public boolean onCreate() { return true; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        List<String> s = uri.getPathSegments();
        if (s.isEmpty()) return null;
        if (s.get(0).equals("metadata")) {
            MatrixCursor c = new MatrixCursor(PACK_COLUMNS);
            for (Store.Pack p : Store.all(getContext())) {
                if (p.stickers.size() < Store.MIN) continue;
                if (s.size() > 1 && !s.get(1).equals(p.id)) continue;
                c.addRow(new Object[]{p.id, p.name, "Sticker Pocket", "tray.png", "", "", "", "", "", "",
                        String.valueOf(p.version), 0, p.animated ? 1 : 0});
            }
            return c;
        }
        if (s.get(0).equals("stickers") && s.size() > 1) {
            MatrixCursor c = new MatrixCursor(new String[]{
                    "sticker_file_name", "sticker_emoji", "sticker_accessibility_text"});
            Store.Pack p = Store.load(getContext(), s.get(1));
            if (p != null)
                for (String f : p.stickers) c.addRow(new Object[]{f, "\uD83D\uDE02", "Sticker"});
            return c;
        }
        return null;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> s = uri.getPathSegments();
        if (s.size() != 3 || !s.get(0).equals("stickers_asset")) throw new FileNotFoundException();
        Store.Pack p = Store.load(getContext(), s.get(1));
        String name = s.get(2);
        if (p == null || !(name.equals("tray.png") || p.stickers.contains(name)))
            throw new FileNotFoundException();
        File f = new File(Store.dir(getContext(), p.id), name);
        return new AssetFileDescriptor(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY),
                0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    @Override
    public String getType(Uri uri) {
        List<String> s = uri.getPathSegments();
        if (s.isEmpty()) return null;
        if (s.get(0).equals("metadata"))
            return (s.size() > 1 ? "vnd.android.cursor.item" : "vnd.android.cursor.dir")
                    + "/vnd." + AUTHORITY + ".metadata";
        if (s.get(0).equals("stickers")) return "vnd.android.cursor.dir/vnd." + AUTHORITY + ".stickers";
        return uri.getLastPathSegment().endsWith(".png") ? "image/png" : "image/webp";
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
