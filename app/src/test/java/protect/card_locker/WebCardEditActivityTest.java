package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
public class WebCardEditActivityTest {
    private static final String START_URL = "https://example.com/start";

    private Context context;
    private DBHelper dbHelper;
    private SQLiteDatabase database;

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

    private ActivityController<WebCardEditActivity> launchNew() {
        return Robolectric.buildActivity(WebCardEditActivity.class,
                new Intent(context, WebCardEditActivity.class)).setup();
    }

    @Test
    public void showsSharedCardEditorStructure() {
        ActivityController<WebCardEditActivity> controller = launchNew();
        WebCardEditActivity activity = controller.get();

        TabLayout tabs = activity.findViewById(R.id.tabs);
        assertNotNull(tabs);
        assertEquals(3, tabs.getTabCount());
        assertEquals(activity.getString(R.string.card), tabs.getTabAt(0).getText().toString());
        assertEquals(activity.getString(R.string.options), tabs.getTabAt(1).getText().toString());
        assertEquals(activity.getString(R.string.photos), tabs.getTabAt(2).getText().toString());
        assertNotNull(activity.findViewById(R.id.storeNameEdit));
        assertNotNull(activity.findViewById(R.id.cardNumberEdit));
        assertNotNull(activity.findViewById(R.id.noteEdit));
        assertNotNull(activity.findViewById(R.id.startUrlEdit));
        assertNotNull(activity.findViewById(R.id.photoEditor));
        assertNotNull(activity.findViewById(R.id.thumbnailHolder));
        assertNotNull(activity.findViewById(R.id.frontImageHolder));
        assertNotNull(activity.findViewById(R.id.backImageHolder));
        assertEquals(View.GONE, activity.findViewById(R.id.resetFiltersButton).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.resetAuthButton).getVisibility());

        tabs.getTabAt(1).select();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.optionsPart).getVisibility());
        tabs.getTabAt(2).select();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.picturesPart).getVisibility());
    }

    @Test
    public void rejectsInvalidStartUrl() {
        ActivityController<WebCardEditActivity> controller = launchNew();
        WebCardEditActivity activity = controller.get();
        ((TextInputEditText) activity.findViewById(R.id.storeNameEdit)).setText("Web Store");
        ((TextInputEditText) activity.findViewById(R.id.startUrlEdit)).setText("ftp://invalid");
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(((TextInputLayout) activity.findViewById(R.id.startUrlField)).getError());
    }

    @Test
    public void editsExistingWebCardFieldsAndKeepsConfigWhenUrlUnchanged() {
        LoyaltyCard initial = new LoyaltyCard();
        initial.store = "Old Store";
        initial.note = "Old Note";
        initial.cardId = "111";
        initial.barcodeEncoding = StandardCharsets.ISO_8859_1;
        WebCardConfig config = new WebCardConfig(0, START_URL,
                "https://example.com/home",
                new ArrayList<>(Arrays.asList("body > div:nth-of-type(1)")),
                new ArrayList<>(),
                new ArrayList<>());
        long id = TypedCardStore.insertWebCard(database, context, initial, config);
        assertTrue(id > 0);

        Intent intent = new Intent(context, WebCardEditActivity.class);
        intent.putExtra(WebCardEditActivity.BUNDLE_ID, (int) id);
        ActivityController<WebCardEditActivity> controller =
                Robolectric.buildActivity(WebCardEditActivity.class, intent).setup();
        WebCardEditActivity activity = controller.get();

        TextInputEditText storeEdit = activity.findViewById(R.id.storeNameEdit);
        TextInputEditText cardNumberEdit = activity.findViewById(R.id.cardNumberEdit);
        TextInputEditText noteEdit = activity.findViewById(R.id.noteEdit);
        TextInputEditText startUrlEdit = activity.findViewById(R.id.startUrlEdit);
        assertEquals("Old Store", storeEdit.getText().toString());
        assertEquals("111", cardNumberEdit.getText().toString());
        assertEquals("Old Note", noteEdit.getText().toString());
        assertEquals(START_URL, startUrlEdit.getText().toString());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.resetFiltersButton).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.resetAuthButton).getVisibility());

        storeEdit.setText("New Store");
        cardNumberEdit.setText("222");
        noteEdit.setText("New Note");
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertTrue(activity.isFinishing());
        LoyaltyCard updated = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(updated);
        assertEquals("New Store", updated.store);
        assertEquals("222", updated.cardId);
        assertEquals("New Note", updated.note);
        WebCardConfig updatedConfig = TypedCardStore.getWebConfig(database, (int) id);
        assertNotNull(updatedConfig);
        assertEquals(START_URL, updatedConfig.startUrl);
        assertEquals("https://example.com/home", updatedConfig.entryUrl);
        assertEquals(1, updatedConfig.keepSelectors.size());
    }
}
