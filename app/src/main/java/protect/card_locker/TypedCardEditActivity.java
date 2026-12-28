package protect.card_locker;

import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;

import com.google.android.material.tabs.TabLayout;
import com.jaredrummler.android.colorpicker.ColorPickerDialog;
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import protect.card_locker.databinding.TypedCardEditActivityBinding;

public abstract class TypedCardEditActivity extends CatimaAppCompatActivity
        implements ColorPickerDialogListener {
    public static final String BUNDLE_ID = "id";
    private static final String STATE_TAB = "selectedTab";
    private static final String STATE_HEADER_COLOR = "headerColor";
    private static final int TAB_CARD = 0;
    private static final int TAB_OPTIONS = 1;
    private static final int TAB_PHOTOS = 2;

    protected TypedCardEditActivityBinding binding;
    protected SQLiteDatabase database;
    private DBHelper dbHelper;
    protected LoyaltyCard existingCard;
    protected CardPhotoHelper photoHelper;
    protected View typeFieldsView;
    private int headerColor;
    private int selectedTab = TAB_CARD;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = TypedCardEditActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();

        dbHelper = new DBHelper(this);
        database = dbHelper.getWritableDatabase();
        int cardId = getIntent().getIntExtra(BUNDLE_ID, 0);
        if (cardId != 0) {
            existingCard = DBHelper.getLoyaltyCard(this, database, cardId);
            if (existingCard == null || existingCard.kind != getCardKind()) {
                Toast.makeText(this, R.string.noCardExistsError, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            setTitle(R.string.editCardTitle);
        } else {
            setTitle(R.string.addCardTitle);
        }

        headerColor = savedInstanceState != null && savedInstanceState.containsKey(STATE_HEADER_COLOR)
                ? savedInstanceState.getInt(STATE_HEADER_COLOR)
                : (existingCard != null && existingCard.headerColor != null
                    ? existingCard.headerColor
                    : (existingCard == null || existingCard.store.isEmpty()
                        ? Utils.getRandomHeaderColor(this)
                        : Utils.getHeaderColor(this, existingCard)));
        binding.thumbnailHolder.setCardBackgroundColor(headerColor);

        setupTabs(savedInstanceState != null
                ? savedInstanceState.getInt(STATE_TAB, TAB_CARD) : TAB_CARD);
        if (existingCard != null && savedInstanceState == null) {
            binding.storeNameEdit.setText(existingCard.store);
            binding.cardNumberEdit.setText(existingCard.cardId);
            binding.noteEdit.setText(existingCard.note);
        }
        typeFieldsView = getLayoutInflater().inflate(
                getTypeFieldsLayout(), binding.typeFieldsContainer, true);
        photoHelper = new CardPhotoHelper(this, binding, existingCard, getCardKind(), this::showColorPicker);
        photoHelper.restoreInstanceState(savedInstanceState);
        onSetupTypeFields(savedInstanceState);
        binding.fabSave.setOnClickListener(v -> performSave(false));
    }

    private void showColorPicker() {
        ColorPickerDialog.newBuilder()
                .setColor(headerColor)
                .create()
                .show(getSupportFragmentManager(), "color-picker-dialog");
    }

    @Override
    public void onColorSelected(int dialogId, int color) {
        headerColor = color;
        binding.thumbnailHolder.setCardBackgroundColor(headerColor);
        if (photoHelper != null) {
            photoHelper.refreshIconPreview();
        }
    }

    @Override
    public void onDialogDismissed(int dialogId) {
    }

    protected abstract CardKind getCardKind();

    @LayoutRes
    protected abstract int getTypeFieldsLayout();

    protected abstract void onSetupTypeFields(@Nullable Bundle savedInstanceState);

    protected abstract boolean prepareTypeSave(boolean confirmed);

    protected abstract long insertTypeCard(LoyaltyCard card);

    protected abstract boolean updateTypeConfig(int cardId);

    protected void afterSave(int cardId, boolean created) {
        finish();
    }

    protected final void saveConfirmed() {
        performSave(true);
    }

    protected final void showCardTab() {
        selectTab(TAB_CARD);
    }

    private void setupTabs(int initialTab) {
        binding.tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showTab(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        selectTab(initialTab);
    }

    private void selectTab(int tabIndex) {
        int index = Math.max(TAB_CARD, Math.min(TAB_PHOTOS, tabIndex));
        showTab(index);
        TabLayout.Tab tab = binding.tabs.getTabAt(index);
        if (tab != null && !tab.isSelected()) {
            tab.select();
        }
    }

    private void showTab(int tabIndex) {
        selectedTab = Math.max(TAB_CARD, Math.min(TAB_PHOTOS, tabIndex));
        binding.cardPart.setVisibility(selectedTab == TAB_CARD ? View.VISIBLE : View.GONE);
        binding.optionsPart.setVisibility(selectedTab == TAB_OPTIONS ? View.VISIBLE : View.GONE);
        binding.picturesPart.setVisibility(selectedTab == TAB_PHOTOS ? View.VISIBLE : View.GONE);
    }

    private void performSave(boolean confirmed) {
        if (isFinishing()) {
            return;
        }
        String store = binding.storeNameEdit.getText().toString().trim();
        if (store.isEmpty()) {
            binding.storeNameField.setError(getString(R.string.field_must_not_be_empty));
            showCardTab();
            binding.storeNameEdit.requestFocus();
            return;
        }
        binding.storeNameField.setError(null);
        String cardNumber = binding.cardNumberEdit.getText().toString().trim();
        String note = binding.noteEdit.getText().toString();
        if (!prepareTypeSave(confirmed)) {
            return;
        }
        if (existingCard == null) {
            LoyaltyCard card = new LoyaltyCard();
            card.store = store;
            card.cardId = cardNumber;
            card.note = note;
            card.balance = BigDecimal.ZERO;
            card.barcodeEncoding = StandardCharsets.ISO_8859_1;
            card.headerColor = headerColor;
            card.icon = photoHelper.getIcon();
            long id = insertTypeCard(card);
            if (id == -1) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
            if (!photoHelper.saveIfChanged(this, (int) id)) {
                DBHelper.deleteLoyaltyCard(database, this, (int) id);
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
            afterSave((int) id, true);
        } else {
            boolean saved = TypedCardStore.updateCardFields(database, this, existingCard.id,
                    store, note, cardNumber, headerColor, photoHelper.getIcon());
            saved = saved && updateTypeConfig(existingCard.id);
            if (!saved) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
            if (!photoHelper.saveIfChanged(this, existingCard.id)) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
                return;
            }
            afterSave(existingCard.id, false);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_TAB, selectedTab);
        outState.putInt(STATE_HEADER_COLOR, headerColor);
        if (photoHelper != null) {
            photoHelper.onSaveInstanceState(outState);
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        if (dbHelper != null) {
            dbHelper.close();
        }
        super.onDestroy();
    }
}
