package com.github.auties00.cobalt.stream.notification.business;

import com.github.auties00.cobalt.ack.AckSender;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Feeds {@code <notification type="mex">} stanzas shaped like the ones WA Web parses in
 * {@code WAWebHandleMexNotification} (a JSON body whose operation envelope sits under {@code data}) through
 * {@link NotificationMexStreamHandler} and checks the username operations reach the contact store.
 */
@DisplayName("NotificationMexStreamHandler")
class NotificationMexStreamHandlerTest {
    private static final Jid SELF_PN = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid CONTACT_LID = Jid.of("123456789012345@lid");

    private static TestWhatsAppClient client() throws IOException {
        var store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF_PN.user()));
        store.accountStore().setJid(SELF_PN);
        return TestWhatsAppClient.create().withStore(store);
    }

    private static void deliver(TestWhatsAppClient client, String operationName, String json) {
        var handler = new NotificationMexStreamHandler(client, null, new AckSender(client), null, null);
        var update = new StanzaBuilder()
                .description("update")
                .attribute("op_name", operationName)
                .content(json)
                .build();
        var notification = new StanzaBuilder()
                .description("notification")
                .attribute("id", "1234567890")
                .attribute("type", "mex")
                .attribute("from", Jid.of("s.whatsapp.net"))
                .content(update)
                .build();
        handler.handle(notification);
    }

    private static Optional<String> username(TestWhatsAppClient client) {
        return client.store().contactStore().findContactByJid(CONTACT_LID).flatMap(Contact::username);
    }

    @Test
    @DisplayName("UsernameSetNotification writes the username carried under data")
    void usernameSet() throws IOException {
        var client = client();
        deliver(client, "UsernameSetNotification", """
                {"data":{"xwa2_notify_username_on_change":{"username":"alice","lid":"123456789012345@lid"}}}
                """);
        assertEquals(Optional.of("alice"), username(client));
    }

    @Test
    @DisplayName("UsernameDeleteNotification clears the username named under data")
    void usernameDelete() throws IOException {
        var client = client();
        var contact = client.store().contactStore().addNewContact(CONTACT_LID);
        contact.setUsername("alice");
        client.store().contactStore().addContact(contact);
        deliver(client, "UsernameDeleteNotification", """
                {"data":{"xwa2_notify_username_delete":{"lid":"123456789012345@lid","display_name":"Alice"}}}
                """);
        assertEquals(Optional.empty(), username(client));
    }

    @Test
    @DisplayName("AccountSyncUsernameNotification applies username_info carried under data")
    void accountSync() throws IOException {
        var client = client();
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"123456789012345@lid","username_info":{"username":"alice"}}}}
                """);
        assertEquals(Optional.of("alice"), username(client));
    }
}
