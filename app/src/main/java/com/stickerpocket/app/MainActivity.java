package com.stickerpocket.app;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.List;

/** My stickers: every pack as a card, with its stickers playing. */
public class MainActivity extends Activity {
    @Override
    protected void onResume() {
        super.onResume();
        draw();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        draw();
    }

    private void draw() {
        Ui.theme(this);
        LinearLayout page = Ui.page(this);
        LinearLayout body = Ui.body(this, page);
        LinearLayout bar = Ui.bar(this, "Sticker Pocket", false);
        bar.addView(Ui.icon(this, R.drawable.ic_theme, "Theme", new Runnable() {
            public void run() {
                Ui.themeMenu(MainActivity.this, new Runnable() { public void run() { draw(); } });
            }
        }));
        bar.addView(Ui.icon(this, R.drawable.ic_refresh, "Refresh", new Runnable() {
            public void run() { draw(); }
        }));
        body.addView(bar);
        List<Store.Pack> packs = Store.all(this);
        LinearLayout list = Ui.column(this);
        list.setPadding(0, 0, 0, Ui.dp(this, 16));
        if (packs.isEmpty()) empty(list);
        for (Store.Pack p : packs) list.addView(card(p));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.nav(this, false, new Runnable() {
            public void run() { add(); }
        }));
        setContentView(page);
    }

    private void empty(LinearLayout list) {
        TextView title = Ui.text(this, "Make your first sticker pack", 20);
        title.setGravity(Gravity.CENTER);
        title.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 24), Ui.dp(this, 4));
        TextView hint = Ui.text(this, "Photos, GIFs and videos all work. Videos become moving stickers.", 15);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.dp(this, 32), 0, Ui.dp(this, 32), Ui.dp(this, 20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(Ui.dark ? R.drawable.logo_dark : R.drawable.logo);
        list.addView(logo, Ui.margins(this, -1, Ui.dp(this, 150), 0, 40, 0, 0));
        list.addView(title);
        list.addView(hint);
        list.addView(Ui.primary(this, "Get stickers from TikTok", new Runnable() {
            public void run() { Ui.show(MainActivity.this, BrowseActivity.class); }
        }));
        list.addView(Ui.button(this, "Choose from gallery", new Runnable() {
            public void run() { Ui.pickFromGallery(MainActivity.this); }
        }));
    }

    private View card(final Store.Pack p) {
        View.OnClickListener open = new View.OnClickListener() {
            public void onClick(View v) { open(p.id); }
        };
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.pressable(this, Ui.SURFACE, 10));
        card.setLayoutParams(Ui.margins(this, -1, -2, 12, 6, 12, 6));
        card.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        card.setOnClickListener(open);

        LinearLayout head = Ui.row(this);
        TextView name = Ui.text(this, p.name, 18);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Ui.text(this, p.stickers.size() + " of 30", 14));
        card.addView(head);

        if (!p.stickers.isEmpty()) {
            LinearLayout strip = Ui.row(this);
            strip.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            int slots = Math.max(4, Math.min(8, getResources().getConfiguration().screenWidthDp / 90));
            for (int i = 0; i < slots; i++) {
                ImageView img = new ImageView(this);
                if (i < p.stickers.size()) Ui.play(img, new File(Store.dir(this, p.id), p.stickers.get(i)));
                strip.addView(img, new LinearLayout.LayoutParams(0, Ui.dp(this, 76), 1));
            }
            card.addView(strip);
        }
        int missing = Store.MIN - p.stickers.size();
        if (missing > 0) card.addView(Ui.button(this, "Add " + missing + " more to use in WhatsApp", new Runnable() {
            public void run() { open(p.id); }
        }));
        else card.addView(Ui.finish(this, "Add to WhatsApp", new Runnable() {
            public void run() { Ui.addToWhatsApp(MainActivity.this, p); }
        }));
        return card;
    }

    private void add() {
        Ui.menu(this, "Add stickers", new String[]{"From my gallery", "From TikTok", "Make an empty pack"},
                new Runnable[]{new Runnable() {
                    public void run() { Ui.pickFromGallery(MainActivity.this); }
                }, new Runnable() {
                    public void run() { Ui.show(MainActivity.this, BrowseActivity.class); }
                }, new Runnable() {
                    public void run() {
                        Ui.askName(MainActivity.this, new Ui.Named() {
                            public void name(String s) {
                                try { open(Store.create(MainActivity.this, s, false).id); }
                                catch (Exception e) { Ui.toast(MainActivity.this, e.getMessage()); }
                            }
                        });
                    }
                }});
    }

    private void open(String id) {
        startActivity(new Intent(this, PackActivity.class).putExtra("pack", id));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Ui.result(this, request, result, data, null);
    }
}
