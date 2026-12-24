package protect.card_locker;

import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.text.Editable;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;

import protect.card_locker.api.ApiRequest;
import protect.card_locker.api.ApiSecretStore;
import protect.card_locker.api.ValueExtractor;
import protect.card_locker.databinding.ApiCardEditActivityBinding;

public class ApiCardEditActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";

    private ApiCardEditActivityBinding binding;
    private SQLiteDatabase database;
    private LoyaltyCard existingCard;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ApiCardEditActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        database = new DBHelper(this).getWritableDatabase();
        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        if (cardId != 0) {
            existingCard = DBHelper.getLoyaltyCard(this, database, cardId);
            if (existingCard == null || existingCard.kind != CardKind.API) {
                Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            setTitle(R.string.editCardTitle);
        } else {
            setTitle(R.string.addCardTitle);
        }

        setupAdapters();
        if (existingCard != null) {
            populateFromExisting(existingCard);
        } else {
            setDefaults();
        }
        binding.methodEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.methodField.setError(null);
                updateBodyVisibility();
            }
        });
        binding.extractModeEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.extractModeField.setError(null);
                binding.extractExprField.setError(null);
                updateExprVisibility();
            }
        });
        binding.urlEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.urlField.setError(null);
            }
        });
        binding.headersEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.headersField.setError(null);
            }
        });
        binding.bodyEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.bodyField.setError(null);
            }
        });
        binding.extractExprEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.extractExprField.setError(null);
            }
        });
        binding.barcodeTypeEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                binding.barcodeTypeField.setError(null);
            }
        });
        updateBodyVisibility();
        updateExprVisibility();
        binding.fabSave.setOnClickListener(v -> save());
    }

    private void setupAdapters() {
        String[] methods = new String[]{"GET", "POST"};
        binding.methodEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, methods));
        String[] modes = new String[]{ValueExtractor.JSON_PATH, ValueExtractor.REGEX, ValueExtractor.RAW};
        binding.extractModeEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, modes));
        String[] barcodeTypes = CatimaBarcode.barcodePrettyNames.toArray(new String[0]);
        binding.barcodeTypeEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, barcodeTypes));
    }

    private void setDefaults() {
        binding.methodEdit.setText("GET", false);
        binding.extractModeEdit.setText(ValueExtractor.JSON_PATH, false);
        binding.barcodeTypeEdit.setText("Code 128", false);
    }

    private void populateFromExisting(LoyaltyCard card) {
        binding.storeNameEdit.setText(card.store);
        binding.noteEdit.setText(card.note);
        ApiCardConfig config = TypedCardStore.getApiConfig(database, card.id);
        if (config == null) {
            setDefaults();
            return;
        }
        binding.extractModeEdit.setText(config.extractMode != null ? config.extractMode : ValueExtractor.JSON_PATH, false);
        binding.extractExprEdit.setText(config.extractExpr != null ? config.extractExpr : "");
        String barcodePrettyName = "Code 128";
        try {
            barcodePrettyName = CatimaBarcode.fromName(config.barcodeType).prettyName();
        } catch (IllegalArgumentException ignored) {
            // Unknown barcode name is shown as the default and validated on save.
        }
        binding.barcodeTypeEdit.setText(barcodePrettyName, false);

        ApiRequest request = ApiSecretStore.decrypt(config.requestBlob);
        if (request != null) {
            binding.methodEdit.setText(request.method, false);
            binding.urlEdit.setText(request.url);
            binding.headersEdit.setText(formatHeaders(request.headers));
            binding.bodyEdit.setText(request.body != null ? request.body : "");
        } else {
            binding.methodEdit.setText("GET", false);
            binding.apiRequestWarning.setVisibility(View.VISIBLE);
        }
    }

    private static String formatHeaders(LinkedHashMap<String, String> headers) {
        StringBuilder builder = new StringBuilder();
        for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(entry.getKey()).append(": ").append(entry.getValue());
        }
        return builder.toString();
    }

    private void updateBodyVisibility() {
        boolean isPost = "POST".equals(binding.methodEdit.getText().toString().trim());
        binding.bodyField.setVisibility(isPost ? View.VISIBLE : View.GONE);
    }

    private void updateExprVisibility() {
        boolean isRaw = ValueExtractor.RAW.equals(binding.extractModeEdit.getText().toString().trim());
        binding.extractExprField.setVisibility(isRaw ? View.GONE : View.VISIBLE);
    }

    private void save() {
        String store = binding.storeNameEdit.getText().toString().trim();
        if (store.isEmpty()) {
            binding.storeNameField.setError(getString(R.string.field_must_not_be_empty));
            return;
        }
        String note = binding.noteEdit.getText().toString();
        String method = binding.methodEdit.getText().toString().trim();
        if (!"GET".equals(method) && !"POST".equals(method)) {
            binding.methodField.setError(getString(R.string.api_invalid_method));
            return;
        }
        String url = binding.urlEdit.getText().toString().trim();
        try {
            ApiRequest.validateUrl(url);
        } catch (IllegalArgumentException e) {
            binding.urlField.setError(getString(R.string.api_invalid_url));
            return;
        }
        LinkedHashMap<String, String> headers;
        try {
            headers = ApiRequest.parseHeaderLines(binding.headersEdit.getText().toString());
        } catch (IllegalArgumentException e) {
            binding.headersField.setError(getString(R.string.api_invalid_headers));
            return;
        }
        String body = null;
        if ("POST".equals(method)) {
            body = binding.bodyEdit.getText().toString();
            if (body.getBytes(StandardCharsets.UTF_8).length > ApiRequest.MAX_BODY_BYTES) {
                binding.bodyField.setError(getString(R.string.api_body_too_large));
                return;
            }
        }
        ApiRequest request;
        try {
            request = new ApiRequest(method, url, headers, body);
        } catch (IllegalArgumentException e) {
            binding.urlField.setError(getString(R.string.api_invalid_request));
            return;
        }

        String mode = binding.extractModeEdit.getText().toString().trim();
        String expr = binding.extractExprEdit.getText().toString().trim();
        if (ValueExtractor.RAW.equals(mode)) {
            expr = "";
        } else {
            try {
                ValueExtractor.validate(mode, expr);
            } catch (IllegalArgumentException e) {
                TextInputLayout errorField = ValueExtractor.JSON_PATH.equals(mode) || ValueExtractor.REGEX.equals(mode)
                        ? binding.extractExprField : binding.extractModeField;
                errorField.setError(getString(R.string.api_invalid_extract));
                return;
            }
        }

        String barcodeName;
        try {
            CatimaBarcode barcode = CatimaBarcode.fromPrettyName(binding.barcodeTypeEdit.getText().toString());
            if (!barcode.isSupported()) {
                throw new IllegalArgumentException("Unsupported barcode");
            }
            barcodeName = barcode.name();
        } catch (IllegalArgumentException e) {
            binding.barcodeTypeField.setError(getString(R.string.api_invalid_barcode_type));
            return;
        }

        String blob;
        try {
            blob = ApiSecretStore.encrypt(request);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
            return;
        }

        if (existingCard == null) {
            LoyaltyCard card = new LoyaltyCard();
            card.store = store;
            card.note = note;
            card.balance = BigDecimal.ZERO;
            card.barcodeEncoding = StandardCharsets.ISO_8859_1;
            card.headerColor = Utils.getRandomHeaderColor(this);
            long id = TypedCardStore.insertApiCard(database, this, card,
                    new ApiCardConfig(0, blob, mode, expr, barcodeName));
            if (id == -1) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
        } else {
            boolean saved = TypedCardStore.updateCardMetadata(database, this, existingCard.id,
                    store, note, existingCard.headerColor);
            saved = saved && TypedCardStore.updateApiConfig(database,
                    new ApiCardConfig(existingCard.id, blob, mode, expr, barcodeName));
            if (!saved) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
        }
        finish();
    }
}
