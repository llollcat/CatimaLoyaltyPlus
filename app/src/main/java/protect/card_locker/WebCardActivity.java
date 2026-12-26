package protect.card_locker;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JsPromptResult;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import protect.card_locker.databinding.WebCardActivityBinding;
import protect.card_locker.preferences.Settings;
import protect.card_locker.webauth.WebAuthCrypto;
import protect.card_locker.webauth.WebAuthException;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStorage;

public class WebCardActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";
    public static final String EXTRA_AUTO_EXPORT_LOGIN = "auto_export_login";
    public static final String EXTRA_AUTO_IMPORT_LOGIN = "auto_import_login";

    private static final String PICKER_PROMPT_TAG = "__catima_prompt__";
    private static final String STATE_MODE = "mode";
    private static final String STATE_PENDING_KEEP = "pendingKeep";
    private static final String STATE_PENDING_BLOCK = "pendingBlock";
    private static final String STATE_PICKER_PREVIOUS_MODE = "pickerPreviousMode";
    private static final String STATE_PICKER_PAGE_URL = "pickerPageUrl";
    private static final String STATE_CURRENT_URL = "currentUrl";
    private static final String STATE_WEBVIEW = "webViewState";
    private static final int IO_BUFFER_SIZE = 8192;

    private enum Mode {
        BROWSE,
        PICK_KEEP,
        PICK_BLOCK,
        DISPLAY
    }

    private WebCardActivityBinding binding;
    private DBHelper dbHelper;
    private SQLiteDatabase database;
    private LoyaltyCard card;
    private WebCardConfig config;
    private Mode mode = Mode.BROWSE;
    private Mode pickerPreviousMode = Mode.BROWSE;
    private ArrayList<String> pendingKeep = new ArrayList<>();
    private ArrayList<String> pendingBlock = new ArrayList<>();
    private String pickerPageUrl;
    private String currentUrl;
    private String pickerScript = "";
    private boolean destroyed;

    private ExecutorService ioExecutor;
    private ActivityResultLauncher<Intent> exportFileLauncher;
    private ActivityResultLauncher<Intent> editLauncher;
    private ActivityResultLauncher<String[]> importFileLauncher;
    private WebAuthSnapshot pendingExportSnapshot;
    private char[] pendingExportPassword;
    private WebAuthSnapshot pendingImportSnapshot;
    private Settings settings;
    private boolean autoExportLogin;
    private boolean autoImportLogin;
    private boolean elementWatcherActive;
    private int pageLoadToken;
    private boolean pageLoading;
    private boolean pageLoadFailed;
    private boolean cacheReloadRequested;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);
        autoExportLogin = getIntent().getBooleanExtra(EXTRA_AUTO_EXPORT_LOGIN, false);
        autoImportLogin = !autoExportLogin
                && getIntent().getBooleanExtra(EXTRA_AUTO_IMPORT_LOGIN, false);
        binding = WebCardActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        dbHelper = new DBHelper(this);
        database = dbHelper.getWritableDatabase();
        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        card = cardId != 0 ? DBHelper.getLoyaltyCard(this, database, cardId) : null;
        if (card == null || card.kind != CardKind.WEB) {
            Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        setTitle(card.store);
        config = TypedCardStore.getWebConfig(database, card.id);
        if (config == null || !WebCardConfig.isValidUrl(config.startUrl)) {
            Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        config.keepSelectors = sanitizeSelectors(config.keepSelectors);
        config.blockSelectors = sanitizeSelectors(config.blockSelectors);
        config.stopSelectors = sanitizeSelectors(config.stopSelectors);
        config.stopSelectors.retainAll(config.keepSelectors);
        applyMaxBrightness();

        ioExecutor = Executors.newSingleThreadExecutor();
        exportFileLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> handleExportFileResult(result.getResultCode(), result.getData()));
        importFileLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                this::handleImportFileSelected);
        editLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK) {
                        reloadAfterEdit(result.getData());
                    }
                });

        pickerScript = loadPickerScript();
        setupWebView();
        setupControls();
        registerBackHandler();

        if (savedInstanceState != null) {
            String savedMode = savedInstanceState.getString(STATE_MODE);
            if (savedMode != null) {
                try {
                    mode = Mode.valueOf(savedMode);
                } catch (IllegalArgumentException ignored) {
                    mode = Mode.BROWSE;
                }
            }
            String savedPrevious = savedInstanceState.getString(STATE_PICKER_PREVIOUS_MODE);
            if (savedPrevious != null) {
                try {
                    pickerPreviousMode = Mode.valueOf(savedPrevious);
                } catch (IllegalArgumentException ignored) {
                    pickerPreviousMode = Mode.BROWSE;
                }
            }
            pendingKeep = sanitizeSelectors(savedInstanceState.getStringArrayList(STATE_PENDING_KEEP));
            pendingBlock = sanitizeSelectors(savedInstanceState.getStringArrayList(STATE_PENDING_BLOCK));
            pickerPageUrl = savedInstanceState.getString(STATE_PICKER_PAGE_URL);
            currentUrl = savedInstanceState.getString(STATE_CURRENT_URL);
        } else {
            boolean hasSavedView = config.entryUrl != null
                    || !config.keepSelectors.isEmpty()
                    || !config.blockSelectors.isEmpty();
            mode = hasSavedView ? Mode.DISPLAY : Mode.BROWSE;
        }
        if (autoExportLogin || autoImportLogin) {
            mode = Mode.BROWSE;
        }

        updateBottomBar();
        Bundle savedWebState = savedInstanceState != null
                ? savedInstanceState.getBundle(STATE_WEBVIEW) : null;
        if (savedWebState != null) {
            binding.webView.restoreState(savedWebState);
            return;
        }
        String initialUrl;
        if (autoExportLogin || autoImportLogin) {
            initialUrl = displayUrl();
        } else if (mode == Mode.DISPLAY) {
            binding.errorPanel.setVisibility(View.GONE);
            initialUrl = displayUrl();
        } else if (isPickerMode()) {
            if (!WebCardConfig.isValidUrl(pickerPageUrl)) {
                pickerPageUrl = config.startUrl;
            }
            initialUrl = pickerPageUrl;
        } else {
            initialUrl = WebCardConfig.isValidUrl(currentUrl) ? currentUrl : config.startUrl;
        }
        if (!WebCardConfig.isValidUrl(initialUrl)) {
            initialUrl = config.startUrl;
        }
        currentUrl = initialUrl;
        binding.webView.loadUrl(initialUrl);
    }

    private void applyMaxBrightness() {
        if (new Settings(this).useMaxBrightnessDisplayingBarcode()) {
            android.view.WindowManager.LayoutParams attributes = getWindow().getAttributes();
            attributes.screenBrightness = 1F;
            getWindow().setAttributes(attributes);
        }
    }

    private void setupWebView() {
        WebSettings settings = binding.webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webView, true);
        }

        binding.webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsPrompt(WebView view, String url, String message,
                                      String defaultValue, JsPromptResult result) {
                if (PICKER_PROMPT_TAG.equals(message)
                        && handlePickerPrompt(result, defaultValue)) {
                    return true;
                }
                result.cancel();
                return true;
            }
        });

        binding.webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isAllowedUrl(request.getUrl() != null ? request.getUrl().toString() : null);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !isAllowedUrl(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (destroyed) {
                    return;
                }
                elementWatcherActive = false;
                pageLoadToken++;
                pageLoading = true;
                pageLoadFailed = false;
                if (!cacheReloadRequested) {
                    view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
                }
                binding.cachedBanner.setVisibility(View.GONE);
                updateCachedCopyButton();
                if (isPickerMode()) {
                    if (pickerPageUrl != null && url != null && !url.equals(pickerPageUrl)) {
                        cancelPickerDueToNavigation();
                    }
                }
                currentUrl = url;
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                super.onPageCommitVisible(view, url);
                if (!destroyed && shouldWatchElement()) {
                    startElementWatcher();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (destroyed) {
                    return;
                }
                currentUrl = url;
                pageLoading = false;
                view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
                cacheReloadRequested = false;
                updateCachedCopyButton();
                detectCachedPage();
                if (pendingImportSnapshot != null) {
                    WebAuthSnapshot snapshot = pendingImportSnapshot;
                    pendingImportSnapshot = null;
                    String loadedOrigin = WebAuthSnapshot.tryNormalizeOrigin(url);
                    if (loadedOrigin == null || !snapshot.origin.equals(loadedOrigin)) {
                        Toast.makeText(WebCardActivity.this,
                                R.string.web_import_origin_changed,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    applyImportedStorage(snapshot);
                }
                stopElementWatcher();
                if (mode == Mode.DISPLAY) {
                    applyDisplayFilters();
                } else {
                    applyPickerMode();
                }
                if (autoExportLogin) {
                    autoExportLogin = false;
                    beginExportLogin();
                } else if (autoImportLogin) {
                    autoImportLogin = false;
                    beginImportLogin();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (destroyed || request == null || !request.isForMainFrame()) {
                    return;
                }
                pageLoading = false;
                pageLoadFailed = true;
                updateCachedCopyButton();
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
        });
    }

    private void setupControls() {
        binding.errorConfigureButton.setOnClickListener(v -> configureFromDisplay());
        binding.errorRefreshButton.setOnClickListener(v -> refreshDisplay());
        binding.pickerConfirmButton.setOnClickListener(v -> {
            if (isPickerMode()) {
                finishPicker();
            }
        });
        binding.cachedCopyButton.setOnClickListener(v -> loadCachedCopy());
    }

    private void updateCachedCopyButton() {
        boolean show = pageLoading || pageLoadFailed;
        binding.cachedCopyButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void loadCachedCopy() {
        String url = binding.webView.getUrl();
        if (!isAllowedUrl(url)) {
            url = currentUrl;
        }
        if (!isAllowedUrl(url)) {
            url = config.startUrl;
        }
        if (!isAllowedUrl(url)) {
            return;
        }
        cacheReloadRequested = true;
        binding.cachedBanner.setVisibility(View.GONE);
        binding.webView.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        currentUrl = url;
        binding.webView.loadUrl(url);
    }

    private void detectCachedPage() {
        int token = pageLoadToken;
        binding.webView.evaluateJavascript(
                "(function(){try{var n=performance.getEntriesByType&&performance.getEntriesByType('navigation');"
                        + "if(!n||!n.length){return 'unknown';}var e=n[0];"
                        + "if(e.deliveryType==='cache'){return 'cache';}"
                        + "if(e.transferSize===0&&(e.decodedBodySize>0||e.encodedBodySize>0)){return 'cache';}"
                        + "return 'network';}catch(e){return 'unknown';}})()",
                value -> {
                    if (destroyed || token != pageLoadToken) {
                        return;
                    }
                    boolean cached = value != null && value.contains("cache");
                    binding.cachedBanner.setVisibility(cached ? View.VISIBLE : View.GONE);
                });
    }

    private void registerBackHandler() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isPickerMode()) {
                    cancelPicker();
                    return;
                }
                if (mode == Mode.BROWSE && binding.webView.canGoBack()) {
                    binding.webView.goBack();
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });
    }

    private void refreshBrowsePage() {
        String url = binding.webView.getUrl();
        if (url == null || !isAllowedUrl(url)) {
            url = config.startUrl;
            binding.webView.loadUrl(url);
        } else {
            binding.webView.reload();
        }
    }

    private void configureFromDisplay() {
        mode = Mode.BROWSE;
        pendingKeep.clear();
        pendingBlock.clear();
        pickerPreviousMode = Mode.BROWSE;
        pickerPageUrl = null;
        binding.errorPanel.setVisibility(View.GONE);
        updateBottomBar();
        currentUrl = config.startUrl;
        binding.webView.loadUrl(config.startUrl);
    }

    private void refreshDisplay() {
        binding.errorPanel.setVisibility(View.GONE);
        String url = binding.webView.getUrl();
        if (url == null || !isAllowedUrl(url)) {
            url = displayUrl();
            currentUrl = url;
            binding.webView.loadUrl(url);
        } else {
            binding.webView.reload();
        }
    }

    private void startPicker(Mode pickerMode) {
        if (!isAllowedUrl(binding.webView.getUrl())) {
            return;
        }
        pendingKeep = new ArrayList<>(config.keepSelectors);
        pendingBlock = new ArrayList<>(config.blockSelectors);
        pickerPreviousMode = mode;
        pickerPageUrl = binding.webView.getUrl();
        currentUrl = pickerPageUrl;
        mode = pickerMode;
        binding.errorPanel.setVisibility(View.GONE);
        updateBottomBar();
        applyPickerMode();
    }

    private void finishPicker() {
        if (pendingKeep.isEmpty()) {
            Toast.makeText(this, R.string.web_need_keep, Toast.LENGTH_SHORT).show();
            return;
        }
        String entryUrl = binding.webView.getUrl();
        if (!isAllowedUrl(entryUrl)) {
            Toast.makeText(this, R.string.web_invalid_url, Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> stopSelectors = new ArrayList<>();
        for (String selector : config.stopSelectors) {
            if (pendingKeep.contains(selector)) {
                stopSelectors.add(selector);
            }
        }
        boolean saved = TypedCardStore.updateWebPickerResult(
                database, card.id, entryUrl, pendingKeep, pendingBlock, stopSelectors);
        if (!saved) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        config.entryUrl = entryUrl;
        config.keepSelectors = new ArrayList<>(pendingKeep);
        config.blockSelectors = new ArrayList<>(pendingBlock);
        config.stopSelectors = stopSelectors;
        pendingKeep.clear();
        pendingBlock.clear();
        pickerPreviousMode = Mode.BROWSE;
        pickerPageUrl = null;
        mode = Mode.DISPLAY;
        currentUrl = entryUrl;
        binding.errorPanel.setVisibility(View.GONE);
        updateBottomBar();
        binding.webView.loadUrl(entryUrl);
    }

    private void cancelPicker() {
        pendingKeep.clear();
        pendingBlock.clear();
        Mode previous = pickerPreviousMode != null ? pickerPreviousMode : Mode.BROWSE;
        if (previous == Mode.PICK_KEEP || previous == Mode.PICK_BLOCK) {
            previous = Mode.BROWSE;
        }
        mode = previous;
        pickerPreviousMode = Mode.BROWSE;
        pickerPageUrl = null;
        updateBottomBar();
        binding.errorPanel.setVisibility(View.GONE);
        if (mode == Mode.DISPLAY) {
            String url = displayUrl();
            currentUrl = url;
            binding.webView.loadUrl(url);
        } else {
            String url = binding.webView.getUrl();
            if (!isAllowedUrl(url)) {
                url = config.startUrl;
            }
            currentUrl = url;
            binding.webView.loadUrl(url);
        }
    }

    private void cancelPickerDueToNavigation() {
        pendingKeep.clear();
        pendingBlock.clear();
        mode = Mode.BROWSE;
        pickerPreviousMode = Mode.BROWSE;
        pickerPageUrl = null;
        binding.errorPanel.setVisibility(View.GONE);
        updateBottomBar();
    }

    private void updateBottomBar() {
        androidx.appcompat.app.ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            if (isPickerMode()) {
                actionBar.setSubtitle(mode == Mode.PICK_KEEP
                        ? R.string.web_picker_keep_hint
                        : R.string.web_picker_block_hint);
            } else {
                actionBar.setSubtitle(null);
            }
        }
        binding.pickerConfirmButton.setVisibility(isPickerMode() ? View.VISIBLE : View.GONE);
        invalidateOptionsMenu();
    }

    private void switchPickerMode(Mode target) {
        if (!isPickerMode() || mode == target) {
            return;
        }
        mode = target;
        updateBottomBar();
        applyPickerMode();
    }

    private boolean handlePickerPrompt(JsPromptResult result, @Nullable String payload) {
        if (destroyed || payload == null) {
            return false;
        }
        try {
            JSONObject data = new JSONObject(payload);
            String type = data.optString("type", "");
            if ("missing".equals(type)) {
                if (mode != Mode.DISPLAY) {
                    return false;
                }
                binding.cachedBanner.setVisibility(View.GONE);
                binding.errorPanel.setVisibility(View.VISIBLE);
                result.confirm("ok");
                return true;
            }
            if ("found".equals(type)) {
                if (mode != Mode.DISPLAY || config.stopSelectors.isEmpty()) {
                    return false;
                }
                result.confirm("ok");
                elementWatcherActive = false;
                binding.webView.stopLoading();
                binding.webView.post(() -> {
                    if (!destroyed && mode == Mode.DISPLAY) {
                        applyDisplayFilters();
                    }
                });
                return true;
            }
            if (!"pick".equals(type) || !isPickerMode()) {
                return false;
            }
            String kind = data.optString("kind", "");
            if (mode == Mode.PICK_KEEP && !"KEEP".equals(kind)) {
                return false;
            }
            if (mode == Mode.PICK_BLOCK && !"BLOCK".equals(kind)) {
                return false;
            }
            String selector = data.optString("selector", "");
            if (!WebCardConfig.isValidSelector(selector)) {
                return false;
            }
            ArrayList<String> target = mode == Mode.PICK_KEEP ? pendingKeep : pendingBlock;
            if (target.contains(selector)) {
                result.confirm("ok");
                return true;
            }
            if (target.size() >= WebCardConfig.MAX_SELECTORS) {
                Toast.makeText(this, R.string.web_max_selectors, Toast.LENGTH_SHORT).show();
                result.confirm("limit");
                return true;
            }
            target.add(selector);
            result.confirm("ok");
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    private boolean isPickerMode() {
        return mode == Mode.PICK_KEEP || mode == Mode.PICK_BLOCK;
    }

    private String displayUrl() {
        if (config.entryUrl != null && WebCardConfig.isValidUrl(config.entryUrl)) {
            return config.entryUrl;
        }
        return config.startUrl;
    }

    private static boolean isAllowedUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (RuntimeException e) {
            return false;
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return false;
        }
        String host = uri.getHost();
        return host != null && !host.isEmpty();
    }

    private void applyPickerMode() {
        try {
            JSONObject data = new JSONObject();
            data.put("mode", mode.name());
            evaluatePickerCall("if(window.__catima){window.__catima.setMode("
                    + jsParseJson(data.toString()) + ");}");
        } catch (JSONException ignored) {
            // Static mode data cannot fail to serialize.
        }
    }

    private void applyDisplayFilters() {
        try {
            JSONObject data = new JSONObject();
            JSONArray keep = new JSONArray();
            for (String selector : config.keepSelectors) {
                keep.put(selector);
            }
            JSONArray block = new JSONArray();
            for (String selector : config.blockSelectors) {
                block.put(selector);
            }
            data.put("keep", keep);
            data.put("block", block);
            evaluatePickerCall("if(window.__catima){window.__catima.applyDisplay("
                    + jsParseJson(data.toString()) + ");}");
        } catch (JSONException ignored) {
            // JSON arrays of validated selectors cannot fail to serialize.
        }
    }

    private boolean shouldWatchElement() {
        return mode == Mode.DISPLAY
                && !config.stopSelectors.isEmpty()
                && !autoExportLogin
                && !autoImportLogin;
    }

    private void startElementWatcher() {
        if (elementWatcherActive || !shouldWatchElement()) {
            return;
        }
        try {
            JSONObject data = new JSONObject();
            JSONArray keep = new JSONArray();
            for (String selector : config.stopSelectors) {
                keep.put(selector);
            }
            data.put("keep", keep);
            elementWatcherActive = true;
            evaluatePickerCall("if(window.__catima && window.__catima.watchKeep){"
                    + "window.__catima.watchKeep(" + jsParseJson(data.toString()) + ");}");
        } catch (JSONException ignored) {
            elementWatcherActive = false;
        }
    }

    private void stopElementWatcher() {
        if (!elementWatcherActive) {
            return;
        }
        elementWatcherActive = false;
        evaluatePickerCall("if(window.__catima && window.__catima.stopWatching){"
                + "window.__catima.stopWatching();}");
    }

    private void evaluatePickerCall(String call) {
        if (pickerScript.isEmpty()) {
            return;
        }
        binding.webView.evaluateJavascript(pickerScript + "\n;" + call, null);
    }

    private static String jsParseJson(String json) {
        return "JSON.parse(" + JSONObject.quote(json) + ")";
    }

    private String loadPickerScript() {
        try (InputStream input = getAssets().open("web_card_picker.js")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static ArrayList<String> sanitizeSelectors(@Nullable List<String> selectors) {
        ArrayList<String> result = new ArrayList<>();
        if (selectors == null) {
            return result;
        }
        for (String selector : selectors) {
            if (result.size() >= WebCardConfig.MAX_SELECTORS) {
                break;
            }
            if (WebCardConfig.isValidSelector(selector) && !result.contains(selector)) {
                result.add(selector);
            }
        }
        return result;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_MODE, mode.name());
        outState.putStringArrayList(STATE_PENDING_KEEP, new ArrayList<>(pendingKeep));
        outState.putStringArrayList(STATE_PENDING_BLOCK, new ArrayList<>(pendingBlock));
        outState.putString(STATE_PICKER_PREVIOUS_MODE, pickerPreviousMode.name());
        outState.putString(STATE_PICKER_PAGE_URL, pickerPageUrl);
        String url = binding != null && binding.webView != null
                ? binding.webView.getUrl() : currentUrl;
        outState.putString(STATE_CURRENT_URL, url != null ? url : currentUrl);
        if (binding != null && binding.webView != null) {
            Bundle webState = new Bundle();
            binding.webView.saveState(webState);
            outState.putBundle(STATE_WEBVIEW, webState);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.web_card_menu, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean browse = mode == Mode.BROWSE;
        boolean picker = isPickerMode();
        boolean display = mode == Mode.DISPLAY;
        setMenuItemVisible(menu, R.id.action_web_select_keep, browse || picker);
        setMenuItemVisible(menu, R.id.action_web_select_block, browse || picker);
        setMenuItemVisible(menu, R.id.action_web_configure, display);
        setMenuItemVisible(menu, R.id.action_web_refresh, browse || display);
        setMenuItemVisible(menu, R.id.action_web_cancel, picker);
        setMenuItemVisible(menu, R.id.action_web_edit, browse);
        setMenuItemVisible(menu, R.id.action_web_stop_on_element,
                (browse || display) && !config.keepSelectors.isEmpty());
        MenuItem keepItem = menu.findItem(R.id.action_web_select_keep);
        if (keepItem != null) {
            keepItem.setCheckable(picker);
            keepItem.setChecked(mode == Mode.PICK_KEEP);
        }
        MenuItem blockItem = menu.findItem(R.id.action_web_select_block);
        if (blockItem != null) {
            blockItem.setCheckable(picker);
            blockItem.setChecked(mode == Mode.PICK_BLOCK);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    private static void setMenuItemVisible(Menu menu, int itemId, boolean visible) {
        MenuItem item = menu.findItem(itemId);
        if (item != null) {
            item.setVisible(visible);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_web_select_keep) {
            if (isPickerMode()) {
                switchPickerMode(Mode.PICK_KEEP);
            } else {
                startPicker(Mode.PICK_KEEP);
            }
            return true;
        }
        if (id == R.id.action_web_select_block) {
            if (isPickerMode()) {
                switchPickerMode(Mode.PICK_BLOCK);
            } else {
                startPicker(Mode.PICK_BLOCK);
            }
            return true;
        }
        if (id == R.id.action_web_configure) {
            if (mode == Mode.DISPLAY) {
                configureFromDisplay();
            }
            return true;
        }
        if (id == R.id.action_web_refresh) {
            if (mode == Mode.DISPLAY) {
                refreshDisplay();
            } else if (mode == Mode.BROWSE) {
                refreshBrowsePage();
            }
            return true;
        }
        if (id == R.id.action_web_cancel) {
            if (isPickerMode()) {
                cancelPicker();
            }
            return true;
        }
        if (id == R.id.action_web_edit) {
            if (mode == Mode.BROWSE) {
                Intent editIntent = new Intent(this, WebCardEditActivity.class);
                editIntent.putExtra(WebCardEditActivity.BUNDLE_ID, card.id);
                editLauncher.launch(editIntent);
            }
            return true;
        }
        if (id == R.id.action_web_stop_on_element) {
            showStopSelectorDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void reloadAfterEdit(@Nullable Intent data) {
        if (destroyed) {
            return;
        }
        LoyaltyCard updatedCard = DBHelper.getLoyaltyCard(this, database, card.id);
        if (updatedCard != null && updatedCard.kind == CardKind.WEB) {
            card = updatedCard;
            setTitle(card.store);
        }
        WebCardConfig updatedConfig = TypedCardStore.getWebConfig(database, card.id);
        if (updatedConfig == null || !WebCardConfig.isValidUrl(updatedConfig.startUrl)) {
            Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        updatedConfig.keepSelectors = sanitizeSelectors(updatedConfig.keepSelectors);
        updatedConfig.blockSelectors = sanitizeSelectors(updatedConfig.blockSelectors);
        updatedConfig.stopSelectors = sanitizeSelectors(updatedConfig.stopSelectors);
        updatedConfig.stopSelectors.retainAll(updatedConfig.keepSelectors);
        config = updatedConfig;
        boolean resetAuth = data != null
                && data.getBooleanExtra(WebCardEditActivity.RESULT_RESET_AUTH, false);
        if (resetAuth) {
            binding.webView.clearCache(true);
            binding.webView.clearHistory();
        }
        pendingKeep.clear();
        pendingBlock.clear();
        pickerPreviousMode = Mode.BROWSE;
        pickerPageUrl = null;
        boolean hasSavedView = !resetAuth
                && (config.entryUrl != null
                || !config.keepSelectors.isEmpty()
                || !config.blockSelectors.isEmpty());
        mode = (mode == Mode.DISPLAY && hasSavedView) ? Mode.DISPLAY : Mode.BROWSE;
        binding.errorPanel.setVisibility(View.GONE);
        binding.cachedBanner.setVisibility(View.GONE);
        updateBottomBar();
        String target = mode == Mode.DISPLAY ? displayUrl() : config.startUrl;
        currentUrl = target;
        binding.webView.loadUrl(target);
    }

    private void showStopSelectorDialog() {
        List<String> selectors = new ArrayList<>(config.keepSelectors);
        if (selectors.isEmpty()) {
            return;
        }
        boolean[] checked = new boolean[selectors.size()];
        for (int i = 0; i < selectors.size(); i++) {
            checked[i] = config.stopSelectors.contains(selectors.get(i));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.web_stop_loading_select_title)
                .setMultiChoiceItems(selectors.toArray(new CharSequence[0]), checked,
                        (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.web_continue, (dialog, which) -> {
                    ArrayList<String> stop = new ArrayList<>();
                    for (int i = 0; i < selectors.size(); i++) {
                        if (checked[i]) {
                            stop.add(selectors.get(i));
                        }
                    }
                    WebCardConfig updated = new WebCardConfig(
                            config.cardId, config.startUrl, config.entryUrl,
                            new ArrayList<>(config.keepSelectors),
                            new ArrayList<>(config.blockSelectors), stop);
                    if (!TypedCardStore.updateWebConfig(database, updated)) {
                        Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                        return;
                    }
                    config.stopSelectors = stop;
                    invalidateOptionsMenu();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void beginExportLogin() {
        String url = binding.webView.getUrl();
        String origin = WebAuthSnapshot.tryNormalizeOrigin(url);
        if (!isAllowedUrl(url) || origin == null) {
            Toast.makeText(this, R.string.web_auth_no_page, Toast.LENGTH_SHORT).show();
            return;
        }
        String cookieHeader = CookieManager.getInstance().getCookie(url);
        final String cookies = cookieHeader != null ? cookieHeader : "";
        pendingExportSnapshot = null;
        clearPendingExportPassword();
        binding.webView.evaluateJavascript(WebAuthStorage.buildExtractScript(), value -> {
            if (destroyed) {
                return;
            }
            String current = binding.webView.getUrl();
            String currentOrigin = WebAuthSnapshot.tryNormalizeOrigin(current);
            if (!isAllowedUrl(current) || currentOrigin == null || !origin.equals(currentOrigin)) {
                Toast.makeText(this, R.string.web_export_failed, Toast.LENGTH_LONG).show();
                return;
            }
            WebAuthStorage.Data data;
            try {
                data = WebAuthStorage.parseExtractResult(value);
            } catch (WebAuthException e) {
                Toast.makeText(this, e.limitExceeded
                        ? R.string.web_auth_too_large : R.string.web_export_failed,
                        Toast.LENGTH_LONG).show();
                return;
            }
            WebAuthSnapshot snapshot;
            try {
                snapshot = new WebAuthSnapshot(origin, url, utcNow(), cookies,
                        data.localStorage, data.sessionStorage);
            } catch (WebAuthException e) {
                Toast.makeText(this, e.limitExceeded
                        ? R.string.web_auth_too_large : R.string.web_export_failed,
                        Toast.LENGTH_LONG).show();
                return;
            }
            showExportPasswordDialog(snapshot);
        });
    }

    private void showExportPasswordDialog(WebAuthSnapshot snapshot) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);

        TextInputLayout firstLayout = new TextInputLayout(this);
        firstLayout.setHint(getString(R.string.web_password));
        firstLayout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        EditText first = new EditText(this);
        first.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        firstLayout.addView(first);
        container.addView(firstLayout);

        TextInputLayout secondLayout = new TextInputLayout(this);
        secondLayout.setHint(getString(R.string.web_password_repeat));
        secondLayout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        EditText second = new EditText(this);
        second.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secondLayout.addView(second);
        LinearLayout.LayoutParams secondParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        secondParams.topMargin = padding / 2;
        container.addView(secondLayout, secondParams);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.web_export_login)
                .setView(container)
                .setPositiveButton(R.string.web_export_action, null)
                .setNegativeButton(R.string.cancel, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String password = first.getText().toString();
            String repeated = second.getText().toString();
            firstLayout.setError(null);
            secondLayout.setError(null);
            if (!WebAuthCrypto.isValidPassword(password)) {
                firstLayout.setError(getString(R.string.web_password_too_short));
                return;
            }
            if (!password.equals(repeated)) {
                secondLayout.setError(getString(R.string.web_passwords_do_not_match));
                return;
            }
            char[] passwordChars = password.toCharArray();
            first.setText("");
            second.setText("");
            dialog.dismiss();
            pendingExportSnapshot = snapshot;
            clearPendingExportPassword();
            pendingExportPassword = passwordChars;
            launchExportDocument();
        });
    }

    private void launchExportDocument() {
        if (pendingExportSnapshot == null || pendingExportPassword == null) {
            return;
        }
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "catima-login-" + timestamp + ".catima-auth.json");
        try {
            exportFileLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            clearPendingExport();
            Toast.makeText(this, R.string.web_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void handleExportFileResult(int resultCode, @Nullable Intent data) {
        WebAuthSnapshot snapshot = pendingExportSnapshot;
        char[] password = pendingExportPassword;
        pendingExportSnapshot = null;
        pendingExportPassword = null;
        Uri uri = (resultCode == RESULT_OK && data != null) ? data.getData() : null;
        if (snapshot == null || password == null || uri == null) {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
            Toast.makeText(this, R.string.exportCancelled, Toast.LENGTH_SHORT).show();
            return;
        }
        ioExecutor.execute(() -> {
            byte[] plaintext = null;
            byte[] encrypted = null;
            boolean success = false;
            int errorMessage = R.string.web_export_failed;
            try {
                plaintext = snapshot.toJsonBytes();
                encrypted = WebAuthCrypto.encrypt(plaintext, password);
                try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) {
                        throw new IOException("No output stream");
                    }
                    output.write(encrypted);
                    output.flush();
                }
                success = true;
            } catch (WebAuthException e) {
                if (e.limitExceeded) {
                    errorMessage = R.string.web_auth_too_large;
                }
            } catch (IOException | SecurityException | IllegalArgumentException e) {
                errorMessage = R.string.web_export_failed;
            } finally {
                Arrays.fill(password, '\0');
                if (plaintext != null) {
                    Arrays.fill(plaintext, (byte) 0);
                }
                if (encrypted != null) {
                    Arrays.fill(encrypted, (byte) 0);
                }
            }
            boolean finalSuccess = success;
            int finalErrorMessage = errorMessage;
            runOnUiThread(() -> {
                if (destroyed) {
                    return;
                }
                Toast.makeText(this, finalSuccess
                        ? R.string.web_export_success : finalErrorMessage,
                        Toast.LENGTH_LONG).show();
            });
        });
    }

    private void beginImportLogin() {
        if (isPickerMode()) {
            Toast.makeText(this, R.string.web_auth_finish_picker, Toast.LENGTH_SHORT).show();
            return;
        }
        String url = binding.webView.getUrl();
        if (!isAllowedUrl(url) || WebAuthSnapshot.tryNormalizeOrigin(url) == null) {
            Toast.makeText(this, R.string.web_auth_no_page, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            importFileLauncher.launch(new String[]{"*/*"});
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.failedLaunchingFileManager, Toast.LENGTH_LONG).show();
        }
    }

    private void handleImportFileSelected(@Nullable Uri uri) {
        if (uri == null || destroyed) {
            return;
        }
        showImportPasswordDialog(uri);
    }

    private void showImportPasswordDialog(Uri uri) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);

        TextInputLayout passwordLayout = new TextInputLayout(this);
        passwordLayout.setHint(getString(R.string.web_password));
        passwordLayout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        EditText passwordEdit = new EditText(this);
        passwordEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordLayout.addView(passwordEdit);
        container.addView(passwordLayout);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.web_import_login)
                .setView(container)
                .setPositiveButton(R.string.web_import_action, null)
                .setNegativeButton(R.string.cancel, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String password = passwordEdit.getText().toString();
            passwordLayout.setError(null);
            if (!WebAuthCrypto.isValidPassword(password)) {
                passwordLayout.setError(getString(R.string.web_password_too_short));
                return;
            }
            char[] passwordChars = password.toCharArray();
            passwordEdit.setText("");
            dialog.dismiss();
            decryptImportFile(uri, passwordChars);
        });
    }

    private void decryptImportFile(Uri uri, char[] password) {
        ioExecutor.execute(() -> {
            byte[] fileBytes = null;
            byte[] plaintext = null;
            WebAuthSnapshot snapshot = null;
            int errorMessage = R.string.web_import_failed;
            try {
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    fileBytes = readLimited(input, WebAuthCrypto.MAX_FILE_BYTES);
                } catch (FileTooLargeException e) {
                    errorMessage = R.string.web_import_file_too_large;
                    throw e;
                }
                plaintext = WebAuthCrypto.decrypt(fileBytes, password);
                snapshot = WebAuthSnapshot.parse(plaintext);
            } catch (FileTooLargeException e) {
                errorMessage = R.string.web_import_file_too_large;
            } catch (WebAuthException e) {
                if (e.limitExceeded && errorMessage != R.string.web_import_file_too_large) {
                    errorMessage = R.string.web_auth_too_large;
                }
            } catch (IOException | SecurityException | IllegalArgumentException e) {
                errorMessage = R.string.web_import_failed;
            } finally {
                Arrays.fill(password, '\0');
                if (fileBytes != null) {
                    Arrays.fill(fileBytes, (byte) 0);
                }
                if (plaintext != null) {
                    Arrays.fill(plaintext, (byte) 0);
                }
            }
            WebAuthSnapshot parsedSnapshot = snapshot;
            int finalErrorMessage = errorMessage;
            runOnUiThread(() -> {
                if (destroyed) {
                    return;
                }
                if (parsedSnapshot == null) {
                    Toast.makeText(this, finalErrorMessage, Toast.LENGTH_LONG).show();
                    return;
                }
                showImportSummary(parsedSnapshot);
            });
        });
    }

    private void showImportSummary(WebAuthSnapshot snapshot) {
        String currentUrl = binding.webView.getUrl();
        String currentOrigin = WebAuthSnapshot.tryNormalizeOrigin(currentUrl);
        if (!isAllowedUrl(currentUrl) || currentOrigin == null) {
            Toast.makeText(this, R.string.web_auth_no_page, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!snapshot.origin.equals(currentOrigin)) {
            Toast.makeText(this, R.string.web_import_origin_mismatch, Toast.LENGTH_LONG).show();
            return;
        }
        int cookieCount = WebAuthStorage.parseCookiePairs(snapshot.cookies).size();
        String message = getString(R.string.web_import_summary_message,
                snapshot.origin,
                snapshot.url,
                snapshot.exportedAt,
                cookieCount,
                snapshot.localStorage.size(),
                snapshot.sessionStorage.size(),
                getString(R.string.web_auth_limitations));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.web_import_summary_title)
                .setMessage(message)
                .setPositiveButton(R.string.web_import_action,
                        (dialog, which) -> applyImport(snapshot))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applyImport(WebAuthSnapshot snapshot) {
        if (isPickerMode()) {
            Toast.makeText(this, R.string.web_auth_finish_picker, Toast.LENGTH_SHORT).show();
            return;
        }
        String currentUrl = binding.webView.getUrl();
        String currentOrigin = WebAuthSnapshot.tryNormalizeOrigin(currentUrl);
        if (!isAllowedUrl(currentUrl) || currentOrigin == null) {
            Toast.makeText(this, R.string.web_auth_no_page, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!snapshot.origin.equals(currentOrigin)) {
            Toast.makeText(this, R.string.web_import_origin_mismatch, Toast.LENGTH_LONG).show();
            return;
        }
        CookieManager cookieManager = CookieManager.getInstance();
        for (String pair : WebAuthStorage.parseCookiePairs(snapshot.cookies)) {
            cookieManager.setCookie(currentUrl, WebAuthStorage.cookieSetValue(pair));
        }
        cookieManager.flush();
        pendingImportSnapshot = snapshot;
        binding.errorPanel.setVisibility(View.GONE);
        binding.webView.reload();
    }

    private void applyImportedStorage(WebAuthSnapshot snapshot) {
        String script;
        try {
            script = WebAuthStorage.buildApplyScript(snapshot);
        } catch (WebAuthException e) {
            Toast.makeText(this, e.limitExceeded
                    ? R.string.web_auth_too_large : R.string.web_import_failed,
                    Toast.LENGTH_LONG).show();
            return;
        }
        binding.webView.evaluateJavascript(script, value -> {
            if (destroyed) {
                return;
            }
            Toast.makeText(this, WebAuthStorage.parseApplyResult(value)
                    ? R.string.web_import_success : R.string.web_import_failed,
                    Toast.LENGTH_LONG).show();
        });
    }

    private static String utcNow() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private static byte[] readLimited(@Nullable InputStream input, int maxBytes)
            throws IOException, FileTooLargeException {
        if (input == null) {
            throw new IOException("No input stream");
        }
        try (InputStream stream = input) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[IO_BUFFER_SIZE];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new FileTooLargeException();
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static final class FileTooLargeException extends IOException {
    }

    private void clearPendingExportPassword() {
        if (pendingExportPassword != null) {
            Arrays.fill(pendingExportPassword, '\0');
            pendingExportPassword = null;
        }
    }

    private void clearPendingExport() {
        pendingExportSnapshot = null;
        clearPendingExportPassword();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        clearPendingExport();
        if (ioExecutor != null) {
            ioExecutor.shutdown();
        }
        if (binding != null && binding.webView != null) {
            binding.webView.stopLoading();
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}
