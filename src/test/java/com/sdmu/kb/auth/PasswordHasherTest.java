package com.sdmu.kb.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void hashShouldMatchRawPassword() {
        String stored = hasher.hash("admin123");
        assertTrue(stored.startsWith("pbkdf2$210000$"));
        assertTrue(hasher.matches("admin123", stored));
    }

    @Test
    void wrongPasswordShouldNotMatch() {
        String stored = hasher.hash("admin123");
        assertFalse(hasher.matches("admin124", stored));
        assertFalse(hasher.matches("", stored));
    }

    @Test
    void samePasswordShouldUseDifferentSalt() {
        String first = hasher.hash("123456");
        String second = hasher.hash("123456");
        assertNotEquals(first, second);
        assertTrue(hasher.matches("123456", first));
        assertTrue(hasher.matches("123456", second));
    }

    @Test
    void malformedStoredValueShouldBeRejected() {
        assertFalse(hasher.matches("123456", null));
        assertFalse(hasher.matches(null, "pbkdf2$210000$x$y"));
        assertFalse(hasher.matches("123456", "plain-text-password"));
        assertFalse(hasher.matches("123456", "pbkdf2$not-a-number$c2FsdA==$aGFzaA=="));
    }
}
