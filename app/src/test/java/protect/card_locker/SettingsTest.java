package protect.card_locker;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import protect.card_locker.preferences.Settings;

@RunWith(RobolectricTestRunner.class)
public class SettingsTest {
    @Test
    public void nfcDefaultOffAndMaxBrightnessDefaultOn() {
        Context context = RuntimeEnvironment.getApplication();
        Settings settings = new Settings(context);
        assertFalse(settings.getDisableNfcWhileViewingCard());
        assertTrue(settings.useMaxBrightnessDisplayingBarcode());
    }
}
