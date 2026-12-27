package protect.card_locker;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;

import com.google.zxing.BarcodeFormat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;

@RunWith(RobolectricTestRunner.class)
public class ShortcutHelperTest {
    private Activity mActivity;
    private SQLiteDatabase mDatabase;
    private int id1;
    private int id2;
    private int id3;
    private int id4;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(MainActivity.class).setup().get();
        mDatabase = TestHelpers.getEmptyDb(mActivity).getWritableDatabase();

        long now = System.currentTimeMillis();
        id1 = (int) DBHelper.insertLoyaltyCard(mDatabase, mActivity, "store1", "note1", null, null, new BigDecimal("0"), null, "cardId1", null, CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1, Color.BLACK, 0, now,0);
        id2 = (int) DBHelper.insertLoyaltyCard(mDatabase, mActivity, "store2", "note2", null, null, new BigDecimal("0"), null, "cardId2", null, CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1, Color.BLACK, 0, now + 10,0);
        id3 = (int) DBHelper.insertLoyaltyCard(mDatabase, mActivity, "store3", "note3", null, null, new BigDecimal("0"), null, "cardId3", null, CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1, Color.BLACK, 0, now + 20,0);
        id4 = (int) DBHelper.insertLoyaltyCard(mDatabase, mActivity, "store4", "note4", null, null, new BigDecimal("0"), null, "cardId4", null, CatimaBarcode.fromBarcode(BarcodeFormat.UPC_A), StandardCharsets.ISO_8859_1, Color.BLACK, 0, now + 30,0);

        ShortcutHelper.maxShortcuts = 3;
    }

    private Integer[] getShortcutIds(Context context) {
        return ShortcutManagerCompat.getDynamicShortcuts(context)
                .stream()
                .sorted(Comparator.comparingInt(ShortcutInfoCompat::getRank))
                .map(shortcut -> Integer.parseInt(shortcut.getId()))
                .toArray(Integer[]::new);
    }

    @Test
    public void onArchiveUnarchive() {
        ActivityController activityController = Robolectric.buildActivity(MainActivity.class).create();

        Activity mainActivity = (Activity) activityController.get();

        activityController.pause();
        activityController.resume();

        assertEquals(3, ShortcutManagerCompat.getDynamicShortcuts(mainActivity).stream().count());

        Integer[] ids = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id4, id3, id2}, ids);

        DBHelper.updateLoyaltyCardArchiveStatus(mDatabase, mActivity, id4, 1);

        activityController.pause();
        activityController.resume();

        Integer[] idsAfterArchive = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id3, id2, id1}, idsAfterArchive);

        DBHelper.updateLoyaltyCardArchiveStatus(mDatabase, mActivity, id4, 0);

        activityController.pause();
        activityController.resume();

        Integer[] idsAfterUnarchive = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id4, id3, id2}, idsAfterUnarchive);
    }

    @Test
    public void allCardKindsAreIncludedInShortcuts() {
        LoyaltyCard webCard = new LoyaltyCard();
        webCard.store = "web";
        webCard.note = "";
        webCard.balance = BigDecimal.ZERO;
        webCard.barcodeEncoding = StandardCharsets.ISO_8859_1;
        webCard.headerColor = Color.BLACK;
        int webId = (int) TypedCardStore.insertWebCard(mDatabase, mActivity, webCard,
                new WebCardConfig(0, "https://example.com", null, Collections.emptyList(), Collections.emptyList()));

        LoyaltyCard apiCard = new LoyaltyCard();
        apiCard.store = "api";
        apiCard.note = "";
        apiCard.balance = BigDecimal.ZERO;
        apiCard.barcodeEncoding = StandardCharsets.ISO_8859_1;
        apiCard.headerColor = Color.BLACK;
        int apiId = (int) TypedCardStore.insertApiCard(mDatabase, mActivity, apiCard,
                new ApiCardConfig(0, "blob", "RAW", "", "UPC_A"));

        LoyaltyCard appCard = new LoyaltyCard();
        appCard.store = "app";
        appCard.note = "";
        appCard.balance = BigDecimal.ZERO;
        appCard.barcodeEncoding = StandardCharsets.ISO_8859_1;
        appCard.headerColor = Color.BLACK;
        int appId = (int) TypedCardStore.insertAppCard(mDatabase, mActivity, appCard,
                new AppCardConfig(0, "intent:#Intent;action=android.intent.action.MAIN;end"));

        ShortcutHelper.maxShortcuts = 7;
        ActivityController activityController = Robolectric.buildActivity(MainActivity.class).create();
        Activity mainActivity = (Activity) activityController.get();
        activityController.pause();
        activityController.resume();

        Integer[] ids = getShortcutIds(mainActivity);
        assertEquals(7, ids.length);
        assertTrue(Arrays.asList(ids).containsAll(Arrays.asList(id1, id2, id3, id4, webId, apiId, appId)));
    }

    @Test
    public void onAddRemoveFavorite() {
        ActivityController activityController = Robolectric.buildActivity(MainActivity.class).create();

        Activity mainActivity = (Activity) activityController.get();

        activityController.pause();
        activityController.resume();

        assertEquals(3, ShortcutManagerCompat.getDynamicShortcuts(mainActivity).stream().count());

        Integer[] ids = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id4, id3, id2}, ids);

        DBHelper.updateLoyaltyCardStarStatus(mDatabase, mActivity, id1, 1);

        activityController.pause();
        activityController.resume();

        Integer[] idsAfterFav = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id1, id4, id3}, idsAfterFav);

        DBHelper.updateLoyaltyCardStarStatus(mDatabase, mActivity, id1, 0);

        activityController.pause();
        activityController.resume();

        Integer[] idsAfterUnfav = getShortcutIds(mainActivity);

        assertArrayEquals(new Integer[] {id4, id3, id2}, idsAfterUnfav);
    }
}
