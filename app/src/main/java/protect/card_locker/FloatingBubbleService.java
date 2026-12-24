package protect.card_locker;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.util.Collections;
import java.util.Set;

public class FloatingBubbleService extends Service {
    public static final String PREFS_NAME = "floating_icon";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_PACKAGES = "packages";
    public static final String KEY_X = "x";
    public static final String KEY_Y = "y";
    public static final String ACTION_STOP = "protect.card_locker.action.STOP_FLOATING_BUBBLE";

    private static final String CHANNEL_ID = "floating_icon";
    private static final int NOTIFICATION_ID = 0xCA71;
    private static final int BUBBLE_SIZE_DP = 56;
    private static final int BUBBLE_MARGIN_DP = 8;
    private static final long POLL_INTERVAL_MS = 500L;
    private static final long INITIAL_EVENT_WINDOW_MS = 10000L;

    private static FloatingBubbleService instance;
    private static boolean appInForeground;

    private WindowManager windowManager;
    private SharedPreferences prefs;
    private View bubbleView;
    private WindowManager.LayoutParams bubbleParams;
    private Handler pollHandler;
    private Runnable pollRunnable;
    private UsageStatsManager usageStatsManager;
    private String foregroundPackage;
    private long lastEventCheck;
    private int bubbleSizePx;
    private int marginPx;
    private int touchSlop;
    private boolean destroyed;

    public static void setAppInForeground(boolean foreground) {
        appInForeground = foreground;
        FloatingBubbleService service = instance;
        if (service != null && !service.destroyed) {
            service.updateVisibility();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        usageStatsManager = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        computeMetrics();
        createNotificationChannel();
        pollHandler = new Handler(Looper.getMainLooper());
        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (destroyed) {
                    return;
                }
                pollForegroundPackage();
                updateVisibility();
                pollHandler.postDelayed(this, POLL_INTERVAL_MS);
            }
        };
        pollHandler.post(pollRunnable);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            prefs.edit().putBoolean(KEY_ENABLED, false).apply();
            hideBubble();
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }
        prefs.edit().putBoolean(KEY_ENABLED, true).apply();
        try {
            Notification notification = buildNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (RuntimeException e) {
            prefs.edit().putBoolean(KEY_ENABLED, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        updateVisibility();
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (bubbleView == null || bubbleParams == null || windowManager == null) {
            return;
        }
        computeMetrics();
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        bubbleParams.width = bubbleSizePx;
        bubbleParams.height = bubbleSizePx;
        bubbleParams.x = clampX(bubbleParams.x, metrics.widthPixels);
        bubbleParams.y = clampY(bubbleParams.y, metrics.heightPixels);
        try {
            windowManager.updateViewLayout(bubbleView, bubbleParams);
        } catch (RuntimeException e) {
            hideBubble();
        }
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        if (pollHandler != null && pollRunnable != null) {
            pollHandler.removeCallbacks(pollRunnable);
        }
        hideBubble();
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    private void computeMetrics() {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        bubbleSizePx = Math.round(BUBBLE_SIZE_DP * metrics.density);
        marginPx = Math.round(BUBBLE_MARGIN_DP * metrics.density);
    }

    private boolean canDrawOverlays() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    private int defaultY(int screenHeight) {
        return Math.max(0, screenHeight / 3);
    }

    private int rightX(int screenWidth) {
        return Math.max(0, screenWidth - bubbleSizePx - marginPx);
    }

    private int clampX(int x, int screenWidth) {
        int max = Math.max(0, screenWidth - bubbleSizePx);
        return Math.max(0, Math.min(x, max));
    }

    private int clampY(int y, int screenHeight) {
        int max = Math.max(0, screenHeight - bubbleSizePx);
        return Math.max(0, Math.min(y, max));
    }

    private void pollForegroundPackage() {
        long now = System.currentTimeMillis();
        if (usageStatsManager == null || !FloatingBubblePolicy.hasUsageAccess(this)) {
            foregroundPackage = null;
            lastEventCheck = now;
            return;
        }
        long begin = lastEventCheck > 0 ? lastEventCheck : now - INITIAL_EVENT_WINDOW_MS;
        UsageEvents events = usageStatsManager.queryEvents(begin, now);
        if (events != null) {
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    String packageName = event.getPackageName();
                    if (packageName != null && !packageName.isEmpty()) {
                        foregroundPackage = packageName;
                    }
                }
            }
        }
        lastEventCheck = now;
    }

    private void updateVisibility() {
        if (destroyed) {
            return;
        }
        Set<String> selectedPackages = prefs.getStringSet(KEY_PACKAGES, Collections.emptySet());
        boolean show = FloatingBubblePolicy.shouldShow(
                appInForeground,
                prefs.getBoolean(KEY_ENABLED, false),
                canDrawOverlays(),
                FloatingBubblePolicy.hasUsageAccess(this),
                foregroundPackage,
                getPackageName(),
                selectedPackages);
        if (show) {
            showBubble();
        } else {
            hideBubble();
        }
    }

    private void showBubble() {
        if (bubbleView != null || windowManager == null || !canDrawOverlays()) {
            return;
        }
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenWidth = metrics.widthPixels;
        int screenHeight = metrics.heightPixels;

        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(0xFFFFFFFF);
        background.setStroke(Math.max(1, Math.round(metrics.density)), 0xFFE0E0E0);

        FrameLayout container = new FrameLayout(this);
        container.setBackground(background);
        container.setElevation(Math.round(4 * metrics.density));
        container.setContentDescription(getString(R.string.floating_icon_service_label));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int iconPadding = Math.round(8 * metrics.density);
        icon.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
        container.addView(icon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        final WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.width = bubbleSizePx;
        params.height = bubbleSizePx;
        params.type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        params.format = PixelFormat.TRANSLUCENT;
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = clampX(prefs.getInt(KEY_X, rightX(screenWidth)), screenWidth);
        params.y = clampY(prefs.getInt(KEY_Y, defaultY(screenHeight)), screenHeight);

        container.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX;
            private float downRawY;
            private int downParamsX;
            private int downParamsY;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        downParamsX = params.x;
                        downParamsY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float deltaX = event.getRawX() - downRawX;
                        float deltaY = event.getRawY() - downRawY;
                        if (!dragging && Math.hypot(deltaX, deltaY) > touchSlop) {
                            dragging = true;
                        }
                        if (dragging) {
                            int newX = clampX((int) (downParamsX + deltaX), displayMetrics.widthPixels);
                            int newY = clampY((int) (downParamsY + deltaY), displayMetrics.heightPixels);
                            if (newX != params.x || newY != params.y) {
                                params.x = newX;
                                params.y = newY;
                                try {
                                    windowManager.updateViewLayout(view, params);
                                } catch (RuntimeException ignored) {
                                    // View was likely detached already.
                                }
                            }
                            boolean overDismissZone = FloatingBubblePolicy.isInDismissZone(
                                    params.x + bubbleSizePx / 2f,
                                    params.y + bubbleSizePx / 2f,
                                    displayMetrics.widthPixels,
                                    displayMetrics.heightPixels);
                            view.setAlpha(overDismissZone ? 0.4f : 1f);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragging) {
                            if (FloatingBubblePolicy.isInDismissZone(
                                    params.x + bubbleSizePx / 2f,
                                    params.y + bubbleSizePx / 2f,
                                    displayMetrics.widthPixels,
                                    displayMetrics.heightPixels)) {
                                dismissBubble();
                            } else {
                                prefs.edit()
                                        .putInt(KEY_X, params.x)
                                        .putInt(KEY_Y, params.y)
                                        .apply();
                                view.setAlpha(1f);
                            }
                        } else {
                            openCatima();
                            hideBubble();
                        }
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        dragging = false;
                        view.setAlpha(1f);
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            windowManager.addView(container, params);
            bubbleView = container;
            bubbleParams = params;
        } catch (RuntimeException e) {
            bubbleView = null;
            bubbleParams = null;
            prefs.edit().putBoolean(KEY_ENABLED, false).apply();
            stopSelf();
        }
    }

    private void hideBubble() {
        if (bubbleView != null && windowManager != null) {
            try {
                windowManager.removeView(bubbleView);
            } catch (RuntimeException ignored) {
                // View was already removed.
            }
        }
        bubbleView = null;
        bubbleParams = null;
    }

    private void dismissBubble() {
        prefs.edit().putBoolean(KEY_ENABLED, false).apply();
        hideBubble();
        stopForegroundCompat();
        Toast.makeText(getApplicationContext(), R.string.floating_icon_removed,
                Toast.LENGTH_SHORT).show();
        stopSelf();
    }

    private void openCatima() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            updateVisibility();
        }
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.floating_icon_notification_channel),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.floating_icon_service_description));
            manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, openIntent, pendingIntentFlags());
        Intent stopIntent = new Intent(this, FloatingBubbleService.class)
                .setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 1, stopIntent, pendingIntentFlags());
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_catima)
                .setContentTitle(getString(R.string.floating_icon_notification_title))
                .setContentText(getString(R.string.floating_icon_notification_text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(0, getString(R.string.floating_icon_notification_stop),
                        stopPendingIntent)
                .build();
    }

    private static int pendingIntentFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }
}
