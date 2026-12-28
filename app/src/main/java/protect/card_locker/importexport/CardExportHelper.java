package protect.card_locker.importexport;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import protect.card_locker.DBHelper;

public final class CardExportHelper {
    private static final String TAG = "Catima";
    public static final String EXPORT_MIME_TYPE = "application/zip";

    public interface Callback {
        void onResult(ImportExportResult result);
    }

    private interface ExportTask {
        ImportExportResult run();
    }

    private CardExportHelper() {
    }

    public static String exportFileName(int cardId) {
        return "catima_card_" + cardId + ".zip";
    }

    public static Intent createExportCardDocumentIntent(int cardId) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(EXPORT_MIME_TYPE);
        intent.putExtra(Intent.EXTRA_TITLE, exportFileName(cardId));
        return intent;
    }

    public static ImportExportResult exportCard(Context context, OutputStream output, int cardId) {
        Context appContext = context.getApplicationContext();
        SQLiteDatabase database = new DBHelper(appContext).getWritableDatabase();
        try {
            return MultiFormatExporter.exportCard(
                    appContext, database, output, DataFormat.Catima, null, cardId);
        } finally {
            database.close();
        }
    }

    public static ImportExportResult exportCardToUri(Context context, Uri uri, int cardId) {
        Context appContext = context.getApplicationContext();
        try {
            OutputStream output = appContext.getContentResolver().openOutputStream(uri);
            if (output == null) {
                return new ImportExportResult(ImportExportResultType.GenericFailure, "No output stream");
            }
            try (OutputStream stream = output) {
                return exportCard(appContext, stream, cardId);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to export card", e);
            return new ImportExportResult(ImportExportResultType.GenericFailure, e.toString());
        }
    }

    public static ImportExportResult exportCardToFile(Context context, File file, int cardId) {
        Context appContext = context.getApplicationContext();
        ImportExportResult result;
        try (OutputStream output = new FileOutputStream(file)) {
            result = exportCard(appContext, output, cardId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to export card", e);
            result = new ImportExportResult(ImportExportResultType.GenericFailure, e.toString());
        }
        if (result.resultType() != ImportExportResultType.Success) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        return result;
    }

    public static void exportCardToUriAsync(Context context, Uri uri, int cardId, Callback callback) {
        Context appContext = context.getApplicationContext();
        runAsync(() -> exportCardToUri(appContext, uri, cardId), callback);
    }

    public static void exportCardToFileAsync(Context context, File file, int cardId, Callback callback) {
        Context appContext = context.getApplicationContext();
        runAsync(() -> exportCardToFile(appContext, file, cardId), callback);
    }

    private static void runAsync(ExportTask task, Callback callback) {
        Handler mainHandler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            ImportExportResult result = task.run();
            mainHandler.post(() -> callback.onResult(result));
        }).start();
    }
}
