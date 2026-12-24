package protect.card_locker;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import protect.card_locker.databinding.AppCardEditActivityBinding;

public class AppCardEditActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";
    private static final String STATE_SELECTED_PACKAGE = "selectedPackage";
    private static final String STATE_SELECTED_APP_NAME = "selectedAppName";

    private AppCardEditActivityBinding binding;
    private SQLiteDatabase database;
    private LoyaltyCard existingCard;
    private String selectedFromListPackage;
    private boolean updatingUri;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = AppCardEditActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        database = new DBHelper(this).getWritableDatabase();
        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        if (cardId != 0) {
            existingCard = DBHelper.getLoyaltyCard(this, database, cardId);
            if (existingCard == null || existingCard.kind != CardKind.APP) {
                Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            setTitle(R.string.editCardTitle);
            if (savedInstanceState == null) {
                populateFromExisting(cardId, existingCard);
            }
        } else {
            setTitle(R.string.addCardTitle);
        }

        if (savedInstanceState != null) {
            selectedFromListPackage = savedInstanceState.getString(STATE_SELECTED_PACKAGE);
            binding.selectedAppName.setText(savedInstanceState.getString(STATE_SELECTED_APP_NAME, ""));
        }

        binding.chooseAppButton.setOnClickListener(v -> showAppChooser());
        binding.fabSave.setOnClickListener(v -> save());

        binding.intentUriEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!updatingUri) {
                    selectedFromListPackage = null;
                }
                binding.intentUriField.setError(null);
            }
        });
    }

    private void populateFromExisting(int cardId, LoyaltyCard card) {
        binding.storeNameEdit.setText(card.store);
        binding.noteEdit.setText(card.note);
        AppCardConfig config = TypedCardStore.getAppConfig(database, cardId);
        if (config != null) {
            updatingUri = true;
            binding.intentUriEdit.setText(config.intentUri);
            updatingUri = false;
            CharSequence appName = resolveAppLabel(config.intentUri);
            if (appName != null) {
                binding.selectedAppName.setText(appName);
            }
        }
    }

    @Nullable
    private CharSequence resolveAppLabel(String uri) {
        try {
            Intent intent = IntentUriCodec.decode(uri);
            ResolveInfo resolveInfo = getPackageManager().resolveActivity(intent, 0);
            if (resolveInfo != null) {
                return resolveInfo.loadLabel(getPackageManager());
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid stored URI is shown in the editor; validation happens on save.
        }
        return null;
    }

    private void showAppChooser() {
        List<LaunchableApps.Entry> entries = LaunchableApps.load(this);
        if (entries.isEmpty()) {
            Toast.makeText(this, R.string.no_apps_found, Toast.LENGTH_LONG).show();
            return;
        }
        EditText search = new EditText(this);
        search.setHint(R.string.app_search_hint);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        search.setPadding(padding, padding / 2, padding, padding / 2);

        ListView list = new ListView(this);
        list.setDivider(null);
        int listHeight = Math.round(56 * getResources().getDisplayMetrics().density
                * Math.min(entries.size(), 7));
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.addView(search);
        container.addView(list);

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
        adapter.setEntries(entries);
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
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
                .setView(container)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialogHolder[0] = dialog;
        dialog.show();
    }

    private void applyChosenApp(LaunchableApps.Entry entry) {
        ResolveInfo info = entry.resolveInfo;
        ComponentName component = new ComponentName(
                info.activityInfo.packageName, info.activityInfo.name);
        Intent launchIntent = new Intent(Intent.ACTION_MAIN);
        launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        launchIntent.setComponent(component);
        updatingUri = true;
        binding.intentUriEdit.setText(IntentUriCodec.encode(launchIntent));
        updatingUri = false;
        selectedFromListPackage = info.activityInfo.packageName;
        binding.selectedAppName.setText(entry.label);
        binding.intentUriField.setError(null);
    }
    private void save() {
        String store = binding.storeNameEdit.getText().toString().trim();
        if (store.isEmpty()) {
            binding.storeNameField.setError(getString(R.string.field_must_not_be_empty));
            return;
        }
        String note = binding.noteEdit.getText().toString();
        String rawUri = binding.intentUriEdit.getText().toString();

        Intent decoded;
        try {
            decoded = IntentUriCodec.decode(rawUri);
        } catch (IllegalArgumentException e) {
            binding.intentUriField.setError(getString(R.string.invalid_intent_uri));
            return;
        }
        String uri = decoded.toUri(Intent.URI_INTENT_SCHEME);

        boolean resolved = selectedFromListPackage != null
                || getPackageManager().resolveActivity(decoded, 0) != null;

        if (existingCard == null) {
            LoyaltyCard card = new LoyaltyCard();
            card.store = store;
            card.note = note;
            card.balance = BigDecimal.ZERO;
            card.barcodeEncoding = StandardCharsets.ISO_8859_1;
            card.headerColor = Utils.getRandomHeaderColor(this);
            long id = TypedCardStore.insertAppCard(database, this, card, new AppCardConfig(0, uri));
            if (id == -1) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
        } else {
            boolean saved = TypedCardStore.updateCardMetadata(database, this, existingCard.id,
                    store, note, existingCard.headerColor);
            saved = saved && TypedCardStore.updateAppConfig(database, new AppCardConfig(existingCard.id, uri));
            if (!saved) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
        }

        if (!resolved) {
            Toast.makeText(this, R.string.app_card_uri_not_resolved_warning, Toast.LENGTH_LONG).show();
        }
        finish();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SELECTED_PACKAGE, selectedFromListPackage);
        outState.putString(STATE_SELECTED_APP_NAME, binding.selectedAppName.getText().toString());
    }
}
