package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.widget.AutoCompleteTextView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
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

@RunWith(RobolectricTestRunner.class)
public class ApiCardEditActivityTest {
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

    private ActivityController<ApiCardEditActivity> launchNew() {
        return Robolectric.buildActivity(ApiCardEditActivity.class,
                new Intent(context, ApiCardEditActivity.class)).setup();
    }

    @Test
    public void rejectsInvalidUrl() {
        ActivityController<ApiCardEditActivity> controller = launchNew();
        ApiCardEditActivity activity = controller.get();
        ((TextInputEditText) activity.findViewById(R.id.storeNameEdit)).setText("API Store");
        ((TextInputEditText) activity.findViewById(R.id.urlEdit)).setText("http://insecure.example");
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(((TextInputLayout) activity.findViewById(R.id.urlField)).getError());
    }

    @Test
    public void rejectsInvalidHeaders() {
        ActivityController<ApiCardEditActivity> controller = launchNew();
        ApiCardEditActivity activity = controller.get();
        ((TextInputEditText) activity.findViewById(R.id.storeNameEdit)).setText("API Store");
        ((TextInputEditText) activity.findViewById(R.id.urlEdit)).setText("https://example.com/api");
        ((TextInputEditText) activity.findViewById(R.id.headersEdit)).setText("Bad Header: value");
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(((TextInputLayout) activity.findViewById(R.id.headersField)).getError());
    }

    @Test
    public void rejectsInvalidExtractionAndBarcode() {
        ActivityController<ApiCardEditActivity> controller = launchNew();
        ApiCardEditActivity activity = controller.get();
        ((TextInputEditText) activity.findViewById(R.id.storeNameEdit)).setText("API Store");
        ((TextInputEditText) activity.findViewById(R.id.urlEdit)).setText("https://example.com/api");
        ((AutoCompleteTextView) activity.findViewById(R.id.extractModeEdit)).setText("REGEX", false);
        ((TextInputEditText) activity.findViewById(R.id.extractExprEdit)).setText("(unclosed");
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(((TextInputLayout) activity.findViewById(R.id.extractExprField)).getError());

        ((TextInputEditText) activity.findViewById(R.id.extractExprEdit)).setText("code=([0-9]+)");
        ((AutoCompleteTextView) activity.findViewById(R.id.barcodeTypeEdit)).setText("Not a barcode", false);
        ((FloatingActionButton) activity.findViewById(R.id.fabSave)).performClick();

        assertFalse(activity.isFinishing());
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
        assertNotNull(((TextInputLayout) activity.findViewById(R.id.barcodeTypeField)).getError());
    }
}
