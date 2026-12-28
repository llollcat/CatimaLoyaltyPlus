package protect.card_locker;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CardIconLoader {
    public interface Callback {
        void onIconLoaded(Bitmap bitmap);
    }

    private static final String TAG = "CardIconLoader";
    private static final int ICON_SIZE = 256;
    private static final int ICON_CACHE_BYTES = 8 * 1024 * 1024;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CardIconLoader");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Integer, String> CARD_URIS = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> REVISIONS = new ConcurrentHashMap<>();
    private static final LruCache<String, Bitmap> ICON_CACHE = new LruCache<String, Bitmap>(ICON_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private static final Set<String> MISSING_URIS = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Set<Integer> LOADING = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Map<Integer, List<Callback>> WAITERS = new ConcurrentHashMap<>();

    private CardIconLoader() {
    }

    public static void invalidate(int cardId) {
        String oldUri = CARD_URIS.remove(cardId);
        if (oldUri != null && !oldUri.isEmpty()) {
            ICON_CACHE.remove(oldUri);
        }
        REVISIONS.merge(cardId, 1, Integer::sum);
        WAITERS.remove(cardId);
        LOADING.remove(cardId);
    }

    public static void evict(int cardId) {
        invalidate(cardId);
        REVISIONS.remove(cardId);
    }

    @Nullable
    public static Bitmap getCachedIcon(Context context, @Nullable LoyaltyCard card) {
        if (card == null || card.kind != CardKind.APP) {
            return null;
        }
        String uri = CARD_URIS.get(card.id);
        if (uri == null || uri.isEmpty()) {
            return null;
        }
        return ICON_CACHE.get(uri);
    }

    public static boolean isKnownMissing(@Nullable LoyaltyCard card) {
        if (card == null || card.kind != CardKind.APP) {
            return true;
        }
        String uri = CARD_URIS.get(card.id);
        if (uri == null) {
            return false;
        }
        return uri.isEmpty() || MISSING_URIS.contains(uri);
    }

    public static void requestIcon(Context context, @Nullable LoyaltyCard card, @Nullable Callback callback) {
        if (card == null || card.kind != CardKind.APP) {
            return;
        }
        Bitmap cached = getCachedIcon(context, card);
        if (cached != null) {
            if (callback != null) {
                callback.onIconLoaded(cached);
            }
            return;
        }
        String knownUri = CARD_URIS.get(card.id);
        if (knownUri != null) {
            boolean missing = knownUri.isEmpty() || MISSING_URIS.contains(knownUri);
            if (!missing) {
                return;
            }
            CARD_URIS.remove(card.id);
            MISSING_URIS.remove(knownUri);
        }
        if (callback != null) {
            WAITERS.computeIfAbsent(card.id, ignored -> new CopyOnWriteArrayList<>()).add(callback);
        }
        if (!LOADING.add(card.id)) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final int cardId = card.id;
        final int revision = REVISIONS.getOrDefault(cardId, 0);
        EXECUTOR.execute(() -> loadInBackground(appContext, cardId, revision));
    }

    private static void loadInBackground(Context context, int cardId, int revision) {
        String uri = null;
        Bitmap bitmap = null;
        try {
            DBHelper dbHelper = new DBHelper(context);
            try {
                SQLiteDatabase database = dbHelper.getReadableDatabase();
                AppCardConfig config = TypedCardStore.getAppConfig(database, cardId);
                if (config != null) {
                    uri = config.intentUri;
                }
            } finally {
                dbHelper.close();
            }
            if (uri != null && !uri.isEmpty()) {
                Bitmap cached = ICON_CACHE.get(uri);
                if (cached != null) {
                    bitmap = cached;
                } else if (!MISSING_URIS.contains(uri)) {
                    bitmap = resolveFromPackageManager(context, uri);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not load app icon for card " + cardId, e);
            bitmap = null;
        }

        String finalUri = uri == null ? "" : uri;
        boolean sameRevision = REVISIONS.getOrDefault(cardId, 0) == revision;
        if (!sameRevision) {
            return;
        }
        CARD_URIS.put(cardId, finalUri);
        if (!finalUri.isEmpty()) {
            if (bitmap != null) {
                ICON_CACHE.put(finalUri, bitmap);
            } else {
                MISSING_URIS.add(finalUri);
            }
        }
        LOADING.remove(cardId);
        List<Callback> callbacks = WAITERS.remove(cardId);
        if (bitmap != null && callbacks != null) {
            final Bitmap loaded = bitmap;
            MAIN.post(() -> {
                for (Callback callback : callbacks) {
                    callback.onIconLoaded(loaded);
                }
            });
        }
    }

    @Nullable
    private static Bitmap resolveFromPackageManager(Context context, String uri) {
        try {
            Intent intent = IntentUriCodec.decode(uri);
            PackageManager packageManager = context.getPackageManager();
            ResolveInfo resolveInfo = packageManager.resolveActivity(intent, 0);
            if (resolveInfo == null || resolveInfo.activityInfo == null) {
                return null;
            }
            Drawable drawable = packageManager.getApplicationIcon(resolveInfo.activityInfo.applicationInfo);
            return drawableToBitmap(drawable);
        } catch (Exception e) {
            Log.w(TAG, "Could not resolve app icon for " + uri, e);
            return null;
        }
    }

    @Nullable
    private static Bitmap drawableToBitmap(@Nullable Drawable drawable) {
        if (drawable == null) {
            return null;
        }
        Bitmap bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, ICON_SIZE, ICON_SIZE);
        drawable.draw(canvas);
        return bitmap;
    }
}
