package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class AppCardLauncherTest {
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

    @Test
    public void launchesStoredAppIntentFromDatabase() {
        ComponentName component = new ComponentName("com.example.launch", "com.example.launch.Main");
        shadowOf(context.getPackageManager()).addActivityIfNotPresent(component);
        Intent launchIntent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component);
        LoyaltyCard card = new LoyaltyCard();
        card.store = "Launch";
        card.barcodeEncoding = java.nio.charset.StandardCharsets.ISO_8859_1;
        long id = TypedCardStore.insertAppCard(database, context, card,
                new AppCardConfig(0, IntentUriCodec.encode(launchIntent)));
        assertTrue(id > 0);
        LoyaltyCard stored = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(stored);

        AppCardLauncher.launch(context, stored, database);

        Intent started = shadowOf((Application) context).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_MAIN, started.getAction());
        assertEquals(component, started.getComponent());
        assertNotNull(started.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test
    public void filtersLaunchableAppsAndAdapterUsesStableIds() {
        LaunchableApps.Entry alpha = new LaunchableApps.Entry("com.example.alpha",
                "com.example.alpha.Main", "Alpha Shop", null);
        LaunchableApps.Entry beta = new LaunchableApps.Entry("com.example.beta",
                "com.example.beta.Main", "Beta Store", null);
        List<LaunchableApps.Entry> entries = Arrays.asList(alpha, beta);
        assertEquals(1, LaunchableApps.filter(entries, "alpha").size());
        assertEquals(1, LaunchableApps.filter(entries, "com.example.beta").size());
        assertEquals(2, LaunchableApps.filter(entries, "  ").size());

        AppListAdapter adapter = new AppListAdapter(context, false, null,
                new AppListAdapter.Listener() {
                    @Override
                    public void onAppClicked(LaunchableApps.Entry entry) {
                    }

                    @Override
                    public void onAppCheckedChanged(LaunchableApps.Entry entry, boolean checked) {
                    }
                });
        adapter.setEntries(entries);
        adapter.filter("shop");
        assertEquals(1, adapter.getCount());
        assertEquals("com.example.alpha", adapter.getItem(0).packageName);
        assertEquals(0, adapter.getItemId(0));
    }
}
