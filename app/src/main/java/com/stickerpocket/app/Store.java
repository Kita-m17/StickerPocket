package com.stickerpocket.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

/** One folder per pack: pack.json, tray.png and the sticker files. */
final class Store {
    static final int MIN = 3, MAX = 30, MAX_PACKS = 10;

    static final class Pack {
        String id, name;
        boolean animated;
        int version = 1;
        final List<String> stickers = new ArrayList<String>();
    }

    static File dir(Context c, String id) {
        File f = new File(new File(c.getFilesDir(), "packs"), id);
        f.mkdirs();
        return f;
    }

    static synchronized List<Pack> all(Context c) {
        List<Pack> out = new ArrayList<Pack>();
        File[] dirs = new File(c.getFilesDir(), "packs").listFiles();
        if (dirs == null) return out;
        Arrays.sort(dirs);
        for (File d : dirs) {
            Pack p = load(c, d.getName());
            if (p != null) out.add(p);
        }
        return out;
    }

    static synchronized Pack load(Context c, String id) {
        if (id == null || !id.matches("[a-z0-9]+")) return null;
        File f = new File(new File(new File(c.getFilesDir(), "packs"), id), "pack.json");
        if (!f.exists()) return null;
        try {
            byte[] b = new byte[(int) f.length()];
            DataInputStream in = new DataInputStream(new FileInputStream(f));
            try { in.readFully(b); } finally { in.close(); }
            JSONObject j = new JSONObject(new String(b, "UTF-8"));
            Pack p = new Pack();
            p.id = id;
            p.name = j.getString("name");
            p.animated = j.getBoolean("animated");
            p.version = j.getInt("version");
            JSONArray a = j.getJSONArray("stickers");
            for (int i = 0; i < a.length(); i++) p.stickers.add(a.getString(i));
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    static synchronized void save(Context c, Pack p) throws IOException {
        try {
            JSONObject j = new JSONObject();
            j.put("name", p.name);
            j.put("animated", p.animated);
            j.put("version", p.version);
            j.put("stickers", new JSONArray(p.stickers));
            write(new File(dir(c, p.id), "pack.json"), j.toString().getBytes("UTF-8"));
        } catch (org.json.JSONException e) {
            throw new IOException(e.getMessage());
        }
    }

    static void write(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        try { o.write(data); } finally { o.close(); }
        if (!tmp.renameTo(f)) throw new IOException("Could not save");
    }

    static synchronized Pack create(Context c, String name, boolean animated) throws IOException {
        if (all(c).size() >= MAX_PACKS) throw new IOException("WhatsApp allows 10 packs per app. Delete one first.");
        Pack p = new Pack();
        p.id = "p" + System.currentTimeMillis();
        p.name = name.length() > 100 ? name.substring(0, 100) : name;
        p.animated = animated;
        save(c, p);
        return p;
    }

    /**
     * WhatsApp packs are all still or all moving. When the first moving sticker arrives, the
     * stills already there become two-frame animations so everything stays in one pack.
     */
    static synchronized void add(Context c, String id, byte[] webp) throws IOException {
        Pack p = load(c, id);
        if (p == null) throw new IOException("That pack no longer exists");
        if (p.stickers.size() >= MAX) throw new IOException("\"" + p.name + "\" is full (30 stickers)");
        if (WebpMux.isAnimated(webp) && !p.animated) {
            List<String> old = new ArrayList<String>(p.stickers);
            for (int i = 0; i < old.size(); i++) {
                File from = new File(dir(c, id), old.get(i));
                String to = "s" + System.nanoTime() + ".webp";
                write(new File(dir(c, id), to), Converter.animate(read(from)));
                p.stickers.set(i, to);
            }
            p.animated = true;
            p.version++;
            save(c, p);
            for (String s : old) new File(dir(c, id), s).delete();
        }
        String file = "s" + System.nanoTime() + ".webp";
        write(new File(dir(c, id), file), webp);
        if (p.stickers.isEmpty()) write(new File(dir(c, id), "tray.png"), Converter.trayIcon(webp));
        p.stickers.add(file);
        p.version++;
        save(c, p);
    }

    private static byte[] read(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try { in.readFully(b); } finally { in.close(); }
        return b;
    }

    static synchronized void remove(Context c, String id, String file) throws IOException {
        Pack p = load(c, id);
        if (p == null || !p.stickers.remove(file)) return;
        new File(dir(c, id), file).delete();
        p.version++;
        save(c, p);
    }

    static synchronized void rename(Context c, String id, String name) throws IOException {
        Pack p = load(c, id);
        if (p == null) return;
        p.name = name.length() > 100 ? name.substring(0, 100) : name;
        p.version++;
        save(c, p);
    }

    static synchronized void delete(Context c, String id) {
        File d = dir(c, id);
        File[] files = d.listFiles();
        if (files != null) for (File f : files) f.delete();
        d.delete();
    }
}
