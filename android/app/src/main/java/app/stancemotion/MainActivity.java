package app.stancemotion;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;

import java.io.IOException;

import org.json.JSONException;
import org.json.JSONObject;

/** Shows the web app full screen and gives it a bridge ("Native") to the background watcher. */
public class MainActivity extends Activity {
    static final String URL = "https://athanbriggs-ui.github.io/Drop-shirt/";
    private static final String TAG = "StanceMotion";
    static final String EXTRA_NUDGE = "nudge";
    /** True while the app is on screen, so the watcher never nudges someone who is training. */
    static volatile boolean visible = false;

    private WebView web;
    private Button help;
    private final Runnable showHelp = this::showHelp;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff101216);
        getWindow().setNavigationBarColor(0xff101216);

        web = new WebView(this);
        web.setBackgroundColor(0xff101216);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // coach clips play without a tap
        web.setWebChromeClient(new WebChromeClient()); // needed for confirm() dialogs
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri.toString().startsWith(URL)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) { }
                return true; // outside links (sources, downloads) open in the browser
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return bundled(request.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap icon) { Log.i(TAG, "page started " + url); }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                Log.i(TAG, "page visible " + url);
                web.removeCallbacks(showHelp);
                help.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                Log.w(TAG, "load failed " + request.getUrl() + " " + error.getDescription());
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.w(TAG, "page process gone, reopening");
                recreate();
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        // Newer Android draws apps under the status and navigation bars, so pad the page clear of them.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff101216);
        root.addView(web);
        help = new Button(this);
        help.setAllCaps(false);
        help.setVisibility(View.GONE);
        help.setOnClickListener(v -> { help.setVisibility(View.GONE); load(); });
        root.addView(help, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets in = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(in.left, in.top, in.right, in.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);

        // A saved state can be empty, which would leave a blank screen, so fall back to a normal load.
        if (state == null || web.restoreState(state) == null) load();

        NudgeService.sync(this);
    }

    private void load() {
        web.loadUrl(startUrl(getIntent()));
        web.removeCallbacks(showHelp);
        web.postDelayed(showHelp, 8000);
    }

    /** If the page never appears, say so and offer a retry instead of leaving a blank screen. */
    private void showHelp() {
        PackageInfo view = WebView.getCurrentWebViewPackage();
        help.setText("The app didn't load. Tap to try again.\n\nAndroid " + Build.VERSION.RELEASE + ", "
                + (view == null ? "no WebView found" : view.packageName + " " + view.versionName));
        help.setVisibility(View.VISIBLE);
    }

    /** The copy of a web app file shipped inside the APK, or null to fetch it from the internet. */
    private WebResourceResponse bundled(String url) {
        if (!url.startsWith(URL)) return null;
        String path = url.substring(URL.length()).split("[?#]", 2)[0];
        if (path.isEmpty()) path = "index.html";
        String type = path.endsWith(".html") ? "text/html" : path.endsWith(".css") ? "text/css"
                : path.endsWith(".js") ? "text/javascript" : path.endsWith(".mp3") ? "audio/mpeg"
                : path.endsWith(".png") ? "image/png" : "application/json";
        try {
            return new WebResourceResponse(type, type.startsWith("text/") ? "utf-8" : null,
                    getAssets().open("www/" + path));
        } catch (IOException e) {
            return null;
        }
    }

    private static String startUrl(Intent intent) {
        return intent != null && intent.getBooleanExtra(EXTRA_NUDGE, false) ? URL + "?nudge=1" : URL;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra(EXTRA_NUDGE, false)) web.loadUrl(startUrl(intent));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        web.onResume();
        web.evaluateJavascript("window.onNativeResume&&window.onNativeResume()", null);
    }

    @Override
    protected void onPause() {
        visible = false;
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        web.evaluateJavascript("window.onNativeResume&&window.onNativeResume()", null);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** Methods the web page can call as window.Native.xxx(). They run on a background thread. */
    private final class Bridge {
        @JavascriptInterface
        public String getState() {
            SharedPreferences p = Prefs.get(MainActivity.this);
            JSONObject o = new JSONObject();
            try {
                o.put("on", p.getBoolean("on", false));
                o.put("socialMin", Prefs.SOCIAL_MIN);
                o.put("stillMin", Prefs.STILL_MIN);
                o.put("notif", Prefs.canNotify(MainActivity.this));
                o.put("usage", Prefs.hasUsageAccess(MainActivity.this));
                o.put("running", NudgeService.running);
            } catch (JSONException ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void set(String key, String value) {
            Prefs.set(MainActivity.this, key, value);
            if ("on".equals(key)) runOnUiThread(() -> NudgeService.sync(MainActivity.this));
        }

        @JavascriptInterface
        public void sessionDone() {
            Prefs.get(MainActivity.this).edit().putLong("lastSession", System.currentTimeMillis()).apply();
        }

        @JavascriptInterface
        public void requestNotifications() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && !Prefs.canNotify(MainActivity.this)) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                }
            });
        }

        @JavascriptInterface
        public void openUsageAccess() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void testNudge() {
            NudgeService.post(MainActivity.this, "Test nudge. This is what one looks like.", false);
        }

        @JavascriptInterface
        public void keepAwake(boolean on) {
            runOnUiThread(() -> web.setKeepScreenOn(on));
        }
    }
}
