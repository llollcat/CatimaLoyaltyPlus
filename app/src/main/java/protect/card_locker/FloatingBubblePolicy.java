package protect.card_locker;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Process;

import androidx.annotation.Nullable;

import java.util.Set;

public final class FloatingBubblePolicy {
    private FloatingBubblePolicy() {
    }

    public static boolean shouldShow(boolean appInForeground, boolean enabled, boolean overlayAllowed,
                                     boolean usageAccessAllowed, @Nullable String foregroundPackage,
                                     String ownPackage, @Nullable Set<String> selectedPackages) {
        if (appInForeground || !enabled || !overlayAllowed || !usageAccessAllowed) {
            return false;
        }
        if (foregroundPackage == null || foregroundPackage.isEmpty()) {
            return false;
        }
        if (foregroundPackage.equals(ownPackage)) {
            return false;
        }
        return selectedPackages != null
                && !selectedPackages.isEmpty()
                && selectedPackages.contains(foregroundPackage);
    }

    public static boolean hasUsageAccess(Context context) {
        try {
            AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) {
                return false;
            }
            int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), context.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isInDismissZone(float centerX, float centerY,
                                          int screenWidth, int screenHeight) {
        if (screenWidth <= 0 || screenHeight <= 0) {
            return false;
        }
        boolean atBottom = centerY >= screenHeight * 0.82f;
        boolean centered = Math.abs(centerX - screenWidth / 2f) <= screenWidth / 6f;
        return atBottom && centered;
    }
}
