package protect.card_locker;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class AppCardLauncher {
    private AppCardLauncher() {
    }

    public static void launch(Context context, LoyaltyCard card) {
        launch(context, card, (SQLiteDatabase) null);
    }

    public static void launch(Context context, LoyaltyCard card, @Nullable SQLiteDatabase database) {
        if (card == null) {
            return;
        }
        AppCardConfig config;
        if (database != null) {
            config = TypedCardStore.getAppConfig(database, card.id);
        } else {
            DBHelper dbHelper = new DBHelper(context);
            try {
                config = TypedCardStore.getAppConfig(dbHelper.getReadableDatabase(), card.id);
            } finally {
                dbHelper.close();
            }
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
            CardRouter.startActivity(context, intent);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            showAppNotFound(context, card);
        } catch (SecurityException e) {
            showLaunchError(context, R.string.app_launch_security_error);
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
            Toast.makeText(context,
                    context.getString(R.string.app_not_found_title) + ": "
                            + context.getString(R.string.app_not_found_message),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static void showLaunchError(Context context, int messageRes) {
        if (context instanceof Activity) {
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.app_launch_failed_title)
                    .setMessage(messageRes)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } else {
            Toast.makeText(context, messageRes, Toast.LENGTH_LONG).show();
        }
    }
}
