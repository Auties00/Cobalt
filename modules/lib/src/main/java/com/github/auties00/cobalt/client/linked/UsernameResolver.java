package com.github.auties00.cobalt.client.linked;

import com.github.auties00.cobalt.exception.linked.WhatsAppLinkedException;
import com.github.auties00.cobalt.exception.linked.WhatsAppServerRuntimeException;
import com.github.auties00.cobalt.exception.linked.WhatsAppUsernameLookupException;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.util.ContactUsernames;
import com.github.auties00.cobalt.wire.linked.contact.UsernameResolution;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncAddressingMode;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncQuery;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncResult;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncUser;
import com.github.auties00.cobalt.wire.stanza.usync.protocol.UsyncBusinessProtocol;
import com.github.auties00.cobalt.wire.stanza.usync.protocol.UsyncContactProtocol;
import com.github.auties00.cobalt.wire.stanza.usync.result.BusinessResult;
import com.github.auties00.cobalt.wire.stanza.usync.result.ContactResult;
import com.github.auties00.cobalt.wire.stanza.usync.result.UsyncProtocolError;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Builds the lookup of an account by username and interprets the answer.
 *
 * <p>The username key is a credential, so it is only written to the request and never appears in a failure message.
 */
@WhatsAppWebModule(moduleName = "WAWebQueryExistsJob")
@WhatsAppWebModule(moduleName = "WAWebUsernameErrorUtils")
@WhatsAppWebModule(moduleName = "WAWebUsernameTypes")
final class UsernameResolver {
    /**
     * The two key formats: four digits, or six uppercase letters and digits.
     */
    private static final Pattern KEY_PATTERN = Pattern.compile("[0-9]{4}|[A-Z0-9]{6}");

    /**
     * Prevents instantiation.
     */
    private UsernameResolver() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Builds the query that looks up a username.
     *
     * @implNote
     * This implementation checks the key against the default value of the {@code username_key_regex} AB prop. A
     * lowercase key is rejected rather than converted, as WA Web does.
     *
     * @param username the username, with or without a leading {@code @}
     * @param key      the username key, or {@code null} to look up without one
     * @return the query to send
     * @throws NullPointerException     if {@code username} is {@code null}
     * @throws IllegalArgumentException if the username is blank or the key has neither accepted format
     */
    @WhatsAppWebExport(moduleName = "WAWebQueryExistsJob", exports = "queryUsernameExists",
            adaptation = WhatsAppAdaptation.ADAPTED)
    @WhatsAppWebExport(moduleName = "WAWebUsernameTypes", exports = "asUsernameKey",
            adaptation = WhatsAppAdaptation.ADAPTED)
    static UsyncQuery query(String username, String key) {
        Objects.requireNonNull(username, "username cannot be null");
        var value = username.startsWith("@") ? username.substring(1) : username;
        if (value.isBlank()) {
            throw new IllegalArgumentException("username cannot be blank");
        }
        if (key != null && !KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("The username key must be 4 digits or 6 uppercase letters and digits");
        }

        var user = UsyncUser.byUsername(value);
        if (key != null) {
            user.withPin(key);
        }
        return UsyncQuery.ofContact(UsyncAddressingMode.LID)
                .withBusinessProtocol()
                .withUser(user);
    }

    /**
     * Interprets the answer to a query built by {@link #query(String, String)} and records what it teaches.
     *
     * <p>When the account is found, its username is stored on the contact, or removed when the server omits it, and
     * the phone number of a business account is paired with its LID.
     *
     * @implNote
     * This implementation also reports an error attached to the single user entry. WA Web only looks at the errors of
     * the whole query and would read such an entry as a missing key.
     *
     * @param store  the store to update
     * @param result the parsed answer
     * @return the outcome of the lookup
     * @throws WhatsAppUsernameLookupException if a limit on key attempts was reached
     * @throws WhatsAppServerRuntimeException  if the server rejected the query for another reason
     */
    @WhatsAppWebExport(moduleName = "WAWebQueryExistsJob", exports = "queryUsernameExists",
            adaptation = WhatsAppAdaptation.ADAPTED)
    static UsernameResolution resolve(LinkedWhatsAppStore store, UsyncResult result) {
        if (result.failed()) {
            var error = result.topLevelError().orElse(null);
            throw error == null
                    ? new WhatsAppServerRuntimeException("Username lookup rejected without an error code")
                    : failure(error.errorCode(), error.errorText());
        }

        var contactError = result.getProtocolError(UsyncContactProtocol.NAME).orElse(null);
        if (contactError != null) {
            throw failure(contactError.errorCode(), contactError.errorText());
        }

        if (result.users().size() != 1) {
            return new UsernameResolution.NotFound();
        }

        var user = result.users().getFirst();
        var contact = switch (user.getProtocolResult(UsyncContactProtocol.NAME).orElse(null)) {
            case ContactResult value -> value;
            case UsyncProtocolError error -> throw failure(error.errorCode(), error.errorText());
            case null, default -> throw new WhatsAppServerRuntimeException("Username lookup returned no contact result");
        };
        if (contact.type().equals("out")) {
            return new UsernameResolution.NotFound();
        }

        var username = contact.username().filter(value -> !value.isBlank()).orElse(null);
        var jid = user.id().orElse(null);
        if (jid == null) {
            return new UsernameResolution.KeyRequired(username);
        }

        var userJid = jid.toUserJid();
        if (userJid.hasLidServer()
                && user.getProtocolResult(UsyncBusinessProtocol.NAME).orElse(null) instanceof BusinessResult business) {
            business.phoneJid().ifPresent(phoneJid -> store.contactStore().registerLidMapping(phoneJid.toUserJid(), userJid));
        }
        if (username != null) {
            ContactUsernames.learn(store, userJid, null, username);
        } else {
            ContactUsernames.forget(store, userJid, null);
        }
        return new UsernameResolution.Found(userJid, username);
    }

    /**
     * Maps an error code of the server to the exception to throw.
     *
     * @param code the error code
     * @param text the error text
     * @return the exception describing the failure
     */
    @WhatsAppWebExport(moduleName = "WAWebUsernameErrorUtils", exports = "WAWebUsernameErrorCodes",
            adaptation = WhatsAppAdaptation.ADAPTED)
    private static WhatsAppLinkedException failure(int code, String text) {
        return switch (code) {
            case WhatsAppUsernameLookupException.RequesterRateLimited.ERROR_CODE ->
                    new WhatsAppUsernameLookupException.RequesterRateLimited();
            case WhatsAppUsernameLookupException.TargetRateLimited.ERROR_CODE ->
                    new WhatsAppUsernameLookupException.TargetRateLimited();
            default -> new WhatsAppServerRuntimeException("Username lookup rejected: code=" + code + ", text=" + text);
        };
    }
}
