package com.stickerpocket.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;

public class PackActivity extends Activity {
    private String id;
    private boolean send;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        id = getIntent().getStringExtra("pack");
        send = b == null && getIntent().getBooleanExtra("send", false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        draw();
        Store.Pack p = send ? Store.load(this, id) : null;
        send = false; // once only, not every time the screen comes back
        if (p != null) Ui.addToWhatsApp(this, p);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        draw();
    }

    private void draw() {
        Ui.theme(this);
        final Store.Pack p = Store.load(this, id);
        if (p == null) { finish(); return; }
        LinearLayout page = Ui.page(this);
        LinearLayout body = Ui.body(this, page);
        LinearLayout bar = Ui.bar(this, p.name, true);
        bar.addView(Ui.icon(this, R.drawable.ic_more, "Pack options", new Runnable() {
            public void run() { options(p); }
        }));
        body.addView(bar);
        body.addView(Ui.text(this, p.stickers.size() + " of 30 stickers"
                + (p.stickers.isEmpty() ? "" : ". Tap one to see it bigger."), 14));

        GridView grid = Ui.grid(this);
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return p.stickers.size(); }
            public Object getItem(int i) { return p.stickers.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) {
                ImageView img = v != null ? (ImageView) v : new ImageView(PackActivity.this);
                int pad = Ui.dp(PackActivity.this, 8);
                img.setPadding(pad, pad, pad, pad);
                img.setBackground(Ui.outlined(PackActivity.this, Ui.DESK, 8));
                img.setLayoutParams(new AbsListView.LayoutParams(-1, Ui.dp(PackActivity.this, 108)));
                Ui.play(img, file(p, i));
                return img;
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long l) { look(p, i); }
        });
        body.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout more = Ui.row(this);
        more.addView(Ui.button(this, "+ Gallery", new Runnable() {
            public void run() { Ui.pickFromGallery(PackActivity.this); }
        }));
        more.addView(Ui.button(this, "+ TikTok", new Runnable() {
            public void run() {
                startActivity(new Intent(PackActivity.this, BrowseActivity.class).putExtra("pack", id)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            }
        }));
        more.getChildAt(0).setLayoutParams(weighted(16, 5));
        more.getChildAt(1).setLayoutParams(weighted(5, 16));
        body.addView(more);
        int missing = Store.MIN - p.stickers.size();
        Button wa = Ui.finish(this, missing > 0 ? "Add " + missing + " more to use in WhatsApp" : "Add to WhatsApp",
                new Runnable() {
                    public void run() { Ui.addToWhatsApp(PackActivity.this, p); }
                });
        Ui.enable(wa, missing <= 0);
        body.addView(wa, Ui.margins(this, -1, -2, 16, 5, 16, 12));
        setContentView(page);
    }

    private LinearLayout.LayoutParams weighted(int left, int right) {
        LinearLayout.LayoutParams l = Ui.margins(this, 0, -2, left, 5, right, 5);
        l.weight = 1;
        return l;
    }

    private File file(Store.Pack p, int i) { return new File(Store.dir(this, p.id), p.stickers.get(i)); }

    private void look(final Store.Pack p, final int i) {
        ImageView big = new ImageView(this);
        int pad = Ui.dp(this, 20);
        big.setPadding(pad, pad, pad, pad);
        big.setMinimumHeight(Ui.dp(this, 260));
        big.setAdjustViewBounds(true);
        big.setMaxHeight(Ui.dp(this, 320));
        Ui.play(big, file(p, i), null, 512);
        new AlertDialog.Builder(this).setView(big).setPositiveButton("Close", null)
                .setNegativeButton("Remove", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try { Store.remove(PackActivity.this, id, p.stickers.get(i)); }
                        catch (Exception e) { Ui.toast(PackActivity.this, e.getMessage()); }
                        draw();
                    }
                }).show();
    }

    private void options(final Store.Pack p) {
        Ui.menu(this, p.name, new String[]{"Rename pack", "Delete pack"}, new Runnable[]{new Runnable() {
            public void run() {
                Ui.askName(PackActivity.this, "Rename pack", p.name, new Ui.Named() {
                    public void name(String s) {
                        try { Store.rename(PackActivity.this, id, s); }
                        catch (Exception e) { Ui.toast(PackActivity.this, e.getMessage()); }
                        draw();
                    }
                }, null);
            }
        }, new Runnable() {
            public void run() {
                Ui.confirm(PackActivity.this, "Delete \"" + p.name + "\" and its stickers?", "Delete", new Runnable() {
                    public void run() { Store.delete(PackActivity.this, id); finish(); }
                });
            }
        }});
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Ui.result(this, request, result, data, id);
    }
}
