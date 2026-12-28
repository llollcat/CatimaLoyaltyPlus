package protect.card_locker.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.LinkedHashMap;

@RunWith(RobolectricTestRunner.class)
public class ApiSecretStoreTest {
    @Test
    public void encryptsAndDecryptsWithCardAad() {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer token");
        ApiRequest request = new ApiRequest("GET", "https://example.com/api", headers, null);

        String blob = ApiSecretStore.encrypt(request, 7);

        ApiRequest decrypted = ApiSecretStore.decrypt(blob, 7);
        assertNotNull(decrypted);
        assertEquals("https://example.com/api", decrypted.url);
        assertEquals("Bearer token", decrypted.headers.get("Authorization"));
        assertNull(ApiSecretStore.decrypt(blob, 8));
    }
}
