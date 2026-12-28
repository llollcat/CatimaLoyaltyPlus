package protect.card_locker;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.Window;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import protect.card_locker.databinding.AppCardEditActivityBinding;
import protect.card_locker.databinding.AppChooserDialogBinding;

public class AppCardEditActivity extends TypedCardEditActivity {
    private static final String STATE_SELECTED_PACKAGE = "selectedPackage";
    private static final String STATE_SELECTED_APP_NAME = "selectedAppName";

    private AppCardEditActivityBinding typeBinding;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private String selectedFromListPackage;
    private boolean updatingUri;
    private boolean restoringState;
    private String preparedUri;
    private boolean preparedResolved;

    @Override
    protected CardKind getCardKind() {
        return CardKind.APP;
    }

    @Override
    protected int getTypeFieldsLayout() {
        return R.layout.app_card_edit_activity;
    }

    @Override
    protected void onSetupTypeFields(@Nullable Bundle savedInstanceState) {
        typeBinding = AppCardEditActivityBinding.bind(typeFieldsView);
        if (savedInstanceState != null) {
            restoringState = true;
            selectedFromListPackage = savedInstanceState.getString(STATE_SELECTED_PACKAGE);
            typeBinding.selectedAppName.setText(
                    savedInstanceState.getString(STATE_SELECTED_APP_NAME, ""));
        } else if (existingCard != null) {
            populateFromExisting(existingCard);
        }

        typeBinding.chooseAppButton.setOnClickListener(v -> showAppChooser());
        typeBinding.intentUriEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!updatingUri && !restoringState) {
                    selectedFromListPackage = null;
                }
                typeBinding.intentUriField.setError(null);
            }
        });
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        restoringState = false;
    }

    private void populateFromExisting(LoyaltyCard card) {
        AppCardConfig config = TypedCardStore.getAppConfig(database, card.id);
        if (config != null) {
            updatingUri = true;
            typeBinding.intentUriEdit.setText(config.intentUri);
            updatingUri = false;
            CharSequence appName = resolveAppLabel(config.intentUri);
            if (appName != null) {
                typeBinding.selectedAppName.setText(appName);
            }
        }
    }

    @Nullable
    private CharSequence resolveAppLabel(String uri) {
        try {
            Intent intent = IntentUriCodec.decode(uri);
            List<ResolveInfo> resolveInfos = getPackageManager().queryIntentActivities(intent, 0);
            if (!resolveInfos.isEmpty()) {
                return resolveInfos.get(0).loadLabel(getPackageManager());
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid stored URI is shown in the editor; validation happens on save.
        }
        return null;
    }

    private void showAppChooser() {
        AppChooserDialogBinding chooserBinding = AppChooserDialogBinding.inflate(getLayoutInflater());
        AlertDialog[] dialogHolder = new AlertDialog[1];
        AppListAdapter adapter = new AppListAdapter(this, false, null,
                new AppListAdapter.Listener() {
                    @Override
                    public void onAppClicked(LaunchableApps.Entry entry) {
                        applyChosenApp(entry);
                        if (dialogHolder[0] != null) {
                            dialogHolder[0].dismiss();
                        }
                    }

                    @Override
                    public void onAppCheckedChanged(LaunchableApps.Entry entry, boolean checked) {
                    }
                });
        chooserBinding.appChooserList.setAdapter(adapter);
        chooserBinding.appChooserSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                adapter.filter(s != null ? s.toString() : "");
            }
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.choose_app)
                .setView(chooserBinding.getRoot())
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialogHolder[0] = dialog;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            float widthFraction = getResources().getFraction(R.fraction.app_chooser_width_fraction, 1, 1);
            float heightFraction = getResources().getFraction(R.fraction.app_chooser_height_fraction, 1, 1);
            window.setLayout(Math.round(metrics.widthPixels * widthFraction),
                    Math.round(metrics.heightPixels * heightFraction));
        }

        executor.execute(() -> {
            List<LaunchableApps.Entry> entries = LaunchableApps.load(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                chooserBinding.appChooserLoading.setVisibility(View.GONE);
                if (entries.isEmpty()) {
                    chooserBinding.appChooserList.setVisibility(View.GONE);
                    chooserBinding.appChooserEmpty.setVisibility(View.VISIBLE);
                    return;
                }
                chooserBinding.appChooserEmpty.setVisibility(View.GONE);
                chooserBinding.appChooserList.setVisibility(View.VISIBLE);
                adapter.setEntries(entries);
                adapter.filter(chooserBinding.appChooserSearch.getText().toString());
            });
        });
    }

    private void applyChosenApp(LaunchableApps.Entry entry) {
        ComponentName component = new ComponentName(entry.packageName, entry.activityName);
        Intent launchIntent = new Intent(Intent.ACTION_MAIN);
        launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        launchIntent.setComponent(component);
        updatingUri = true;
        typeBinding.intentUriEdit.setText(IntentUriCodec.encode(launchIntent));
        updatingUri = false;
        selectedFromListPackage = entry.packageName;
        typeBinding.selectedAppName.setText(entry.label);
        typeBinding.intentUriField.setError(null);
    }

    @Override
    protected boolean prepareTypeSave(boolean confirmed) {
        String rawUri = typeBinding.intentUriEdit.getText().toString();
        Intent decoded;
        try {
            decoded = IntentUriCodec.decode(rawUri);
        } catch (IllegalArgumentException e) {
            showCardTab();
            typeBinding.intentUriField.setError(getString(R.string.invalid_intent_uri));
            return false;
        }
        typeBinding.intentUriField.setError(null);
        preparedUri = decoded.toUri(Intent.URI_INTENT_SCHEME);
        preparedResolved = selectedFromListPackage != null
                || !getPackageManager().queryIntentActivities(decoded, 0).isEmpty();
        return true;
    }

    @Override
    protected long insertTypeCard(LoyaltyCard card) {
        return TypedCardStore.insertAppCard(database, this, card,
                new AppCardConfig(0, preparedUri));
    }

    @Override
    protected boolean updateTypeConfig(int cardId) {
        return TypedCardStore.updateAppConfig(database,
                new AppCardConfig(cardId, preparedUri));
    }

    @Override
    protected void afterSave(int cardId, boolean created) {
        if (!preparedResolved) {
            Toast.makeText(this, R.string.app_card_uri_not_resolved_warning,
                    Toast.LENGTH_LONG).show();
        }
        super.afterSave(cardId, created);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SELECTED_PACKAGE, selectedFromListPackage);
        if (typeBinding != null) {
            outState.putString(STATE_SELECTED_APP_NAME,
                    typeBinding.selectedAppName.getText().toString());
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
