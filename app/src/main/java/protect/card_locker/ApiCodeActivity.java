package protect.card_locker;

import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import protect.card_locker.api.ApiHttpClient;
import protect.card_locker.api.ApiRequest;
import protect.card_locker.api.ApiSecretStore;
import protect.card_locker.api.ValueExtractor;
import protect.card_locker.async.TaskHandler;
import protect.card_locker.databinding.ApiCodeActivityBinding;

public class ApiCodeActivity extends CatimaAppCompatActivity {
    public static final String BUNDLE_ID = "id";

    private ApiCodeActivityBinding binding;
    private DBHelper dbHelper;
    private SQLiteDatabase database;
    private LoyaltyCard card;
    private ExecutorService executor;
    private TaskHandler taskHandler;
    private Future<?> requestFuture;
    private int generation;
    private boolean destroyed;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ApiCodeActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        dbHelper = new DBHelper(this);
        database = dbHelper.getWritableDatabase();
        executor = Executors.newCachedThreadPool();
        taskHandler = new TaskHandler();

        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        card = cardId != 0 ? DBHelper.getLoyaltyCard(this, database, cardId) : null;
        if (card == null || card.kind != CardKind.API) {
            Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        setTitle(card.store);

        binding.retryButton.setOnClickListener(v -> loadCode());
        binding.refreshButton.setOnClickListener(v -> loadCode());
        binding.editButton.setOnClickListener(v -> CardRouter.edit(this, card));
        loadCode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Utils.applyMaxBrightness(this);
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void loadCode() {
        int requestGeneration = ++generation;
        if (requestFuture != null) {
            requestFuture.cancel(true);
        }
        LoyaltyCard freshCard = DBHelper.getLoyaltyCard(this, database, card.id);
        if (freshCard != null) {
            card = freshCard;
            setTitle(card.store);
        }
        ApiCardConfig config = TypedCardStore.getApiConfig(database, card.id);
        if (config == null) {
            showError(getString(R.string.api_config_missing), false, false);
            return;
        }
        final String requestBlob = config.requestBlob;
        final String extractMode = config.extractMode;
        final String extractExpr = config.extractExpr;
        final String barcodeType = config.barcodeType;
        showLoading();
        requestFuture = executor.submit(() -> fetchCode(requestGeneration, requestBlob, extractMode, extractExpr, barcodeType));
    }

    private void fetchCode(int requestGeneration, String requestBlob, String extractMode,
                           String extractExpr, String barcodeType) {
        ApiRequest request;
        try {
            request = ApiSecretStore.decrypt(requestBlob, card.id);
        } catch (RuntimeException e) {
            request = null;
        }
        if (request == null) {
            postError(requestGeneration, getString(R.string.api_request_decrypt_failed), true);
            return;
        }
        CatimaBarcode barcode;
        try {
            barcode = CatimaBarcode.fromName(barcodeType);
            if (!barcode.isSupported()) {
                throw new IllegalArgumentException("Unsupported barcode");
            }
        } catch (RuntimeException e) {
            postError(requestGeneration, getString(R.string.api_invalid_barcode_type), true);
            return;
        }
        String response;
        try {
            response = ApiHttpClient.fetch(request);
        } catch (ApiHttpClient.ApiHttpException e) {
            if (e.statusCode > 0) {
                postError(requestGeneration, getString(R.string.api_error_http, e.statusCode), true);
            } else {
                postError(requestGeneration, getString(R.string.api_error_network), true);
            }
            return;
        } catch (RuntimeException e) {
            postError(requestGeneration, getString(R.string.api_error_network), true);
            return;
        }
        if (Thread.currentThread().isInterrupted()) {
            return;
        }
        String value;
        try {
            value = ValueExtractor.extract(extractMode, extractExpr, response);
        } catch (IllegalArgumentException e) {
            postError(requestGeneration, getString(R.string.api_error_extract), true);
            return;
        }
        runOnUiThread(() -> {
            if (requestGeneration != generation || destroyed || isFinishing()) {
                return;
            }
            showCode(requestGeneration, value, barcode);
        });
    }

    private void postError(int requestGeneration, String message, boolean showEdit) {
        runOnUiThread(() -> {
            if (requestGeneration != generation || destroyed || isFinishing()) {
                return;
            }
            showError(message, true, showEdit);
        });
    }

    private void showLoading() {
        binding.loadingIndicator.setVisibility(View.VISIBLE);
        binding.errorText.setVisibility(View.GONE);
        binding.retryButton.setVisibility(View.GONE);
        binding.editButton.setVisibility(View.GONE);
        binding.codeContainer.setVisibility(View.GONE);
    }

    private void showError(String message, boolean showRetry, boolean showEdit) {
        binding.loadingIndicator.setVisibility(View.GONE);
        binding.errorText.setText(message);
        binding.errorText.setVisibility(View.VISIBLE);
        binding.retryButton.setVisibility(showRetry ? View.VISIBLE : View.GONE);
        binding.editButton.setVisibility(showEdit ? View.VISIBLE : View.GONE);
        binding.codeContainer.setVisibility(View.GONE);
        binding.barcodeImage.setImageDrawable(null);
    }

    private void showCode(int requestGeneration, String value, CatimaBarcode barcode) {
        binding.loadingIndicator.setVisibility(View.GONE);
        binding.errorText.setVisibility(View.GONE);
        binding.retryButton.setVisibility(View.GONE);
        binding.editButton.setVisibility(View.GONE);
        binding.codeContainer.setVisibility(View.VISIBLE);
        binding.barcodeValue.setText(value);
        binding.barcodeImage.post(() -> {
            if (destroyed || requestGeneration != generation || isFinishing()) {
                return;
            }
            renderBarcode(requestGeneration, value, barcode);
        });
    }

    private void renderBarcode(int requestGeneration, String value, CatimaBarcode barcode) {
        taskHandler.flushTaskList(TaskHandler.TYPE.BARCODE, true, false, false);
        BarcodeImageWriterTask task = new BarcodeImageWriterTask(
                getApplicationContext(),
                binding.barcodeImage,
                value,
                barcode,
                StandardCharsets.UTF_8,
                null,
                false,
                success -> {
                    if (destroyed || requestGeneration != generation || isFinishing()) {
                        return;
                    }
                    if (!success) {
                        binding.loadingIndicator.setVisibility(View.GONE);
                        binding.errorText.setText(R.string.api_error_barcode);
                        binding.errorText.setVisibility(View.VISIBLE);
                        binding.retryButton.setVisibility(View.VISIBLE);
                        binding.editButton.setVisibility(View.GONE);
                        binding.codeContainer.setVisibility(View.GONE);
                    }
                },
                true,
                false
        );
        taskHandler.executeTask(TaskHandler.TYPE.BARCODE, task);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        generation++;
        if (requestFuture != null) {
            requestFuture.cancel(true);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        if (taskHandler != null) {
            taskHandler.flushTaskList(TaskHandler.TYPE.BARCODE, true, false, false);
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}
