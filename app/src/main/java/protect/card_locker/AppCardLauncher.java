package protect.card_locker;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class AppCardLauncher {
    private AppCardLauncher() {
    }

    public static void launch(Context context, LoyaltyCard card) {
        if (card == null) {
            return;
        }
        DBHelper dbHelper = new DBHelper(context);
        AppCardConfig config;
        try {
            SQLiteDatabase database = dbHelper.getReadableDatabase();
            config = TypedCardStore.getAppConfig(database, card.id);
        } finally {
            dbHelper.close();
        }
        if (config == null) {
            showAppNotFound(context, card);
            return;
        }
        launch(context, card, config.intentUri);
    }

    public static void launch(Context context, LoyaltyCard card, String uri) {
        try {
            Intent intent = IntentUriCodec.decode(uri);
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException | IllegalArgumentException e) {
            showAppNotFound(context, card);
        }
    }

    private static void showAppNotFound(Context context, LoyaltyCard card) {
        if (context instanceof Activity) {
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.app_not_found_title)
                    .setMessage(R.string.app_not_found_message)
                    .setPositiveButton(R.string.edit, (dialog, which) -> CardRouter.edit(context, card))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } else {
            Toast.makeText(context, R.string.app_not_found_title, Toast.LENGTH_LONG).show();
        }
    }
}
