package com.github.auties00.cobalt.util;

import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

/**
 * Computes the short hash the server uses to name a contact in side-list notifications.
 *
 * <p>The hash is the base64 form of the first three bytes of an MD5 digest, so the server can name a contact without
 * sending the address. Two contacts can share a hash.
 */
@WhatsAppWebModule(moduleName = "WAWebApiContact")
public final class ContactHashes {
    /**
     * The suffix appended to the user before hashing.
     */
    private static final String SALT = "WA_ADD_NOTIF";

    /**
     * The number of digest bytes kept.
     */
    private static final int LENGTH = 3;

    /**
     * Prevents instantiation.
     */
    private ContactHashes() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Computes the hash of a user.
     *
     * @param user the user component of a phone number JID or LID
     * @return the base64-encoded hash
     */
    @WhatsAppWebExport(moduleName = "WAWebApiContact", exports = "getContactHash",
            adaptation = WhatsAppAdaptation.DIRECT)
    public static String compute(String user) {
        try {
            var digest = MessageDigest.getInstance("MD5")
                    .digest((user + SALT).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(Arrays.copyOf(digest, LENGTH));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("MD5 algorithm not available", exception);
        }
    }
}
