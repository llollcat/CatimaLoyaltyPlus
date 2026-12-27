package protect.card_locker;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.Editable;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

import protect.card_locker.databinding.WebCardEditActivityBinding;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStore;

public class WebCardEditActivity extends TypedCardEditActivity {
    public static final String RESULT_RESET_AUTH = "resetAuth";

    private WebCardEditActivityBinding typeBinding;
    private WebCardConfig existingConfig;
    private String preparedStartUrl;
    private boolean preparedResetConfig;
    private boolean resetAuthRequested;

    @Override
    protected CardKind getCardKind() {
        return CardKind.WEB;
    }

    @Override
    protected int getTypeFieldsLayout() {
        return R.layout.web_card_edit_activity;
    }

    @Override
    protected void onSetupTypeFields(@Nullable Bundle savedInstanceState) {
        typeBinding = WebCardEditActivityBinding.bind(typeFieldsView);
        if (existingCard != null) {
            existingConfig = TypedCardStore.getWebConfig(database, existingCard.id);
            if (existingConfig != null && savedInstanceState == null) {
                typeBinding.startUrlEdit.setText(existingConfig.startUrl);
            }
        } else {
            typeBinding.resetFiltersButton.setVisibility(View.GONE);
            typeBinding.resetAuthButton.setVisibility(View.GONE);
        }
        typeBinding.startUrlEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.startUrlField.setError(null);
            }
        });
        typeBinding.resetFiltersButton.setOnClickListener(v -> resetFilters());
        typeBinding.resetAuthButton.setOnClickListener(v -> confirmResetAuthorization());
    }

    @Override
    protected boolean prepareTypeSave(boolean confirmed) {
        String startUrl = typeBinding.startUrlEdit.getText().toString().trim();
        if (!WebCardConfig.isValidUrl(startUrl)) {
            showCardTab();
            typeBinding.startUrlField.setError(getString(R.string.web_invalid_url));
            return false;
        }
        typeBinding.startUrlField.setError(null);
        boolean urlChanged = existingConfig != null && !startUrl.equals(existingConfig.startUrl);
        if (urlChanged && !confirmed) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.web_change_url_title)
                    .setMessage(R.string.web_change_url_message)
                    .setPositiveButton(R.string.web_continue, (dialog, which) ->
                            saveConfirmed())
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return false;
        }
        preparedStartUrl = startUrl;
        preparedResetConfig = existingCard != null
                && (existingConfig == null || urlChanged);
        return true;
    }

    @Override
    protected long insertTypeCard(LoyaltyCard card) {
        return TypedCardStore.insertWebCard(database, this, card,
                new WebCardConfig(0, preparedStartUrl, null,
                        new ArrayList<>(), new ArrayList<>()));
    }

    @Override
    protected boolean updateTypeConfig(int cardId) {
        if (!preparedResetConfig) {
            return true;
        }
        return TypedCardStore.updateWebConfig(database, new WebCardConfig(
                cardId, preparedStartUrl, null, new ArrayList<>(), new ArrayList<>()));
    }

    @Override
    protected void afterSave(int cardId, boolean created) {
        if (created) {
            if (photoHelper.hasPhoto()) {
                finish();
            } else {
                promptSiteIcon(cardId, preparedStartUrl);
            }
            return;
        }
        setEditResult();
        finish();
    }

    private void setEditResult() {
        setResult(Activity.RESULT_OK, new Intent()
                .putExtra(RESULT_RESET_AUTH, resetAuthRequested));
    }

    private void promptSiteIcon(int cardId, String startUrl) {
        new Thread(() -> {
            Bitmap bitmap = FaviconFetcher.fetch(startUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (bitmap == null) {
                    finish();
                    return;
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.web_favicon_prompt_title)
                        .setMessage(R.string.web_favicon_prompt_message)
                        .setPositiveButton(R.string.web_favicon_use, (dialog, which) -> {
                            try {
                                Utils.saveCardImage(this, bitmap, cardId, ImageLocationType.icon);
                            } catch (FileNotFoundException e) {
                                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                            }
                            finish();
                        })
                        .setNegativeButton(R.string.web_favicon_skip, (dialog, which) -> finish())
                        .setOnCancelListener(dialog -> finish())
                        .show();
            });
        }).start();
    }

    private void resetFilters() {
        if (existingCard == null) {
            return;
        }
        String startUrl = existingConfig != null
                ? existingConfig.startUrl : typeBinding.startUrlEdit.getText().toString().trim();
        if (!WebCardConfig.isValidUrl(startUrl)) {
            showCardTab();
            typeBinding.startUrlField.setError(getString(R.string.web_invalid_url));
            return;
        }
        WebCardConfig resetConfig = new WebCardConfig(existingCard.id, startUrl, null,
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        if (!TypedCardStore.updateWebConfig(database, resetConfig)) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        existingConfig = resetConfig;
        setEditResult();
        Toast.makeText(this, R.string.web_filters_reset, Toast.LENGTH_SHORT).show();
    }

    private void confirmResetAuthorization() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.web_reset_auth_confirm_title)
                .setMessage(R.string.web_reset_auth_confirm_message)
                .setPositiveButton(R.string.web_reset_auth, (dialog, which) -> resetAuthorization())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void resetAuthorization() {
        String entryUrl = existingConfig != null ? existingConfig.entryUrl : null;
        String startUrl = existingConfig != null
                ? existingConfig.startUrl : typeBinding.startUrlEdit.getText().toString().trim();
        if (!WebCardConfig.isValidUrl(startUrl)) {
            showCardTab();
            typeBinding.startUrlField.setError(getString(R.string.web_invalid_url));
            return;
        }
        String originUrl = WebCardConfig.isValidUrl(entryUrl) ? entryUrl : startUrl;
        String origin = WebAuthSnapshot.tryNormalizeOrigin(originUrl);
        if (origin == null) {
            Toast.makeText(this, R.string.web_auth_reset_failed, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            CookieManager cookieManager = CookieManager.getInstance();
            for (String target : new String[]{startUrl, entryUrl}) {
                if (!WebCardConfig.isValidUrl(target)) {
                    continue;
                }
                List<String> names = WebAuthReset.cookieNames(cookieManager.getCookie(target));
                List<String> paths = WebAuthReset.cookiePaths(target);
                for (String name : names) {
                    for (String path : paths) {
                        cookieManager.setCookie(target, WebAuthReset.expiredCookie(name, path));
                    }
                }
            }
            cookieManager.flush();
            WebStorage.getInstance().deleteOrigin(origin);
            WebAuthStore.delete(this, existingCard.id);
            resetAuthRequested = true;
            setEditResult();
            Toast.makeText(this, R.string.web_auth_reset, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.web_auth_reset_failed, Toast.LENGTH_LONG).show();
        }
    }
}
