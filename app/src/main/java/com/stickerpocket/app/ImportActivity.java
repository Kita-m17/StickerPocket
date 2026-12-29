package com.stickerpocket.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** Picks a pack (when shared from another app), then crops and converts each file. */
public class ImportActivity extends Activity {
    private final ArrayList<Uri> uris = new ArrayList<Uri>();
    private String pack;
    private int index, added, failed;
    private String lastError = "";
    private Converter.Source source;
    private CropView cropView;
    private VideoLoop clip;
    private SeekBar start, length;
    private CheckBox background;
    private volatile boolean cancelled;
    private boolean direct;
    private TextView status;
    private ProgressBar meter;
    private int moving;
    private android.graphics.Bitmap editing;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        java.io.File[] old = getCacheDir().listFiles(); // copies left by an import that was killed
        if (old != null) for (java.io.File f : old)
            if (f.getName().startsWith("video") && f.lastModified() < System.currentTimeMillis() - 3600000L) f.delete();
        Intent in = getIntent();
        ArrayList<Uri> list = in.getParcelableArrayListExtra("uris");
        if (list == null && Intent.ACTION_SEND_MULTIPLE.equals(in.getAction()))
            list = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (list == null && Intent.ACTION_SEND.equals(in.getAction())) {
            Uri one = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (one != null) { list = new ArrayList<Uri>(); list.add(one); }
        }
        // Only content:// files that the sender granted; never our own private storage.
        if (list != null)
            for (Uri u : list)
                if (u != null && "content".equals(u.getScheme())
                        && !StickerProvider.AUTHORITY.equals(u.getAuthority())) uris.add(u);
        // The in-app TikTok picker hands over its downloads; nothing outside that folder is accepted.
        direct = in.getBooleanExtra("direct", false);
        if (direct && list != null)
            for (Uri u : list)
                if (u != null && "file".equals(u.getScheme()) && inFound(u.getPath())) uris.add(u);
        if (uris.isEmpty()) {
            Ui.toast(this, "Nothing to add. For TikTok stickers, open the TikTok tab in Sticker Pocket.");
            finish();
            return;
        }
        pack = in.getStringExtra("pack");
        if (Store.load(this, pack) != null) go();
        else choosePack();
    }

    private boolean inFound(String path) {
        try {
            String root = new java.io.File(getCacheDir(), "found").getCanonicalPath() + "/";
            return path != null && new java.io.File(path).getCanonicalPath().startsWith(root);
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /** Picked stickers are already cut out, so they skip the crop screen. */
    private void go() {
        if (direct) convert(true);
        else load();
    }

    private void choosePack() {
        final List<Store.Pack> packs = Store.all(this);
        if (direct && packs.isEmpty()) { // first time: nothing to choose between, so don't ask
            try {
                pack = Store.create(this, "TikTok stickers", false).id;
                go();
            } catch (Exception e) {
                Ui.toast(this, e.getMessage());
                finish();
            }
            return;
        }
        String[] names = new String[packs.size() + 1];
        names[0] = "New pack\u2026";
        for (int i = 0; i < packs.size(); i++)
            names[i + 1] = packs.get(i).name + " (" + packs.get(i).stickers.size() + "/30)";
        new AlertDialog.Builder(this).setTitle("Add to which pack?")
                .setItems(names, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which > 0) { pack = packs.get(which - 1).id; go(); return; }
                        Ui.askName(ImportActivity.this, "New pack", "", new Ui.Named() {
                            public void name(String s) {
                                try {
                                    pack = Store.create(ImportActivity.this, s, false).id;
                                    go();
                                } catch (Exception e) {
                                    Ui.toast(ImportActivity.this, e.getMessage());
                                    finish();
                                }
                            }
                        }, new Runnable() {
                            public void run() { finish(); }
                        });
                    }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    public void onCancel(DialogInterface d) { finish(); }
                }).show();
    }

    private void stopClip() {
        if (clip != null) clip.stop();
        clip = null;
    }

    private void busy(String message) {
        stopClip();
        LinearLayout page = Ui.page(this);
        page.setGravity(android.view.Gravity.CENTER);
        status = Ui.text(this, message, 18);
        status.setGravity(android.view.Gravity.CENTER);
        page.addView(status);
        meter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        meter.setIndeterminate(true);
        page.addView(meter, Ui.margins(this, -1, -2, 40, 8, 40, 16));
        page.addView(Ui.button(this, "Cancel", new Runnable() {
            public void run() { finish(); }
        }), Ui.margins(this, -2, -2, 0, 0, 0, 0));
        setContentView(page);
    }

    private final Converter.Progress progress = new Converter.Progress() {
        private int shown = -1;
        public boolean cancelled() { return cancelled; }
        public void at(final int percent) {
            if (percent == shown) return;
            shown = percent;
            runOnUiThread(new Runnable() {
                public void run() {
                    if (meter == null) return;
                    meter.setIndeterminate(false);
                    meter.setProgress(percent);
                }
            });
        }
    };

    private void load() {
        if (index >= uris.size()) { done(); return; }
        busy("Opening " + (index + 1) + " of " + uris.size() + "\u2026");
        new Thread() {
            public void run() {
                try {
                    final Converter.Source s = new Converter.Source(getApplicationContext(), uris.get(index));
                    final android.graphics.Bitmap preview;
                    try {
                        preview = s.preview();
                    } catch (Throwable e) {
                        s.close();
                        throw e;
                    }
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (isFinishing() || cancelled) { s.close(); return; }
                            source = s;
                            edit(preview);
                        }
                    });
                } catch (final Throwable e) {
                    runOnUiThread(new Runnable() {
                        public void run() { fail(e); index++; load(); }
                    });
                }
            }
        }.start();
    }

    private void edit(android.graphics.Bitmap preview) {
        if (isFinishing()) return;
        stopClip();
        editing = preview;
        boolean wide = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout page = Ui.page(this);
        page.addView(Ui.bar(this, uris.size() > 1 ? "Sticker " + (index + 1) + " of " + uris.size() : "New sticker", true));
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        page.addView(Ui.text(this, "Drag the corners to choose the part you want."
                + (source.animated ? " It plays here the way your sticker will move." : ""), 15));
        cropView = new CropView(this);
        cropView.setBitmap(preview);
        FrameLayout desk = new FrameLayout(this);
        desk.setBackgroundColor(Ui.DESK);
        if (source.video) {
            final CropView over = cropView;
            clip = new VideoLoop(this, source.file, new VideoLoop.Shown() {
                public void picture(boolean live) { over.setLive(live); }
            });
            clip.play(0, Math.max(100, Math.min(10000, source.durationMs)));
            desk.addView(clip.view, new FrameLayout.LayoutParams(-1, -1));
        } else if (source.animated) playPicture(source.bytes, cropView);
        desk.addView(cropView, new FrameLayout.LayoutParams(-1, -1));
        if (clip != null) cropView.setBehind(clip.view);
        split.addView(desk, wide ? new LinearLayout.LayoutParams(0, -1, 1)
                : new LinearLayout.LayoutParams(-1, 0, 1));
        start = length = null;
        if (source.video && source.durationMs > 1000) {
            final TextView from = Ui.text(this, "", 15), lasts = Ui.text(this, "", 15);
            final VideoLoop loop = clip;
            final int total = source.durationMs;
            start = new SeekBar(this);
            length = new SeekBar(this);
            start.setMax((source.durationMs - 500) / 100);
            length.setMax(90); // 1.0 to 10.0 s
            length.setProgress(Math.max(0, Math.min(30, source.durationMs / 100 - 10)));
            SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int v, boolean u) {
                    int at = start.getProgress() * 100, end = Math.min(total, at + (length.getProgress() + 10) * 100);
                    from.setText("Starts at " + at / 1000f + " s");
                    lasts.setText("Lasts " + (end - at) / 100 / 10f + " s. Shorter looks sharper.");
                    if (u) loop.hold(s == start ? at : Math.max(at, end - 60)); // the first or last picture
                }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) {
                    int at = start.getProgress() * 100;
                    loop.play(at, Math.min(total - at, (length.getProgress() + 10) * 100));
                }
            };
            start.setOnSeekBarChangeListener(l);
            length.setOnSeekBarChangeListener(l);
            l.onProgressChanged(start, 0, false);
            l.onStopTrackingTouch(start);
            start.setContentDescription("Start");
            length.setContentDescription("Length");
            controls.addView(from);
            controls.addView(start);
            controls.addView(lasts);
            controls.addView(length);
        }
        background = new CheckBox(this);
        background.setText("Remove plain background");
        controls.addView(background);
        controls.addView(Ui.primary(this, "Save sticker", new Runnable() {
            public void run() { convert(false); }
        }));
        if (uris.size() - index > 1)
            controls.addView(Ui.button(this, "Save all " + (uris.size() - index) + " without cropping", new Runnable() {
                public void run() { convert(true); }
            }));
        if (uris.size() > 1) controls.addView(Ui.button(this, "Skip this one", new Runnable() {
            public void run() { stopClip(); source.close(); index++; load(); }
        }));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(controls);
        split.addView(scroll, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2));
        page.addView(split, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    /** GIFs and animated pictures play in the crop box too. */
    private void playPicture(final byte[] data, final CropView view) {
        new Thread() {
            public void run() {
                try {
                    final Reel r = Reel.of(data, 512);
                    final android.graphics.Bitmap first = r == null ? null : r.next();
                    if (first == null) return;
                    runOnUiThread(new Runnable() {
                        public void run() { if (view == cropView && !isFinishing()) view.setMoving(new StickerDrawable(r, first)); }
                    });
                } catch (Throwable e) {
                    android.util.Log.w("StickerPocket", "no moving preview", e);
                }
            }
        }.start();
    }

    private void convert(final boolean all) {
        final Converter.Options o = new Converter.Options();
        if (!all) {
            o.crop = cropView.crop();
            if (start != null) {
                o.startMs = start.getProgress() * 100;
                o.lengthMs = (length.getProgress() + 10) * 100;
            }
        }
        o.removeBackground = background != null && background.isChecked();
        final Converter.Source first = source;
        source = null;
        editing = null;
        busy("Making your sticker\u2026");
        new Thread() {
            public void run() {
                Converter.Source s = first;
                do {
                    final int n = index;
                    if (all && uris.size() > 1) runOnUiThread(new Runnable() {
                        public void run() {
                            status.setText("Making sticker " + (n + 1) + " of " + uris.size() + "\u2026");
                        }
                    });
                    try {
                        if (s == null) s = new Converter.Source(getApplicationContext(), uris.get(n));
                        Store.Pack target = Store.load(getApplicationContext(), pack);
                        if (target == null) throw new java.io.IOException("That pack no longer exists");
                        Store.add(getApplicationContext(), pack,
                                Converter.convert(s, o, target.animated || s.animated, progress));
                        added++;
                        if (s.animated) moving++;
                    } catch (Converter.Cancelled e) {
                        return;
                    } catch (Throwable e) {
                        fail(e);
                    } finally {
                        if (s != null) s.close();
                    }
                    s = null;
                    index = n + 1;
                } while (all && index < uris.size() && !cancelled);
                runOnUiThread(new Runnable() {
                    public void run() { if (!isFinishing() && !cancelled) load(); }
                });
            }
        }.start();
    }

    private void fail(Throwable e) {
        failed++;
        lastError = e instanceof OutOfMemoryError ? "Not enough memory for that file" : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        android.util.Log.e("StickerPocket", "import failed", e);
    }

    /** Opens the pack, and with send also hands it straight to WhatsApp. */
    private void openPack(boolean send) {
        startActivity(new Intent(this, PackActivity.class).putExtra("pack", pack).putExtra("send", send));
        finish();
    }

    private void done() {
        String message = (added == 0 ? "Nothing was saved." : "Saved " + added + (added == 1 ? " sticker" : " stickers")
                + (moving > 0 ? ", " + moving + " moving." : "."))
                + (failed > 0 ? "\n\n" + failed + " didn't work: " + lastError : "");
        Store.Pack saved = Store.load(this, pack);
        int count = saved == null ? 0 : saved.stickers.size();
        final boolean ready = count >= Store.MIN;
        if (!ready && added > 0) message += "\n\nAdd " + (Store.MIN - count) + " more to use this pack in WhatsApp.";
        AlertDialog.Builder box = new AlertDialog.Builder(this).setMessage(message).setCancelable(false);
        if (ready) box.setNeutralButton("View pack", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { openPack(false); }
        });
        box.setPositiveButton(ready ? "Add to WhatsApp" : "View pack", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { openPack(ready); }
                }).setNegativeButton("Close", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { finish(); }
                }).show();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (editing != null && source != null) edit(editing);
    }

    @Override
    protected void onPause() {
        if (clip != null) clip.sleep(true);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (clip != null) clip.sleep(false);
    }

    @Override
    protected void onDestroy() {
        cancelled = true;
        stopClip();
        if (source != null) source.close();
        super.onDestroy();
    }
}
