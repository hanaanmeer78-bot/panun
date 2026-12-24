package com.panunqlx.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

public class MainActivity extends Activity {
    private static final String APP_URL = "https://panun-qlx-66787493056.asia-southeast1.run.app";
    private static final String APP_HOST = "panun-qlx-66787493056.asia-southeast1.run.app";
    private static final String USER_AGENT_SUFFIX = " PanunQLX-Android/1.1.0";
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final long SPLASH_TIMEOUT_MS = 8000L;
    private static final long BACK_EXIT_INTERVAL_MS = 2000L;

    // Chrome Custom Tab intent extras (zero AndroidX dependency)
    private static final String EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION";
    private static final String EXTRA_CUSTOM_TABS_TOOLBAR_COLOR = "android.support.customtabs.extra.TOOLBAR_COLOR";

    private WebView webView;
    private ProgressBar progressBar;
    private View splashOverlay;
    private View offlineOverlay;
    private ValueCallback<Uri[]> filePathCallback;
    private Handler mainHandler;
    private Runnable splashTimeoutRunnable;
    private OnBackInvokedCallback backInvokedCallback;
    private boolean firstLoadFinished = false;
    private boolean hasMainFrameError = false;
    private long lastBackPressMs = 0L;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mainHandler = new Handler(Looper.getMainLooper());

        Window window = getWindow();
        window.setStatusBarColor(getColor(R.color.brand_green));
        window.setNavigationBarColor(getColor(R.color.bg_ivory));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.brand_green));

        FrameLayout contentContainer = new FrameLayout(this);
        contentContainer.setBackgroundColor(getColor(R.color.bg_ivory));
        root.addView(contentContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // WebView
        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.bg_ivory));
        contentContainer.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Top saffron progress bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        ClipDrawable saffronBar = new ClipDrawable(
                new ColorDrawable(getColor(R.color.brand_saffron)),
                Gravity.START,
                ClipDrawable.HORIZONTAL
        );
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                new ColorDrawable(Color.TRANSPARENT),
                saffronBar
        });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        progressBar.setProgressDrawable(layers);
        contentContainer.addView(progressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.TOP
        ));

        // Offline overlay
        offlineOverlay = buildOfflineView();
        offlineOverlay.setVisibility(View.GONE);
        contentContainer.addView(offlineOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Splash overlay
        splashOverlay = buildSplashView();
        contentContainer.addView(splashOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Safe-area padding for edge-to-edge Android 11–16 displays
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                return insets;
            });
        }

        setContentView(root);
        configureSystemBarIcons(window, root);
        configureBackNavigation();
        configureWebView();

        // Safety timeout so users never get stuck on splash on slow networks
        splashTimeoutRunnable = () -> {
            if (!firstLoadFinished) {
                firstLoadFinished = true;
                hideSplash();
            }
        };
        mainHandler.postDelayed(splashTimeoutRunnable, SPLASH_TIMEOUT_MS);

        String startUrl = resolveLaunchUrl(getIntent());
        if (savedInstanceState != null && startUrl == null) {
            webView.restoreState(savedInstanceState);
            hideSplash();
        } else {
            webView.loadUrl(startUrl != null ? startUrl : APP_URL);
        }
    }

    private void configureSystemBarIcons(Window window, View root) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                // Keep status bar icons light against brand green, nav bar icons dark against ivory
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void configureBackNavigation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = this::handleBackAction;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    backInvokedCallback
            );
        }
    }

    private void handleBackAction() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs <= BACK_EXIT_INTERVAL_MS) {
            finish();
        } else {
            lastBackPressMs = now;
            Toast.makeText(this, R.string.exit_hint, Toast.LENGTH_SHORT).show();
        }
    }

    private String resolveLaunchUrl(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) {
            return null;
        }
        Uri data = intent.getData();
        if (data == null) return null;
        String scheme = data.getScheme() == null ? "" : data.getScheme().toLowerCase();
        String host = data.getHost() == null ? "" : data.getHost().toLowerCase();
        if ("https".equals(scheme) && APP_HOST.equals(host)) {
            return data.toString();
        }
        return null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String target = resolveLaunchUrl(intent);
        if (target != null && webView != null) {
            offlineOverlay.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);
            webView.loadUrl(target);
        }
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + USER_AGENT_SUFFIX);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();

                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if (host.equals(APP_HOST) || host.endsWith(".cloud.run")) {
                        return false;
                    }
                    openInCustomTabOrBrowser(uri);
                    return true;
                }

                // Handle tel:, mailto:, whatsapp:, geo:, etc.
                openExternal(uri);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                hasMainFrameError = false;
                progressBar.setVisibility(View.VISIBLE);
                super.onPageStarted(view, url, favicon);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                if (!hasMainFrameError) {
                    offlineOverlay.setVisibility(View.GONE);
                    webView.setVisibility(View.VISIBLE);
                }
                if (!firstLoadFinished) {
                    firstLoadFinished = true;
                    hideSplash();
                }
                super.onPageFinished(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    hasMainFrameError = true;
                    webView.setVisibility(View.GONE);
                    offlineOverlay.setVisibility(View.VISIBLE);
                    hideSplash();
                }
                super.onReceivedError(view, request, error);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // Open external tabs/popups cleanly in Chrome Custom Tab / system browser
                WebView temp = new WebView(MainActivity.this);
                temp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        if (req.getUrl() != null) {
                            openInCustomTabOrBrowser(req.getUrl());
                        }
                        v.destroy();
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(temp);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (ActivityNotFoundException e) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.setType("image/*");
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(Intent.createChooser(fallback, "Choose Photo"), FILE_CHOOSER_REQUEST);
                        return true;
                    } catch (ActivityNotFoundException ignored) {
                        filePathCallback = null;
                        Toast.makeText(MainActivity.this, "No file picker found on device.", Toast.LENGTH_SHORT).show();
                        return false;
                    }
                }
            }
        });
    }

    private View buildSplashView() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(getColor(R.color.bg_ivory));
        layout.setPadding(dp(32), dp(32), dp(32), dp(32));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(dp(140), dp(140));
        imgParams.bottomMargin = dp(20);
        layout.addView(logo, imgParams);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(getColor(R.color.brand_green));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.tagline);
        sub.setTextColor(getColor(R.color.ink_muted));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        subParams.topMargin = dp(6);
        layout.addView(sub, subParams);

        ProgressBar spinner = new ProgressBar(this);
        LinearLayout.LayoutParams spinParams = new LinearLayout.LayoutParams(dp(32), dp(32));
        spinParams.topMargin = dp(28);
        layout.addView(spinner, spinParams);

        return layout;
    }

    private View buildOfflineView() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(getColor(R.color.bg_ivory));
        layout.setPadding(dp(32), dp(32), dp(32), dp(32));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(dp(110), dp(110));
        imgParams.bottomMargin = dp(18);
        layout.addView(logo, imgParams);

        TextView title = new TextView(this);
        title.setText(R.string.offline_title);
        title.setTextColor(getColor(R.color.ink_dark));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        TextView body = new TextView(this);
        body.setText(R.string.offline_body);
        body.setTextColor(getColor(R.color.ink_muted));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        body.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bodyParams.topMargin = dp(8);
        bodyParams.bottomMargin = dp(24);
        layout.addView(body, bodyParams);

        Button retryBtn = createPillButton(getString(R.string.retry), getColor(R.color.brand_green), Color.WHITE);
        retryBtn.setOnClickListener(v -> {
            if (!isNetworkAvailable()) {
                Toast.makeText(this, R.string.still_offline, Toast.LENGTH_SHORT).show();
                return;
            }
            offlineOverlay.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);
            String current = webView.getUrl();
            webView.loadUrl(current != null && current.startsWith("https://") ? current : APP_URL);
        });
        layout.addView(retryBtn, new LinearLayout.LayoutParams(dp(200), dp(46)));

        Button browserBtn = createPillButton(getString(R.string.open_browser), getColor(R.color.brand_saffron), Color.WHITE);
        LinearLayout.LayoutParams brParams = new LinearLayout.LayoutParams(dp(200), dp(44));
        brParams.topMargin = dp(12);
        browserBtn.setOnClickListener(v -> openInCustomTabOrBrowser(Uri.parse(APP_URL)));
        layout.addView(browserBtn, brParams);

        return layout;
    }

    private Button createPillButton(String text, int bgColor, int textColor) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setAllCaps(false);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(10));
        btn.setBackground(bg);
        return btn;
    }

    private void hideSplash() {
        if (splashTimeoutRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(splashTimeoutRunnable);
        }
        if (splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE) {
            splashOverlay.animate()
                    .alpha(0f)
                    .setDuration(220)
                    .withEndAction(() -> splashOverlay.setVisibility(View.GONE))
                    .start();
        }
    }

    private void openInCustomTabOrBrowser(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            Bundle extras = new Bundle();
            extras.putBinder(EXTRA_CUSTOM_TABS_SESSION, null);
            extras.putInt(EXTRA_CUSTOM_TABS_TOOLBAR_COLOR, getColor(R.color.brand_green));
            intent.putExtras(extras);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            openExternal(uri);
        }
    }

    private void openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app available to open this link.", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST) {
            if (filePathCallback != null) {
                Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    @Deprecated
    public void onBackPressed() {
        handleBackAction();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        if (splashTimeoutRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(splashTimeoutRunnable);
        }
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvokedCallback);
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
