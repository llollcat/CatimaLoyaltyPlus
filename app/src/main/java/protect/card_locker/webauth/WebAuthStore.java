package protect.card_locker.webauth;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WebAuthStore {
    private static final String DIRECTORY = "web_auth";
    private static final Pattern EXPORT_FILE = Pattern.compile("^web-auth-(\\d+)\\.json$");

    private WebAuthStore() {
    }

    private static File fileForCard(Context context, int cardId) {
        File directory = new File(context.getApplicationContext().getFilesDir(), DIRECTORY);
        return new File(directory, "card_" + cardId + ".json");
    }

    public static void save(Context context, int cardId, byte[] json) {
        File target = fileForCard(context, cardId);
        File directory = target.getParentFile();
        if (directory == null || (!directory.exists() && !directory.mkdirs())) {
            return;
        }
        File temporary = new File(directory, target.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(json);
            output.flush();
        } catch (IOException e) {
            temporary.delete();
            return;
        }
        if (!temporary.renameTo(target)) {
            target.delete();
            temporary.renameTo(target);
        }
    }

    public static void save(Context context, int cardId, WebAuthSnapshot snapshot) throws WebAuthException {
        save(context, cardId, snapshot.toJsonBytes());
    }

    @Nullable
    public static WebAuthSnapshot load(Context context, int cardId) {
        File file = fileForCard(context, cardId);
        if (!file.isFile() || file.length() > WebAuthCrypto.MAX_FILE_BYTES) {
            return null;
        }
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                if (output.size() > WebAuthCrypto.MAX_FILE_BYTES) {
                    return null;
                }
            }
            return WebAuthSnapshot.parse(output.toByteArray());
        } catch (IOException | WebAuthException e) {
            return null;
        }
    }

    public static void delete(Context context, int cardId) {
        File file = fileForCard(context, cardId);
        if (file.exists()) {
            file.delete();
        }
    }

    public static String exportFileName(int cardId) {
        return "web-auth-" + cardId + ".json";
    }

    @Nullable
    public static Integer cardIdFromExportFileName(String fileName) {
        Matcher matcher = EXPORT_FILE.matcher(fileName);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
