package protect.card_locker.webauth;

import android.os.Build;
import android.util.Base64;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class WebAuthCrypto {
    public static final String FORMAT = "catima-auth";
    public static final int VERSION = 1;
    public static final String KDF_SHA256 = "PBKDF2WithHmacSHA256";
    public static final String KDF_SHA1 = "PBKDF2WithHmacSHA1";
    public static final int DEFAULT_ITERATIONS = 200000;
    public static final int MIN_ITERATIONS = 100000;
    public static final int MAX_ITERATIONS = 1000000;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int SALT_BYTES = 16;
    public static final int IV_BYTES = 12;
    public static final int TAG_BITS = 128;
    public static final int KEY_BITS = 256;
    public static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    public static final int MAX_STORAGE_BYTES = 512 * 1024;
    public static final int MAX_SNAPSHOT_BYTES = 1024 * 1024;

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final byte[] AAD = "catima-auth-v1".getBytes(StandardCharsets.UTF_8);

    private WebAuthCrypto() {
    }

    public static String defaultKdf() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? KDF_SHA256 : KDF_SHA1;
    }

    public static boolean isValidPassword(@Nullable String password) {
        return password != null && password.length() >= MIN_PASSWORD_LENGTH;
    }

    public static byte[] encrypt(byte[] plaintext, char[] password) throws WebAuthException {
        if (plaintext == null || password == null || password.length < MIN_PASSWORD_LENGTH) {
            throw new WebAuthException("Invalid encryption input");
        }
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        SecureRandom random = new SecureRandom();
        random.nextBytes(salt);
        random.nextBytes(iv);
        return encryptWithParameters(plaintext, password, defaultKdf(), DEFAULT_ITERATIONS, salt, iv);
    }

    static byte[] encryptWithParameters(byte[] plaintext, char[] password, String kdf,
                                        int iterations, byte[] salt, byte[] iv) throws WebAuthException {
        if (plaintext == null || password == null || password.length < MIN_PASSWORD_LENGTH) {
            throw new WebAuthException("Invalid encryption input");
        }
        if (salt == null || salt.length != SALT_BYTES || iv == null || iv.length != IV_BYTES) {
            throw new WebAuthException("Invalid salt or IV");
        }
        validateEnvelopeParameters(kdf, iterations);
        byte[] key = null;
        try {
            key = deriveKey(password, salt, iterations, kdf);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] ciphertext = cipher.doFinal(plaintext);

            JSONObject envelope = new JSONObject();
            envelope.put("format", FORMAT);
            envelope.put("version", VERSION);
            envelope.put("kdf", kdf);
            envelope.put("iterations", iterations);
            envelope.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
            envelope.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
            envelope.put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP));
            return envelope.toString().getBytes(StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | JSONException e) {
            throw new WebAuthException("Encryption failed");
        } finally {
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
        }
    }

    public static byte[] decrypt(byte[] envelopeBytes, char[] password) throws WebAuthException {
        if (envelopeBytes == null || password == null || password.length < MIN_PASSWORD_LENGTH) {
            throw new WebAuthException("Invalid decryption input");
        }
        if (envelopeBytes.length > MAX_FILE_BYTES) {
            throw new WebAuthException("File too large", true);
        }
        JSONObject envelope;
        try {
            String text = new String(envelopeBytes, StandardCharsets.UTF_8);
            JSONTokener tokener = new JSONTokener(text);
            Object parsed = tokener.nextValue();
            if (!(parsed instanceof JSONObject) || tokener.nextClean() != 0) {
                throw new WebAuthException("Invalid envelope");
            }
            envelope = (JSONObject) parsed;
        } catch (WebAuthException e) {
            throw e;
        } catch (Exception e) {
            throw new WebAuthException("Invalid envelope");
        }

        try {
            if (!FORMAT.equals(envelope.getString("format"))) {
                throw new WebAuthException("Invalid format");
            }
            Object versionValue = envelope.get("version");
            if (!(versionValue instanceof Number)
                    || ((Number) versionValue).longValue() != VERSION
                    || ((Number) versionValue).doubleValue() != (double) VERSION) {
                throw new WebAuthException("Unsupported version");
            }
            String kdf = envelope.getString("kdf");
            validateEnvelopeParameters(kdf, 0);
            Object iterationsValue = envelope.get("iterations");
            if (!(iterationsValue instanceof Number)) {
                throw new WebAuthException("Invalid iterations");
            }
            double iterationsDouble = ((Number) iterationsValue).doubleValue();
            long iterationsLong = ((Number) iterationsValue).longValue();
            if (iterationsDouble != Math.rint(iterationsDouble)
                    || iterationsLong < MIN_ITERATIONS || iterationsLong > MAX_ITERATIONS) {
                throw new WebAuthException("Iterations out of range");
            }
            int iterations = (int) iterationsLong;

            byte[] salt = Base64.decode(envelope.getString("salt"), Base64.DEFAULT);
            byte[] iv = Base64.decode(envelope.getString("iv"), Base64.DEFAULT);
            byte[] ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.DEFAULT);
            if (salt.length != SALT_BYTES || iv.length != IV_BYTES || ciphertext.length < TAG_BITS / 8) {
                throw new WebAuthException("Invalid envelope data");
            }

            byte[] key = null;
            try {
                key = deriveKey(password, salt, iterations, kdf);
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                        new GCMParameterSpec(TAG_BITS, iv));
                cipher.updateAAD(AAD);
                return cipher.doFinal(ciphertext);
            } finally {
                if (key != null) {
                    Arrays.fill(key, (byte) 0);
                }
            }
        } catch (WebAuthException e) {
            throw e;
        } catch (GeneralSecurityException | JSONException | IllegalArgumentException e) {
            throw new WebAuthException("Decryption failed");
        }
    }

    private static void validateEnvelopeParameters(String kdf, int iterations) throws WebAuthException {
        if (!KDF_SHA256.equals(kdf) && !KDF_SHA1.equals(kdf)) {
            throw new WebAuthException("Unsupported KDF");
        }
        if (iterations != 0 && (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS)) {
            throw new WebAuthException("Iterations out of range");
        }
    }

    private static byte[] deriveKey(char[] password, byte[] salt, int iterations, String kdf)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(kdf);
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
