package protect.card_locker;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.ArrayList;

import protect.card_locker.cardview.LoyaltyCardViewActivity;

public class CardRouter {
    public static void open(Context context, LoyaltyCard card) {
        open(context, card, null, null);
    }

    public static void open(Context context, LoyaltyCard card, @Nullable ArrayList<Integer> cardList) {
        open(context, card, cardList, null);
    }

    public static void open(Context context, LoyaltyCard card, @Nullable ArrayList<Integer> cardList,
                            @Nullable android.database.sqlite.SQLiteDatabase database) {
        switch (card.kind) {
            case CODE:
                Intent viewIntent = new Intent(context, LoyaltyCardViewActivity.class);
                Bundle viewExtras = new Bundle();
                viewExtras.putInt(LoyaltyCardViewActivity.BUNDLE_ID, card.id);
                if (cardList != null) {
                    viewExtras.putIntegerArrayList(LoyaltyCardViewActivity.BUNDLE_CARDLIST, cardList);
                }
                viewIntent.putExtras(viewExtras);
                startActivity(context, viewIntent);
                break;
            case APP:
                AppCardLauncher.launch(context, card, database);
                break;
            case API:
                Intent apiViewIntent = new Intent(context, ApiCodeActivity.class);
                apiViewIntent.putExtra(ApiCodeActivity.BUNDLE_ID, card.id);
                startActivity(context, apiViewIntent);
                break;
            case WEB:
                Intent webViewIntent = new Intent(context, WebCardActivity.class);
                webViewIntent.putExtra(WebCardActivity.BUNDLE_ID, card.id);
                startActivity(context, webViewIntent);
                break;
        }
    }

    public static void edit(Context context, LoyaltyCard card) {
        switch (card.kind) {
            case CODE:
                Intent editIntent = new Intent(context, LoyaltyCardEditActivity.class);
                Bundle editExtras = new Bundle();
                editExtras.putInt(LoyaltyCardEditActivity.BUNDLE_ID, card.id);
                editExtras.putBoolean(LoyaltyCardEditActivity.BUNDLE_UPDATE, true);
                editIntent.putExtras(editExtras);
                startActivity(context, editIntent);
                break;
            case APP:
                Intent appEditIntent = new Intent(context, AppCardEditActivity.class);
                appEditIntent.putExtra(AppCardEditActivity.BUNDLE_ID, card.id);
                startActivity(context, appEditIntent);
                break;
            case API:
                Intent apiEditIntent = new Intent(context, ApiCardEditActivity.class);
                apiEditIntent.putExtra(ApiCardEditActivity.BUNDLE_ID, card.id);
                startActivity(context, apiEditIntent);
                break;
            case WEB:
                Intent webEditIntent = new Intent(context, WebCardEditActivity.class);
                webEditIntent.putExtra(WebCardEditActivity.BUNDLE_ID, card.id);
                startActivity(context, webEditIntent);
                break;
        }
    }

    static void startActivity(Context context, Intent intent) {
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }
}
