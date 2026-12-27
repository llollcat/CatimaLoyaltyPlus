package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.WindowManager;

import androidx.preference.PreferenceManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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

    @Test
    public void appBrightnessSettingParsesAndApplies() {
        Context context = RuntimeEnvironment.getApplication();
        Settings settings = new Settings(context);
        String key = context.getString(R.string.settings_key_app_brightness);
        assertEquals(1.0f, settings.getAppBrightness(), 0.0001f);

        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(key, "60").commit();
        assertEquals(0.6f, settings.getAppBrightness(), 0.0001f);

        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(key, "5").commit();
        assertEquals(0.1f, settings.getAppBrightness(), 0.0001f);

        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(key, context.getString(R.string.settings_key_app_brightness_system)).commit();
        assertEquals(1.0f, settings.getAppBrightness(), 0.0001f);

        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(key, "bogus").commit();
        assertEquals(1.0f, settings.getAppBrightness(), 0.0001f);

        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(key, "50").commit();
        android.provider.Settings.System.putInt(context.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 0);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Utils.applyMaxBrightness(activity);
        assertEquals(0.5f, activity.getWindow().getAttributes().screenBrightness, 0.0001f);

        android.provider.Settings.System.putInt(context.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 200);
        Utils.applyMaxBrightness(activity);
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                activity.getWindow().getAttributes().screenBrightness, 0.0001f);
    }
}
