package protect.card_locker.webauth;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.util.Base64;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
public class WebAuthCryptoTest {
    private static final char[] PASSWORD = "correct-horse".toCharArray();
    private static final byte[] SALT = new byte[]{
            1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final byte[] IV = new byte[]{
            21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32};

    @Test
    public void roundTripWithExplicitParameters() throws Exception {
        byte[] plaintext = "{\"origin\":\"https://example.com\"}".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = WebAuthCrypto.encryptWithParameters(
                plaintext, PASSWORD, WebAuthCrypto.KDF_SHA256,
                WebAuthCrypto.MIN_ITERATIONS, SALT, IV);

        String text = new String(encrypted, StandardCharsets.UTF_8);
        JSONObject envelope = new JSONObject(text);
        assertTrue(text.contains("\"format\":\"catima-auth\""));
        assertTrue(text.contains("\"version\":1"));
        assertTrue(text.contains("\"kdf\":\"PBKDF2WithHmacSHA256\""));
        assertTrue(text.contains("\"iterations\":100000"));
        assertFalse(text.contains("example.com"));

        byte[] decrypted = WebAuthCrypto.decrypt(encrypted, PASSWORD);
        assertArrayEquals(plaintext, decrypted);
        assertArrayEquals(SALT, Base64.decode(envelope.getString("salt"), Base64.DEFAULT));
        assertArrayEquals(IV, Base64.decode(envelope.getString("iv"), Base64.DEFAULT));
    }

    @Test
    public void decryptsWithSha1Kdf() throws Exception {
        byte[] plaintext = "legacy-device".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = WebAuthCrypto.encryptWithParameters(
                plaintext, PASSWORD, WebAuthCrypto.KDF_SHA1,
                WebAuthCrypto.MIN_ITERATIONS, SALT, IV);
        assertArrayEquals(plaintext, WebAuthCrypto.decrypt(encrypted, PASSWORD));
    }

    @Test
    public void defaultEncryptUsesValidEnvelope() throws Exception {
        byte[] plaintext = "default-settings".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = WebAuthCrypto.encrypt(plaintext, PASSWORD);
        JSONObject envelope = new JSONObject(new String(encrypted, StandardCharsets.UTF_8));
        assertTrue(envelope.getInt("iterations") >= WebAuthCrypto.MIN_ITERATIONS);
        assertTrue(envelope.getInt("iterations") <= WebAuthCrypto.MAX_ITERATIONS);
        assertArrayEquals(plaintext, WebAuthCrypto.decrypt(encrypted, PASSWORD));
    }

    @Test
    public void wrongPasswordFails() throws Exception {
        byte[] encrypted = WebAuthCrypto.encryptWithParameters(
                "secret".getBytes(StandardCharsets.UTF_8), PASSWORD, WebAuthCrypto.KDF_SHA256,
                WebAuthCrypto.MIN_ITERATIONS, SALT, IV);
        try {
            WebAuthCrypto.decrypt(encrypted, "wrong-password".toCharArray());
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }

    @Test
    public void tamperedCiphertextFails() throws Exception {
        byte[] encrypted = WebAuthCrypto.encryptWithParameters(
                "secret".getBytes(StandardCharsets.UTF_8), PASSWORD, WebAuthCrypto.KDF_SHA256,
                WebAuthCrypto.MIN_ITERATIONS, SALT, IV);
        JSONObject envelope = new JSONObject(new String(encrypted, StandardCharsets.UTF_8));
        byte[] ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.DEFAULT);
        ciphertext[0] ^= 1;
        envelope.put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP));
        try {
            WebAuthCrypto.decrypt(envelope.toString().getBytes(StandardCharsets.UTF_8), PASSWORD);
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }

    @Test
    public void rejectsCorruptedEnvelopeAndParameters() throws Exception {
        byte[] valid = WebAuthCrypto.encryptWithParameters(
                "secret".getBytes(StandardCharsets.UTF_8), PASSWORD, WebAuthCrypto.KDF_SHA256,
                WebAuthCrypto.MIN_ITERATIONS, SALT, IV);
        JSONObject base = new JSONObject(new String(valid, StandardCharsets.UTF_8));

        assertDecryptFails("not json".getBytes(StandardCharsets.UTF_8), PASSWORD, false);
        assertDecryptFails(new byte[0], PASSWORD, false);

        JSONObject wrongFormat = new JSONObject(base.toString());
        wrongFormat.put("format", "other");
        assertDecryptFails(wrongFormat.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject wrongVersion = new JSONObject(base.toString());
        wrongVersion.put("version", 2);
        assertDecryptFails(wrongVersion.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject fractionalVersion = new JSONObject(base.toString());
        fractionalVersion.put("version", 1.5);
        assertDecryptFails(fractionalVersion.toString().getBytes(StandardCharsets.UTF_8),
                PASSWORD, false);

        JSONObject wrongKdf = new JSONObject(base.toString());
        wrongKdf.put("kdf", "PBKDF2WithHmacMD5");
        assertDecryptFails(wrongKdf.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject fewIterations = new JSONObject(base.toString());
        fewIterations.put("iterations", WebAuthCrypto.MIN_ITERATIONS - 1);
        assertDecryptFails(fewIterations.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject manyIterations = new JSONObject(base.toString());
        manyIterations.put("iterations", WebAuthCrypto.MAX_ITERATIONS + 1);
        assertDecryptFails(manyIterations.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject fractionalIterations = new JSONObject(base.toString());
        fractionalIterations.put("iterations", WebAuthCrypto.MIN_ITERATIONS + 0.5);
        assertDecryptFails(fractionalIterations.toString().getBytes(StandardCharsets.UTF_8),
                PASSWORD, false);

        JSONObject shortSalt = new JSONObject(base.toString());
        shortSalt.put("salt", Base64.encodeToString(new byte[4], Base64.NO_WRAP));
        assertDecryptFails(shortSalt.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject shortIv = new JSONObject(base.toString());
        shortIv.put("iv", Base64.encodeToString(new byte[4], Base64.NO_WRAP));
        assertDecryptFails(shortIv.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        JSONObject shortCipher = new JSONObject(base.toString());
        shortCipher.put("ciphertext", Base64.encodeToString(new byte[4], Base64.NO_WRAP));
        assertDecryptFails(shortCipher.toString().getBytes(StandardCharsets.UTF_8), PASSWORD, false);

        byte[] trailing = Arrays.copyOf(valid, valid.length + 4);
        trailing[valid.length] = ' ';
        trailing[valid.length + 1] = '{';
        trailing[valid.length + 2] = '}';
        trailing[valid.length + 3] = ' ';
        assertDecryptFails(trailing, PASSWORD, false);
    }

    @Test
    public void rejectsOversizedFileAndShortPasswords() throws Exception {
        byte[] tooLarge = new byte[WebAuthCrypto.MAX_FILE_BYTES + 1];
        try {
            WebAuthCrypto.decrypt(tooLarge, PASSWORD);
            fail("Expected failure");
        } catch (WebAuthException e) {
            assertTrue(e.limitExceeded);
        }

        assertFalse(WebAuthCrypto.isValidPassword(null));
        assertFalse(WebAuthCrypto.isValidPassword("1234567"));
        assertTrue(WebAuthCrypto.isValidPassword("12345678"));
        try {
            WebAuthCrypto.encrypt(new byte[]{1}, "short".toCharArray());
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
        try {
            WebAuthCrypto.encryptWithParameters(new byte[]{1}, "short".toCharArray(),
                    WebAuthCrypto.KDF_SHA256, WebAuthCrypto.MIN_ITERATIONS,
                    SALT, IV);
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }

    private static void assertDecryptFails(byte[] envelope, char[] password, boolean limit)
            throws Exception {
        try {
            WebAuthCrypto.decrypt(envelope, password);
            fail("Expected failure");
        } catch (WebAuthException e) {
            if (limit) {
                assertTrue(e.limitExceeded);
            }
        }
    }

}
