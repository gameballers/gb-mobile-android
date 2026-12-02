package com.gameball.gameball.views;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.gameball.gameball.BuildConfig;
import com.gameball.gameball.R;
import com.gameball.gameball.local.SharedPreferencesUtils;
import com.gameball.gameball.network.Callback;
import com.gameball.gameball.utils.GestureListener;
import com.gameball.gameball.utils.LanguageUtils;
import com.google.gson.Gson;

import java.lang.ref.WeakReference;
import java.util.Map;

public class GameballWidgetActivity extends AppCompatActivity {
    private WebView widgetView;
    @Nullable private String customerId;
    @Nullable private String langOverride;
    private String language;
    private ImageView closeButton;
    private ImageView primaryCloseButton;
    private ImageView secondaryCloseButton;
    private String widgetUrlPrefix = BuildConfig.Widget_Url;
    private static Boolean showCloseButton = true;
    private static String closeButtonColor = null;
    private static Callback<String> externalLinkCallback;
    private static Callback<Map<String, Object>> widgetEventCallback;
    private static WeakReference<GameballWidgetActivity> currentInstance;
    private static volatile boolean open = false;
    private static Runnable onClosed;
    private GestureDetector gestureDetector;
    final private static String WIDGET_URL_KEY = "WIDGET_URL_KEY";
    final private static String CUSTOMER_ID_KEY = "CUSTOMER_ID_KEY";
    final private static String LANG_KEY = "LANG_KEY";
    final private static String LANGUAGE_QUERY_KEY = "lang";
    final private static String API_KEY_QUERY_KEY = "apiKey";
    final private static String MAIN_COLOR_QUERY_KEY = "main";
    final private static String CUSTOMER_QUERY_KEY = "customerId";
    final private static String SHOP_QUERY_KEY = "shop";
    final private static String PLATFORM_QUERY_KEY = "platform";
    final private static String OS_VERSION_QUERY_KEY = "os";
    final private static String GB_SDK_VERSION_QUERY_KEY = "sdk";
    final private static String OPEN_DETAIL_QUERY_KEY = "openDetail";
    final private static String HIDE_NAVIGATION_QUERY_KEY = "hideNavigation";
    final private static String MOBILE_QUERY_KEY = "mobile";
    final private static String EMAIL_QUERY_KEY = "email";
    final private static String SESSION_TOKEN_QUERY_KEY = "sessionToken";
    final private static String CONTEXT_QUERY_KEY = "context";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gameball_widget);
        currentInstance = new WeakReference<>(this);
        // Open once it actually exists, not when it is asked for: a launch Android blocks never
        // shows a widget, and must not hold messages back.
        open = true;

        // Ensure SharedPreferences is initialized before any usage
        if (!SharedPreferencesUtils.isInitialized()) {
            SharedPreferencesUtils.init(this, new Gson());
        }

        findViewById(R.id.widget_parent).setNestedScrollingEnabled(true);
        applyTopInsetPadding(findViewById(R.id.widget_content));
        widgetView = (WebView) findViewById(R.id.gb_profile_webview);
        primaryCloseButton = (ImageView) findViewById(R.id.btn_close_right);
        secondaryCloseButton = (ImageView) findViewById(R.id.btn_close_left);

        widgetView.setBackgroundColor(Color.WHITE);

        // Initialize GestureDetector with a simple gesture listener
        gestureDetector = new GestureDetector(this, new GestureListener(new Callback<Boolean>(){
            @Override
            public void onSuccess(Boolean aBoolean) {
                if(aBoolean){
                    closeWidget();
                }
            }

            @Override
            public void onError(Throwable e) {

            }
        }, widgetView));

        extractDataFromBundle();
        language = LanguageUtils.handleLanguage(langOverride);
        setupWidget();
        loadWidget();

        if (android.os.Build.VERSION.SDK_INT != Build.VERSION_CODES.O) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    // The widget uses a translucent theme, so the activity always draws behind the status
    // bar / display cutout. Pad the content's top by that height so the header and close
    // buttons sit below the bar and stay tappable (fixes the overlap seen on Pixel / Android 15).
    private void applyTopInsetPadding(View content) {
        if (content == null) {
            return;
        }
        // Baseline: apply the status-bar height immediately. Translucent windows don't reliably
        // dispatch WindowInsets, so we can't depend on the listener below firing with a real value.
        int fallback = getStatusBarHeight();
        content.setPadding(content.getPaddingLeft(), fallback, content.getPaddingRight(), content.getPaddingBottom());

        // Refine with the real inset (includes tall cutouts) whenever the system dispatches it.
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            int top = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()).top;
            if (top <= 0) {
                top = getStatusBarHeight();
            }
            v.setPadding(v.getPaddingLeft(), top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });
        ViewCompat.requestApplyInsets(content);
    }

    // Status-bar height from the framework resource; works even when window insets report 0
    // (translucent window). Falls back to 24dp if the resource is unavailable.
    private int getStatusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return Math.round(24 * getResources().getDisplayMetrics().density);
    }

    private void extractDataFromBundle() {
        customerId = getIntent().getStringExtra(CUSTOMER_ID_KEY);
        String widgetUrlPrefixTmp = getIntent().getStringExtra(WIDGET_URL_KEY);
        widgetUrlPrefix = widgetUrlPrefixTmp == null ||
                widgetUrlPrefixTmp.isEmpty() ? BuildConfig.Widget_Url : widgetUrlPrefixTmp;
        langOverride = getIntent().getStringExtra(LANG_KEY);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWidget() {
        WebSettings settings = widgetView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setRenderPriority(WebSettings.RenderPriority.HIGH);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setDomStorageEnabled(true);
        settings.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NARROW_COLUMNS);
        settings.setUseWideViewPort(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(true);

        WebAppInterface webAppInterface = new WebAppInterface(this);
        widgetView.addJavascriptInterface(webAppInterface, "Android");
        widgetView.addJavascriptInterface(new WidgetEventInterface(widgetEventCallback), "WidgetEvent");
        widgetView.addJavascriptInterface(this, "GameballWidget");

        // Set an onTouchListener on the WebView to pass touch events to the GestureDetector
        widgetView.setOnTouchListener((view, event) -> {
            gestureDetector.onTouchEvent(event);  // Pass touch events to GestureDetector
            return widgetView.onTouchEvent(event);  // Also allow WebView to handle the events
        });

        widgetView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if(request == null) {
                    return false;
                }
                return overrideIfExternal(request.getUrl().toString());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return overrideIfExternal(url);
            }
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
//                findViewById(R.id.no_internet_layout).setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                String javascript =
                        "javascript:(function() {" +
                                "document.body.style.webkitUserSelect = 'none';" +
                                "document.body.style.webkitTouchCallout = 'none';" +
                                "document.body.style.userSelect = 'none';" +
                                "document.addEventListener('contextmenu', function(e) { e.preventDefault(); });" +
                                "})()";
                view.evaluateJavascript(javascript, null);
            }
        });

        widgetView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                return true;
            }
        });

        boolean isRtl = LanguageUtils.isRtl(this.language);
        closeButton = isRtl ? secondaryCloseButton : primaryCloseButton;
        primaryCloseButton.setVisibility(showCloseButton && !isRtl ? View.VISIBLE : View.GONE);
        secondaryCloseButton.setVisibility(showCloseButton && isRtl ? View.VISIBLE : View.GONE);

        if(showCloseButton){
            closeButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeWidget();
                }
            });
            
            // Apply close button color
            String colorToUse = closeButtonColor != null ? closeButtonColor : "#CECECE";
            closeButton.setColorFilter(Color.parseColor(colorToUse));
        }
    }

    /** Dismisses the widget. Exposed to the widget webview as window.GameballWidget.closeWidget(). */
    @JavascriptInterface
    public void closeWidget(){
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                finish();
                GameballWidgetActivity.this.overridePendingTransition(R.anim.translate_bottom_to_top, R.anim.translate_top_to_bottom);
            }
        });
    }

    /** Dismisses the currently shown widget. No-op when nothing is shown. Backs GameballApp.hideProfile(). */
    public static void closeCurrentWidget() {
        GameballWidgetActivity activity = currentInstance != null ? currentInstance.get() : null;
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            activity.closeWidget();
        }
    }

    @Override
    protected void onDestroy() {
        if (currentInstance != null && currentInstance.get() == this) {
            currentInstance = null;
        }
        // Closed for good rather than recreated: the close button, Back, a swipe, the page's
        // closeWidget() and hideProfile() all end here.
        if (isFinishing()) {
            open = false;
            Runnable listener = onClosed;
            onClosed = null;
            if (listener != null) {
                try {
                    listener.run();
                } catch (Throwable t) {
                    Log.e("GameballApp", "widget close listener failed", t);
                }
            }
        }
        super.onDestroy();
    }

    /** Whether the widget is open: from creation until it closes for good. Backs in-app messaging. */
    public static boolean isOpen() {
        return open;
    }

    private void loadWidget() {
        SharedPreferencesUtils sharedPreferences = SharedPreferencesUtils.getInstance();

        String apiKey = sharedPreferences.getApiKey();

        Uri.Builder uri = new Uri.Builder();

        uri.scheme("https")
                .encodedAuthority(widgetUrlPrefix)
                .appendEncodedPath("")
                .appendQueryParameter(LANGUAGE_QUERY_KEY, language)
                .appendQueryParameter(API_KEY_QUERY_KEY, apiKey);

        if (sharedPreferences.getClientBotSettings() != null)
            uri.appendQueryParameter(MAIN_COLOR_QUERY_KEY, sharedPreferences.getClientBotSettings().getBotMainColor().replace("#", ""));

        uri.appendQueryParameter(CUSTOMER_QUERY_KEY, customerId != null ? customerId : "");

        String platform = sharedPreferences.getPlatformPreference();
        String shop = sharedPreferences.getShopPreference();
        String osVersion = sharedPreferences.getOSPreference();
        String sdkVersion = sharedPreferences.getSDKPreference();
        String openDetail = sharedPreferences.getOpenDetailPreference();
        String hideNavigation = sharedPreferences.getHideNavigationPreference();
        String mobile = sharedPreferences.getMobilePreference();
        String email = sharedPreferences.getEmailPreference();
        String sessionToken = sharedPreferences.getSessionTokenPreference();
        String widgetContext = sharedPreferences.getWidgetContextPreference();

        sharedPreferences.removeOpenDetailPreference();
        sharedPreferences.removeHideNavigationPreference();
        sharedPreferences.removeMobilePreference();
        sharedPreferences.removeEmailPreference();
        sharedPreferences.removeWidgetContextPreference();

        if(platform != null)
            uri.appendQueryParameter(PLATFORM_QUERY_KEY, platform);
        if(shop != null)
            uri.appendQueryParameter(SHOP_QUERY_KEY, shop);
        if(sdkVersion != null)
            uri.appendQueryParameter(GB_SDK_VERSION_QUERY_KEY, sdkVersion);
        if(osVersion != null)
            uri.appendQueryParameter(OS_VERSION_QUERY_KEY, osVersion);
        if(openDetail != null)
            uri.appendQueryParameter(OPEN_DETAIL_QUERY_KEY, openDetail);
        if(hideNavigation != null)
            uri.appendQueryParameter(HIDE_NAVIGATION_QUERY_KEY, hideNavigation);
        if(mobile != null)
            uri.appendQueryParameter(MOBILE_QUERY_KEY, mobile);
        if(email != null)
            uri.appendQueryParameter(EMAIL_QUERY_KEY, email);
        if(sessionToken != null)
            uri.appendQueryParameter(SESSION_TOKEN_QUERY_KEY, sessionToken);
        if(widgetContext != null)
            uri.appendQueryParameter(CONTEXT_QUERY_KEY, widgetContext);

        Log.d("GameballApp", uri.toString());

        widgetView.loadUrl(uri.toString());
    }

    // Host that identifies Gameball widget content. Any subdomain of this (m., www.,
    // app., alpha., …) loads in-webview; everything else is treated as a cross-host link.
    private static final String GAMEBALL_HOST = "gameball.app";
    private static final String GAMEBALL_HOST_SUFFIX = ".gameball.app";
    // Query marker the widget appends to a link it wants opened in the device browser.
    private static final String EXTERNAL_BROWSER_FLAG = "gbExternalBrowser=true";

    // Returns true (overriding the WebView's own load) when the URL is a cross-host link
    // that has been handled externally; Gameball-host URLs return false to load in-webview.
    private boolean overrideIfExternal(String url){
        if(isGameballHost(url)){
            return false;
        }
        handleExternalBrowserLink(url);
        return true;
    }

    // True when the URL belongs to Gameball — host is "gameball.app" or ends with
    // ".gameball.app" (so m./www./app./alpha. etc. all match). The suffix check with the
    // leading dot rejects look-alikes such as "evilgameball.app". A URL with no host
    // (about:blank, data:) is also treated as in-widget so the widget renders normally.
    private boolean isGameballHost(String url){
        if(url == null){
            return true;
        }
        String host = Uri.parse(url).getHost();
        if(host == null){
            return true;
        }
        host = host.toLowerCase();
        return host.equals(GAMEBALL_HOST) || host.endsWith(GAMEBALL_HOST_SUFFIX);
    }

    // Handle a cross-host link (never loads in-widget):
    //   1) gbExternalBrowser=true → device browser (flag outranks the callback)
    //   2) else if externalLinkCallback set → delegate to it
    //   3) else → device browser (safety net)
    private void handleExternalBrowserLink(String url){
        if(url.contains(EXTERNAL_BROWSER_FLAG)){
            openInDeviceBrowser(url);
        }
        else if(externalLinkCallback != null){
            try{
                externalLinkCallback.onSuccess(url);
            }
            catch(Exception e){
                externalLinkCallback.onError(e);
            }
        }
        else{
            openInDeviceBrowser(url);
        }
    }

    private void openInDeviceBrowser(String url){
        try{
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }
        catch(Exception e){
            // No app available to handle the link; ignore.
        }
    }

    @Override
    public void onBackPressed() {
        if (widgetView.canGoBack())
            widgetView.goBack();
        else {
            finish();
            this.overridePendingTransition(R.anim.translate_bottom_to_top, R.anim.translate_top_to_bottom);
        }
    }

    // Override the onTouchEvent to pass touch events to the GestureDetector
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return gestureDetector.onTouchEvent(event) || super.onTouchEvent(event);
    }

    /** Backwards-compatible overload — no widget event listener. */
    public static void start(Activity context, @Nullable String customerId, @Nullable Boolean showCloseButton, @Nullable String closeButtonColor, @Nullable String widgetUrlPrefix, @Nullable Callback<String> externalLinkCallback) {
        start(context, customerId, showCloseButton, closeButtonColor, widgetUrlPrefix, null, externalLinkCallback, null);
    }

    /** Backwards-compatible overload — no per-call language override. */
    public static void start(Activity context, @Nullable String customerId, @Nullable Boolean showCloseButton, @Nullable String closeButtonColor, @Nullable String widgetUrlPrefix, @Nullable Callback<String> externalLinkCallback, @Nullable Callback<Map<String, Object>> widgetEventCallback) {
        start(context, customerId, showCloseButton, closeButtonColor, widgetUrlPrefix, null, externalLinkCallback, widgetEventCallback);
    }

    public static void start(Activity context, @Nullable String customerId, @Nullable Boolean showCloseButton, @Nullable String closeButtonColor, @Nullable String widgetUrlPrefix, @Nullable String lang, @Nullable Callback<String> externalLinkCallback, @Nullable Callback<Map<String, Object>> widgetEventCallback) {
        start(context, customerId, showCloseButton, closeButtonColor, widgetUrlPrefix, lang, externalLinkCallback, widgetEventCallback, null);
    }
    public static void start(Activity context, @Nullable String customerId, @Nullable Boolean showCloseButton, @Nullable String closeButtonColor, @Nullable String widgetUrlPrefix, @Nullable String lang, @Nullable Callback<String> externalLinkCallback, @Nullable Callback<Map<String, Object>> widgetEventCallback, @Nullable Runnable onClosed) {
        // Ensure SharedPreferences is initialized
        if (!SharedPreferencesUtils.isInitialized()) {
            SharedPreferencesUtils.init(context, new Gson());
        }

        GameballWidgetActivity.externalLinkCallback = externalLinkCallback;
        GameballWidgetActivity.widgetEventCallback = widgetEventCallback;
        if(showCloseButton != null){
            GameballWidgetActivity.showCloseButton = showCloseButton;
        }
        if(closeButtonColor != null && !closeButtonColor.isEmpty()){
            GameballWidgetActivity.closeButtonColor = closeButtonColor;
        }
        Intent instance = new Intent(context, GameballWidgetActivity.class);
        instance.putExtra(CUSTOMER_ID_KEY, customerId);
        instance.putExtra(WIDGET_URL_KEY, widgetUrlPrefix);
        instance.putExtra(LANG_KEY, lang);
        GameballWidgetActivity.onClosed = onClosed;
        context.startActivity(instance);
        context.overridePendingTransition(R.anim.translate_bottom_to_top, R.anim.translate_top_to_bottom);
    }
}