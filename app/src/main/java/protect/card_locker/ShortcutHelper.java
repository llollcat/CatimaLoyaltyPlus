package protect.card_locker;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;

import androidx.annotation.VisibleForTesting;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import org.jetbrains.annotations.NotNull;
import java.util.LinkedList;

import protect.card_locker.shared.ForegroundColorHelper;

public class ShortcutHelper {
    /**
     * This variable controls the maximum number of shortcuts available.
     * It is made public only to make testing easier and should not be
     * manually modified. We use -1 here as a default value to check if
     * the value has been set either manually by the test scenario or
     * automatically in the `updateShortcuts` function.
     * Its actual value will be set based on the maximum amount of shortcuts
     * declared by the launcher via `getMaxShortcutCountPerActivity`.
     */
    @VisibleForTesting
    public static int maxShortcuts = -1;

    // https://developer.android.com/reference/android/graphics/drawable/AdaptiveIconDrawable.html
    private static final int ADAPTIVE_BITMAP_SCALE = 1;
    private static final int ADAPTIVE_BITMAP_SIZE = 108 * ADAPTIVE_BITMAP_SCALE;
    private static final int ADAPTIVE_BITMAP_VISIBLE_SIZE = 72 * ADAPTIVE_BITMAP_SCALE;
    private static final int ADAPTIVE_BITMAP_IMAGE_SIZE = ADAPTIVE_BITMAP_VISIBLE_SIZE + 5 * ADAPTIVE_BITMAP_SCALE;

    /**
     * Update the dynamic shortcut list with the most recently viewed cards
     * based on the lastUsed field. Archived cards are excluded from the shortcuts
     * list. The list keeps at most maxShortcuts number of elements.
     */
    public static void updateShortcuts(Context context) {
        if (maxShortcuts == -1) {
            maxShortcuts = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context);
        }
        LinkedList<ShortcutInfoCompat> finalList = new LinkedList<>();
        DBHelper dbHelper = new DBHelper(context);
        SQLiteDatabase database = dbHelper.getReadableDatabase();
        try (Cursor loyaltyCardCursor = DBHelper.getLoyaltyCardCursor(
                database,
                "",
                null,
                DBHelper.LoyaltyCardOrder.LastUsed,
                DBHelper.LoyaltyCardOrderDirection.Ascending,
                DBHelper.LoyaltyCardArchiveFilter.Unarchived,
                null
        )) {
            int rank = 0;

            while (rank < maxShortcuts && loyaltyCardCursor.moveToNext()) {
                int id = loyaltyCardCursor.getInt(loyaltyCardCursor.getColumnIndexOrThrow(DBHelper.LoyaltyCardDbIds.ID));
                LoyaltyCard loyaltyCard = DBHelper.getLoyaltyCard(context, database, id);

                ShortcutInfoCompat updatedShortcut = createShortcutBuilder(context, loyaltyCard)
                        .setRank(rank)
                        .build();

                finalList.addLast(updatedShortcut);
                rank++;
            }
        } finally {
            dbHelper.close();
        }

        ShortcutManagerCompat.setDynamicShortcuts(context, finalList);
    }

    static @NotNull
    Bitmap createAdaptiveBitmap(@NotNull Bitmap in, int paddingColor) {
        Bitmap ret = Bitmap.createBitmap(ADAPTIVE_BITMAP_SIZE, ADAPTIVE_BITMAP_SIZE, Bitmap.Config.ARGB_8888);
        Canvas output = new Canvas(ret);
        output.drawColor(paddingColor);
        Bitmap resized = Utils.resizeBitmap(in, ADAPTIVE_BITMAP_IMAGE_SIZE);
        output.drawBitmap(resized, (ADAPTIVE_BITMAP_SIZE - resized.getWidth()) / 2f, (ADAPTIVE_BITMAP_SIZE - resized.getHeight()) / 2f, null);
        return ret;
    }

    static ShortcutInfoCompat.Builder createShortcutBuilder(Context context, LoyaltyCard loyaltyCard) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.setAction(Intent.ACTION_MAIN);
        // Prevent instances of the view activity from piling up; if one exists let this
        // one replace it.
        intent.setFlags(intent.getFlags() | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra(MainActivity.EXTRA_OPEN_CARD_ID, loyaltyCard.id);

        int headerColor = Utils.getHeaderColor(context, loyaltyCard);
        int paddingColor = ForegroundColorHelper.Companion.needsDarkForeground(headerColor) ? Color.BLACK : Color.WHITE;
        Bitmap iconBitmap = CardIconRenderer.renderTemplateBitmap(context, loyaltyCard,
                CardIconRenderer.TEMPLATE_BITMAP_SIZE);
        if (iconBitmap != null) {
            iconBitmap = createAdaptiveBitmap(iconBitmap, headerColor);
        }
        if (iconBitmap == null) {
            Bitmap photoBitmap = loyaltyCard.getImageThumbnail(context);
            if (photoBitmap != null) {
                iconBitmap = createAdaptiveBitmap(photoBitmap, paddingColor);
            }
        }
        if (iconBitmap == null && loyaltyCard.kind == CardKind.APP) {
            Bitmap appIcon = CardIconLoader.getCachedIcon(context, loyaltyCard);
            if (appIcon != null) {
                iconBitmap = createAdaptiveBitmap(appIcon, headerColor);
            } else {
                CardIconLoader.requestIcon(context, loyaltyCard,
                        loaded -> ShortcutHelper.updateShortcuts(context));
            }
        }
        if (iconBitmap == null) {
            LetterBitmap letterBitmap = Utils.generateIcon(context, loyaltyCard, true);
            iconBitmap = letterBitmap != null ? letterBitmap.getLetterTile() : null;
        }

        IconCompat icon = iconBitmap != null ? IconCompat.createWithAdaptiveBitmap(iconBitmap) : null;

        return new ShortcutInfoCompat.Builder(context, Integer.toString(loyaltyCard.id))
                .setShortLabel(loyaltyCard.store)
                .setLongLabel(loyaltyCard.store)
                .setIntent(intent)
                .setIcon(icon);
    }
}