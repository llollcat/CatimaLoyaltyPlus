package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public class AppCardEditActivityTest {
    private Context context;
    private DBHelper dbHelper;
    private SQLiteDatabase database;

    private static final String TEST_URI =
            "intent:#Intent;action=android.intent.action.VIEW;component=com.example/.Main;end";

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        dbHelper = TestHelpers.getEmptyDb(context);
        database = dbHelper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        dbHelper.close();
    }

    private ActivityController<AppCardEditActivity> launchNew() {
        return Robolectric.buildActivity(AppCardEditActivity.class, new Intent(context, AppCardEditActivity.class)).setup();
    }

    @Test
    public void savesNewAppCard() {
        ActivityController<AppCardEditActivity> controller = launchNew();
        AppCardEditActivity activity = controller.get();
        com.google.android.material.textfield.TextInputEditText storeEdit = activity.findViewById(R.id.storeNameEdit);
        com.google.android.material.textfield.TextInputEditText noteEdit = activity.findViewById(R.id.noteEdit);
        com.google.android.material.textfield.TextInputEditText uriEdit = activity.findViewById(R.id.intentUriEdit);
        com.google.android.material.floatingactionbutton.FloatingActionButton fabSave = activity.findViewById(R.id.fabSave);

        storeEdit.setText("App Store");
        noteEdit.setText("App Note");
        uriEdit.setText(TEST_URI);
        fabSave.performClick();

        assertTrue(activity.isFinishing());
        assertEquals(1, DBHelper.getLoyaltyCardCount(database));
        LoyaltyCard card = DBHelper.getLoyaltyCard(context, database, 1);
        assertNotNull(card);
        assertEquals(CardKind.APP, card.kind);
        assertEquals("App Store", card.store);
        assertEquals("App Note", card.note);
        AppCardConfig config = TypedCardStore.getAppConfig(database, 1);
        assertNotNull(config);
        assertEquals(IntentUriCodec.encode(IntentUriCodec.decode(TEST_URI)), config.intentUri);
    }

    @Test
    public void rejectsInvalidUri() {
        ActivityController<AppCardEditActivity> controller = launchNew();
        AppCardEditActivity activity = controller.get();
        com.google.android.material.textfield.TextInputEditText storeEdit = activity.findViewById(R.id.storeNameEdit);
        com.google.android.material.textfield.TextInputEditText uriEdit = activity.findViewById(R.id.intentUriEdit);
        com.google.android.material.textfield.TextInputLayout uriField = activity.findViewById(R.id.intentUriField);
        com.google.android.material.floatingactionbutton.FloatingActionButton fabSave = activity.findViewById(R.id.fabSave);

        storeEdit.setText("App Store");
        uriEdit.setText("intent:#Intent;S.foo");
        fabSave.performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(uriField.getError());
    }

    @Test
    public void toolbarHomeFinishesActivity() {
        ActivityController<AppCardEditActivity> controller = launchNew();
        AppCardEditActivity activity = controller.get();
        androidx.appcompat.view.menu.MenuBuilder menu =
                new androidx.appcompat.view.menu.MenuBuilder(activity);
        menu.add(0, android.R.id.home, 0, "");
        assertTrue(activity.onOptionsItemSelected(menu.getItem(0)));
        assertTrue(activity.isFinishing());
    }

    @Test
    public void editsExistingAppCard() {
        LoyaltyCard initial = new LoyaltyCard();
        initial.store = "Old Store";
        initial.note = "Old Note";
        initial.barcodeEncoding = java.nio.charset.StandardCharsets.ISO_8859_1;
        long id = TypedCardStore.insertAppCard(database, context, initial, new AppCardConfig(0, TEST_URI));
        assertTrue(id > 0);

        Intent intent = new Intent(context, AppCardEditActivity.class);
        intent.putExtra(AppCardEditActivity.BUNDLE_ID, (int) id);
        ActivityController<AppCardEditActivity> controller = Robolectric.buildActivity(AppCardEditActivity.class, intent).setup();
        AppCardEditActivity activity = controller.get();
        com.google.android.material.textfield.TextInputEditText storeEdit = activity.findViewById(R.id.storeNameEdit);
        com.google.android.material.textfield.TextInputEditText noteEdit = activity.findViewById(R.id.noteEdit);
        com.google.android.material.textfield.TextInputEditText uriEdit = activity.findViewById(R.id.intentUriEdit);
        com.google.android.material.floatingactionbutton.FloatingActionButton fabSave = activity.findViewById(R.id.fabSave);

        assertEquals("Old Store", storeEdit.getText().toString());
        assertEquals("Old Note", noteEdit.getText().toString());
        assertEquals(TEST_URI, uriEdit.getText().toString());

        storeEdit.setText("New Store");
        noteEdit.setText("New Note");
        fabSave.performClick();

        assertTrue(activity.isFinishing());
        LoyaltyCard updated = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(updated);
        assertEquals("New Store", updated.store);
        assertEquals("New Note", updated.note);
        assertEquals(CardKind.APP, updated.kind);
        AppCardConfig config = TypedCardStore.getAppConfig(database, (int) id);
        assertNotNull(config);
        assertEquals(IntentUriCodec.encode(IntentUriCodec.decode(TEST_URI)), config.intentUri);
        assertNull(TypedCardStore.getWebConfig(database, (int) id));
    }
}
