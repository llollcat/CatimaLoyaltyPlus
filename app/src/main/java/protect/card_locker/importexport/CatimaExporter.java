package protect.card_locker.importexport;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;

import androidx.annotation.Nullable;

import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import net.lingala.zip4j.util.InternalZipConstants;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import protect.card_locker.ApiCardConfig;
import protect.card_locker.AppCardConfig;
import protect.card_locker.CardKind;
import protect.card_locker.DBHelper;
import protect.card_locker.Group;
import protect.card_locker.ImageLocationType;
import protect.card_locker.LoyaltyCard;
import protect.card_locker.TypedCardStore;
import protect.card_locker.Utils;
import protect.card_locker.WebCardConfig;
import protect.card_locker.api.ApiRequest;
import protect.card_locker.api.ApiSecretStore;
import protect.card_locker.webauth.WebAuthSnapshot;
import protect.card_locker.webauth.WebAuthStore;

/**
 * Class for exporting the database into CSV (Comma Separate Values)
 * format.
 */
public class CatimaExporter implements Exporter {
    @Nullable
    private final Integer onlyCardId;

    public CatimaExporter() {
        this(null);
    }

    public CatimaExporter(@Nullable Integer onlyCardId) {
        this.onlyCardId = onlyCardId;
    }

    public void exportData(Context context, SQLiteDatabase database, OutputStream output, char[] password) throws IOException, InterruptedException {
        int readLen;
        byte[] readBuffer = new byte[InternalZipConstants.BUFF_SIZE];

        ZipOutputStream zipOutputStream;
        if (password != null && password.length > 0) {
            zipOutputStream = new ZipOutputStream(output, password);
        } else {
            zipOutputStream = new ZipOutputStream(output);
        }

        // Generate CSV
        ByteArrayOutputStream catimaOutputStream = new ByteArrayOutputStream();
        OutputStreamWriter catimaOutputStreamWriter = new OutputStreamWriter(catimaOutputStream, StandardCharsets.UTF_8);
        writeCSV(context, database, catimaOutputStreamWriter);

        writeEntry(zipOutputStream, "catima.csv", catimaOutputStream.toByteArray(), password, readBuffer);

        List<LoyaltyCard> cards = loadCards(context, database);
        // Loop over all cards
        for (LoyaltyCard card : cards) {
            // For each image
            for (ImageLocationType imageLocationType : ImageLocationType.values()) {
                Bitmap image = card.getImageForImageLocationType(context, imageLocationType);
                if (image != null) {
                    writeEntry(zipOutputStream, Utils.getCardImageFileName(card.id, imageLocationType),
                            Utils.bitmapToByteArray(image), password, readBuffer);
                }
            }

            WebAuthSnapshot snapshot = WebAuthStore.load(context, card.id);
            if (snapshot != null) {
                try {
                    writeEntry(zipOutputStream, WebAuthStore.exportFileName(card.id),
                            snapshot.toJsonBytes(), password, readBuffer);
                } catch (Exception e) {
                    throw new IOException("Could not export web authorization for card " + card.id, e);
                }
            }
        }

        zipOutputStream.close();
    }

    private void writeEntry(ZipOutputStream zipOutputStream, String fileName, byte[] data,
                            @Nullable char[] password, byte[] readBuffer) throws IOException {
        ZipParameters parameters = createZipParameters(fileName, password);
        zipOutputStream.putNextEntry(parameters);
        try (InputStream input = new ByteArrayInputStream(data)) {
            int readLen;
            while ((readLen = input.read(readBuffer)) != -1) {
                zipOutputStream.write(readBuffer, 0, readLen);
            }
        }
        zipOutputStream.closeEntry();
    }

    private List<LoyaltyCard> loadCards(Context context, SQLiteDatabase database) {
        List<LoyaltyCard> cards = new ArrayList<>();
        if (onlyCardId != null) {
            LoyaltyCard card = DBHelper.getLoyaltyCard(context, database, onlyCardId);
            if (card != null) {
                cards.add(card);
            }
            return cards;
        }
        try (Cursor cursor = DBHelper.getLoyaltyCardCursor(database)) {
            while (cursor.moveToNext()) {
                cards.add(LoyaltyCard.fromCursor(context, cursor));
            }
        }
        return cards;
    }

    private ZipParameters createZipParameters(String fileName, char[] password) {
        ZipParameters zipParameters = new ZipParameters();
        zipParameters.setFileNameInZip(fileName);
        if (password != null && password.length > 0) {
            zipParameters.setEncryptFiles(true);
            zipParameters.setEncryptionMethod(EncryptionMethod.AES);
        }
        return zipParameters;
    }

    private void writeCSV(Context context, SQLiteDatabase database, OutputStreamWriter output) throws IOException, InterruptedException {
        CSVPrinter printer = new CSVPrinter(output, CSVFormat.RFC4180);
        List<LoyaltyCard> cards = loadCards(context, database);
        boolean hasTypedCards = false;
        for (LoyaltyCard card : cards) {
            if (card.kind != CardKind.CODE) {
                hasTypedCards = true;
                break;
            }
        }

        // Print the version
        printer.printRecord(hasTypedCards ? "3" : "2");

        printer.println();

        // Print the header for groups
        printer.printRecord(DBHelper.LoyaltyCardDbGroups.ID);

        Set<String> includedGroupIds = null;
        if (onlyCardId != null) {
            includedGroupIds = new HashSet<>();
            for (LoyaltyCard card : cards) {
                for (Group group : DBHelper.getLoyaltyCardGroups(database, card.id)) {
                    includedGroupIds.add(group._id);
                }
            }
        }

        Cursor groupCursor = DBHelper.getGroupCursor(database);
        while (groupCursor.moveToNext()) {
            Group group = Group.toGroup(groupCursor);
            if (includedGroupIds != null && !includedGroupIds.contains(group._id)) {
                continue;
            }
            printer.printRecord(group._id);
            if (Thread.currentThread().isInterrupted()) {
                groupCursor.close();
                throw new InterruptedException();
            }
        }
        groupCursor.close();

        printer.println();

        // Print the header for cards
        printer.printRecord(DBHelper.LoyaltyCardDbIds.ID,
                DBHelper.LoyaltyCardDbIds.STORE,
                DBHelper.LoyaltyCardDbIds.NOTE,
                DBHelper.LoyaltyCardDbIds.VALID_FROM,
                DBHelper.LoyaltyCardDbIds.EXPIRY,
                DBHelper.LoyaltyCardDbIds.BALANCE,
                DBHelper.LoyaltyCardDbIds.BALANCE_TYPE,
                DBHelper.LoyaltyCardDbIds.CARD_ID,
                DBHelper.LoyaltyCardDbIds.BARCODE_ID,
                DBHelper.LoyaltyCardDbIds.BARCODE_TYPE,
                DBHelper.LoyaltyCardDbIds.BARCODE_ENCODING,
                DBHelper.LoyaltyCardDbIds.HEADER_COLOR,
                DBHelper.LoyaltyCardDbIds.STAR_STATUS,
                DBHelper.LoyaltyCardDbIds.LAST_USED,
                DBHelper.LoyaltyCardDbIds.ARCHIVE_STATUS,
                DBHelper.LoyaltyCardDbIds.KIND,
                DBHelper.LoyaltyCardDbIds.ICON,
                DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL,
                DBHelper.LoyaltyCardDbIds.ZOOM_LEVEL_WIDTH);

        for (LoyaltyCard card : cards) {
            printer.printRecord(card.id,
                    card.store,
                    card.note,
                    card.validFrom != null ? card.validFrom.getTime() : "",
                    card.expiry != null ? card.expiry.getTime() : "",
                    card.balance,
                    card.balanceType,
                    card.cardId,
                    card.barcodeId,
                    card.barcodeType != null ? card.barcodeType.name() : "",
                    card.barcodeEncoding.name(),
                    card.headerColor,
                    card.starStatus,
                    card.lastUsed,
                    card.archiveStatus,
                    card.kind.name(),
                    card.icon != null ? card.icon : "",
                    card.zoomLevel,
                    card.zoomLevelWidth);

            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
        }

        printer.println();

        // Print the header for card group mappings
        printer.printRecord(DBHelper.LoyaltyCardDbIdsGroups.cardID,
                DBHelper.LoyaltyCardDbIdsGroups.groupID);

        for (LoyaltyCard card : cards) {
            for (Group group : DBHelper.getLoyaltyCardGroups(database, card.id)) {
                printer.printRecord(card.id, group._id);
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
        }

        printer.println();

        if (!hasTypedCards) {
            printer.close();
            return;
        }

        // Web card configs
        printer.printRecord("card_id", "start_url", "entry_url", "keep_selectors", "block_selectors", "stop_selectors");
        for (LoyaltyCard card : cards) {
            if (card.kind != CardKind.WEB) {
                continue;
            }
            WebCardConfig config = TypedCardStore.getWebConfig(database, card.id);
            if (config == null) {
                continue;
            }
            printer.printRecord(card.id,
                    config.startUrl,
                    config.entryUrl != null ? config.entryUrl : "",
                    WebCardConfig.selectorsToJson(config.keepSelectors),
                    WebCardConfig.selectorsToJson(config.blockSelectors),
                    WebCardConfig.selectorsToJson(config.stopSelectors));
        }

        printer.println();

        // API card configs
        printer.printRecord("card_id", "request_blob", "request_json", "extract_mode", "extract_expr", "barcode_type");
        for (LoyaltyCard card : cards) {
            if (card.kind != CardKind.API) {
                continue;
            }
            ApiCardConfig config = TypedCardStore.getApiConfig(database, card.id);
            if (config == null) {
                continue;
            }
            String requestJson = "";
            ApiRequest request = ApiSecretStore.decrypt(config.requestBlob, config.cardId);
            if (request != null) {
                try {
                    requestJson = request.toJson().toString();
                } catch (Exception ignored) {
                    requestJson = "";
                }
            }
            printer.printRecord(card.id,
                    config.requestBlob,
                    requestJson,
                    config.extractMode,
                    config.extractExpr,
                    config.barcodeType);
        }

        printer.println();

        // App card configs
        printer.printRecord("card_id", "intent_uri");
        for (LoyaltyCard card : cards) {
            if (card.kind != CardKind.APP) {
                continue;
            }
            AppCardConfig config = TypedCardStore.getAppConfig(database, card.id);
            if (config == null) {
                continue;
            }
            printer.printRecord(card.id, config.intentUri);
        }

        printer.close();
    }
}
