package com.stickerpocket.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * TikTok's own website in a small browser. The user signs in on TikTok's page; the app never reads
 * the password. It notes the addresses of stickers the page shows, so they can be saved.
 */
public class BrowseActivity extends Activity {
    private static final String DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    private static final String MESSAGES = "https://www.tiktok.com/messages";
    private static final String HOSTS = ".*(tiktokcdn[a-z-]*\\.com|tiktokv\\.(com|us)|ibyteimg\\.com|byteimg\\.com|"
            + "ibytedtos\\.com|byteoversea\\.com|muscdn\\.com|tiktok\\.com|giphy\\.com)$";
    private static final int[] WIDTHS = {380, 460, 560, 660, 760, 920, 1100, 1280};

    // Found by looking at the page; loaded is a fallback of everything the page downloaded.
    private final LinkedHashSet<String> images = new LinkedHashSet<String>();
    private final LinkedHashSet<String> videos = new LinkedHashSet<String>();
    private final LinkedHashSet<String> loadedImages = new LinkedHashSet<String>();
    private final LinkedHashSet<String> loadedVideos = new LinkedHashSet<String>();

    private final List<File> files = new ArrayList<File>();
    private final List<Bitmap> thumbs = new ArrayList<Bitmap>();
    private final Set<File> moving = Collections.synchronizedSet(new HashSet<File>());
    private final Set<Integer> picked = new LinkedHashSet<Integer>();

    private WebView web;
    private String agent, script;
    private boolean desktop = true, chatOnly, picking, streams;
    private int zoom = -1, chatZoom = 1, drawnTheme;
    private volatile boolean onMessages = true;
    private volatile int search;
    private TextView address;
    private Button save, chatButton;
    private ImageButton forward;
    private ProgressBar loading;

    private final android.os.Handler timer = new android.os.Handler();
    private final Runnable watch = new Runnable() {
        public void run() {
            if (!picking) look(null);
            timer.postDelayed(this, 1200);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        Ui.theme(this);
        super.onCreate(b);
        script = asset();
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        setAgent();
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int percent) {
                if (loading == null) return;
                loading.setProgress(percent);
                loading.setVisibility(percent < 100 ? View.VISIBLE : View.INVISIBLE);
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (isTikTok(r.getUrl())) return false;
                if (r.isForMainFrame())
                    Ui.toast(BrowseActivity.this, "Only TikTok opens here. Sign in with QR code, phone or username.");
                return r.isForMainFrame();
            }
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString(), accept = r.getRequestHeaders().get("Accept");
                if (accept != null && accept.startsWith("image/")) keep(loadedImages, url);
                else if (onMessages && (url.contains("mime_type=video") || url.contains(".mp4"))) keep(loadedVideos, url);
                return null;
            }
            @Override
            public void onPageFinished(WebView v, String url) { look(null); }
            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { location(); }
        });
        showWeb();
        web.loadUrl(MESSAGES);
    }

    private String asset() {
        try {
            InputStream in = getAssets().open("page.js");
            try {
                Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A");
                return s.next().trim();
            } finally {
                in.close();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void setAgent() {
        agent = desktop ? DESKTOP : WebSettings.getDefaultUserAgent(this).replace("; wv", "").replace("Version/4.0 ", "");
        web.getSettings().setUserAgentString(agent);
    }

    private static boolean isTikTok(Uri u) {
        String h = u.getHost();
        return "https".equals(u.getScheme()) && h != null && (h.equals("tiktok.com") || h.endsWith(".tiktok.com"));
    }

    /** Remembers an address from TikTok's media servers, ignoring profile photos. */
    private void keep(LinkedHashSet<String> set, String url) {
        Uri u = Uri.parse(url);
        String h = u.getHost();
        if (h == null || !"https".equals(u.getScheme()) || !h.matches(HOSTS)) return;
        if (url.contains("-avt-") || url.contains(".svg")) return;
        synchronized (images) {
            if (set == loadedImages || set == loadedVideos) set.remove(url); // newest last
            set.add(url);
            if (set.size() > 200) set.remove(set.iterator().next());
        }
    }

    private int found() {
        synchronized (images) { return images.size() + videos.size(); }
    }

    private void forget() {
        synchronized (images) {
            images.clear();
            videos.clear();
            loadedImages.clear();
            loadedVideos.clear();
        }
        streams = false;
    }

    // ---- browser screen

    private boolean phone() { return getResources().getConfiguration().screenWidthDp < 600; }

    private void showWeb() {
        Ui.theme(this);
        drawnTheme = Ui.themeVersion;
        picking = false;
        Reel.forgetClips();
        LinearLayout page = Ui.page(this);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.icon(this, R.drawable.ic_back, "Back", new Runnable() {
            public void run() { if (web.canGoBack()) web.goBack(); }
        }));
        forward = Ui.icon(this, R.drawable.ic_forward, "Forward", new Runnable() {
            public void run() { if (web.canGoForward()) web.goForward(); }
        });
        bar.addView(forward);
        address = Ui.text(this, "tiktok.com", 14);
        address.setSingleLine(true);
        address.setGravity(Gravity.CENTER);
        address.setBackground(Ui.outlined(this, Ui.DESK, 8));
        bar.addView(address, Ui.margins(this, 0, Ui.dp(this, 38), 4, 4, 4, 4));
        ((LinearLayout.LayoutParams) address.getLayoutParams()).weight = 1;
        bar.addView(Ui.icon(this, R.drawable.ic_refresh, "Refresh", new Runnable() {
            public void run() { refresh(); }
        }));
        bar.addView(Ui.icon(this, R.drawable.ic_more, "More", new Runnable() {
            public void run() { more(); }
        }));
        page.addView(bar);
        loading = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loading.setVisibility(View.INVISIBLE);
        page.addView(loading, new LinearLayout.LayoutParams(-1, Ui.dp(this, 3)));
        if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout actions = Ui.row(this);
        chatButton = Ui.button(this, "", new Runnable() {
            public void run() { chatOnly = !chatOnly; look(null); }
        });
        chatButton.setVisibility(View.GONE);
        actions.addView(chatButton, Ui.margins(this, 0, -2, 12, 6, 0, 6));
        ((LinearLayout.LayoutParams) chatButton.getLayoutParams()).weight = 2;
        save = Ui.primary(this, "Save stickers", new Runnable() {
            public void run() { look(new Runnable() { public void run() { pick(); } }); }
        });
        actions.addView(save, Ui.margins(this, 0, -2, 12, 6, 12, 6));
        ((LinearLayout.LayoutParams) save.getLayoutParams()).weight = 3;
        page.addView(actions);
        page.addView(Ui.nav(this, true, new Runnable() {
            public void run() { Ui.pickFromGallery(BrowseActivity.this); }
        }));
        setContentView(page);
        location();
        look(null);
    }

    private void location() {
        String url = web.getUrl();
        Uri u = url == null ? null : Uri.parse(url);
        onMessages = u == null || u.getPath() != null && u.getPath().startsWith("/messages");
        if (address != null && u != null && u.getHost() != null)
            address.setText(u.getHost().replace("www.", "") + (onMessages ? "/messages" : ""));
        if (forward != null) forward.setAlpha(web.canGoForward() ? 1f : 0.3f);
        if (!onMessages) chatOnly = false;
        if (save != null) save.setVisibility(onMessages && signedIn() ? View.VISIBLE : View.GONE);
    }

    private static boolean signedIn() {
        String c = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
        return c != null && c.matches("(?s)(.*;)?\\s*sessionid=[^;\\s].*");
    }

    private void refresh() {
        forget();
        web.reload();
    }

    private void more() {
        Ui.menu(this, "TikTok", new String[]{"Messages", "TikTok home", "Bigger text", "Smaller text",
                desktop ? "Switch to phone site" : "Switch to desktop site", "Copy problem report", "How this works",
                "Sign out"}, new Runnable[]{new Runnable() {
            public void run() { web.loadUrl(MESSAGES); }
        }, new Runnable() {
            public void run() { web.loadUrl("https://www.tiktok.com/"); }
        }, new Runnable() {
            public void run() { text(-1); }
        }, new Runnable() {
            public void run() { text(1); }
        }, new Runnable() {
            public void run() { desktop = !desktop; setAgent(); refresh(); }
        }, new Runnable() {
            public void run() { copyReport(); }
        }, new Runnable() {
            public void run() { help(); }
        }, new Runnable() {
            public void run() { signOut(); }
        }});
    }

    private void help() {
        new android.app.AlertDialog.Builder(this).setTitle("Saving TikTok stickers").setMessage(
                "1. In the TikTok app, send the stickers you want to a chat.\n\n"
                + "2. Open that chat here and scroll past them. On a phone, tap Chat only for more room.\n\n"
                + "3. Tap Save stickers and choose the ones you want.\n\n"
                + "Something missing? Tap the refresh arrow.").setPositiveButton("OK", null).show();
    }

    private void signOut() {
        Ui.confirm(this, "Sign out of TikTok in this app?", "Sign out", new Runnable() {
            public void run() {
                CookieManager.getInstance().removeAllCookies(null);
                WebStorage.getInstance().deleteAllData();
                web.clearCache(true);
                web.clearHistory();
                forget();
                web.loadUrl("https://www.tiktok.com/login");
            }
        });
    }

    private void text(int step) {
        if (chatOnly) chatZoom = Math.max(0, Math.min(3, chatZoom + step));
        else zoom = Math.max(1, Math.min(WIDTHS.length - 1, zoom + step));
        look(null);
    }

    /** Fits the page to the screen and notes the stickers it is showing. */
    private void look(final Runnable then) {
        int screen = getResources().getConfiguration().screenWidthDp;
        if (zoom < 0) zoom = screen < 600 ? 3 : screen < 900 ? 5 : 7;
        int width = 0;
        if (desktop) width = Math.max(screen, WIDTHS[chatOnly ? chatZoom : zoom]);
        String options = "{width:" + width + ",scale:" + (width == 0 ? "1" : String.format(Locale.US, "%.3f", screen / (float) width))
                + ",chatOnly:" + chatOnly + "}";
        web.evaluateJavascript(script + "(" + options + ")", new ValueCallback<String>() {
            public void onReceiveValue(String json) {
                boolean chat = false;
                try {
                    JSONObject o = new JSONObject(json);
                    JSONArray a = o.getJSONArray("images"), v = o.getJSONArray("videos");
                    for (int i = 0; i < a.length(); i++) keep(images, a.getString(i));
                    for (int i = 0; i < v.length(); i++) keep(videos, v.getString(i));
                    streams |= o.getInt("streams") > 0;
                    chat = o.getBoolean("chat");
                } catch (Exception ignored) { }
                if (!picking) {
                    int n = found();
                    location();
                    save.setText(n > 0 ? "Save stickers (" + n + ")" : "Save stickers");
                    chatButton.setText(chatOnly ? "All chats" : "Chat only");
                    chatButton.setVisibility(chatOnly || chat && phone() ? View.VISIBLE : View.GONE);
                }
                if (then != null) then.run();
            }
        });
    }

    // ---- picker screen

    private void pick() {
        final List<String> urls = new ArrayList<String>();
        synchronized (images) {
            urls.addAll(videos);
            if (streams || found() == 0) urls.addAll(loadedVideos);
            urls.addAll(images);
            if (found() == 0) {
                List<String> any = new ArrayList<String>(loadedImages);
                Collections.reverse(any);
                urls.addAll(any);
            }
        }
        if (urls.isEmpty()) { Ui.toast(this, "No stickers found yet. Open a chat and scroll."); return; }
        picking = true;
        final int mine = ++search;
        files.clear();
        thumbs.clear();
        picked.clear();

        LinearLayout page = Ui.page(this);
        LinearLayout body = Ui.body(this, page);
        LinearLayout bar = Ui.bar(this, "Choose stickers", true);
        bar.addView(Ui.icon(this, R.drawable.ic_refresh, "Look again", new Runnable() {
            public void run() { look(new Runnable() { public void run() { pick(); } }); }
        }));
        body.addView(bar);
        final TextView title = Ui.text(this, "Loading\u2026", 15);
        body.addView(title);
        final BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return files.size(); }
            public Object getItem(int i) { return files.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) { return cell(i, v); }
        };
        final Button add = Ui.primary(this, "Save", new Runnable() {
            public void run() { addPicked(); }
        });
        Ui.enable(add, false);
        final Button all = Ui.button(this, "Select all", null);
        final Runnable update = new Runnable() {
            public void run() {
                Ui.enable(add, !picked.isEmpty());
                add.setText(picked.isEmpty() ? "Save" : "Save " + picked.size());
                all.setText(picked.isEmpty() ? "Select all" : "Clear");
                adapter.notifyDataSetChanged();
            }
        };
        all.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (picked.isEmpty()) for (int i = 0; i < Math.min(Store.MAX, files.size()); i++) picked.add(i);
                else picked.clear();
                update.run();
            }
        });
        GridView grid = Ui.grid(this);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int i, long l) {
                if (!picked.remove(i)) {
                    if (picked.size() >= Store.MAX) { Ui.toast(BrowseActivity.this, "30 at a time"); return; }
                    picked.add(i);
                }
                update.run();
            }
        });
        body.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout actions = Ui.row(this);
        actions.addView(all, Ui.margins(this, 0, -2, 12, 6, 0, 10));
        ((LinearLayout.LayoutParams) all.getLayoutParams()).weight = 2;
        actions.addView(add, Ui.margins(this, 0, -2, 12, 6, 12, 10));
        ((LinearLayout.LayoutParams) add.getLayoutParams()).weight = 3;
        body.addView(actions);
        setContentView(page);

        final File dir = new File(getCacheDir(), "found");
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old)
            if (f.lastModified() < System.currentTimeMillis() - 3600000L) f.delete();
        final String browser = agent;
        new Thread() {
            public void run() {
                for (String url : urls) {
                    if (mine != search) return;
                    try {
                        final File f = new File(dir, mine + "-" + System.nanoTime() + ".img");
                        final Bitmap t = download(url, browser, f);
                        if (t == null) continue;
                        if (isMoving(f)) moving.add(f);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                if (mine != search) return;
                                files.add(f);
                                thumbs.add(t);
                                adapter.notifyDataSetChanged();
                                title.setText("Tap the ones you want. " + files.size() + " so far\u2026");
                            }
                        });
                    } catch (Throwable e) {
                        android.util.Log.w("StickerPocket", "skipped a picture", e);
                    }
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (mine != search) return;
                        title.setText(files.isEmpty() ? "None of these could be loaded. Go back and tap refresh."
                                : "Tap the ones you want. " + files.size() + " found, " + movingCount() + " moving.");
                    }
                });
            }
        }.start();
    }

    private int movingCount() {
        int n = 0;
        for (File f : files) if (moving.contains(f)) n++;
        return n;
    }

    private View cell(int i, View reuse) {
        FrameLayout box = (FrameLayout) reuse;
        if (box == null) {
            box = new FrameLayout(this);
            box.setLayoutParams(new AbsListView.LayoutParams(-1, Ui.dp(this, 112)));
            ImageView img = new ImageView(this);
            int pad = Ui.dp(this, 8);
            img.setPadding(pad, pad, pad, pad);
            box.addView(img, new FrameLayout.LayoutParams(-1, -1));
            TextView tag = Ui.text(this, "moves", 11);
            tag.setTextColor(-1);
            tag.setPadding(pad, 0, pad, 0);
            tag.setBackground(Ui.round(this, 0xCC16181D, 4));
            FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            at.setMargins(0, 0, pad / 2, pad / 2);
            box.addView(tag, at);
        }
        android.graphics.drawable.GradientDrawable back = Ui.outlined(this, Ui.DESK, 8);
        if (picked.contains(i)) {
            back.setColor(Ui.TINT);
            back.setStroke(Ui.dp(this, 2), Ui.ACCENT);
        }
        box.setBackground(back);
        ImageView img = (ImageView) box.getChildAt(0);
        boolean moves = moving.contains(files.get(i));
        if (moves) Ui.play(img, files.get(i), thumbs.get(i), 160);
        else {
            img.setTag(null);
            img.setImageBitmap(thumbs.get(i));
        }
        img.setContentDescription((moves ? "Moving sticker " : "Sticker ") + (i + 1) + (picked.contains(i) ? ", selected" : ""));
        box.getChildAt(1).setVisibility(moves ? View.VISIBLE : View.GONE);
        return box;
    }

    /** Media types and server names only: no messages, names or sign-in data. */
    private void copyReport() {
        web.evaluateJavascript("(function(){var n={};function add(t,s){var k=t+' ';try{var u=new URL(s,location.href);"
                + "k+=u.protocol==='https:'?u.hostname+' '+((u.pathname.match(/\\.[a-z0-9]{2,5}$/i)||[''])[0])"
                + "+' '+(u.searchParams.get('mime_type')||''):u.protocol}catch(e){}n[k]=(n[k]||0)+1}"
                + "document.querySelectorAll('img,video,source').forEach(function(e){add(e.tagName,e.currentSrc||e.src||'')});"
                + "n.canvas=document.querySelectorAll('canvas').length;n.frames=document.querySelectorAll('iframe').length;"
                + "return n})()", new ValueCallback<String>() {
            public void onReceiveValue(String json) {
                android.content.ClipboardManager c = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                c.setPrimaryClip(android.content.ClipData.newPlainText("Sticker Pocket report", json));
                Ui.toast(BrowseActivity.this, "Report copied. Paste it in your chat with Claude.");
            }
        });
    }

    private static boolean isMoving(File f) throws IOException {
        byte[] b = new byte[(int) Math.min(f.length(), 64)];
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try { in.readFully(b); } finally { in.close(); }
        return Converter.isVideo(b) || WebpMux.isAnimated(b) || (b.length > 3 && b[0] == 'G' && b[1] == 'I');
    }

    private static Bitmap soft(Bitmap b) {
        return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, false);
    }

    /** Saves the file and returns a thumbnail, or null if it cannot be a sticker. */
    private static Bitmap download(String url, String agent, File to) throws IOException {
        HttpURLConnection c = null;
        byte[] data = null;
        try {
            for (int hop = 0; hop < 4 && data == null; hop++) {
                URL u = new URL(url);
                if (!u.getProtocol().equals("https") || !u.getHost().matches(HOSTS)) return null;
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", agent);
                c.setRequestProperty("Referer", "https://www.tiktok.com/");
                c.setRequestProperty("Accept", "image/webp,image/png,image/gif,video/mp4,*/*;q=0.5");
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) c.setRequestProperty("Cookie", cookie);
                c.setInstanceFollowRedirects(false);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(u, c.getHeaderField("Location")).toString();
                } else if (code == 200 || code == 206) {
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        if (out.size() > 10 * 1024 * 1024) return null;
                    }
                    data = out.toByteArray();
                } else return null;
                c.disconnect();
            }
        } finally {
            if (c != null) c.disconnect();
        }
        if (data == null) return null;
        if (Converter.isVideo(data)) {
            Store.write(to, data);
            android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
            try {
                r.setDataSource(to.getPath());
                Bitmap frame = r.getFrameAtTime(0);
                String ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (ms != null && (frame == null || Reel.plain(soft(frame)))) { // it fades in, so show a later moment
                    Bitmap later = r.getFrameAtTime(Long.parseLong(ms) * 400, android.media.MediaMetadataRetriever.OPTION_CLOSEST);
                    if (later != null) frame = later;
                }
                if (frame == null) return null;
                float k = 256f / Math.max(frame.getWidth(), frame.getHeight());
                return Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * k)),
                        Math.max(1, Math.round(frame.getHeight() * k)), true);
            } catch (RuntimeException e) {
                return null;
            } finally {
                r.release();
            }
        }
        byte[] still = WebpMux.isAnimated(data) ? WebpMux.parse(data).frames.get(0).webp : data;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(still, 0, still.length, o);
        if (o.outWidth < 80 || o.outHeight < 80 || o.outWidth > 2048 || o.outHeight > 2048) return null;
        o.inJustDecodeBounds = false;
        o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 256);
        Bitmap t = BitmapFactory.decodeByteArray(still, 0, still.length, o);
        if (t == null) return null;
        Store.write(to, data);
        return t;
    }

    private void addPicked() {
        ArrayList<Uri> uris = new ArrayList<Uri>();
        for (int i : picked) uris.add(Uri.fromFile(files.get(i)));
        Intent i = new Intent(this, ImportActivity.class).putExtra("direct", true);
        i.putExtra("pack", getIntent().getStringExtra("pack"));
        i.putParcelableArrayListExtra("uris", uris);
        startActivity(i);
    }

    // ---- lifecycle

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Ui.result(this, request, result, data, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (!picking && drawnTheme != Ui.themeVersion) showWeb();
        timer.removeCallbacks(watch);
        timer.postDelayed(watch, 800);
    }

    @Override
    protected void onPause() {
        timer.removeCallbacks(watch);
        CookieManager.getInstance().flush(); // stay signed in next time
        web.onPause();
        super.onPause();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        zoom = -1;
        if (!phone()) chatOnly = false;
        if (!picking) showWeb();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (picking) { search++; showWeb(); }
        else if (chatOnly) { chatOnly = false; look(null); }
        else if (web.canGoBack()) web.goBack();
        else Ui.show(this, MainActivity.class);
    }

    @Override
    protected void onDestroy() {
        search++;
        web.destroy();
        super.onDestroy();
    }
}
