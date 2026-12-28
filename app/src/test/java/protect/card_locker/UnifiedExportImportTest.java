package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.zxing.BarcodeFormat;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
