package com.github.auties00.cobalt.util;

import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.wire.core.jid.Jid;

import java.util.Optional;

/**
 * Writes the usernames the server attaches to stanzas onto the stored contact and its chat.
 *
 * <p>A user is addressed either by LID or by phone number. The two addresses are paired through the LID mapping of the
 * contact store, or through the second address when the stanza carries both, so the username ends up on the one record
 * that represents the user.
 */
@WhatsAppWebModule(moduleName = "WAWebSetUsernameJob")
public final class ContactUsernames {
    /**
     * Prevents instantiation.
     */
    private ContactUsernames() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Stores the username of a user, creating the contact when it does not exist.
     *
     * <p>Nothing happens when the user or the username is missing, when the username is blank or when the user is
     * addressed by neither a phone number nor a LID.
     *
     * @implNote
     * This implementation drops one leading {@code @}, as WA Web does when it reads a username from the wire.
     *
     * @param store    the store to update
     * @param user     the JID of the user, or {@code null}
     * @param paired   the other address of the same user, or {@code null} when the stanza has none
     * @param username the username, or {@code null}
     */
    @WhatsAppWebExport(moduleName = "WAWebSetUsernameJob", exports = "setUsernamesJob",
            adaptation = WhatsAppAdaptation.ADAPTED)
    public static void learn(LinkedWhatsAppStore store, Jid user, Jid paired, String username) {
        if (!isUser(user) || username == null) {
            return;
        }

        var value = username.startsWith("@") ? username.substring(1) : username;
        if (!value.isBlank()) {
            write(store, user.toUserJid(), paired, value);
        }
    }

    /**
     * Removes the stored username of a user.
     *
     * <p>A user without a stored contact is left alone.
     *
     * @param store  the store to update
     * @param user   the JID of the user, or {@code null}
     * @param paired the other address of the same user, or {@code null} when the stanza has none
     */
    @WhatsAppWebExport(moduleName = "WAWebSetUsernameJob", exports = "setUsernamesJob",
            adaptation = WhatsAppAdaptation.ADAPTED)
    public static void forget(LinkedWhatsAppStore store, Jid user, Jid paired) {
        if (isUser(user)) {
            write(store, user.toUserJid(), paired, null);
        }
    }

    /**
     * Returns whether a JID names a person by phone number or LID.
     *
     * @param user the JID to check, or {@code null}
     * @return {@code true} when the JID is a phone number or a LID
     */
    private static boolean isUser(Jid user) {
        return user != null && (user.hasUserServer() || user.hasLidServer());
    }

    /**
     * Writes or clears the username on the contact and on its one-to-one chat.
     *
     * @param store    the store to update
     * @param user     the JID of the user, without a device
     * @param paired   the other address of the same user, or {@code null}
     * @param username the username, or {@code null} to clear it
     */
    private static void write(LinkedWhatsAppStore store, Jid user, Jid paired, String username) {
        var contactStore = store.contactStore();
        var other = user.hasLidServer() ? phoneOf(store, user, paired) : lidOf(store, user, paired);
        var lid = user.hasLidServer() ? user : other;

        var contact = contactStore.findContactByJid(user)
                .or(() -> contactStore.findContactByJid(other))
                .orElse(null);
        if (contact == null && username != null) {
            contact = contactStore.addNewContact(user.hasLidServer() && other != null ? other : user);
        }
        if (contact != null && !Optional.ofNullable(username).equals(contact.username())) {
            if (lid != null) {
                contact.setLid(lid);
            }
            contact.setUsername(username);
            contactStore.addContact(contact);
        }

        store.chatStore()
                .findChatByJid(user)
                .or(() -> store.chatStore().findChatByJid(other))
                .ifPresent(chat -> {
                    if (lid != null) {
                        chat.setLid(lid);
                    }
                    chat.setUsername(username);
                });
    }

    /**
     * Returns the phone number paired with a LID.
     *
     * @param store  the store holding the known pairs
     * @param lid    the LID
     * @param paired the address the stanza paired with the LID, or {@code null}
     * @return the phone number JID without a device, or {@code null} when unknown
     */
    private static Jid phoneOf(LinkedWhatsAppStore store, Jid lid, Jid paired) {
        if (paired != null && paired.hasUserServer()) {
            return paired.toUserJid();
        }
        return store.contactStore().findPhoneByLid(lid).map(Jid::toUserJid).orElse(null);
    }

    /**
     * Returns the LID paired with a phone number.
     *
     * @param store  the store holding the known pairs
     * @param phone  the phone number JID
     * @param paired the address the stanza paired with the phone number, or {@code null}
     * @return the LID without a device, or {@code null} when unknown
     */
    private static Jid lidOf(LinkedWhatsAppStore store, Jid phone, Jid paired) {
        if (paired != null && paired.hasLidServer()) {
            return paired.toUserJid();
        }
        return store.contactStore().findLidByPhone(phone).map(Jid::toUserJid).orElse(null);
    }
}
