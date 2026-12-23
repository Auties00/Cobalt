package com.github.auties00.cobalt.util;

import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ContactUsernames")
class ContactUsernamesTest {
    private static final Jid SELF = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid PHONE = Jid.of("15550001111@s.whatsapp.net");
    private static final Jid LID = Jid.of("123456789012345@lid");

    private LinkedWhatsAppStore store;

    @BeforeEach
    void setUp() throws IOException {
        store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF.user()));
        store.accountStore().setJid(SELF);
    }

    private Optional<String> username(Jid jid) {
        return store.contactStore().findContactByJid(jid).flatMap(Contact::username);
    }

    @Test
    @DisplayName("creates the contact of an unknown LID")
    void createsContact() {
        ContactUsernames.learn(store, Jid.of("123456789012345:7@lid"), null, "alice");
        assertEquals(Optional.of("alice"), username(LID));
    }

    @Test
    @DisplayName("writes to the phone number record paired with a LID")
    void pairedRecord() {
        store.contactStore().addNewContact(PHONE);
        store.contactStore().registerLidMapping(PHONE, LID);
        ContactUsernames.learn(store, LID, null, "alice");
        assertEquals(Optional.of("alice"), username(PHONE));
        assertEquals(1, store.contactStore().contacts().stream().filter(contact -> contact.username().isPresent()).count());
    }

    @Test
    @DisplayName("writes to the phone number record named by the stanza when no mapping exists")
    void pairedByStanza() {
        store.contactStore().addNewContact(PHONE);
        ContactUsernames.learn(store, LID, PHONE, "alice");
        assertEquals(Optional.of("alice"), username(PHONE));
        assertEquals(Optional.of("alice"), username(LID));
        ContactUsernames.forget(store, LID, PHONE);
        assertEquals(Optional.empty(), username(PHONE));
    }

    @Test
    @DisplayName("updates and clears the one-to-one chat")
    void chat() {
        var chat = store.chatStore().addNewChat(PHONE);
        store.contactStore().registerLidMapping(PHONE, LID);
        ContactUsernames.learn(store, LID, null, "alice");
        assertEquals(Optional.of("alice"), chat.username());
        ContactUsernames.forget(store, LID, null);
        assertEquals(Optional.empty(), chat.username());
        assertEquals(Optional.empty(), username(LID));
    }

    @Test
    @DisplayName("drops one leading at sign")
    void atSign() {
        ContactUsernames.learn(store, LID, null, "@alice");
        assertEquals(Optional.of("alice"), username(LID));
    }

    @Test
    @DisplayName("ignores blank usernames and JIDs that are not people")
    void ignored() {
        var group = Jid.of("120363000000000000@g.us");
        ContactUsernames.learn(store, LID, null, " ");
        ContactUsernames.learn(store, null, null, "alice");
        ContactUsernames.learn(store, group, null, "alice");
        ContactUsernames.forget(store, LID, null);
        assertTrue(store.contactStore().findContactByJid(LID).isEmpty());
        assertTrue(store.contactStore().findContactByJid(group).isEmpty());
    }
}
