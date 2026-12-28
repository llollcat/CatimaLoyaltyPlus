package protect.card_locker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import protect.card_locker.contentprovider.CardsContentProvider;

public class TypedCardStore {
    private static final String WEB_START_URL = "start_url";
    private static final String WEB_ENTRY_URL = "entry_url";
    private static final String WEB_KEEP_SELECTORS = "keep_selectors";
    private static final String WEB_BLOCK_SELECTORS = "block_selectors";
    private static final String WEB_STOP_SELECTORS = "stop_selectors";

    private static final String API_REQUEST_BLOB = "request_blob";
    private static final String API_EXTRACT_MODE = "extract_mode";
    private static final String API_EXTRACT_EXPR = "extract_expr";
    private static final String API_BARCODE_TYPE = "barcode_type";

    private static final String APP_INTENT_URI = "intent_uri";

    public static long insertWebCard(SQLiteDatabase database, Context context, LoyaltyCard card, WebCardConfig config) {
        card.kind = CardKind.WEB;
        database.beginTransaction();
        boolean success = false;
        long id = -1;
        try {
            id = insertBaseCard(database, context, card);
            if (id == -1) {
                return -1;
            }
            config.cardId = (int) id;
            card.id = (int) id;
            updateKind(database, (int) id, CardKind.WEB);
            ContentValues values = new ContentValues();
            values.put(DBHelper.CONFIG_CARD_ID, id);
            values.put(WEB_START_URL, config.startUrl);
            values.put(WEB_ENTRY_URL, config.entryUrl);
            values.put(WEB_KEEP_SELECTORS, WebCardConfig.selectorsToJson(config.keepSelectors));
            values.put(WEB_BLOCK_SELECTORS, WebCardConfig.selectorsToJson(config.blockSelectors));
            values.put(WEB_STOP_SELECTORS, WebCardConfig.selectorsToJson(config.stopSelectors));
            if (database.insert(DBHelper.WEB_CARD_CONFIG_TABLE, null, values) == -1) {
                return -1;
            }
            database.setTransactionSuccessful();
            success = true;
            return id;
        } finally {
            database.endTransaction();
            if (success) {
                notifyCards(context);
            }
        }
    }

    public static long insertApiCard(SQLiteDatabase database, Context context, LoyaltyCard card, ApiCardConfig config) {
        card.kind = CardKind.API;
        database.beginTransaction();
        boolean success = false;
        long id = -1;
        try {
            id = insertBaseCard(database, context, card);
            if (id == -1) {
                return -1;
            }
            config.cardId = (int) id;
            card.id = (int) id;
            updateKind(database, (int) id, CardKind.API);
            ContentValues values = new ContentValues();
            values.put(DBHelper.CONFIG_CARD_ID, id);
            values.put(API_REQUEST_BLOB, config.requestBlob);
            values.put(API_EXTRACT_MODE, config.extractMode);
            values.put(API_EXTRACT_EXPR, config.extractExpr);
            values.put(API_BARCODE_TYPE, config.barcodeType);
            if (database.insert(DBHelper.API_CARD_CONFIG_TABLE, null, values) == -1) {
                return -1;
            }
            database.setTransactionSuccessful();
            success = true;
            return id;
        } finally {
            database.endTransaction();
            if (success) {
                notifyCards(context);
            }
        }
    }

    public static long insertAppCard(SQLiteDatabase database, Context context, LoyaltyCard card, AppCardConfig config) {
        card.kind = CardKind.APP;
        database.beginTransaction();
        boolean success = false;
        long id = -1;
        try {
            id = insertBaseCard(database, context, card);
            if (id == -1) {
                return -1;
            }
            config.cardId = (int) id;
            card.id = (int) id;
            updateKind(database, (int) id, CardKind.APP);
            ContentValues values = new ContentValues();
            values.put(DBHelper.CONFIG_CARD_ID, id);
            values.put(APP_INTENT_URI, config.intentUri);
            if (database.insert(DBHelper.APP_CARD_CONFIG_TABLE, null, values) == -1) {
                return -1;
            }
            database.setTransactionSuccessful();
            success = true;
            return id;
        } finally {
            database.endTransaction();
            if (success) {
                notifyCards(context);
            }
        }
    }

    private static long insertBaseCard(SQLiteDatabase database, Context context, LoyaltyCard card) {
        return DBHelper.insertLoyaltyCardInternal(
                database,
                context,
                null,
                card.store,
                card.note,
                card.validFrom,
                card.expiry,
                card.balance != null ? card.balance : new BigDecimal("0"),
                card.balanceType,
                card.cardId != null ? card.cardId : "",
                card.barcodeId,
                card.barcodeType,
                card.barcodeEncoding != null ? card.barcodeEncoding : StandardCharsets.ISO_8859_1,
                card.headerColor,
                card.starStatus,
                card.lastUsed,
                card.archiveStatus,
                card.icon
        );
    }

    private static void updateKind(SQLiteDatabase database, int id, CardKind kind) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.LoyaltyCardDbIds.KIND, kind.dbValue());
        database.update(DBHelper.LoyaltyCardDbIds.TABLE, values,
                DBHelper.LoyaltyCardDbIds.ID + "=?", new String[]{String.valueOf(id)});
    }

    public static void updateImportedCardDetails(SQLiteDatabase database, int id, CardKind kind,
                                                 int zoomLevel, int zoomLevelWidth) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.LoyaltyCardDbIds.KIND, kind.dbValue());
        values.put(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL, zoomLevel);
        values.put(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL_WIDTH, zoomLevelWidth);
        database.update(DBHelper.LoyaltyCardDbIds.TABLE, values,
                DBHelper.LoyaltyCardDbIds.ID + "=?", new String[]{String.valueOf(id)});
    }

    public static void updateImportedCardDetails(SQLiteDatabase database, int id, CardKind kind,
                                                 int zoomLevel, int zoomLevelWidth, @Nullable String icon) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.LoyaltyCardDbIds.KIND, kind.dbValue());
        values.put(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL, zoomLevel);
        values.put(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL_WIDTH, zoomLevelWidth);
        values.put(DBHelper.LoyaltyCardDbIds.ICON, icon);
        database.update(DBHelper.LoyaltyCardDbIds.TABLE, values,
                DBHelper.LoyaltyCardDbIds.ID + "=?", new String[]{String.valueOf(id)});
    }

    public static void upsertWebConfig(SQLiteDatabase database, WebCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.CONFIG_CARD_ID, config.cardId);
        values.put(WEB_START_URL, config.startUrl);
        values.put(WEB_ENTRY_URL, config.entryUrl);
        values.put(WEB_KEEP_SELECTORS, WebCardConfig.selectorsToJson(config.keepSelectors));
        values.put(WEB_BLOCK_SELECTORS, WebCardConfig.selectorsToJson(config.blockSelectors));
        values.put(WEB_STOP_SELECTORS, WebCardConfig.selectorsToJson(config.stopSelectors));
        database.insertWithOnConflict(DBHelper.WEB_CARD_CONFIG_TABLE, null, values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static void upsertApiConfig(SQLiteDatabase database, ApiCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.CONFIG_CARD_ID, config.cardId);
        values.put(API_REQUEST_BLOB, config.requestBlob);
        values.put(API_EXTRACT_MODE, config.extractMode);
        values.put(API_EXTRACT_EXPR, config.extractExpr);
        values.put(API_BARCODE_TYPE, config.barcodeType);
        database.insertWithOnConflict(DBHelper.API_CARD_CONFIG_TABLE, null, values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static void upsertAppConfig(SQLiteDatabase database, AppCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(DBHelper.CONFIG_CARD_ID, config.cardId);
        values.put(APP_INTENT_URI, config.intentUri);
        database.insertWithOnConflict(DBHelper.APP_CARD_CONFIG_TABLE, null, values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
        CardIconLoader.invalidate(config.cardId);
    }

    private static void notifyCards(Context context) {
        context.getContentResolver().notifyChange(CardsContentProvider.CARDS_URI, null);
    }

    @Nullable
    public static WebCardConfig getWebConfig(SQLiteDatabase database, int cardId) {
        try (Cursor cursor = database.query(DBHelper.WEB_CARD_CONFIG_TABLE, null,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(cardId)}, null, null, null)) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            return new WebCardConfig(
                    cardId,
                    cursor.getString(cursor.getColumnIndexOrThrow(WEB_START_URL)),
                    cursor.isNull(cursor.getColumnIndexOrThrow(WEB_ENTRY_URL)) ? null : cursor.getString(cursor.getColumnIndexOrThrow(WEB_ENTRY_URL)),
                    WebCardConfig.selectorsFromJson(cursor.getString(cursor.getColumnIndexOrThrow(WEB_KEEP_SELECTORS))),
                    WebCardConfig.selectorsFromJson(cursor.getString(cursor.getColumnIndexOrThrow(WEB_BLOCK_SELECTORS))),
                    WebCardConfig.selectorsFromJson(cursor.getString(cursor.getColumnIndexOrThrow(WEB_STOP_SELECTORS)))
            );
        }
    }

    @Nullable
    public static ApiCardConfig getApiConfig(SQLiteDatabase database, int cardId) {
        try (Cursor cursor = database.query(DBHelper.API_CARD_CONFIG_TABLE, null,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(cardId)}, null, null, null)) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            return new ApiCardConfig(
                    cardId,
                    cursor.getString(cursor.getColumnIndexOrThrow(API_REQUEST_BLOB)),
                    cursor.getString(cursor.getColumnIndexOrThrow(API_EXTRACT_MODE)),
                    cursor.getString(cursor.getColumnIndexOrThrow(API_EXTRACT_EXPR)),
                    cursor.getString(cursor.getColumnIndexOrThrow(API_BARCODE_TYPE))
            );
        }
    }

    @Nullable
    public static AppCardConfig getAppConfig(SQLiteDatabase database, int cardId) {
        try (Cursor cursor = database.query(DBHelper.APP_CARD_CONFIG_TABLE, null,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(cardId)}, null, null, null)) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            return new AppCardConfig(
                    cardId,
                    cursor.getString(cursor.getColumnIndexOrThrow(APP_INTENT_URI))
            );
        }
    }

    public static boolean updateWebConfig(SQLiteDatabase database, WebCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(WEB_START_URL, config.startUrl);
        values.put(WEB_ENTRY_URL, config.entryUrl);
        values.put(WEB_KEEP_SELECTORS, WebCardConfig.selectorsToJson(config.keepSelectors));
        values.put(WEB_BLOCK_SELECTORS, WebCardConfig.selectorsToJson(config.blockSelectors));
        values.put(WEB_STOP_SELECTORS, WebCardConfig.selectorsToJson(config.stopSelectors));
        return database.update(DBHelper.WEB_CARD_CONFIG_TABLE, values,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(config.cardId)}) == 1;
    }

    public static boolean updateWebPickerResult(SQLiteDatabase database, int cardId,
                                                @Nullable String entryUrl,
                                                List<String> keepSelectors,
                                                List<String> blockSelectors,
                                                List<String> stopSelectors) {
        ContentValues values = new ContentValues();
        values.put(WEB_ENTRY_URL, entryUrl);
        values.put(WEB_KEEP_SELECTORS, WebCardConfig.selectorsToJson(keepSelectors));
        values.put(WEB_BLOCK_SELECTORS, WebCardConfig.selectorsToJson(blockSelectors));
        values.put(WEB_STOP_SELECTORS, WebCardConfig.selectorsToJson(stopSelectors));
        database.beginTransaction();
        try {
            boolean updated = database.update(DBHelper.WEB_CARD_CONFIG_TABLE, values,
                    DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(cardId)}) == 1;
            database.setTransactionSuccessful();
            return updated;
        } finally {
            database.endTransaction();
        }
    }

    public static boolean updateApiConfig(SQLiteDatabase database, ApiCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(API_REQUEST_BLOB, config.requestBlob);
        values.put(API_EXTRACT_MODE, config.extractMode);
        values.put(API_EXTRACT_EXPR, config.extractExpr);
        values.put(API_BARCODE_TYPE, config.barcodeType);
        return database.update(DBHelper.API_CARD_CONFIG_TABLE, values,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(config.cardId)}) == 1;
    }

    public static boolean updateAppConfig(SQLiteDatabase database, AppCardConfig config) {
        ContentValues values = new ContentValues();
        values.put(APP_INTENT_URI, config.intentUri);
        boolean updated = database.update(DBHelper.APP_CARD_CONFIG_TABLE, values,
                DBHelper.CONFIG_CARD_ID + "=?", new String[]{String.valueOf(config.cardId)}) == 1;
        if (updated) {
            CardIconLoader.invalidate(config.cardId);
        }
        return updated;
    }

    public static boolean updateCardMetadata(SQLiteDatabase database, Context context, int cardId,
                                             String store, String note, @Nullable Integer headerColor) {
        return updateCardFields(database, context, cardId, store, note, null, headerColor);
    }

    public static boolean updateCardFields(SQLiteDatabase database, Context context, int cardId,
                                           String store, String note, @Nullable String cardNumber,
                                           @Nullable Integer headerColor) {
        return updateCardFieldsInternal(database, context, cardId, store, note, cardNumber, headerColor,
                null, false);
    }

    public static boolean updateCardFields(SQLiteDatabase database, Context context, int cardId,
                                           String store, String note, @Nullable String cardNumber,
                                           @Nullable Integer headerColor, @Nullable String icon) {
        return updateCardFieldsInternal(database, context, cardId, store, note, cardNumber, headerColor,
                icon, true);
    }

    private static boolean updateCardFieldsInternal(SQLiteDatabase database, Context context, int cardId,
                                                    String store, String note, @Nullable String cardNumber,
                                                    @Nullable Integer headerColor, @Nullable String icon,
                                                    boolean updateIcon) {
        database.beginTransaction();
        boolean updated;
        try {
            ContentValues values = new ContentValues();
            values.put(DBHelper.LoyaltyCardDbIds.STORE, store);
            values.put(DBHelper.LoyaltyCardDbIds.NOTE, note);
            values.put(DBHelper.LoyaltyCardDbIds.HEADER_COLOR, headerColor);
            if (updateIcon) {
                values.put(DBHelper.LoyaltyCardDbIds.ICON, icon);
            }
            if (cardNumber != null) {
                values.put(DBHelper.LoyaltyCardDbIds.CARD_ID, cardNumber);
            }
            updated = database.update(DBHelper.LoyaltyCardDbIds.TABLE, values,
                    DBHelper.LoyaltyCardDbIds.ID + "=?", new String[]{String.valueOf(cardId)}) == 1;
            if (updated) {
                DBHelper.updateFTS(database, cardId, store, note);
            }
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
        if (updated) {
            notifyCards(context);
        }
        return updated;
    }
}
