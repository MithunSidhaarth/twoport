package com.twoport.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * TwoPort: a small in-app browser.
 *
 * - The home screen is the TwoPort page (assets/index.html), where links are pasted, split and masked.
 * - Every opened link becomes a TAB inside the app. Nothing is handed to Chrome, so the full URL is never
 *   shown in another app's address bar.
 * - The address bar always shows the masked form: host / ••• / last-layer •••. Tapping it reveals the
 *   full URL for 8 seconds, then it re-masks (same rule as the web page).
 * - Links that open new windows (target=_blank, window.open) become new tabs; non-web links
 *   (tel:, mailto:, intent:) go to the matching system app.
 */
public class MainActivity extends Activity {

    // Palette, matching the web page
    // Palette (same as the page): paper, white envelope, printing ink, security-tint blue, ultramarine, red
    static final int BG = 0xFFEEF1F5, FIELD = 0xFFFFFFFF, LINE = 0xFFD3D9E3, PAPER = 0xFFFFFFFF, INK = 0xFF1A2233;
    static final int LIME = 0xFF2337C6, CORAL = 0xFFB42318, TEXT = 0xFF1A2233, MUTE = 0xFF7A8496, INK_MUTE = 0xFF4B5568;
    static final int TINT = 0xFF3F5BA9, TINT_BG = 0xFFE4E9F4;
    static final String HOME_BASE = "https://twoport.app/";
    static final int MAX_TABS = 12, FILE_REQUEST = 41, REVEAL_MS = 8000;
    static final String DOTS = "•••";

    /** One browser tab. Its full URL lives only in memory. */
    static final class Tab {
        WebView web;
        String url = "";
        String title = "";
    }

    final ArrayList<Tab> tabs = new ArrayList<Tab>();
    final Handler ui = new Handler(Looper.getMainLooper());
    Tab current;                 // null = the home screen
    WebView home;
    FrameLayout content;
    TextView address, count;
    View progress;
    ScrollView switcher;
    LinearLayout switcherList;
    boolean revealed;
    ValueCallback<Uri[]> fileCallback;

    final Runnable remask = new Runnable() {
        public void run() { revealed = false; refreshBar(); }
    };

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(buildBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        progress = new View(this);
        progress.setBackgroundColor(LIME);
        progress.setPivotX(0);
        progress.setScaleX(0);
        progress.setAlpha(0);
        column.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        content = new FrameLayout(this);
        column.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);

        switcher = buildSwitcher();
        switcher.setVisibility(View.GONE);
        root.addView(switcher, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        home = new WebView(this);
        configure(home, true);
        home.addJavascriptInterface(new Bridge(), "TwoPortNative");
        home.setWebViewClient(new HomeClient());
        content.addView(home);
        home.loadDataWithBaseURL(HOME_BASE, readAsset("index.html"), "text/html", "UTF-8", null);
        showHome();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(remask);
        revealed = false;          // never leave the full URL on screen in the app switcher
        refreshBar();
    }

    @Override
    public void onBackPressed() {
        if (switcher.getVisibility() == View.VISIBLE) { hideSwitcher(); return; }
        if (current != null) {
            if (current.web.canGoBack()) current.web.goBack();
            else closeTab(current);   // like a browser: back on the first page closes the tab
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        for (Tab t : tabs) t.web.destroy();
        tabs.clear();
        if (home != null) home.destroy();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQUEST && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    // ------------------------------------------------------------------ top bar

    View buildBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BG);
        bar.setPadding(dp(10), 0, dp(10), 0);

        ImageView homeBtn = new ImageView(this);
        int icon = getResources().getIdentifier("ic_launcher", "mipmap", getPackageName());
        if (icon != 0) homeBtn.setImageResource(icon);
        homeBtn.setPadding(dp(4), dp(4), dp(4), dp(4));
        homeBtn.setContentDescription("Home");
        homeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hideSwitcher(); showHome(); }
        });
        bar.addView(homeBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        address = new TextView(this);
        GradientDrawable field = rounded(FIELD, dp(10));
        field.setStroke(dp(1.5f), LINE);
        address.setBackground(field);
        address.setTextColor(TEXT);
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        address.setTypeface(Typeface.MONOSPACE);
        address.setSingleLine(true);
        address.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        address.setGravity(Gravity.CENTER_VERTICAL);
        address.setPadding(dp(14), 0, dp(14), 0);
        address.setCompoundDrawablePadding(dp(10));
        address.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (current == null) return;
                revealed = !revealed;
                ui.removeCallbacks(remask);
                if (revealed) ui.postDelayed(remask, REVEAL_MS);
                refreshBar();
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        alp.setMargins(dp(8), 0, dp(10), 0);
        bar.addView(address, alp);

        count = new TextView(this);
        GradientDrawable box = rounded(FIELD, dp(8));
        box.setStroke(dp(1.5f), INK);
        count.setBackground(box);
        count.setTextColor(TEXT);
        count.setTypeface(Typeface.DEFAULT_BOLD);
        count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        count.setGravity(Gravity.CENTER);
        count.setContentDescription("Tabs");
        count.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showSwitcher(); }
        });
        bar.addView(count, new LinearLayout.LayoutParams(dp(32), dp(32)));
        return bar;
    }

    void refreshBar() {
        if (count == null) return;
        count.setText(String.valueOf(tabs.size()));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setSize(dp(7), dp(7));
        dot.setBounds(0, 0, dp(7), dp(7));
        if (current == null) {
            address.setText("TwoPort · paste a link below");
            address.setTextColor(MUTE);
            dot.setColor(MUTE);
        } else {
            String u = current.url;
            address.setText(revealed ? (CharSequence) u : tinted(mask(u)));
            address.setTextColor(TEXT);
            dot.setColor(revealed ? CORAL : TINT);   // blue = sealed, red = full URL showing
        }
        address.setCompoundDrawables(dot, null, null, null);
    }

    void showLoad(int p) {
        progress.animate().cancel();
        progress.setAlpha(1f);
        progress.animate().scaleX(p / 100f).setStartDelay(0).setDuration(200).start();
        if (p >= 100) progress.animate().alpha(0f).setStartDelay(250).setDuration(300).start();
    }

    // ------------------------------------------------------------------ masking (same rule as the web page)

    /** host + "/" + ("•••/" if folders) + last layer + (" •••" if query or fragment) */
    static String mask(String url) {
        if (url == null || url.length() == 0) return "New tab";
        Uri u = Uri.parse(url);
        String host = u.getHost();
        if (host == null) return "New tab";
        StringBuilder sb = new StringBuilder(host).append('/');
        List<String> segs = u.getPathSegments();
        if (segs.size() > 1) sb.append(DOTS).append('/');
        if (segs.size() > 0) {
            sb.append(segs.get(segs.size() - 1));
            String path = u.getPath();
            if (path != null && path.endsWith("/")) sb.append('/');
        }
        if (u.getEncodedQuery() != null || u.getEncodedFragment() != null) sb.append(' ').append(DOTS);
        return sb.toString();
    }

    /** Colour the sealed marks in security-tint blue on a tint background. */
    static CharSequence tinted(String masked) {
        android.text.SpannableString sp = new android.text.SpannableString(masked);
        int i = masked.indexOf(DOTS);
        while (i >= 0) {
            sp.setSpan(new android.text.style.ForegroundColorSpan(TINT), i, i + DOTS.length(), 0);
            sp.setSpan(new android.text.style.BackgroundColorSpan(TINT_BG), i, i + DOTS.length(), 0);
            i = masked.indexOf(DOTS, i + DOTS.length());
        }
        return sp;
    }

    static boolean isWeb(String url) {
        if (url == null) return false;
        String l = url.toLowerCase();
        return l.startsWith("https://") || l.startsWith("http://");
    }

    // ------------------------------------------------------------------ tabs

    void configure(WebView w, boolean isHome) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(!isHome);
        s.setSaveFormData(false);
        s.setAllowFileAccess(false);
        if (!isHome) {
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
        }
        w.setBackgroundColor(isHome ? BG : 0xFFFFFFFF);
        w.setOverScrollMode(View.OVER_SCROLL_NEVER);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
    }

    Tab openTab(String url) {
        if (tabs.size() >= MAX_TABS) closeTab(tabs.get(0));
        final Tab t = new Tab();
        WebView w = new WebView(this);
        configure(w, false);
        w.setWebViewClient(new TabClient(t));
        w.setWebChromeClient(new TabChrome(t));
        w.setDownloadListener(new Downloads());
        t.web = w;
        if (url != null) t.url = url;
        tabs.add(t);
        content.addView(w);
        select(t);
        if (url != null) w.loadUrl(url);
        return t;
    }

    void select(Tab t) {
        current = t;
        home.setVisibility(t == null ? View.VISIBLE : View.GONE);
        for (Tab x : tabs) x.web.setVisibility(x == t ? View.VISIBLE : View.GONE);
        revealed = false;
        ui.removeCallbacks(remask);
        refreshBar();
    }

    void showHome() { select(null); }

    void closeTab(Tab t) {
        int i = tabs.indexOf(t);
        if (i < 0) return;
        tabs.remove(i);
        content.removeView(t.web);
        t.web.stopLoading();
        t.web.destroy();
        if (current == t) {
            if (tabs.isEmpty()) showHome();
            else select(tabs.get(Math.max(0, i - 1)));
        } else refreshBar();
    }

    // ------------------------------------------------------------------ tab switcher

    ScrollView buildSwitcher() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(18), dp(18), dp(18), dp(24));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Tabs");
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView newTab = pill("New tab", LIME, 0xFFFFFFFF);
        newTab.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hideSwitcher(); showHome(); }
        });
        head.addView(newTab);
        TextView done = pill("Done", FIELD, TEXT);
        GradientDrawable doneBg = rounded(FIELD, dp(20)); doneBg.setStroke(dp(1), LINE); done.setBackground(doneBg);
        done.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { hideSwitcher(); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(dp(8), 0, 0, 0);
        head.addView(done, dlp);
        inner.addView(head);

        TextView note = new TextView(this);
        note.setText("Every tab stays inside TwoPort. Addresses stay sealed.");
        note.setTextColor(MUTE);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        note.setPadding(0, dp(6), 0, dp(18));
        inner.addView(note);

        switcherList = new LinearLayout(this);
        switcherList.setOrientation(LinearLayout.VERTICAL);
        inner.addView(switcherList);
        sv.addView(inner);
        return sv;
    }

    TextView pill(String text, int bg, int fg) {
        TextView p = new TextView(this);
        p.setText(text);
        p.setTextColor(fg);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        p.setBackground(rounded(bg, dp(20)));
        p.setPadding(dp(16), dp(9), dp(16), dp(9));
        return p;
    }

    void rebuildSwitcher() {
        switcherList.removeAllViews();
        if (tabs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No tabs open. Paste a link on the home screen and tap Open.");
            empty.setTextColor(MUTE);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            empty.setPadding(0, dp(24), 0, 0);
            switcherList.addView(empty);
            return;
        }
        for (int i = tabs.size() - 1; i >= 0; i--) {   // newest first
            final Tab t = tabs.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = rounded(PAPER, dp(14));
            bg.setStroke(t == current ? dp(2f) : dp(1f), t == current ? LIME : LINE);
            card.setBackground(bg);
            card.setPadding(dp(16), dp(12), dp(8), dp(14));

            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            String label = t.title;
            if (label == null || label.length() == 0 || isWeb(label)) label = "Untitled page";
            name.setText(label);
            name.setTextColor(INK);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView close = new TextView(this);
            close.setText("✕");
            close.setTextColor(INK_MUTE);
            close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            close.setGravity(Gravity.CENTER);
            close.setContentDescription("Close tab");
            close.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    closeTab(t);
                    if (tabs.isEmpty()) hideSwitcher(); else rebuildSwitcher();
                }
            });
            row.addView(close, new LinearLayout.LayoutParams(dp(40), dp(36)));
            card.addView(row);

            TextView url = new TextView(this);
            url.setText(tinted(mask(t.url)));
            url.setTextColor(INK_MUTE);
            url.setTypeface(Typeface.MONOSPACE);
            url.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            url.setSingleLine(true);
            url.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            url.setPadding(0, dp(2), dp(8), 0);
            card.addView(url);

            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { select(t); hideSwitcher(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, dp(12));
            switcherList.addView(card, lp);
        }
    }

    void showSwitcher() {
        rebuildSwitcher();
        switcher.animate().cancel();
        switcher.setVisibility(View.VISIBLE);
        switcher.setAlpha(0f);
        switcher.setTranslationY(dp(24));
        switcher.animate().alpha(1f).translationY(0).setDuration(320).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    void hideSwitcher() {
        if (switcher.getVisibility() != View.VISIBLE) return;
        switcher.animate().cancel();
        switcher.animate().alpha(0f).translationY(dp(16)).setDuration(220).setInterpolator(new DecelerateInterpolator(2f))
                .withEndAction(new Runnable() { public void run() { switcher.setVisibility(View.GONE); } }).start();
    }

    // ------------------------------------------------------------------ outside the browser

    /** tel:, mailto:, intent: and other app links go to the matching system app. */
    void openExternal(String url, WebView from) {
        try {
            Intent i;
            if (url.startsWith("intent:")) {
                i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
                try { startActivity(i); return; }
                catch (ActivityNotFoundException e) {
                    String fallback = i.getStringExtra("browser_fallback_url");
                    if (isWeb(fallback) && from != null) from.loadUrl(fallback);   // stay inside the app
                    return;
                }
            }
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    String errorPage(String url, String heading, String detail) {
        Uri u = Uri.parse(url);
        String host = u.getHost() == null ? "this site" : u.getHost();
        boolean ssl = "NOT_SECURE".equals(heading);
        return "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{margin:0;min-height:100vh;background:#eef1f5;color:#1a2233;font-family:sans-serif}"
                + "main{padding:40px 24px}h1{font-size:26px;line-height:1.2;margin:0 0 10px}"
                + "p{color:#4b5568;font-size:15px;line-height:1.5;margin:0 0 8px}code{font-size:12.5px;color:#7a8496}"
                + "a{display:block;margin-top:22px;padding:15px;border-radius:10px;background:#2337c6;color:#fff;font-weight:700;text-align:center;text-decoration:none}</style></head>"
                + "<body><main><h1>" + (ssl ? "This connection isn't secure" : "Couldn't load " + TextUtils.htmlEncode(host)) + "</h1>"
                + "<p>" + (ssl ? TextUtils.htmlEncode(host) + " sent a certificate the phone doesn't trust, so the page wasn't opened."
                               : "Check that you're online, then try again. The address stays sealed.") + "</p>"
                + (detail == null ? "" : "<p><code>" + TextUtils.htmlEncode(detail) + "</code></p>")
                + (ssl ? "" : "<a href=\"" + TextUtils.htmlEncode(url) + "\">Try again</a>") + "</main></body></html>";
    }

    String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            Scanner sc = new Scanner(in, "UTF-8").useDelimiter("\\A");
            String s = sc.hasNext() ? sc.next() : "";
            sc.close();
            return s;
        } catch (Exception e) {
            return "<html><body style='background:#eef1f5;color:#1a2233;font-family:sans-serif;padding:24px'>TwoPort couldn't load its home screen. Reinstall the app.</body></html>";
        }
    }

    // ------------------------------------------------------------------ clients

    /** Exposed to the home page as window.TwoPortNative. */
    public final class Bridge {
        @JavascriptInterface
        public boolean open(final String url) {
            if (!isWeb(url)) return false;
            ui.post(new Runnable() { public void run() { openTab(url); } });
            return true;
        }
    }

    /** Home page: anything that leaves the TwoPort page opens as a tab. */
    final class HomeClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (url == null || url.startsWith(HOME_BASE)) return false;
            if (isWeb(url)) openTab(url); else openExternal(url, null);
            return true;
        }
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            return shouldOverrideUrlLoading(view, req.getUrl().toString());
        }
    }

    final class TabClient extends WebViewClient {
        final Tab tab;
        TabClient(Tab t) { tab = t; }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (isWeb(url)) return false;          // web pages stay in this tab
            openExternal(url, view);
            return true;
        }
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            return shouldOverrideUrlLoading(view, req.getUrl().toString());
        }
        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            if (isWeb(url)) tab.url = url;
            if (tab == current) { revealed = false; ui.removeCallbacks(remask); refreshBar(); showLoad(10); }
        }
        @Override
        public void onPageFinished(WebView view, String url) {
            if (isWeb(url)) tab.url = url;
            String t = view.getTitle();
            if (t != null && !isWeb(t)) tab.title = t;
            if (tab == current) { refreshBar(); showLoad(100); }
        }
        @Override
        public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
            if (!req.isForMainFrame()) return;
            String failed = req.getUrl().toString();
            CharSequence why = err.getDescription();   // e.g. net::ERR_NAME_NOT_RESOLVED, so the cause is visible
            view.loadDataWithBaseURL(null, errorPage(failed, "PAGE_NOT_LOADED", why == null ? null : why.toString()), "text/html", "UTF-8", failed);
        }
        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();   // never proceed on a bad certificate
            String failed = error.getUrl();
            view.loadDataWithBaseURL(null, errorPage(failed, "NOT_SECURE", "SSL error " + error.getPrimaryError()), "text/html", "UTF-8", failed);
        }
    }

    final class TabChrome extends WebChromeClient {
        final Tab tab;
        TabChrome(Tab t) { tab = t; }

        @Override
        public void onProgressChanged(WebView view, int p) { if (tab == current) showLoad(p); }

        @Override
        public void onReceivedTitle(WebView view, String title) { if (title != null && !isWeb(title)) tab.title = title; }

        /** target=_blank and window.open() become new tabs inside the app. */
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            Tab t = openTab(null);
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(t.web);
            resultMsg.sendToTarget();
            return true;
        }

        @Override
        public void onCloseWindow(WebView window) {
            for (Tab t : new ArrayList<Tab>(tabs)) if (t.web == window) closeTab(t);
        }

        /** <input type=file> in a page (uploads) */
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = cb;
            try {
                startActivityForResult(params.createIntent(), FILE_REQUEST);
                return true;
            } catch (Exception e) {
                fileCallback = null;
                return false;
            }
        }
    }

    /** Downloads are saved by Android's download manager, not handed to another browser. */
    final class Downloads implements DownloadListener {
        public void onDownloadStart(String url, String userAgent, String disposition, String mime, long length) {
            try {
                String name = URLUtil.guessFileName(url, disposition, mime);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mime);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) r.addRequestHeader("Cookie", cookie);
                r.addRequestHeader("User-Agent", userAgent);
                r.setTitle(name);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                if (Build.VERSION.SDK_INT >= 29) r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                else r.setDestinationInExternalFilesDir(MainActivity.this, Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(MainActivity.this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Couldn't download this file", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
