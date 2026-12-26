package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.Intent;
import android.view.View;

import com.google.android.material.tabs.TabLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class TypedCardEditActivityTest {
    @Test
    public void allTypedEditorsExposeUnifiedCardOptionsPhotosLayout() {
        Context context = RuntimeEnvironment.getApplication();
        List<Class<? extends TypedCardEditActivity>> editors = Arrays.asList(
                AppCardEditActivity.class,
                ApiCardEditActivity.class,
                WebCardEditActivity.class);

        for (Class<? extends TypedCardEditActivity> editor : editors) {
            TypedCardEditActivity activity = Robolectric
                    .buildActivity(editor, new Intent(context, editor))
                    .setup()
                    .get();
            TabLayout tabs = activity.findViewById(R.id.tabs);
            assertNotNull(tabs);
            assertEquals(3, tabs.getTabCount());
            assertNotNull(activity.findViewById(R.id.storeNameEdit));
            assertNotNull(activity.findViewById(R.id.cardNumberEdit));
            assertNotNull(activity.findViewById(R.id.noteEdit));
            assertNotNull(activity.findViewById(R.id.photoEditor));
            assertNotNull(activity.findViewById(R.id.thumbnailHolder));
            assertNotNull(activity.findViewById(R.id.thumbnail));
            assertNotNull(activity.findViewById(R.id.frontImageHolder));
            assertNotNull(activity.findViewById(R.id.frontImage));
            assertNotNull(activity.findViewById(R.id.backImageHolder));
            assertNotNull(activity.findViewById(R.id.backImage));
            assertEquals(View.VISIBLE, activity.findViewById(R.id.cardPart).getVisibility());
            assertEquals(View.GONE, activity.findViewById(R.id.optionsPart).getVisibility());
            assertEquals(View.GONE, activity.findViewById(R.id.picturesPart).getVisibility());

            tabs.getTabAt(1).select();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.optionsPart).getVisibility());
            tabs.getTabAt(2).select();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.picturesPart).getVisibility());
            activity.finish();
        }
    }
}
