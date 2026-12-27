package protect.card_locker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;

import protect.card_locker.shared.ForegroundColorHelper;

public final class CardIconRenderer {
    public static final int TEMPLATE_BITMAP_SIZE = 512;

    private CardIconRenderer() {
    }

    @Nullable
    public static Bitmap renderIconBitmap(Context context, LoyaltyCard card, @Nullable Bitmap photo,
                                          int size, boolean forShortcut) {
        Bitmap template = renderTemplateBitmap(context, card, size);
        if (template != null) {
            return template;
        }
        if (photo != null) {
            return photo;
        }
        if (card.kind == CardKind.APP) {
            Bitmap appIcon = CardIconLoader.getCachedIcon(context, card);
            if (appIcon != null) {
                return appIcon;
            }
            CardIconLoader.requestIcon(context, card, null);
        }
        if (card.store.isEmpty()) {
            return null;
        }
        LetterBitmap letterBitmap = Utils.generateIcon(context, card.store, card.headerColor, forShortcut);
        return letterBitmap != null ? letterBitmap.getLetterTile() : null;
    }

    @Nullable
    public static Bitmap renderTemplateBitmap(Context context, LoyaltyCard card, int size) {
        Drawable template = CardTemplates.getDrawable(context, card.icon);
        if (template == null) {
            return null;
        }
        int headerColor = Utils.getHeaderColor(context, card);
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, size), Math.max(1, size), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(headerColor);
        int foreground = ForegroundColorHelper.Companion.needsDarkForeground(headerColor) ? Color.BLACK : Color.WHITE;
        Drawable tinted = CardTemplates.getDrawable(context, card.icon, foreground);
        if (tinted != null) {
            template = tinted;
        }
        int inset = Math.round(bitmap.getWidth() * 0.22f);
        template.setBounds(inset, inset, bitmap.getWidth() - inset, bitmap.getHeight() - inset);
        template.draw(canvas);
        return bitmap;
    }
}
