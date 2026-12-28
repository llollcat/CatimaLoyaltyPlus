package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
public class TypedCardStoreTest {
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

    private LoyaltyCard newCard(String store) {
        LoyaltyCard card = new LoyaltyCard();
        card.store = store;
        card.note = "note";
        card.balance = new BigDecimal("0");
        card.barcodeEncoding = StandardCharsets.ISO_8859_1;
        card.headerColor = 0;
        return card;
    }

    private int tableCount(String table) {
        try (Cursor cursor = database.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            cursor.moveToFirst();
            return cursor.getInt(0);
        }
    }

    @Test
    public void newDatabaseHasKindColumnAndConfigTables() {
        try (Cursor cursor = database.rawQuery("PRAGMA table_info(cards)", null)) {
            boolean found = false;
            while (cursor.moveToNext()) {
                if ("kind".equals(cursor.getString(cursor.getColumnIndexOrThrow("name")))) {
                    found = true;
                    assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("notnull")));
                }
            }
            assertTrue(found);
        }
        assertEquals(0, tableCount(DBHelper.WEB_CARD_CONFIG_TABLE));
        assertEquals(0, tableCount(DBHelper.API_CARD_CONFIG_TABLE));
        assertEquals(0, tableCount(DBHelper.APP_CARD_CONFIG_TABLE));
    }

    @Test
    public void migrationFromVersion20PreservesCardsAndDefaultsKind() {
        String dbName = "migration_v20_test.db";
        context.deleteDatabase(dbName);
        SQLiteDatabase legacy = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null);
        legacy.execSQL("CREATE TABLE cards (_id INTEGER PRIMARY KEY AUTOINCREMENT, store TEXT NOT NULL, note TEXT NOT NULL)");
        legacy.execSQL("INSERT INTO cards (_id, store, note) VALUES (1, 'legacy store', 'legacy note')");

        new DBHelper(context).onUpgrade(legacy, 20, 21);

        try (Cursor cursor = legacy.rawQuery("SELECT store, note, kind FROM cards WHERE _id = 1", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("legacy store", cursor.getString(0));
            assertEquals("legacy note", cursor.getString(1));
            assertEquals(0, cursor.getInt(2));
        }
        try (Cursor cursor = legacy.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name IN (?, ?, ?)",
                new String[]{DBHelper.WEB_CARD_CONFIG_TABLE, DBHelper.API_CARD_CONFIG_TABLE, DBHelper.APP_CARD_CONFIG_TABLE})) {
            assertEquals(3, cursor.getCount());
        }
        legacy.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void webCardCrudAndKindFiltering() {
        LoyaltyCard card = newCard("web store");
        WebCardConfig config = new WebCardConfig(0, "https://example.com/start", null,
                Arrays.asList("body > div:nth-of-type(1)"), Collections.singletonList("body > header:nth-of-type(1)"));
        long id = TypedCardStore.insertWebCard(database, context, card, config);
        assertTrue(id > 0);
        assertEquals(CardKind.WEB, card.kind);

        LoyaltyCard loaded = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(loaded);
        assertEquals(CardKind.WEB, loaded.kind);

        WebCardConfig loadedConfig = TypedCardStore.getWebConfig(database, (int) id);
        assertNotNull(loadedConfig);
        assertEquals("https://example.com/start", loadedConfig.startUrl);
        assertNull(loadedConfig.entryUrl);
        assertEquals(Collections.singletonList("body > div:nth-of-type(1)"), loadedConfig.keepSelectors);
        assertEquals(Collections.singletonList("body > header:nth-of-type(1)"), loadedConfig.blockSelectors);

        loadedConfig.entryUrl = "https://example.com/entry";
        loadedConfig.keepSelectors = Collections.emptyList();
        assertTrue(TypedCardStore.updateWebConfig(database, loadedConfig));
        WebCardConfig updatedConfig = TypedCardStore.getWebConfig(database, (int) id);
        assertNotNull(updatedConfig);
        assertEquals("https://example.com/entry", updatedConfig.entryUrl);
        assertTrue(updatedConfig.keepSelectors.isEmpty());

        assertTrue(TypedCardStore.updateCardMetadata(database, context, (int) id, "renamed", "changed", 7));
        LoyaltyCard renamed = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(renamed);
        assertEquals("renamed", renamed.store);
        assertEquals("changed", renamed.note);
        assertEquals(Integer.valueOf(7), renamed.headerColor);
        assertEquals(CardKind.WEB, renamed.kind);

        assertTrue(TypedCardStore.updateCardFields(database, context, (int) id,
                "renamed", "changed", "123456", 7));
        LoyaltyCard renumbered = DBHelper.getLoyaltyCard(context, database, (int) id);
        assertNotNull(renumbered);
        assertEquals("123456", renumbered.cardId);
        assertEquals(Integer.valueOf(7), renumbered.headerColor);

        try (Cursor codeCursor = DBHelper.getLoyaltyCardCursor(database, "", null,
                DBHelper.LoyaltyCardOrder.Alpha, DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.All, CardKind.CODE)) {
            assertEquals(0, codeCursor.getCount());
        }
        try (Cursor webCursor = DBHelper.getLoyaltyCardCursor(database, "", null,
                DBHelper.LoyaltyCardOrder.Alpha, DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.All, CardKind.WEB)) {
            assertEquals(1, webCursor.getCount());
        }
        try (Cursor searchCursor = DBHelper.getLoyaltyCardCursor(database, "renamed", null,
                DBHelper.LoyaltyCardOrder.Alpha, DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.All)) {
            assertEquals(1, searchCursor.getCount());
        }
    }

    @Test
    public void apiAndAppCardsCrud() {
        LoyaltyCard apiCard = newCard("api store");
        ApiCardConfig apiConfig = new ApiCardConfig(0, "blob", "JSON_PATH", "$.code", "UPC_A");
        long apiId = TypedCardStore.insertApiCard(database, context, apiCard, apiConfig);
        assertTrue(apiId > 0);
        assertEquals(CardKind.API, DBHelper.getLoyaltyCard(context, database, (int) apiId).kind);

        ApiCardConfig loadedApi = TypedCardStore.getApiConfig(database, (int) apiId);
        assertNotNull(loadedApi);
        assertEquals("blob", loadedApi.requestBlob);
        assertEquals("JSON_PATH", loadedApi.extractMode);
        assertEquals("$.code", loadedApi.extractExpr);
        assertEquals("UPC_A", loadedApi.barcodeType);

        loadedApi.extractExpr = "$.other";
        assertTrue(TypedCardStore.updateApiConfig(database, loadedApi));
        assertEquals("$.other", TypedCardStore.getApiConfig(database, (int) apiId).extractExpr);

        LoyaltyCard appCard = newCard("app store");
        AppCardConfig appConfig = new AppCardConfig(0, "intent:#Intent;action=android.intent.action.VIEW;end");
        long appId = TypedCardStore.insertAppCard(database, context, appCard, appConfig);
        assertTrue(appId > 0);
        assertEquals(CardKind.APP, DBHelper.getLoyaltyCard(context, database, (int) appId).kind);

        AppCardConfig loadedApp = TypedCardStore.getAppConfig(database, (int) appId);
        assertNotNull(loadedApp);
        assertEquals(appConfig.intentUri, loadedApp.intentUri);
        loadedApp.intentUri = "intent:#Intent;action=android.intent.action.MAIN;end";
        assertTrue(TypedCardStore.updateAppConfig(database, loadedApp));
        assertEquals(loadedApp.intentUri, TypedCardStore.getAppConfig(database, (int) appId).intentUri);
    }

    @Test
    public void deletingCardRemovesAllConfigKinds() {
        long webId = TypedCardStore.insertWebCard(database, context, newCard("web"),
                new WebCardConfig(0, "https://example.com", null, Collections.emptyList(), Collections.emptyList()));
        long apiId = TypedCardStore.insertApiCard(database, context, newCard("api"),
                new ApiCardConfig(0, "blob", "RAW", "", "UPC_A"));
        long appId = TypedCardStore.insertAppCard(database, context, newCard("app"),
                new AppCardConfig(0, "intent:#Intent;end"));

        assertTrue(DBHelper.deleteLoyaltyCard(database, context, (int) webId));
        assertNull(TypedCardStore.getWebConfig(database, (int) webId));
        assertNull(DBHelper.getLoyaltyCard(context, database, (int) webId));

        assertTrue(DBHelper.deleteLoyaltyCard(database, context, (int) apiId));
        assertNull(TypedCardStore.getApiConfig(database, (int) apiId));
        assertEquals(0, tableCount(DBHelper.WEB_CARD_CONFIG_TABLE));
        assertEquals(0, tableCount(DBHelper.API_CARD_CONFIG_TABLE));

        assertTrue(DBHelper.deleteLoyaltyCard(database, context, (int) appId));
        assertNull(TypedCardStore.getAppConfig(database, (int) appId));
        assertEquals(0, tableCount(DBHelper.APP_CARD_CONFIG_TABLE));
        assertEquals(0, DBHelper.getLoyaltyCardCount(database));
    }

    @Test
    public void unknownKindReadsAsCodeAndLegacyInsertStaysCode() {
        long legacyId = DBHelper.insertLoyaltyCard(database, context, "store", "note", null, null,
                new BigDecimal("0"), null, "cardId", "barcode", null,
                StandardCharsets.ISO_8859_1, 0, 0, null, 0);
        assertTrue(legacyId > 0);
        assertEquals(CardKind.CODE, DBHelper.getLoyaltyCard(context, database, (int) legacyId).kind);

        database.execSQL("UPDATE cards SET kind = 99 WHERE _id = " + legacyId);
        assertEquals(CardKind.CODE, DBHelper.getLoyaltyCard(context, database, (int) legacyId).kind);

        long typedId = TypedCardStore.insertWebCard(database, context, newCard("web"),
                new WebCardConfig(0, "https://example.com", null, Collections.emptyList(), Collections.emptyList()));
        assertTrue(typedId > 0);
        assertEquals(CardKind.WEB, DBHelper.getLoyaltyCard(context, database, (int) typedId).kind);
    }
}
