package protect.card_locker;

import android.os.Bundle;
import android.text.Editable;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;

import java.util.LinkedHashMap;

import com.google.zxing.BarcodeFormat;

import protect.card_locker.api.ApiRequest;
import protect.card_locker.api.ApiSecretStore;
import protect.card_locker.api.ValueExtractor;
import protect.card_locker.databinding.ApiCardEditActivityBinding;

public class ApiCardEditActivity extends TypedCardEditActivity {
    private ApiCardEditActivityBinding typeBinding;
    private ApiRequest preparedRequest;
    private String preparedRequestBlob;
    private String preparedExtractMode;
    private String preparedExtractExpr;
    private String preparedBarcodeName;

    @Override
    protected CardKind getCardKind() {
        return CardKind.API;
    }

    @Override
    protected int getTypeFieldsLayout() {
        return R.layout.api_card_edit_activity;
    }

    @Override
    protected void onSetupTypeFields(@Nullable Bundle savedInstanceState) {
        typeBinding = ApiCardEditActivityBinding.bind(typeFieldsView);
        setupAdapters();
        if (existingCard != null && savedInstanceState == null) {
            populateFromExisting(existingCard);
        } else if (existingCard == null) {
            setDefaults();
        }
        typeBinding.methodEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.methodField.setError(null);
                updateBodyVisibility();
            }
        });
        typeBinding.extractModeEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.extractModeField.setError(null);
                typeBinding.extractExprField.setError(null);
                updateExprVisibility();
            }
        });
        typeBinding.urlEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.urlField.setError(null);
            }
        });
        typeBinding.headersEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.headersField.setError(null);
            }
        });
        typeBinding.bodyEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.bodyField.setError(null);
            }
        });
        typeBinding.extractExprEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.extractExprField.setError(null);
            }
        });
        typeBinding.barcodeTypeEdit.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                typeBinding.barcodeTypeField.setError(null);
            }
        });
        updateBodyVisibility();
        updateExprVisibility();
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (typeBinding != null) {
            updateBodyVisibility();
            updateExprVisibility();
        }
    }

    private void setupAdapters() {
        String[] methods = new String[]{"GET", "POST"};
        typeBinding.methodEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, methods));
        String[] modes = new String[]{ValueExtractor.JSON_PATH, ValueExtractor.REGEX, ValueExtractor.RAW};
        typeBinding.extractModeEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, modes));
        String[] barcodeTypes = CatimaBarcode.barcodePrettyNames.toArray(new String[0]);
        typeBinding.barcodeTypeEdit.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, barcodeTypes));
    }

    private static String defaultBarcodePrettyName() {
        return CatimaBarcode.fromBarcode(BarcodeFormat.CODE_128).prettyName();
    }

    private void setDefaults() {
        typeBinding.methodEdit.setText("GET", false);
        typeBinding.extractModeEdit.setText(ValueExtractor.JSON_PATH, false);
        typeBinding.barcodeTypeEdit.setText(defaultBarcodePrettyName(), false);
    }

    private void populateFromExisting(LoyaltyCard card) {
        ApiCardConfig config = TypedCardStore.getApiConfig(database, card.id);
        if (config == null) {
            setDefaults();
            return;
        }
        typeBinding.extractModeEdit.setText(config.extractMode != null ? config.extractMode : ValueExtractor.JSON_PATH, false);
        typeBinding.extractExprEdit.setText(config.extractExpr != null ? config.extractExpr : "");
        String barcodePrettyName = defaultBarcodePrettyName();
        try {
            barcodePrettyName = CatimaBarcode.fromName(config.barcodeType).prettyName();
        } catch (IllegalArgumentException ignored) {
            // Unknown barcode name is shown as the default and validated on save.
        }
        typeBinding.barcodeTypeEdit.setText(barcodePrettyName, false);

        ApiRequest request = ApiSecretStore.decrypt(config.requestBlob, card.id);
        if (request != null) {
            typeBinding.methodEdit.setText(request.method, false);
            typeBinding.urlEdit.setText(request.url);
            typeBinding.headersEdit.setText(formatHeaders(request.headers));
            typeBinding.bodyEdit.setText(request.body != null ? request.body : "");
            typeBinding.apiRequestWarning.setVisibility(View.GONE);
        } else {
            typeBinding.methodEdit.setText("GET", false);
            typeBinding.apiRequestWarning.setVisibility(View.VISIBLE);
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
        boolean isPost = "POST".equals(typeBinding.methodEdit.getText().toString().trim());
        typeBinding.bodyField.setVisibility(isPost ? View.VISIBLE : View.GONE);
    }

    private void updateExprVisibility() {
        boolean isRaw = ValueExtractor.RAW.equals(typeBinding.extractModeEdit.getText().toString().trim());
        typeBinding.extractExprField.setVisibility(isRaw ? View.GONE : View.VISIBLE);
    }

    @Override
    protected boolean prepareTypeSave(boolean confirmed) {
        String method = typeBinding.methodEdit.getText().toString().trim();
        if (!"GET".equals(method) && !"POST".equals(method)) {
            showCardTab();
            typeBinding.methodField.setError(getString(R.string.api_invalid_method));
            return false;
        }
        String url = typeBinding.urlEdit.getText().toString().trim();
        try {
            ApiRequest.validateUrl(url);
        } catch (IllegalArgumentException e) {
            showCardTab();
            typeBinding.urlField.setError(getString(R.string.api_invalid_url));
            return false;
        }
        LinkedHashMap<String, String> headers;
        try {
            headers = ApiRequest.parseHeaderLines(typeBinding.headersEdit.getText().toString());
        } catch (IllegalArgumentException e) {
            showCardTab();
            typeBinding.headersField.setError(getString(R.string.api_invalid_headers));
            return false;
        }
        String body = null;
        if ("POST".equals(method)) {
            body = typeBinding.bodyEdit.getText().toString();
        }
        ApiRequest request;
        try {
            request = new ApiRequest(method, url, headers, body);
        } catch (IllegalArgumentException e) {
            showCardTab();
            String message = e.getMessage();
            if (message != null && message.contains("Body")) {
                typeBinding.bodyField.setError(getString(R.string.api_body_too_large));
            } else if (message != null && message.contains("header")) {
                typeBinding.headersField.setError(getString(R.string.api_invalid_headers));
            } else {
                typeBinding.urlField.setError(getString(R.string.api_invalid_request));
            }
            return false;
        }

        String mode = typeBinding.extractModeEdit.getText().toString().trim();
        String expr = typeBinding.extractExprEdit.getText().toString().trim();
        if (ValueExtractor.RAW.equals(mode)) {
            expr = "";
        } else {
            try {
                ValueExtractor.validate(mode, expr);
            } catch (IllegalArgumentException e) {
                showCardTab();
                TextInputLayout errorField = ValueExtractor.JSON_PATH.equals(mode) || ValueExtractor.REGEX.equals(mode)
                        ? typeBinding.extractExprField : typeBinding.extractModeField;
                errorField.setError(getString(R.string.api_invalid_extract));
                return false;
            }
        }

        String barcodeName;
        try {
            CatimaBarcode barcode = CatimaBarcode.fromPrettyName(typeBinding.barcodeTypeEdit.getText().toString());
            if (!barcode.isSupported()) {
                throw new IllegalArgumentException("Unsupported barcode");
            }
            barcodeName = barcode.name();
        } catch (IllegalArgumentException e) {
            showCardTab();
            typeBinding.barcodeTypeField.setError(getString(R.string.api_invalid_barcode_type));
            return false;
        }

        String blob;
        try {
            if (existingCard != null) {
                blob = ApiSecretStore.encrypt(request, existingCard.id);
            } else {
                blob = "";
            }
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
            return false;
        }
        preparedRequest = request;
        preparedRequestBlob = blob;
        preparedExtractMode = mode;
        preparedExtractExpr = expr;
        preparedBarcodeName = barcodeName;
        return true;
    }

    @Override
    protected long insertTypeCard(LoyaltyCard card) {
        if (preparedRequest == null) {
            return -1;
        }
        long id = TypedCardStore.insertApiCard(database, this, card,
                new ApiCardConfig(0, "", preparedExtractMode,
                        preparedExtractExpr, preparedBarcodeName));
        if (id <= 0) {
            return -1;
        }
        try {
            String blob = ApiSecretStore.encrypt(preparedRequest, (int) id);
            boolean updated = TypedCardStore.updateApiConfig(database,
                    new ApiCardConfig((int) id, blob, preparedExtractMode, preparedExtractExpr, preparedBarcodeName));
            if (!updated) {
                DBHelper.deleteLoyaltyCard(database, this, (int) id);
                return -1;
            }
            preparedRequestBlob = blob;
            return id;
        } catch (RuntimeException e) {
            DBHelper.deleteLoyaltyCard(database, this, (int) id);
            return -1;
        }
    }

    @Override
    protected boolean updateTypeConfig(int cardId) {
        return TypedCardStore.updateApiConfig(database,
                new ApiCardConfig(cardId, preparedRequestBlob, preparedExtractMode,
                        preparedExtractExpr, preparedBarcodeName));
    }
}
