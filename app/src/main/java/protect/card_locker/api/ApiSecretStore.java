package protect.card_locker.api;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class ApiSecretStore {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "catima_api_card_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final byte VERSION = 1;
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private ApiSecretStore() {
    }

    public static String encrypt(ApiRequest request) {
        try {
            JSONObject json = request.toJson();
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_LENGTH) {
                throw new IllegalStateException("Unexpected IV length");
            }
            byte[] ciphertext = cipher.doFinal(json.toString().getBytes(StandardCharsets.UTF_8));
            byte[] blob = new byte[1 + IV_LENGTH + ciphertext.length];
            blob[0] = VERSION;
            System.arraycopy(iv, 0, blob, 1, IV_LENGTH);
            System.arraycopy(ciphertext, 0, blob, 1 + IV_LENGTH, ciphertext.length);
            return Base64.encodeToString(blob, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("Could not encrypt API request");
        }
    }

    @Nullable
    public static ApiRequest decrypt(@Nullable String encodedBlob) {
        if (encodedBlob == null || encodedBlob.isEmpty()) {
            return null;
        }
        try {
            byte[] blob = Base64.decode(encodedBlob, Base64.DEFAULT);
            if (blob.length < 1 + IV_LENGTH + 16) {
                return null;
            }
            if (blob[0] != VERSION) {
                return null;
            }
            byte[] iv = Arrays.copyOfRange(blob, 1, 1 + IV_LENGTH);
            byte[] ciphertext = Arrays.copyOfRange(blob, 1 + IV_LENGTH, blob.length);
            SecretKey key = getExistingKey();
            if (key == null) {
                return null;
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);
            JSONObject json = new JSONObject(new String(plaintext, StandardCharsets.UTF_8));
            return ApiRequest.fromJson(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        if (!keyStore.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build();
            generator.init(spec);
            generator.generateKey();
        }
        return getExistingKey();
    }

    @Nullable
    private static SecretKey getExistingKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        if (!keyStore.containsAlias(ALIAS)) {
            return null;
        }
        java.security.Key key = keyStore.getKey(ALIAS, null);
        return key instanceof SecretKey ? (SecretKey) key : null;
    }
}
