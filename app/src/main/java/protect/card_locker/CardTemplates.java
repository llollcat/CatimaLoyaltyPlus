package protect.card_locker;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import java.util.ArrayList;
import java.util.List;

public final class CardTemplates {
    public static final String TEMPLATE_PREFIX = "template:";

    private CardTemplates() {
    }

    public static final class Template {
        public final String id;
        public final int drawableRes;
        public final String name;

        Template(String id, int drawableRes, String name) {
            this.id = id;
            this.drawableRes = drawableRes;
            this.name = name;
        }
    }

    public static List<Template> getTemplates(Context context) {
        Resources resources = context.getResources();
        String[] ids = resources.getStringArray(R.array.card_template_ids);
        String[] names = resources.getStringArray(R.array.card_template_names);
        List<Template> templates = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            int drawableRes = getDrawableRes(context, ids[i]);
            if (drawableRes != 0 && i < names.length) {
                templates.add(new Template(ids[i], drawableRes, names[i]));
            }
        }
        return templates;
    }

    public static int getDrawableRes(Context context, @Nullable String iconId) {
        if (iconId == null) {
            return 0;
        }
        switch (iconId) {
            case "template:coffee":
                return R.drawable.card_template_coffee;
            case "template:shopping_cart":
                return R.drawable.card_template_shopping_cart;
            case "template:gift":
                return R.drawable.card_template_gift;
            case "template:restaurant":
                return R.drawable.card_template_restaurant;
            case "template:fuel":
                return R.drawable.card_template_fuel;
            case "template:fitness":
                return R.drawable.card_template_fitness;
            case "template:flight":
                return R.drawable.card_template_flight;
            case "template:movie":
                return R.drawable.card_template_movie;
            case "template:hotel":
                return R.drawable.card_template_hotel;
            case "template:pharmacy":
                return R.drawable.card_template_pharmacy;
            case "template:card":
                return R.drawable.card_template_card;
            default:
                return 0;
        }
    }

    public static boolean isValidId(Context context, @Nullable String iconId) {
        return getDrawableRes(context, iconId) != 0;
    }

    @Nullable
    public static Drawable getDrawable(Context context, @Nullable String iconId) {
        return getDrawable(context, iconId, null);
    }

    @Nullable
    public static Drawable getDrawable(Context context, @Nullable String iconId, @Nullable Integer tintColor) {
        int drawableRes = getDrawableRes(context, iconId);
        if (drawableRes == 0) {
            return null;
        }
        Drawable drawable = ContextCompat.getDrawable(context, drawableRes);
        if (drawable == null) {
            return null;
        }
        drawable = DrawableCompat.wrap(drawable.mutate());
        if (tintColor != null) {
            DrawableCompat.setTint(drawable, tintColor);
        }
        return drawable;
    }
}
