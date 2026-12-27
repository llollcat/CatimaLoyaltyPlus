package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.res.TypedArray;
import android.graphics.Color;

import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import protect.card_locker.shared.ForegroundColorHelper;


@RunWith(RobolectricTestRunner.class)
public class UtilsTest {
    /**
     * Ensure all the default card colours use a readable foreground colour.
     */
    @Test
    public void allDefaultCardColoursHaveReadableForegroundTest() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                TypedArray colors = activity.getApplicationContext().getResources().obtainTypedArray(R.array.letter_tile_colors);

                assertTrue(colors.length() >= 6);
                for (int i = 0; i < colors.length(); i++) {
                    // Grab white as fallback so that if the retrieval somehow fails the test is guaranteed to fail because a white background will have black foreground
                    int color = colors.getColor(i, Color.WHITE);
                    int foreground = ForegroundColorHelper.Companion.needsDarkForeground(color) ? Color.BLACK : Color.WHITE;
                    assertTrue(ColorUtils.calculateContrast(color, foreground) >= 4.5);
                }
                colors.recycle();
            });
        }
    }

    @Test
    public void defaultCardColourUsesDeterministicHash() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                int first = LetterBitmap.Companion.getDefaultColor(activity, "Deterministic Store");
                int second = LetterBitmap.Companion.getDefaultColor(activity, "Deterministic Store");
                assertEquals(first, second);
            });
        }
    }
}
