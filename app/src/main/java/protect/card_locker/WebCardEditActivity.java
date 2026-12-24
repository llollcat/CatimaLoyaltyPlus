package protect.card_locker;

import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.FileNotFoundException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import protect.card_locker.databinding.WebCardEditActivityBinding;

public class WebCardEditActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";

    private WebCardEditActivityBinding binding;
    private SQLiteDatabase database;
    private LoyaltyCard existingCard;
    private WebCardConfig existingConfig;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = WebCardEditActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        database = new DBHelper(this).getWritableDatabase();
        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        if (cardId != 0) {
            existingCard = DBHelper.getLoyaltyCard(this, database, cardId);
            if (existingCard == null || existingCard.kind != CardKind.WEB) {
                Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            existingConfig = TypedCardStore.getWebConfig(database, cardId);
            setTitle(R.string.editCardTitle);
            if (savedInstanceState == null) {
                binding.storeNameEdit.setText(existingCard.store);
                binding.noteEdit.setText(existingCard.note);
                if (existingConfig != null) {
                    binding.startUrlEdit.setText(existingConfig.startUrl);
                }
            }
        } else {
            setTitle(R.string.addCardTitle);
        }
        binding.fabSave.setOnClickListener(v -> save());
    }

    private void save() {
        String store = binding.storeNameEdit.getText().toString().trim();
        if (store.isEmpty()) {
            binding.storeNameField.setError(getString(R.string.field_must_not_be_empty));
            return;
        }
        String note = binding.noteEdit.getText().toString();
        String startUrl = binding.startUrlEdit.getText().toString().trim();
        if (!WebCardConfig.isValidUrl(startUrl)) {
            binding.startUrlField.setError(getString(R.string.web_invalid_url));
            return;
        }

        if (existingCard == null) {
            LoyaltyCard card = new LoyaltyCard();
            card.store = store;
            card.note = note;
            card.balance = BigDecimal.ZERO;
            card.barcodeEncoding = StandardCharsets.ISO_8859_1;
            card.headerColor = Utils.getRandomHeaderColor(this);
            long id = TypedCardStore.insertWebCard(database, this, card,
                    new WebCardConfig(0, startUrl, null, new ArrayList<>(), new ArrayList<>()));
            if (id == -1) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
            promptSiteIcon((int) id, startUrl);
            return;
        }

        if (existingConfig != null && !startUrl.equals(existingConfig.startUrl)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.web_change_url_title)
                    .setMessage(R.string.web_change_url_message)
                    .setPositiveButton(R.string.web_continue, (dialog, which) ->
                            saveExisting(store, note, startUrl, true))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        saveExisting(store, note, startUrl, existingConfig == null);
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

    private void saveExisting(String store, String note, String startUrl, boolean resetConfig) {
        boolean saved = TypedCardStore.updateCardMetadata(database, this, existingCard.id,
                store, note, existingCard.headerColor);
        if (saved && resetConfig) {
            saved = TypedCardStore.updateWebConfig(database, new WebCardConfig(
                    existingCard.id, startUrl, null, new ArrayList<>(), new ArrayList<>()));
        }
        if (!saved) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        finish();
    }
}
