package com.github.auties00.cobalt.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("ContactHashes")
class ContactHashesTest {
    @Test
    @DisplayName("keeps the first three bytes of the salted MD5 digest")
    void compute() {
        assertEquals("fRXh", ContactHashes.compute("123456789012345"));
    }
}
