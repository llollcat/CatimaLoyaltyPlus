package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.core.content.IntentCompat;

import com.google.zxing.BarcodeFormat;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import protect.card_locker.importexport.CardExportHelper;
import protect.card_locker.importexport.DataFormat;
import protect.card_locker.importexport.ImportExportResult;
import protect.card_locker.importexport.ImportExportResultType;
import protect.card_locker.importexport.MultiFormatExporter;
import protect.card_locker.importexport.MultiFormatImporter;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStore;

@RunWith(RobolectricTestRunner.class)
public class UnifiedExportImportTest {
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
        if (dbHelper != null) {
            dbHelper.close();
        }
    }

    private LoyaltyCard newCard(String store) {
        LoyaltyCard card = new LoyaltyCard();
        card.store = store;
        card.note = "note";
        card.cardId = "";
        card.balance = new java.math.BigDecimal("0");
        card.barcodeEncoding = StandardCharsets.ISO_8859_1;
        card.headerColor = 0;
        return card;
    }

    private static LinkedHashMap<String, String> storage(String... pairs) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put(pairs[i], pairs[i + 1]);
        }
        return result;
    }

    private static WebAuthSnapshot snapshot(String origin) throws Exception {
        return new WebAuthSnapshot(origin, origin + "/login", "2026-01-02T03:04:05.000Z",
                "sid=123; other=value", storage("token", "abc"), storage("step", "2"));
    }

    private static List<String> groupNames(List<Group> groups) {
        List<String> names = new ArrayList<>();
        for (Group group : groups) {
            names.add(group._id);
        }
        return names;
    }

    private void reopenDatabase() {
        dbHelper.close();
        dbHelper = TestHelpers.getEmptyDb(context);
        database = dbHelper.getWritableDatabase();
    }

    @Test
    public void unifiedExportRoundTripsAllCardKindsConfigsGroupsImagesAndWebAuth() throws Exception {
        Bitmap front = BitmapFactory.decodeStream(getClass().getResourceAsStream("example-front.jpg"));
        assertNotNull(front);

        int codeId = (int) DBHelper.insertLoyaltyCard(database, context, "Code", "Code note",
                null, null, new java.math.BigDecimal("5"), null, "12345", null,
                CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE), StandardCharsets.UTF_8,
                1, 0, null, 0);
        TypedCardStore.updateImportedCardDetails(database, codeId, CardKind.CODE, 100, 100, "template:flight");
        LoyaltyCard webCard = newCard("Web");
        webCard.icon = "template:coffee";
        long webId = TypedCardStore.insertWebCard(database, context, webCard,
                new WebCardConfig(0, "https://example.com/start", "https://example.com/entry",
                        Arrays.asList("div.a"), Arrays.asList("header"), Arrays.asList("span.stop")));
        LoyaltyCard apiCard = newCard("Api");
        apiCard.icon = "template:gift";
        long apiId = TypedCardStore.insertApiCard(database, context, apiCard,
                new ApiCardConfig(0, "raw-api-blob", "JSON_PATH", "$.code", "QR_CODE"));
        LoyaltyCard appCard = newCard("App");
        appCard.icon = "template:movie";
        long appId = TypedCardStore.insertAppCard(database, context, appCard,
                new AppCardConfig(0, "intent:#Intent;action=android.intent.action.VIEW;end"));

        DBHelper.insertGroup(database, context, "Group Web");
        DBHelper.insertGroup(database, context, "Group Code");
        DBHelper.setLoyaltyCardGroups(database, context, (int) webId,
                Collections.singletonList(DBHelper.getGroup(database, "Group Web")));
        DBHelper.setLoyaltyCardGroups(database, context, codeId,
                Collections.singletonList(DBHelper.getGroup(database, "Group Code")));

        TypedCardStore.updateImportedCardDetails(database, (int) webId, CardKind.WEB, 80, 70);
        Utils.saveCardImage(context, front, (int) webId, ImageLocationType.front);

        WebAuthSnapshot auth = snapshot("https://example.com");
        WebAuthStore.save(context, (int) webId, auth);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImportExportResult exportResult = MultiFormatExporter.exportData(
                context, database, output, DataFormat.Catima, null);
        assertEquals(ImportExportResultType.Success, exportResult.resultType());

        reopenDatabase();

        ImportExportResult importResult = MultiFormatImporter.importData(
                context, database, new ByteArrayInputStream(output.toByteArray()), DataFormat.Catima, null);
        assertEquals(ImportExportResultType.Success, importResult.resultType());
        assertEquals(4, DBHelper.getLoyaltyCardCount(database));

        LoyaltyCard importedCode = DBHelper.getLoyaltyCard(context, database, codeId);
        assertNotNull(importedCode);
        assertEquals(CardKind.CODE, importedCode.kind);
        assertEquals("template:flight", importedCode.icon);

        LoyaltyCard importedWeb = DBHelper.getLoyaltyCard(context, database, (int) webId);
        assertNotNull(importedWeb);
        assertEquals(CardKind.WEB, importedWeb.kind);
        assertEquals("template:coffee", importedWeb.icon);
        assertEquals(80, importedWeb.zoomLevel);
        assertEquals(70, importedWeb.zoomLevelWidth);
        WebCardConfig webConfig = TypedCardStore.getWebConfig(database, (int) webId);
        assertNotNull(webConfig);
        assertEquals("https://example.com/start", webConfig.startUrl);
        assertEquals("https://example.com/entry", webConfig.entryUrl);
        assertEquals(Arrays.asList("div.a"), webConfig.keepSelectors);
        assertEquals(Arrays.asList("header"), webConfig.blockSelectors);
        assertEquals(Arrays.asList("span.stop"), webConfig.stopSelectors);

        LoyaltyCard importedApi = DBHelper.getLoyaltyCard(context, database, (int) apiId);
        assertNotNull(importedApi);
        assertEquals(CardKind.API, importedApi.kind);
        assertEquals("template:gift", importedApi.icon);
        ApiCardConfig apiConfig = TypedCardStore.getApiConfig(database, (int) apiId);
        assertNotNull(apiConfig);
        assertEquals("raw-api-blob", apiConfig.requestBlob);
        assertEquals("JSON_PATH", apiConfig.extractMode);
        assertEquals("$.code", apiConfig.extractExpr);
        assertEquals("QR_CODE", apiConfig.barcodeType);

        LoyaltyCard importedApp = DBHelper.getLoyaltyCard(context, database, (int) appId);
        assertNotNull(importedApp);
        assertEquals(CardKind.APP, importedApp.kind);
        assertEquals("template:movie", importedApp.icon);
        AppCardConfig appConfig = TypedCardStore.getAppConfig(database, (int) appId);
        assertNotNull(appConfig);
        assertEquals("intent:#Intent;action=android.intent.action.VIEW;end", appConfig.intentUri);

        assertEquals(Arrays.asList("Group Web"),
                groupNames(DBHelper.getLoyaltyCardGroups(database, (int) webId)));
        assertEquals(Arrays.asList("Group Code"),
                groupNames(DBHelper.getLoyaltyCardGroups(database, codeId)));
        Bitmap importedFront = Utils.retrieveCardImage(context, (int) webId, ImageLocationType.front);
        assertNotNull(importedFront);
        assertTrue(front.sameAs(importedFront));

        WebAuthSnapshot importedAuth = WebAuthStore.load(context, (int) webId);
        assertNotNull(importedAuth);
        assertEquals(auth.origin, importedAuth.origin);
        assertEquals(auth.url, importedAuth.url);
        assertEquals(auth.cookies, importedAuth.cookies);
        assertEquals(auth.localStorage, importedAuth.localStorage);
        assertEquals(auth.sessionStorage, importedAuth.sessionStorage);
    }

    @Test
    public void singleCardExportContainsOnlySelectedCardAndItsData() throws Exception {
        Bitmap image = BitmapFactory.decodeStream(getClass().getResourceAsStream("example-front.jpg"));

        int otherId = (int) DBHelper.insertLoyaltyCard(database, context, "Other", "",
                null, null, new java.math.BigDecimal("0"), null, "999", null, null,
                StandardCharsets.ISO_8859_1, 0, 0, null, 0);
        DBHelper.insertGroup(database, context, "Shared");
        DBHelper.insertGroup(database, context, "Other only");
        DBHelper.setLoyaltyCardGroups(database, context, otherId,
                Collections.singletonList(DBHelper.getGroup(database, "Other only")));
        Utils.saveCardImage(context, image, otherId, ImageLocationType.front);
        WebAuthStore.save(context, otherId, snapshot("https://other.example"));

        long selectedId = TypedCardStore.insertWebCard(database, context, newCard("Selected"),
                new WebCardConfig(0, "https://selected.example/start", null,
                        Collections.singletonList("div.a"), Collections.emptyList(), Collections.emptyList()));
        DBHelper.setLoyaltyCardGroups(database, context, (int) selectedId,
                Collections.singletonList(DBHelper.getGroup(database, "Shared")));
        Utils.saveCardImage(context, image, (int) selectedId, ImageLocationType.back);
        WebAuthStore.save(context, (int) selectedId, snapshot("https://selected.example"));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImportExportResult exportResult = MultiFormatExporter.exportCard(
                context, database, output, DataFormat.Catima, null, (int) selectedId);
        assertEquals(ImportExportResultType.Success, exportResult.resultType());

        reopenDatabase();

        ImportExportResult importResult = MultiFormatImporter.importData(
                context, database, new ByteArrayInputStream(output.toByteArray()), DataFormat.Catima, null);
        assertEquals(ImportExportResultType.Success, importResult.resultType());

        assertEquals(1, DBHelper.getLoyaltyCardCount(database));
        assertNull(DBHelper.getLoyaltyCard(context, database, otherId));
        LoyaltyCard imported = DBHelper.getLoyaltyCard(context, database, (int) selectedId);
        assertNotNull(imported);
        assertEquals(CardKind.WEB, imported.kind);
        assertEquals("Selected", imported.store);
        assertEquals(1, DBHelper.getGroupCount(database));
        assertNotNull(DBHelper.getGroup(database, "Shared"));
        assertNull(DBHelper.getGroup(database, "Other only"));
        assertEquals(Arrays.asList("Shared"),
                groupNames(DBHelper.getLoyaltyCardGroups(database, (int) selectedId)));

        WebCardConfig webConfig = TypedCardStore.getWebConfig(database, (int) selectedId);
        assertNotNull(webConfig);
        assertEquals("https://selected.example/start", webConfig.startUrl);
        assertNotNull(Utils.retrieveCardImage(context, (int) selectedId, ImageLocationType.back));
        assertNull(Utils.retrieveCardImage(context, otherId, ImageLocationType.front));
        assertNotNull(WebAuthStore.load(context, (int) selectedId));
        assertNull(WebAuthStore.load(context, otherId));
        assertFalse(DBHelper.getLoyaltyCardCursor(database).getCount() != 1);
    }

    @Test
    public void importRemapsConfigAndWebAuthWhenCardIdConflicts() throws Exception {
        LoyaltyCard webCard = newCard("Web remap");
        long originalId = TypedCardStore.insertWebCard(database, context, webCard,
                new WebCardConfig(0, "https://remap.example/start", null,
                        Collections.singletonList("div.a"), Collections.emptyList(), Collections.emptyList()));
        WebAuthStore.save(context, (int) originalId, snapshot("https://remap.example"));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImportExportResult exportResult = MultiFormatExporter.exportData(
                context, database, output, DataFormat.Catima, null);
        assertEquals(ImportExportResultType.Success, exportResult.resultType());

        TypedCardStore.updateCardMetadata(database, context, (int) originalId,
                "Existing local card", "changed", 0);

        ImportExportResult importResult = MultiFormatImporter.importData(
                context, database, new ByteArrayInputStream(output.toByteArray()), DataFormat.Catima, null);
        assertEquals(ImportExportResultType.Success, importResult.resultType());
        assertEquals(2, DBHelper.getLoyaltyCardCount(database));

        LoyaltyCard local = DBHelper.getLoyaltyCard(context, database, (int) originalId);
        assertNotNull(local);
        assertEquals("Existing local card", local.store);

        LoyaltyCard imported = null;
        for (LoyaltyCard card : allCards()) {
            if (card.id != originalId) {
                imported = card;
            }
        }
        assertNotNull(imported);
        assertEquals(CardKind.WEB, imported.kind);
        assertEquals("Web remap", imported.store);

        WebCardConfig config = TypedCardStore.getWebConfig(database, imported.id);
        assertNotNull(config);
        assertEquals("https://remap.example/start", config.startUrl);
        assertNotNull(WebAuthStore.load(context, imported.id));
        assertNotNull(WebAuthStore.load(context, (int) originalId));
    }

    @Test
    public void singleCardExportRoundTripsAllCardKindsWithFullData() throws Exception {
        Bitmap image = BitmapFactory.decodeStream(getClass().getResourceAsStream("example-front.jpg"));
        assertNotNull(image);

        String[] icons = {"template:code", "template:web", "template:api", "template:app"};
        CardKind[] kinds = CardKind.values();
        for (int i = 0; i < kinds.length; i++) {
            CardKind kind = kinds[i];
            String store = "Single " + kind.name();
            String icon = icons[i];
            int id;
            if (kind == CardKind.CODE) {
                id = (int) DBHelper.insertLoyaltyCard(database, context, store, "note",
                        null, null, new java.math.BigDecimal("5"), null, "12345", null,
                        CatimaBarcode.fromBarcode(BarcodeFormat.QR_CODE), StandardCharsets.UTF_8,
                        1, 0, null, 0);
                TypedCardStore.updateImportedCardDetails(database, id, kind, 100, 100, icon);
            } else {
                LoyaltyCard card = newCard(store);
                card.icon = icon;
                if (kind == CardKind.WEB) {
                    id = (int) TypedCardStore.insertWebCard(database, context, card,
                            new WebCardConfig(0, "https://single.example/start", "https://single.example/entry",
                                    Collections.singletonList("div.keep"), Collections.singletonList("div.block"),
                                    Collections.singletonList("span.stop")));
                } else if (kind == CardKind.API) {
                    id = (int) TypedCardStore.insertApiCard(database, context, card,
                            new ApiCardConfig(0, "raw-api", "JSON_PATH", "$.code", "QR_CODE"));
                } else {
                    id = (int) TypedCardStore.insertAppCard(database, context, card,
                            new AppCardConfig(0, "intent:#Intent;action=android.intent.action.VIEW;end"));
                }
            }
            DBHelper.insertGroup(database, context, "Single Group");
            DBHelper.setLoyaltyCardGroups(database, context, id,
                    Collections.singletonList(DBHelper.getGroup(database, "Single Group")));
            Utils.saveCardImage(context, image, id, ImageLocationType.front);
            String origin = "https://" + kind.name().toLowerCase() + ".example";
            WebAuthStore.save(context, id, snapshot(origin));

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            assertEquals(ImportExportResultType.Success, MultiFormatExporter.exportCard(
                    context, database, output, DataFormat.Catima, null, id).resultType());

            reopenDatabase();

            assertEquals(ImportExportResultType.Success, MultiFormatImporter.importData(
                    context, database, new ByteArrayInputStream(output.toByteArray()),
                    DataFormat.Catima, null).resultType());
            assertEquals(1, DBHelper.getLoyaltyCardCount(database));
            LoyaltyCard imported = DBHelper.getLoyaltyCard(context, database, id);
            assertNotNull(imported);
            assertEquals(kind, imported.kind);
            assertEquals(store, imported.store);
            assertEquals(icon, imported.icon);
            assertEquals(Collections.singletonList("Single Group"),
                    groupNames(DBHelper.getLoyaltyCardGroups(database, id)));
            assertNotNull(Utils.retrieveCardImage(context, id, ImageLocationType.front));
            WebAuthSnapshot importedAuth = WebAuthStore.load(context, id);
            assertNotNull(importedAuth);
            assertEquals(origin, importedAuth.origin);
            if (kind == CardKind.WEB) {
                WebCardConfig config = TypedCardStore.getWebConfig(database, id);
                assertNotNull(config);
                assertEquals("https://single.example/start", config.startUrl);
                assertEquals("https://single.example/entry", config.entryUrl);
            } else if (kind == CardKind.API) {
                ApiCardConfig config = TypedCardStore.getApiConfig(database, id);
                assertNotNull(config);
                assertEquals("raw-api", config.requestBlob);
                assertEquals("$.code", config.extractExpr);
            } else if (kind == CardKind.APP) {
                AppCardConfig config = TypedCardStore.getAppConfig(database, id);
                assertNotNull(config);
                assertEquals("intent:#Intent;action=android.intent.action.VIEW;end", config.intentUri);
            }
        }
    }

    @Test
    public void shareUsesTextForCodeAndZipForTypedCards() throws Exception {
        LoyaltyCard code = newCard("Code share");
        code.id = 1;
        code.kind = CardKind.CODE;
        code.cardId = "12345";
        code.barcodeEncoding = StandardCharsets.ISO_8859_1;
        assertFalse(ImportURIHelper.shouldShareSingleCardAsZip(Collections.singletonList(code)));

        LoyaltyCard web = newCard("Web share");
        web.kind = CardKind.WEB;
        LoyaltyCard api = newCard("Api share");
        api.kind = CardKind.API;
        LoyaltyCard app = newCard("App share");
        app.kind = CardKind.APP;
        assertTrue(ImportURIHelper.shouldShareSingleCardAsZip(Collections.singletonList(web)));
        assertTrue(ImportURIHelper.shouldShareSingleCardAsZip(Collections.singletonList(api)));
        assertTrue(ImportURIHelper.shouldShareSingleCardAsZip(Collections.singletonList(app)));
        assertFalse(ImportURIHelper.shouldShareSingleCardAsZip(Arrays.asList(code, web)));

        new ImportURIHelper(context).startShareIntent(Collections.singletonList(code));
        Intent chooser = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
        assertNotNull(chooser);
        Intent send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent.class);
        assertNotNull(send);
        assertEquals(Intent.ACTION_SEND, send.getAction());
        assertEquals("text/plain", send.getType());
        assertTrue(send.getStringExtra(Intent.EXTRA_TEXT).contains("Code share: https://"));

        File zipFile = new File(context.getCacheDir(), "catima_share_test.zip");
        Uri uri = Uri.parse("content://" + context.getPackageName() + "/cachePath/" + zipFile.getName());
        Intent zipSend = ImportURIHelper.buildZipShareIntent(uri, zipFile.getName());
        assertEquals(Intent.ACTION_SEND, zipSend.getAction());
        assertEquals("application/zip", zipSend.getType());
        assertEquals(uri, IntentCompat.getParcelableExtra(zipSend, Intent.EXTRA_STREAM, Uri.class));
        assertNotNull(zipSend.getClipData());
        assertEquals(uri, zipSend.getClipData().getItemAt(0).getUri());
        assertTrue((zipSend.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
    }

    @Test
    public void cardExportHelperWritesTypedCardZip() throws Exception {
        LoyaltyCard card = newCard("Helper Web");
        card.icon = "template:coffee";
        long id = TypedCardStore.insertWebCard(database, context, card,
                new WebCardConfig(0, "https://helper.example/start", null,
                        Collections.singletonList("div.a"), Collections.emptyList(), Collections.emptyList()));

        File file = File.createTempFile("catima_helper_test", ".zip", context.getCacheDir());
        try {
            assertEquals(ImportExportResultType.Success,
                    CardExportHelper.exportCardToFile(context, file, (int) id).resultType());
            assertTrue(file.length() > 0);
            Uri uri = Uri.parse("content://" + context.getPackageName() + "/cachePath/" + file.getName());
            Intent send = ImportURIHelper.buildZipShareIntent(uri, file.getName());
            assertEquals("application/zip", send.getType());
            assertEquals(uri, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri.class));
            assertNotNull(send.getClipData());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private List<LoyaltyCard> allCards() {
        List<LoyaltyCard> cards = new ArrayList<>();
        try (android.database.Cursor cursor = DBHelper.getLoyaltyCardCursor(database)) {
            while (cursor.moveToNext()) {
                cards.add(LoyaltyCard.fromCursor(context, cursor));
            }
        }
        return cards;
    }
}
