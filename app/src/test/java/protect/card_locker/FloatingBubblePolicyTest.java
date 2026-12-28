package protect.card_locker;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class FloatingBubblePolicyTest {
    @Test
    public void showsOnlyOverSelectedApps() {
        Set<String> selected = new HashSet<>();
        selected.add("com.example.shop");
        assertTrue(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.other", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(true, true, true, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.shop", "protect.card_locker", Collections.emptySet()));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, false, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, false,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                null, "protect.card_locker", selected));
    }
}
