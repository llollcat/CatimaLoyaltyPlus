package protect.card_locker;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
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
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import protect.card_locker.databinding.WebCardActivityBinding;
import protect.card_locker.webauth.WebAuthException;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStorage;
import protect.card_locker.webauth.WebAuthStore;

public class WebCardActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";

    private static final String PICKER_PROMPT_TAG = "__catima_prompt__";
    private static final String STATE_MODE = "mode";
    private static final String STATE_PENDING_KEEP = "pendingKeep";
    private static final String STATE_PENDING_BLOCK = "pendingBlock";
    private static final String STATE_PICKER_PREVIOUS_MODE = "pickerPreviousMode";
    private static final String STATE_PICKER_PAGE_URL = "pickerPageUrl";
    private static final String STATE_CURRENT_URL = "currentUrl";
    private static final String STATE_WEBVIEW = "webViewState";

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

    private ActivityResultLauncher<Intent> editLauncher;
    private WebAuthSnapshot pendingImportSnapshot;
    private String pendingImportReloadUrl;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private boolean elementWatcherActive;
    private int pageLoadToken;
    private boolean pageLoading;
    private boolean pageLoadFailed;
    private boolean cacheReloadRequested;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        updateBottomBar();
        String initialUrl;
        if (mode == Mode.DISPLAY) {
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
        Bundle savedWebState = savedInstanceState != null
                ? savedInstanceState.getBundle(STATE_WEBVIEW) : null;
        if (savedWebState != null) {
            binding.webView.restoreState(savedWebState);
            String restoredUrl = WebCardConfig.isValidUrl(currentUrl) ? currentUrl : initialUrl;
            currentUrl = restoredUrl;
            restoreStoredAuth(restoredUrl, false);
            return;
        }
        currentUrl = initialUrl;
        restoreStoredAuth(initialUrl, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyMaxBrightness();
        if (binding != null && binding.webView != null) {
            binding.webView.onResume();
            binding.webView.resumeTimers();
        }
    }

    @Override
    protected void onPause() {
        if (!destroyed && binding != null && binding.webView != null) {
            binding.webView.onPause();
            binding.webView.pauseTimers();
        }
        super.onPause();
        if (!destroyed && pendingImportSnapshot == null && binding != null && binding.webView != null) {
            captureStoredAuth(binding.webView, currentUrl);
        }
    }

    private void applyMaxBrightness() {
        Utils.applyMaxBrightness(this);
    }

    @SuppressLint("SetJavaScriptEnabled")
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
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webView, false);

        binding.webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsPrompt(WebView view, String url, String message,
                                      String defaultValue, JsPromptResult result) {
                if (PICKER_PROMPT_TAG.equals(message)
                        && isCardOrigin(url)
                        && handlePickerPrompt(result, defaultValue)) {
                    return true;
                }
                return false;
            }
        });

        binding.webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isAllowedUrl(request.getUrl() != null ? request.getUrl().toString() : null);
            }

            @SuppressWarnings("deprecation")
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
                stopElementWatcher();
                if (mode == Mode.DISPLAY) {
                    applyDisplayFilters();
                } else {
                    applyPickerMode();
                }
                WebAuthSnapshot snapshot = pendingImportSnapshot;
                String reloadUrl = pendingImportReloadUrl;
                pendingImportSnapshot = null;
                pendingImportReloadUrl = null;
                String loadedOrigin = WebAuthSnapshot.tryNormalizeOrigin(url);
                if (snapshot != null && loadedOrigin != null && snapshot.origin.equals(loadedOrigin)) {
                    boolean hasStorage = !snapshot.localStorage.isEmpty() || !snapshot.sessionStorage.isEmpty();
                    if (hasStorage) {
                        applyRestoredStorage(snapshot, () -> {
                            if (!destroyed) {
                                String target = isAllowedUrl(reloadUrl) ? reloadUrl : url;
                                binding.webView.loadUrl(target);
                            }
                        });
                    } else {
                        captureStoredAuth(view, url);
                    }
                } else if (snapshot != null) {
                    // Redirected to a different origin; keep the stored snapshot instead of overwriting it.
                    pendingImportSnapshot = null;
                } else {
                    captureStoredAuth(view, url);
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
        return WebCardConfig.isValidUrl(url);
    }

    private boolean isCardOrigin(@Nullable String url) {
        String origin = WebAuthSnapshot.tryNormalizeOrigin(url);
        if (origin == null) {
            return false;
        }
        for (String candidate : new String[]{config.startUrl, config.entryUrl}) {
            if (origin.equals(WebAuthSnapshot.tryNormalizeOrigin(candidate))) {
                return true;
            }
        }
        return false;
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
                && !config.stopSelectors.isEmpty();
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
        if (id == android.R.id.home) {
            finish();
            return true;
        }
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

    private void restoreStoredAuth(String url, boolean loadAfterRestore) {
        if (!isAllowedUrl(url)) {
            if (loadAfterRestore) {
                binding.webView.loadUrl(url);
            }
            return;
        }
        String origin = WebAuthSnapshot.tryNormalizeOrigin(url);
        if (origin == null) {
            if (loadAfterRestore) {
                binding.webView.loadUrl(url);
            }
            return;
        }
        final int cardId = card.id;
        final String loadUrl = url;
        ioExecutor.execute(() -> {
            WebAuthSnapshot snapshot = WebAuthStore.load(getApplicationContext(), cardId);
            runOnUiThread(() -> {
                if (destroyed) {
                    return;
                }
                if (snapshot != null && snapshot.origin.equals(origin)) {
                    CookieManager cookieManager = CookieManager.getInstance();
                    for (String cookie : WebAuthStorage.parseCookieEntries(snapshot.cookies, loadUrl)) {
                        cookieManager.setCookie(loadUrl, cookie);
                    }
                    cookieManager.flush();
                    if (loadAfterRestore) {
                        pendingImportSnapshot = snapshot;
                        pendingImportReloadUrl = loadUrl;
                    } else if (!pageLoading) {
                        boolean hasStorage = !snapshot.localStorage.isEmpty() || !snapshot.sessionStorage.isEmpty();
                        if (hasStorage) {
                            applyRestoredStorage(snapshot, () -> {
                                if (!destroyed) {
                                    binding.webView.reload();
                                }
                            });
                        } else {
                            captureStoredAuth(binding.webView, loadUrl);
                        }
                    } else {
                        pendingImportSnapshot = snapshot;
                        pendingImportReloadUrl = loadUrl;
                    }
                }
                if (loadAfterRestore) {
                    binding.webView.loadUrl(loadUrl);
                }
            });
        });
    }

    private void applyRestoredStorage(WebAuthSnapshot snapshot, @Nullable Runnable onDone) {
        String script;
        try {
            script = WebAuthStorage.buildApplyScript(snapshot);
        } catch (WebAuthException e) {
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        binding.webView.evaluateJavascript(script, value -> {
            if (destroyed) {
                return;
            }
            if (onDone != null) {
                onDone.run();
            }
        });
    }

    private void captureStoredAuth(WebView view, @Nullable String url) {
        if (destroyed || pageLoadFailed || !isAllowedUrl(url) || !isCardOrigin(url)) {
            return;
        }
        String origin = WebAuthSnapshot.tryNormalizeOrigin(url);
        if (origin == null) {
            return;
        }
        final int cardId = card.id;
        final String capturedUrl = url;
        view.evaluateJavascript(WebAuthStorage.buildExtractScript(), value -> {
            if (destroyed) {
                return;
            }
            String current = (currentUrl != null
                    && origin.equals(WebAuthSnapshot.tryNormalizeOrigin(currentUrl))
                    && isCardOrigin(currentUrl))
                    ? currentUrl
                    : capturedUrl;
            if (!isAllowedUrl(current) || !origin.equals(WebAuthSnapshot.tryNormalizeOrigin(current))
                    || !isCardOrigin(current)) {
                return;
            }
            String cookieHeader = CookieManager.getInstance().getCookie(current);
            String cookies = WebAuthStorage.serializeCookieSnapshot(cookieHeader, current);
            try {
                WebAuthStorage.Data data = WebAuthStorage.parseExtractResult(value);
                boolean hasData = !cookies.isEmpty()
                        || !data.localStorage.isEmpty()
                        || !data.sessionStorage.isEmpty();
                if (!hasData) {
                    return;
                }
                WebAuthSnapshot snapshot = new WebAuthSnapshot(origin, current, utcNow(), cookies,
                        data.localStorage, data.sessionStorage);
                ioExecutor.execute(() -> {
                    if (destroyed) {
                        return;
                    }
                    try {
                        WebAuthStore.save(getApplicationContext(), cardId, snapshot);
                    } catch (WebAuthException ignored) {
                        // Keep the previous snapshot if the new one cannot be stored.
                    }
                });
            } catch (WebAuthException ignored) {
                // Skip capture when page data exceeds snapshot limits.
            }
        });
    }

    private static String utcNow() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        ioExecutor.shutdownNow();
        if (binding != null && binding.webView != null) {
            binding.webView.stopLoading();
            binding.webView.removeAllViews();
            binding.webView.destroy();
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}
