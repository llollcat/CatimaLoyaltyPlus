package protect.card_locker;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import java.util.ArrayList;
import java.util.List;

public final class CardTemplates {
    private CardTemplates() {
    }

    public static final class Template {
        @Nullable
        public final String id;
        public final int drawableRes;
        public final String name;

        Template(@Nullable String id, int drawableRes, String name) {
            this.id = id;
            this.drawableRes = drawableRes;
            this.name = name;
        }
    }

    public static List<Template> getTemplates(Context context) {
        Resources resources = context.getResources();
        String[] ids = resources.getStringArray(R.array.card_template_ids);
        String[] names = resources.getStringArray(R.array.card_template_names);
        TypedArray drawables = resources.obtainTypedArray(R.array.card_template_drawables);
        List<Template> templates = new ArrayList<>();
        try {
            for (int i = 0; i < ids.length; i++) {
                int drawableRes = drawables.getResourceId(i, 0);
                if (drawableRes != 0 && i < names.length) {
                    templates.add(new Template(ids[i], drawableRes, names[i]));
                }
            }
        } finally {
            drawables.recycle();
        }
        return templates;
    }

    public static int getDrawableRes(Context context, @Nullable String iconId) {
        if (iconId == null) {
            return 0;
        }
        Resources resources = context.getResources();
        String[] ids = resources.getStringArray(R.array.card_template_ids);
        TypedArray drawables = resources.obtainTypedArray(R.array.card_template_drawables);
        try {
            for (int i = 0; i < ids.length && i < drawables.length(); i++) {
                if (iconId.equals(ids[i])) {
                    return drawables.getResourceId(i, 0);
                }
            }
        } finally {
            drawables.recycle();
        }
        return 0;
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
