package com.stickerpocket.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared look and small helpers. */
final class Ui {
    static final int ORANGE = 0xFFFF9A3D;
    // Set by theme(). FILL is for buttons with white text, ACCENT for coloured text and lines.
    static int FILL, ACCENT, LINE, DESK, PAGE, SURFACE, TINT, INK, SOFT;
    static boolean dark;
    static int themeVersion;

    static final String[] MODES = {"Automatic", "Light", "Dark"};
    static final String[] COLOURS = {"Blue", "Purple", "Pink", "Teal", "Graphite"};
    private static final int[] FILLS = {0xFF1F5FD6, 0xFF6D3FD1, 0xFFC2256F, 0xFF0B7480, 0xFF3B4250};
    private static final int[] DARK_FILLS = {0xFF3B7BF0, 0xFF8560E0, 0xFFD64A8B, 0xFF1A8793, 0xFF5A6373};
    private static final int[] DARK_ACCENTS = {0xFF8DB4FF, 0xFFC3ABFF, 0xFFFF9CC8, 0xFF74D3DD, 0xFFB7BFCC};
    private static final int[] PAGES = {0xFFEDF2FC, 0xFFF3F0FB, 0xFFFAEEF3, 0xFFEBF4F5, 0xFFEFF0F1};
    private static final int[] TINTS = {0xFFE0E9F9, 0xFFEBE4F9, 0xFFF6E0EB, 0xFFDDECED, 0xFFE4E5E6};
    private static final int[] DARK_TINTS = {0xFF213D71, 0xFF40306F, 0xFF622647, 0xFF19454E, 0xFF2C313B};
    private static final int[] LIGHT_STYLES = {R.style.LightBlue, R.style.LightPurple, R.style.LightPink, R.style.LightTeal, R.style.LightGraphite};
    private static final int[] DARK_STYLES = {R.style.DarkBlue, R.style.DarkPurple, R.style.DarkPink, R.style.DarkTeal, R.style.DarkGraphite};

    private static android.content.SharedPreferences settings(Context c) {
        return c.getSharedPreferences("theme", Context.MODE_PRIVATE);
    }

    /** Loads the chosen theme. Call before building a screen. */
    static void theme(Activity a) {
        int mode = settings(a).getInt("mode", 0);
        int n = Math.max(0, Math.min(COLOURS.length - 1, settings(a).getInt("colour", 0)));
        int night = a.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == 2 || mode == 0 && night == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        FILL = dark ? DARK_FILLS[n] : FILLS[n];
        ACCENT = dark ? DARK_ACCENTS[n] : FILLS[n];
        PAGE = dark ? 0xFF101215 : PAGES[n];
        SURFACE = dark ? 0xFF1B1E23 : 0xFFFFFFFF;
        DESK = dark ? 0xFF22262D : 0xFFF8FAFD;
        TINT = dark ? DARK_TINTS[n] : TINTS[n];
        LINE = dark ? 0xFF383D46 : 0xFFDCE1EA;
        INK = dark ? 0xFFECEEF1 : 0xFF16181D;
        SOFT = dark ? 0xFFA6ADB8 : 0xFF5C636E;
        a.setTheme(dark ? DARK_STYLES[n] : LIGHT_STYLES[n]); // dialogs, sliders and text boxes
    }

    static void themeMenu(final Activity a, final Runnable redraw) {
        menu(a, "Theme", new String[]{"Appearance: " + MODES[settings(a).getInt("mode", 0)],
                "Colour: " + COLOURS[settings(a).getInt("colour", 0)]}, new Runnable[]{new Runnable() {
            public void run() { choose(a, "Appearance", MODES, "mode", redraw); }
        }, new Runnable() {
            public void run() { choose(a, "Colour", COLOURS, "colour", redraw); }
        }});
    }

    private static void choose(final Activity a, String title, String[] names, final String key, final Runnable redraw) {
        new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(names, settings(a).getInt(key, 0),
                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        settings(a).edit().putInt(key, which).apply();
                        themeVersion++;
                        d.dismiss();
                        redraw.run();
                    }
                }).setNegativeButton("Cancel", null).show();
    }
    static final int PICK = 1, ENABLE = 2;

    interface Named { void name(String s); }

    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2);

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout page(Activity a) {
        LinearLayout l = column(a);
        l.setFitsSystemWindows(true);
        l.setBackgroundColor(PAGE);
        l.setSystemUiVisibility(dark ? 0 : 0x2000 | 0x10); // dark icons on light status and navigation bars
        a.getWindow().setStatusBarColor(PAGE);
        a.getWindow().setNavigationBarColor(SURFACE);
        a.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(PAGE));
        return l;
    }

    /** Keeps content a readable width on tablets and large windows. */
    static LinearLayout body(Activity a, LinearLayout page) {
        LinearLayout inner = column(a);
        int side = Math.max(0, (a.getResources().getConfiguration().screenWidthDp - 840) / 2);
        inner.setPadding(dp(a, side), 0, dp(a, side), 0);
        page.addView(inner, new LinearLayout.LayoutParams(-1, 0, 1));
        return inner;
    }

    static LinearLayout.LayoutParams margins(Context c, int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    static TextView text(Context c, String s, int sp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(sp >= 18 ? INK : SOFT);
        if (sp >= 18) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        t.setPadding(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        return t;
    }

    static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    /** A box with a thin grey outline. */
    static GradientDrawable outlined(Context c, int color, int radius) {
        GradientDrawable d = round(c, color, radius);
        d.setStroke(Math.max(1, dp(c, 1)), LINE);
        return d;
    }

    static Drawable pressable(Context c, int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x1F000000),
                color == SURFACE ? outlined(c, color, radius) : round(c, color, radius), round(c, -1, radius));
    }

    private static Button pill(Context c, String s, int fill, int ink, final Runnable r) {
        final Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(ink);
        b.setStateListAnimator(null);
        b.setBackground(pressable(c, fill, 8));
        b.setMinHeight(dp(c, 48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { r.run(); }
        });
        b.setLayoutParams(margins(c, -1, -2, 16, 5, 16, 5));
        return b;
    }

    static Button primary(Context c, String s, Runnable r) { return pill(c, s, FILL, -1, r); }

    /** The one orange button on a screen: the last step, sending a pack to WhatsApp. */
    static Button finish(Context c, String s, Runnable r) { return pill(c, s, ORANGE, 0xFF2B1200, r); }

    static Button button(Context c, String s, Runnable r) { return pill(c, s, SURFACE, INK, r); }

    static void enable(Button b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.45f);
    }

    static ImageButton icon(Context c, int res, String label, final Runnable r) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setImageTintList(ColorStateList.valueOf(INK));
        b.setContentDescription(label);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), null, round(c, -1, 24)));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { r.run(); }
        });
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        return b;
    }

    /** Title bar with an optional back arrow; callers may add icons to the end. */
    static LinearLayout bar(final Activity a, String title, boolean back) {
        LinearLayout bar = row(a);
        bar.setMinimumHeight(dp(a, 56));
        if (back) bar.addView(icon(a, R.drawable.ic_back, "Back", new Runnable() {
            public void run() { a.onBackPressed(); }
        }));
        TextView t = text(a, title, 19);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (back) t.setPadding(0, 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return bar;
    }

    /** Bottom navigation, the same on every screen: My stickers, Add, TikTok. */
    static View nav(final Activity a, final boolean onTikTok, Runnable add) {
        LinearLayout bar = row(a);
        bar.setBackgroundColor(SURFACE);
        bar.setElevation(dp(a, 4));
        bar.addView(tab(a, R.drawable.ic_stickers, "My stickers", !onTikTok, new Runnable() {
            public void run() { if (onTikTok) show(a, MainActivity.class); }
        }), new LinearLayout.LayoutParams(0, dp(a, 60), 1));
        bar.addView(tab(a, R.drawable.ic_add, "Add", false, add), new LinearLayout.LayoutParams(0, dp(a, 60), 1));
        bar.addView(tab(a, R.drawable.ic_globe, "TikTok", onTikTok, new Runnable() {
            public void run() { if (!onTikTok) show(a, BrowseActivity.class); }
        }), new LinearLayout.LayoutParams(0, dp(a, 60), 1));
        return bar;
    }

    static void show(Activity a, Class<?> screen) {
        a.startActivity(new Intent(a, screen).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        a.overridePendingTransition(0, 0);
    }

    private static View tab(Activity a, int res, String label, boolean on, final Runnable r) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(on ? ACCENT : SOFT);
        Drawable d = a.getDrawable(res).mutate();
        d.setTint(on ? ACCENT : SOFT);
        t.setCompoundDrawablesWithIntrinsicBounds(null, d, null, null);
        t.setPadding(0, dp(a, 8), 0, dp(a, 4));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), null, round(a, -1, 0)));
        t.setSelected(on);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { r.run(); }
        });
        return t;
    }

    static GridView grid(Context c) {
        GridView g = new GridView(c);
        g.setNumColumns(GridView.AUTO_FIT);
        g.setColumnWidth(dp(c, 104));
        g.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        g.setVerticalSpacing(dp(c, 8));
        g.setHorizontalSpacing(dp(c, 8));
        g.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        g.setClipToPadding(false);
        g.setSelector(new android.graphics.drawable.ColorDrawable(0));
        return g;
    }

    /** Loads a sticker in the background and plays it if it moves. meanwhile is shown until then; it may be null. */
    static void play(final ImageView view, final File f, final Bitmap meanwhile, final int side) {
        if (f.getPath().equals(view.getTag()) && view.getDrawable() != null) return; // already there
        view.setTag(f.getPath());
        view.setImageBitmap(meanwhile);
        LOADER.execute(new Runnable() {
            public void run() {
                if (!f.getPath().equals(view.getTag())) return; // scrolled past already
                Drawable d = null;
                try {
                    Reel r = Reel.open(f, side);
                    Bitmap first = r == null ? null : r.opening();
                    if (first != null) d = new StickerDrawable(r, first);
                } catch (Throwable e) {
                    android.util.Log.w("StickerPocket", "could not play " + f.getName(), e);
                }
                if (d == null && meanwhile == null) d = still(view.getContext(), f);
                final Drawable got = d;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        if (got == null || !f.getPath().equals(view.getTag())) return; // the view was reused meanwhile
                        view.setImageDrawable(got);
                        if (got instanceof StickerDrawable) ((StickerDrawable) got).play();
                    }
                });
            }
        });
    }

    static void play(ImageView view, File f) { play(view, f, null, 200); }

    private static Drawable still(Context c, File f) {
        try {
            byte[] data = Reel.read(f);
            if (WebpMux.isAnimated(data)) data = WebpMux.parse(data).frames.get(0).webp;
            Bitmap b = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
            return b == null ? null : new android.graphics.drawable.BitmapDrawable(c.getResources(), b);
        } catch (Throwable e) {
            return null;
        }
    }

    // ---- shared actions

    static void pickFromGallery(Activity a) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent("android.provider.action.PICK_IMAGES");
            i.putExtra("android.provider.extra.PICK_IMAGES_MAX", Store.MAX);
            try {
                a.startActivityForResult(i, PICK);
                return;
            } catch (Exception ignored) { }
        }
        i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            a.startActivityForResult(i, PICK);
        } catch (Exception e) {
            toast(a, "No gallery app was found");
        }
    }

    static void addToWhatsApp(Activity a, Store.Pack p) {
        Intent i = new Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK");
        i.putExtra("sticker_pack_id", p.id);
        i.putExtra("sticker_pack_authority", StickerProvider.AUTHORITY);
        i.putExtra("sticker_pack_name", p.name);
        try {
            a.startActivityForResult(i, ENABLE);
        } catch (Exception e) {
            toast(a, "WhatsApp was not found on this device");
        }
    }

    /** Handles results of the two actions above. */
    static void result(Activity a, int request, int result, Intent data, String pack) {
        if (request == ENABLE && result != Activity.RESULT_OK && data != null) {
            String why = data.getStringExtra("validation_error");
            if (why != null) new AlertDialog.Builder(a).setTitle("WhatsApp didn't accept the pack")
                    .setMessage(why).setPositiveButton("OK", null).show();
        }
        if (request != PICK || result != Activity.RESULT_OK || data == null) return;
        ArrayList<Uri> uris = new ArrayList<Uri>();
        android.content.ClipData c = data.getClipData();
        if (c != null) for (int i = 0; i < c.getItemCount(); i++) uris.add(c.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        Intent i = new Intent(a, ImportActivity.class).putExtra("pack", pack);
        i.putParcelableArrayListExtra("uris", uris);
        a.startActivity(i);
    }

    static void menu(Activity a, String title, String[] items, final Runnable[] actions) {
        new AlertDialog.Builder(a).setTitle(title).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) { actions[which].run(); }
        }).show();
    }

    static void askName(Activity a, Named then) { askName(a, "New pack", "", then, null); }

    static void askName(Activity a, String title, String now, final Named then, final Runnable cancelled) {
        final EditText e = new EditText(a);
        e.setHint("Pack name");
        e.setText(now);
        e.setSingleLine(true);
        FrameLayout box = new FrameLayout(a);
        box.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        box.addView(e);
        new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String s = e.getText().toString().trim();
                        then.name(s.length() == 0 ? "My stickers" : s);
                    }
                }).setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { if (cancelled != null) cancelled.run(); }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    public void onCancel(DialogInterface d) { if (cancelled != null) cancelled.run(); }
                }).show();
    }

    static void confirm(Activity a, String message, String yes, final Runnable r) {
        new AlertDialog.Builder(a).setMessage(message)
                .setPositiveButton(yes, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { r.run(); }
                }).setNegativeButton("Cancel", null).show();
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }
}
