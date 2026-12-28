package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;

import com.google.zxing.BarcodeFormat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class CardIconAndOrderTest {
    private Activity activity;
    private SQLiteDatabase database;

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        database = TestHelpers.getEmptyDb(activity).getWritableDatabase();
    }

    private int insert(String store, int star, int archive, String icon) {
        return (int) DBHelper.insertLoyaltyCard(database, activity, store, "", null, null,
                new BigDecimal("0"), null, "cardId", null,
                CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1,
                Color.BLACK, star, null, archive, icon);
    }

    private boolean hasColumn(SQLiteDatabase db, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(cards)", null)) {
            while (cursor.moveToNext()) {
                if (column.equals(cursor.getString(cursor.getColumnIndexOrThrow("name")))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void newDatabaseHasIconAndOrderIdColumns() {
        assertTrue(hasColumn(database, DBHelper.LoyaltyCardDbIds.ICON));
        assertTrue(hasColumn(database, DBHelper.LoyaltyCardDbIds.ORDER_ID));
    }

    @Test
    public void migrationFromVersion22AddsColumnsAndPreservesCards() {
        Context context = RuntimeEnvironment.getApplication();
        String dbName = "migration_v22_test.db";
        context.deleteDatabase(dbName);
        SQLiteDatabase legacy = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null);
        legacy.execSQL("CREATE TABLE cards (_id INTEGER PRIMARY KEY AUTOINCREMENT, store TEXT NOT NULL, note TEXT NOT NULL)");
        legacy.execSQL("INSERT INTO cards (_id, store, note) VALUES (1, 'legacy store', 'legacy note')");

        new DBHelper(context).onUpgrade(legacy, 22, 23);

        assertTrue(hasColumn(legacy, DBHelper.LoyaltyCardDbIds.ICON));
        assertTrue(hasColumn(legacy, DBHelper.LoyaltyCardDbIds.ORDER_ID));
        try (Cursor cursor = legacy.rawQuery("SELECT store, note, icon, orderId FROM cards WHERE _id = 1", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("legacy store", cursor.getString(0));
            assertEquals("legacy note", cursor.getString(1));
            assertTrue(cursor.isNull(2));
            assertTrue(cursor.isNull(3));
        }
        legacy.close();
        context.deleteDatabase(dbName);
    }

    @Test
    public void migrationFromVersion20To23RunsRealUpgradePath() {
        Context context = RuntimeEnvironment.getApplication();
        java.io.File dbFile = new java.io.File(context.getCacheDir(), "migration_v20_to_23.db");
        dbFile.delete();
        SQLiteDatabase legacy = SQLiteDatabase.openOrCreateDatabase(dbFile, null);
        legacy.execSQL("CREATE TABLE cards (_id INTEGER PRIMARY KEY AUTOINCREMENT, store TEXT NOT NULL, note TEXT NOT NULL)");
        legacy.execSQL("INSERT INTO cards (_id, store, note) VALUES (1, 'legacy store', 'legacy note')");
        legacy.setVersion(20);
        legacy.close();

        Context wrapper = new android.content.ContextWrapper(context) {
            @Override
            public java.io.File getDatabasePath(String name) {
                return dbFile;
            }

            @Override
            public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                                                       SQLiteDatabase.CursorFactory factory) {
                return SQLiteDatabase.openOrCreateDatabase(dbFile, factory);
            }

            @Override
            public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                                                       SQLiteDatabase.CursorFactory factory,
                                                       android.database.DatabaseErrorHandler errorHandler) {
                return SQLiteDatabase.openOrCreateDatabase(dbFile, factory);
            }
        };
        DBHelper helper = new DBHelper(wrapper);
        SQLiteDatabase upgraded = helper.getWritableDatabase();
        assertTrue(hasColumn(upgraded, DBHelper.LoyaltyCardDbIds.KIND));
        assertTrue(hasColumn(upgraded, DBHelper.LoyaltyCardDbIds.ICON));
        assertTrue(hasColumn(upgraded, DBHelper.LoyaltyCardDbIds.ORDER_ID));
        boolean hasStopSelectors = false;
        try (Cursor cursor = upgraded.rawQuery("PRAGMA table_info(" + DBHelper.WEB_CARD_CONFIG_TABLE + ")", null)) {
            while (cursor.moveToNext()) {
                if ("stop_selectors".equals(cursor.getString(cursor.getColumnIndexOrThrow("name")))) {
                    hasStopSelectors = true;
                }
            }
        }
        assertTrue(hasStopSelectors);
        try (Cursor cursor = upgraded.rawQuery("SELECT store, kind FROM cards WHERE _id = 1", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("legacy store", cursor.getString(0));
            assertEquals(0, cursor.getInt(1));
        }
        try (Cursor cursor = upgraded.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name IN (?, ?, ?)",
                new String[]{DBHelper.WEB_CARD_CONFIG_TABLE, DBHelper.API_CARD_CONFIG_TABLE, DBHelper.APP_CARD_CONFIG_TABLE})) {
            assertEquals(3, cursor.getCount());
        }
        helper.close();
        dbFile.delete();
    }

    @Test
    public void iconRoundTripBundleAndDuplicate() {
        int id = insert("store", 0, 0, "template:coffee");
        LoyaltyCard card = DBHelper.getLoyaltyCard(activity, database, id);
        assertNotNull(card);
        assertEquals("template:coffee", card.icon);

        assertTrue(DBHelper.updateLoyaltyCard(database, activity, id, "store", "note", null, null,
                new BigDecimal("0"), null, "cardId", null,
                CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1,
                Color.BLACK, 0, null, 0, "template:gift"));
        LoyaltyCard updated = DBHelper.getLoyaltyCard(activity, database, id);
        assertEquals("template:gift", updated.icon);

        Bundle bundle = updated.toBundle(activity, java.util.Collections.emptyList());
        LoyaltyCard fromBundle = new LoyaltyCard();
        fromBundle.updateFromBundle(bundle, false);
        assertEquals("template:gift", fromBundle.icon);

        LoyaltyCard duplicate = DBHelper.getLoyaltyCard(activity, database, id);
        assertTrue(LoyaltyCard.isDuplicate(activity, updated, duplicate));
        duplicate.icon = "template:flight";
        assertFalse(LoyaltyCard.isDuplicate(activity, updated, duplicate));
    }

    @Test
    public void reorderCardsManualOrderKeepsStarsFirst() {
        int first = insert("first", 0, 0, null);
        int star = insert("star", 1, 0, null);
        int third = insert("third", 0, 0, null);

        assertTrue(DBHelper.reorderCards(database, activity, Arrays.asList(first, star, third)));

        try (Cursor cursor = DBHelper.getLoyaltyCardCursor(database, "", null,
                DBHelper.LoyaltyCardOrder.Manual, DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.All)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("star", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
            assertTrue(cursor.moveToNext());
            assertEquals("first", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
            assertTrue(cursor.moveToNext());
            assertEquals("third", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
        }

        assertTrue(DBHelper.reorderCards(database, activity, Arrays.asList(third, first)));
        try (Cursor cursor = DBHelper.getLoyaltyCardCursor(database, "", null,
                DBHelper.LoyaltyCardOrder.Manual, DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.All)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("star", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
            assertTrue(cursor.moveToNext());
            assertEquals("third", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
            assertTrue(cursor.moveToNext());
            assertEquals("first", cursor.getString(cursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.STORE)));
        }
    }

    @Test
    public void customPhotoOverridesAppLauncherIcon() {
        LoyaltyCard appCard = new LoyaltyCard();
        appCard.store = "App";
        appCard.kind = CardKind.APP;
        appCard.headerColor = Color.BLACK;
        Bitmap photo = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        assertTrue(CardIconRenderer.renderIconBitmap(activity, appCard, photo, 64, false) == photo);
    }

    @Test
    public void templateIconRendersWithHeaderBackground() {
        LoyaltyCard card = new LoyaltyCard();
        card.store = "Coffee";
        card.headerColor = Color.rgb(0x12, 0x34, 0x56);
        card.icon = "template:coffee";

        List<CardTemplates.Template> templates = CardTemplates.getTemplates(activity);
        assertEquals(11, templates.size());
        assertFalse(templates.get(0).name.startsWith("@"));
        assertTrue(CardTemplates.getDrawable(activity, card.icon) != null);
        assertTrue(CardTemplates.getDrawable(activity, "template:missing") == null);
        Bitmap bitmap = CardIconRenderer.renderTemplateBitmap(activity, card, 64);
        assertNotNull(bitmap);
        assertEquals(64, bitmap.getWidth());
        assertEquals(64, bitmap.getHeight());
        assertNull(CardIconRenderer.renderTemplateBitmap(activity, new LoyaltyCard(), 64));
    }
}
