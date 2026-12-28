package protect.card_locker.importexport;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.util.Log;

import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.LocalFileHeader;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Currency;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import protect.card_locker.ApiCardConfig;
import protect.card_locker.AppCardConfig;
import protect.card_locker.CatimaBarcode;
import protect.card_locker.CardKind;
import protect.card_locker.DBHelper;
import protect.card_locker.FormatException;
import protect.card_locker.Group;
import protect.card_locker.ImageLocationType;
import protect.card_locker.LoyaltyCard;
import protect.card_locker.TypedCardStore;
import protect.card_locker.Utils;
import protect.card_locker.WebCardConfig;
import protect.card_locker.ZipUtils;
import protect.card_locker.api.ApiRequest;
import protect.card_locker.api.ApiSecretStore;
import protect.card_locker.webauth.WebAuthException;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStore;

/**
 * Class for importing a database from CSV (Comma Separate Values)
 * formatted data.
 * <p>
 * The database's loyalty cards are expected to appear in the CSV data.
 * A header is expected for the each table showing the names of the columns.
 */
public class CatimaImporter implements Importer {
    public static class ImportedData {
        public final List<LoyaltyCard> cards;
        public final List<String> groups;
        public final List<Map.Entry<Integer, String>> cardGroups;
        public final List<WebCardConfig> webConfigs;
        public final List<ApiCardConfig> apiConfigs;
        public final List<AppCardConfig> appConfigs;

        ImportedData(final List<LoyaltyCard> cards, final List<String> groups,
                     final List<Map.Entry<Integer, String>> cardGroups) {
            this(cards, groups, cardGroups, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        }

        ImportedData(final List<LoyaltyCard> cards, final List<String> groups,
                     final List<Map.Entry<Integer, String>> cardGroups,
                     final List<WebCardConfig> webConfigs,
                     final List<ApiCardConfig> apiConfigs,
                     final List<AppCardConfig> appConfigs) {
            this.cards = cards;
            this.groups = groups;
            this.cardGroups = cardGroups;
            this.webConfigs = webConfigs;
            this.apiConfigs = apiConfigs;
            this.appConfigs = appConfigs;
        }
    }

    public void importData(Context context, SQLiteDatabase database, File inputFile, char[] password) throws IOException, FormatException, InterruptedException {
        // Pass #1: get hashes and parse CSV
        InputStream input1 = new FileInputStream(inputFile);
        InputStream bufferedInputStream1 = new BufferedInputStream(input1);
        bufferedInputStream1.mark(100);
        ZipInputStream zipInputStream1 = new ZipInputStream(bufferedInputStream1, password);

        // First, check if this is a zip file
        boolean isZipFile = false;
        LocalFileHeader localFileHeader;
        Map<String, String> imageChecksums = new HashMap<>();
        Map<Integer, byte[]> webAuthFiles = new HashMap<>();
        ImportedData importedData = null;

        while ((localFileHeader = zipInputStream1.getNextEntry()) != null) {
            isZipFile = true;

            String fileName = Uri.parse(localFileHeader.getFileName()).getLastPathSegment();
            if (fileName.equals("catima.csv")) {
                importedData = importCSV(zipInputStream1);
            } else if (fileName.endsWith(".png")) {
                if (!fileName.matches(Utils.CARD_IMAGE_FILENAME_REGEX)) {
                    throw new FormatException("Unexpected PNG file in import: " + fileName);
                }
                imageChecksums.put(fileName, Utils.checksum(zipInputStream1));
            } else {
                Integer webAuthCardId = WebAuthStore.cardIdFromExportFileName(fileName);
                if (webAuthCardId != null) {
                    webAuthFiles.put(webAuthCardId, readLimited(zipInputStream1, WebAuthSnapshot.MAX_FILE_BYTES));
                } else {
                    throw new FormatException("Unexpected file in import: " + fileName);
                }
            }
        }

        if (!isZipFile) {
            // This is not a zip file, try importing as bare CSV
            bufferedInputStream1.reset();
            importedData = importCSV(bufferedInputStream1);
        }

        input1.close();

        if (importedData == null) {
            throw new FormatException("No imported data");
        }

        Set<Integer> deduplicatedIds = new HashSet<>();
        Map<Integer, Integer> idMap = saveAndDeduplicate(context, database, importedData, imageChecksums, deduplicatedIds);

        Set<Integer> importedCardIds = new HashSet<>();
        for (LoyaltyCard card : importedData.cards) {
            importedCardIds.add(card.id);
        }
        for (Map.Entry<Integer, byte[]> entry : webAuthFiles.entrySet()) {
            int oldCardId = entry.getKey();
            if (!importedCardIds.contains(oldCardId) || deduplicatedIds.contains(oldCardId)) {
                continue;
            }
            try {
                WebAuthSnapshot.parse(entry.getValue());
                WebAuthStore.save(context, idMap.getOrDefault(oldCardId, oldCardId), entry.getValue());
            } catch (WebAuthException e) {
                throw new FormatException("Invalid web authorization data", e);
            }
        }

        if (isZipFile) {
            // Pass #2: save images
            InputStream input2 = new FileInputStream(inputFile);
            InputStream bufferedInputStream2 = new BufferedInputStream(input2);
            ZipInputStream zipInputStream2 = new ZipInputStream(bufferedInputStream2, password);

            while ((localFileHeader = zipInputStream2.getNextEntry()) != null) {
                String fileName = Uri.parse(localFileHeader.getFileName()).getLastPathSegment();
                if (fileName.endsWith(".png")) {
                    String newFileName = Utils.getRenamedCardImageFileName(fileName, idMap);
                    Utils.saveCardImage(context, ZipUtils.readImage(zipInputStream2), newFileName);
                }
            }

            input2.close();
        }
    }

    private static byte[] readLimited(InputStream input, int maxBytes) throws IOException, FormatException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
            if (output.size() > maxBytes) {
                throw new FormatException("Web authorization file too large");
            }
        }
        return output.toByteArray();
    }

    public Map<Integer, Integer> saveAndDeduplicate(Context context, SQLiteDatabase database, final ImportedData data, final Map<String, String> imageChecksums) throws IOException {
        return saveAndDeduplicate(context, database, data, imageChecksums, new HashSet<>());
    }

    private Map<Integer, Integer> saveAndDeduplicate(Context context, SQLiteDatabase database, final ImportedData data, final Map<String, String> imageChecksums, Set<Integer> deduplicatedIds) throws IOException {
        Map<Integer, Integer> idMap = new HashMap<>();
        Set<String> existingImages = DBHelper.imageFiles(context, database);

        for (LoyaltyCard card : data.cards) {
            LoyaltyCard existing = DBHelper.getLoyaltyCard(context, database, card.id);
            int importedId;
            if (existing == null) {
                DBHelper.insertLoyaltyCard(database, context, card.id, card.store, card.note, card.validFrom, card.expiry, card.balance, card.balanceType,
                        card.cardId, card.barcodeId, card.barcodeType, card.barcodeEncoding, card.headerColor, card.starStatus, card.lastUsed, card.archiveStatus, card.icon);
                importedId = card.id;
            } else if (!isDuplicate(context, existing, card, existingImages, imageChecksums)) {
                long newId = DBHelper.insertLoyaltyCard(database, context, card.store, card.note, card.validFrom, card.expiry, card.balance, card.balanceType,
                        card.cardId, card.barcodeId, card.barcodeType, card.barcodeEncoding, card.headerColor, card.starStatus, card.lastUsed, card.archiveStatus, card.icon);
                idMap.put(card.id, (int) newId);
                importedId = (int) newId;
            } else {
                deduplicatedIds.add(card.id);
                continue;
            }
            TypedCardStore.updateImportedCardDetails(database, importedId, card.kind, card.zoomLevel, card.zoomLevelWidth, card.icon);
        }

        for (String group : data.groups) {
            DBHelper.insertGroup(database, context, group);
        }

        for (Map.Entry<Integer, String> entry : data.cardGroups) {
            int cardId = idMap.getOrDefault(entry.getKey(), entry.getKey());
            String groupId = entry.getValue();
            // For existing & newly imported cards, add the groups from the import to the internal state
            List<Group> cardGroups = DBHelper.getLoyaltyCardGroups(database, cardId);
            cardGroups.add(DBHelper.getGroup(database, groupId));
            DBHelper.setLoyaltyCardGroups(database, context, cardId, cardGroups);
        }

        for (WebCardConfig config : data.webConfigs) {
            int cardId = idMap.getOrDefault(config.cardId, config.cardId);
            TypedCardStore.upsertWebConfig(database, new WebCardConfig(cardId, config.startUrl, config.entryUrl,
                    config.keepSelectors, config.blockSelectors, config.stopSelectors));
        }
        for (ApiCardConfig config : data.apiConfigs) {
            int cardId = idMap.getOrDefault(config.cardId, config.cardId);
            String requestBlob = config.requestBlob;
            if (cardId != config.cardId) {
                ApiRequest request = ApiSecretStore.decrypt(requestBlob, config.cardId);
                if (request != null) {
                    requestBlob = ApiSecretStore.encrypt(request, cardId);
                }
            }
            TypedCardStore.upsertApiConfig(database, new ApiCardConfig(cardId, requestBlob,
                    config.extractMode, config.extractExpr, config.barcodeType));
        }
        for (AppCardConfig config : data.appConfigs) {
            int cardId = idMap.getOrDefault(config.cardId, config.cardId);
            TypedCardStore.upsertAppConfig(database, new AppCardConfig(cardId, config.intentUri));
        }

        return idMap;
    }

    public boolean isDuplicate(Context context, final LoyaltyCard existing, final LoyaltyCard card, final Set<String> existingImages, final Map<String, String> imageChecksums) throws IOException {
        if (existing.kind != card.kind) {
            return false;
        }
        if (!LoyaltyCard.isDuplicate(context, existing, card)) {
            return false;
        }
        for (ImageLocationType imageLocationType : ImageLocationType.values()) {
            String name = Utils.getCardImageFileName(existing.id, imageLocationType);
            boolean exists = existingImages.contains(name);
            if (exists != imageChecksums.containsKey(name)) {
                return false;
            }
            if (exists) {
                File file = Utils.retrieveCardImageAsFile(context, name);
                if (!imageChecksums.get(name).equals(Utils.checksum(new FileInputStream(file)))) {
                    return false;
                }
            }
        }
        return true;
    }

    public ImportedData importCSV(InputStream input) throws IOException, FormatException, InterruptedException {
        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));

        int version = parseVersion(bufferedReader);
        switch (version) {
            case 1:
                return parseV1(bufferedReader);
            case 2:
            case 3:
                return parseV2(bufferedReader);
            default:
                throw new FormatException(String.format("No code to parse version %s", version));
        }
    }

    public ImportedData parseV1(BufferedReader input) throws IOException, FormatException, InterruptedException {
        ImportedData data = new ImportedData(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        final CSVParser parser = new CSVParser(input, CSVFormat.RFC4180.builder().setHeader().build());

        try {
            for (CSVRecord record : parser) {
                LoyaltyCard card = importLoyaltyCard(record);
                data.cards.add(card);

                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
            }

            parser.close();
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new FormatException("Issue parsing CSV data", e);
        }

        return data;
    }

    public ImportedData parseV2(BufferedReader input) throws IOException, FormatException, InterruptedException {
        List<LoyaltyCard> cards = new ArrayList<>();
        List<String> groups = new ArrayList<>();
        List<Map.Entry<Integer, String>> cardGroups = new ArrayList<>();
        List<WebCardConfig> webConfigs = new ArrayList<>();
        List<ApiCardConfig> apiConfigs = new ArrayList<>();
        List<AppCardConfig> appConfigs = new ArrayList<>();

        int part = 0;
        StringBuilder stringPart = new StringBuilder();

        try {
            while (true) {
                String tmp = input.readLine();

                if (tmp == null || tmp.isEmpty()) {
                    boolean sectionParsed = false;

                    switch (part) {
                        case 0:
                            // This is the version info, ignore
                            sectionParsed = true;
                            break;
                        case 1:
                            try {
                                groups = parseV2Groups(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        case 2:
                            try {
                                cards = parseV2Cards(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        case 3:
                            try {
                                cardGroups = parseV2CardGroups(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        case 4:
                            try {
                                webConfigs = parseWebConfigs(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        case 5:
                            try {
                                apiConfigs = parseApiConfigs(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        case 6:
                            try {
                                appConfigs = parseAppConfigs(stringPart.toString());
                                sectionParsed = true;
                            } catch (FormatException e) {
                                // We may have a multiline field, try again
                            }
                            break;
                        default:
                            throw new FormatException("Issue parsing CSV data, too many parts for v3 parsing");
                    }

                    if (tmp == null) {
                        break;
                    }

                    if (sectionParsed) {
                        part += 1;
                        stringPart = new StringBuilder();
                    } else {
                        stringPart.append(tmp).append('\n');
                    }
                } else {
                    stringPart.append(tmp).append('\n');
                }
            }
        } catch (FormatException e) {
            throw new FormatException("Issue parsing CSV data", e);
        }

        return new ImportedData(cards, groups, cardGroups, webConfigs, apiConfigs, appConfigs);
    }

    public List<String> parseV2Groups(String data) throws IOException, FormatException, InterruptedException {
        if (data.trim().isEmpty()) {
            return new ArrayList<>();
        }
        // Parse groups
        final CSVParser groupParser = new CSVParser(new StringReader(data), CSVFormat.RFC4180.builder().setHeader().build());

        List<CSVRecord> records = new ArrayList<>();

        try {
            for (CSVRecord record : groupParser) {
                records.add(record);

                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new FormatException("Issue parsing CSV data", e);
        } finally {
            groupParser.close();
        }

        List<String> groups = new ArrayList<>();
        for (CSVRecord record : records) {
            String group = importGroup(record);
            groups.add(group);
        }
        return groups;
    }

    public List<LoyaltyCard> parseV2Cards(String data) throws IOException, FormatException, InterruptedException {
        if (data.trim().isEmpty()) {
            return new ArrayList<>();
        }
        // Parse cards
        final CSVParser cardParser = new CSVParser(new StringReader(data), CSVFormat.RFC4180.builder().setHeader().build());

        List<CSVRecord> records = new ArrayList<>();

        try {
            for (CSVRecord record : cardParser) {
                records.add(record);

                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new FormatException("Issue parsing CSV data", e);
        } finally {
            cardParser.close();
        }

        List<LoyaltyCard> cards = new ArrayList<>();
        for (CSVRecord record : records) {
            LoyaltyCard card = importLoyaltyCard(record);
            cards.add(card);
        }
        return cards;
    }

    public List<Map.Entry<Integer, String>> parseV2CardGroups(String data) throws IOException, FormatException, InterruptedException {
        if (data.trim().isEmpty()) {
            return new ArrayList<>();
        }
        // Parse card group mappings
        final CSVParser cardGroupParser = new CSVParser(new StringReader(data), CSVFormat.RFC4180.builder().setHeader().build());

        List<CSVRecord> records = new ArrayList<>();

        try {
            for (CSVRecord record : cardGroupParser) {
                records.add(record);

                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new FormatException("Issue parsing CSV data", e);
        } finally {
            cardGroupParser.close();
        }

        List<Map.Entry<Integer, String>> cardGroups = new ArrayList<>();
        for (CSVRecord record : records) {
            Map.Entry<Integer, String> entry = importCardGroupMapping(record);
            cardGroups.add(entry);
        }
        return cardGroups;
    }

    private List<CSVRecord> parseRecords(String data, String errorMessage) throws IOException, FormatException, InterruptedException {
        if (data.trim().isEmpty()) {
            return new ArrayList<>();
        }
        final CSVParser parser = new CSVParser(new StringReader(data), CSVFormat.RFC4180.builder().setHeader().build());
        List<CSVRecord> records = new ArrayList<>();
        try {
            for (CSVRecord record : parser) {
                records.add(record);
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new FormatException(errorMessage, e);
        } finally {
            parser.close();
        }
        return records;
    }

    public List<WebCardConfig> parseWebConfigs(String data) throws IOException, FormatException, InterruptedException {
        List<WebCardConfig> configs = new ArrayList<>();
        for (CSVRecord record : parseRecords(data, "Issue parsing web card configs")) {
            int cardId = CSVHelpers.extractInt("card_id", record);
            String startUrl = CSVHelpers.extractString("start_url", record, "");
            if (startUrl.isEmpty()) {
                continue;
            }
            String entryUrl = CSVHelpers.extractString("entry_url", record, "");
            List<String> keep = WebCardConfig.selectorsFromJson(CSVHelpers.extractString("keep_selectors", record, ""));
            List<String> block = WebCardConfig.selectorsFromJson(CSVHelpers.extractString("block_selectors", record, ""));
            List<String> stop = WebCardConfig.selectorsFromJson(CSVHelpers.extractString("stop_selectors", record, ""));
            configs.add(new WebCardConfig(cardId, startUrl, entryUrl.isEmpty() ? null : entryUrl,
                    keep, block, stop));
        }
        return configs;
    }

    public List<ApiCardConfig> parseApiConfigs(String data) throws IOException, FormatException, InterruptedException {
        List<ApiCardConfig> configs = new ArrayList<>();
        for (CSVRecord record : parseRecords(data, "Issue parsing API card configs")) {
            int cardId = CSVHelpers.extractInt("card_id", record);
            String requestBlob = CSVHelpers.extractString("request_blob", record, "");
            String requestJson = CSVHelpers.extractString("request_json", record, "");
            if (!requestJson.isEmpty()) {
                try {
                    ApiRequest request = ApiRequest.fromJson(new JSONObject(requestJson));
                    requestBlob = ApiSecretStore.encrypt(request, cardId);
                } catch (Exception e) {
                    Log.w("CatimaImporter", "Could not re-encrypt imported API request", e);
                }
            } else if (!requestBlob.isEmpty()) {
                Log.w("CatimaImporter", "API request JSON is empty, keeping original request blob");
            }
            configs.add(new ApiCardConfig(
                    cardId,
                    requestBlob,
                    CSVHelpers.extractString("extract_mode", record, ""),
                    CSVHelpers.extractString("extract_expr", record, ""),
                    CSVHelpers.extractString("barcode_type", record, "")));
        }
        return configs;
    }

    public List<AppCardConfig> parseAppConfigs(String data) throws IOException, FormatException, InterruptedException {
        List<AppCardConfig> configs = new ArrayList<>();
        for (CSVRecord record : parseRecords(data, "Issue parsing app card configs")) {
            int cardId = CSVHelpers.extractInt("card_id", record);
            configs.add(new AppCardConfig(cardId, CSVHelpers.extractString("intent_uri", record, "")));
        }
        return configs;
    }

    /**
     * Parse the version number of the import file
     *
     * @param reader the reader containing the import file
     * @return the parsed version number, defaulting to 1 if none is found
     * @throws IOException there was a problem reading the file
     */
    private int parseVersion(BufferedReader reader) throws IOException {
        reader.mark(10); // slightly over the search limit just to be sure
        StringBuilder sb = new StringBuilder();
        int searchLimit = 5; // gives you version numbers up to 99999
        int codePoint;
        // search until the next whitespace, indicating the end of the version
        while (!Character.isWhitespace(codePoint = reader.read())) {
            // we found something that isn't a digit, or we ran out of chars
            if (!Character.isDigit(codePoint) || searchLimit <= 0) {
                reader.reset();
                return 1; // default value
            }
            sb.append((char) codePoint);
            searchLimit--;
        }
        reader.reset();
        if (sb.length() == 0) {
            return 1;
        }
        return Integer.parseInt(sb.toString());
    }

    /**
     * Import a single loyalty card into the database using the given
     * session.
     */
    private LoyaltyCard importLoyaltyCard(CSVRecord record) throws FormatException {
        int id = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.ID, record);

        String store = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.STORE, record, "");
        if (store.isEmpty()) {
            throw new FormatException("No store listed, but is required");
        }

        String note = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.NOTE, record, "");

        Date validFrom = null;
        Long validFromLong;
        try {
            validFromLong = CSVHelpers.extractLong(DBHelper.LoyaltyCardDbIds.VALID_FROM, record);
        } catch (FormatException ignored) {
            validFromLong = null;
        }
        if (validFromLong != null) {
            validFrom = new Date(validFromLong);
        }

        Date expiry = null;
        Long expiryLong;
        try {
            expiryLong = CSVHelpers.extractLong(DBHelper.LoyaltyCardDbIds.EXPIRY, record);
        } catch (FormatException ignored) {
            expiryLong = null;
        }
        if (expiryLong != null) {
            expiry = new Date(expiryLong);
        }

        // These fields did not exist in versions 1.8.1 and before
        // We default to 0 so we can still import old backups
        BigDecimal balance = new BigDecimal("0");
        String balanceString = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BALANCE, record, null);
        if (balanceString != null) {
            try {
                balance = new BigDecimal(CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BALANCE, record, null));
            } catch (NumberFormatException ignored) {
            }
        }

        Currency balanceType = null;
        String unparsedBalanceType = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BALANCE_TYPE, record, "");
        if (!unparsedBalanceType.isEmpty()) {
            balanceType = Currency.getInstance(unparsedBalanceType);
        }

        CardKind kind = CardKind.CODE;
        String kindString = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.KIND, record, "");
        if (!kindString.isEmpty()) {
            try {
                kind = CardKind.valueOf(kindString);
            } catch (IllegalArgumentException ignored) {
                kind = CardKind.CODE;
            }
        }

        String cardId = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.CARD_ID, record, "");
        if (cardId.isEmpty() && kind == CardKind.CODE) {
            throw new FormatException("No card ID listed, but is required");
        }

        String barcodeId = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BARCODE_ID, record, "");
        if (barcodeId.isEmpty()) {
            barcodeId = null;
        }

        CatimaBarcode barcodeType = null;
        String unparsedBarcodeType = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BARCODE_TYPE, record, "");
        if (!unparsedBarcodeType.isEmpty()) {
            barcodeType = CatimaBarcode.fromName(unparsedBarcodeType);
        }

        // Barcode encoding information is only supported since Catima 2.41.0, so old exports will lack this field
        // Database migration 19 forcing ISO-8859-1 on all cards, so we should treat imports from old Catima versions the same and force ISO-8859-1 there too
        // This limits the risk of breaking cards when importing an old database backup
        Charset barcodeEncoding = StandardCharsets.ISO_8859_1;
        String unparsedBarcodeEncoding = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.BARCODE_ENCODING, record, "");
        if (!unparsedBarcodeEncoding.isEmpty()) {
            barcodeEncoding = Charset.forName(unparsedBarcodeEncoding);
        }

        Integer headerColor = null;
        try {
            headerColor = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.HEADER_COLOR, record);
        } catch (FormatException ignored) {
        }

        int starStatus = 0;
        try {
            starStatus = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.STAR_STATUS, record);
        } catch (FormatException _e) {
            // This field did not exist in versions 0.28 and before
            // We catch this exception so we can still import old backups
        }
        if (starStatus != 1) starStatus = 0;

        int archiveStatus = 0;
        try {
            archiveStatus = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.ARCHIVE_STATUS, record);
        } catch (FormatException _e) {
            // This field did not exist in versions 2.16.3 and before
            // We catch this exception so we can still import old backups
        }
        if (archiveStatus != 1) archiveStatus = 0;

        Long lastUsed = 0L;
        try {
            lastUsed = CSVHelpers.extractLong(DBHelper.LoyaltyCardDbIds.LAST_USED, record);
        } catch (FormatException _e) {
            // This field did not exist in versions 2.5.0 and before
            // We catch this exception so we can still import old backups
        }

        int zoomLevel = DBHelper.DEFAULT_ZOOM_LEVEL;
        try {
            zoomLevel = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL, record);
        } catch (FormatException ignored) {
        }
        int zoomLevelWidth = DBHelper.DEFAULT_ZOOM_LEVEL_WIDTH;
        try {
            zoomLevelWidth = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL_WIDTH, record);
        } catch (FormatException ignored) {
        }
        String icon = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIds.ICON, record, "");
        if (icon.isEmpty()) {
            icon = null;
        }

        LoyaltyCard card = new LoyaltyCard(
                id,
                store,
                note,
                validFrom,
                expiry,
                balance,
                balanceType,
                cardId,
                barcodeId,
                barcodeType,
                barcodeEncoding,
                headerColor,
                starStatus,
                lastUsed,
                zoomLevel,
                zoomLevelWidth,
                archiveStatus,
                null,
                null,
                null,
                null,
                null,
                null
        );
        card.kind = kind;
        card.icon = icon;
        return card;
    }

    /**
     * Import a single group into the database using the given
     * session.
     */
    private String importGroup(CSVRecord record) throws FormatException {
        String id = CSVHelpers.extractString(DBHelper.LoyaltyCardDbGroups.ID, record, null);

        if (id == null) {
            throw new FormatException("Group has no ID: " + record);
        }

        return id;
    }

    /**
     * Import a single card to group mapping into the database using the given
     * session.
     */
    private Map.Entry<Integer, String> importCardGroupMapping(CSVRecord record) throws FormatException {
        int cardId = CSVHelpers.extractInt(DBHelper.LoyaltyCardDbIdsGroups.cardID, record);
        String groupId = CSVHelpers.extractString(DBHelper.LoyaltyCardDbIdsGroups.groupID, record, null);

        if (groupId == null) {
            throw new FormatException("Group has no ID: " + record);
        }

        return Map.entry(cardId, groupId);
    }
}
