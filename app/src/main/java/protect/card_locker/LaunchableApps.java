package protect.card_locker;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class LaunchableApps {
    private LaunchableApps() {
    }

    public static final class Entry {
        public final String packageName;
        public final CharSequence label;
        public final Drawable icon;
        public final ResolveInfo resolveInfo;

        Entry(String packageName, CharSequence label, Drawable icon, ResolveInfo resolveInfo) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.resolveInfo = resolveInfo;
        }
    }

    public static List<Entry> load(Context context) {
        PackageManager packageManager = context.getPackageManager();
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
        launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> activities = packageManager.queryIntentActivities(launcherIntent, 0);
        List<Entry> result = new ArrayList<>();
        Set<String> seenPackages = new HashSet<>();
        for (ResolveInfo info : activities) {
            if (info.activityInfo == null || info.activityInfo.packageName == null) {
                continue;
            }
            String packageName = info.activityInfo.packageName;
            if (!seenPackages.add(packageName)) {
                continue;
            }
            CharSequence label;
            Drawable icon;
            try {
                label = info.loadLabel(packageManager);
                icon = info.loadIcon(packageManager);
            } catch (RuntimeException e) {
                label = packageName;
                icon = packageManager.getDefaultActivityIcon();
            }
            result.add(new Entry(packageName, label != null ? label : packageName, icon, info));
        }
        Collator collator = Collator.getInstance(Locale.getDefault());
        Collections.sort(result, (a, b) -> collator.compare(
                a.label.toString(), b.label.toString()));
        return result;
    }

    public static List<Entry> filter(List<Entry> entries, String query) {
        List<Entry> result = new ArrayList<>();
        String normalized = query == null
                ? "" : query.trim().toLowerCase(Locale.getDefault());
        for (Entry entry : entries) {
            if (normalized.isEmpty()
                    || entry.label.toString().toLowerCase(Locale.getDefault()).contains(normalized)
                    || entry.packageName.toLowerCase(Locale.getDefault()).contains(normalized)) {
                result.add(entry);
            }
        }
        return result;
    }
}
