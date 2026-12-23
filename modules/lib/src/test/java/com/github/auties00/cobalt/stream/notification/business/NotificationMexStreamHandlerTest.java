package com.github.auties00.cobalt.stream.notification.business;

import com.github.auties00.cobalt.ack.AckSender;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.util.ContactHashes;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import com.github.auties00.cobalt.wire.linked.contact.UsernameState;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncQuery;
import com.github.auties00.cobalt.wire.stanza.usync.UsyncResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Feeds {@code <notification type="mex">} stanzas shaped like the ones WA Web parses in
 * {@code WAWebHandleMexNotification} (a JSON body whose operation envelope sits under {@code data}) through
 * {@link NotificationMexStreamHandler} and checks the username operations reach the contact store.
 */
@DisplayName("NotificationMexStreamHandler")
class NotificationMexStreamHandlerTest {
    private static final Jid SELF_PN = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid SELF_LID = Jid.of("999999999999999@lid");
    private static final Jid CONTACT_LID = Jid.of("123456789012345@lid");

    private static TestWhatsAppClient client() throws IOException {
        var store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF_PN.user()));
        store.accountStore().setJid(SELF_PN);
        store.accountStore().setLid(SELF_LID);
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
    @DisplayName("AccountSyncUsernameNotification updates the account and its contact")
    void accountSync() throws IOException {
        var client = client();
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"999999999999999@lid","username_info":{"username":"alice","state":"ACTIVE","pin":"AB12CD"}}}}
                """);
        var account = client.store().accountStore();
        assertEquals(Optional.of("alice"), account.username());
        assertEquals(Optional.of(UsernameState.ACTIVE), account.usernameState());
        assertEquals(Optional.of(true), account.usernameHasRecoveryPin());
        assertEquals(Optional.of("alice"), client.store().contactStore().findContactByJid(SELF_LID).flatMap(Contact::username));
    }

    @Test
    @DisplayName("AccountSyncUsernameNotification clears a removed username and recovery pin")
    void accountSyncRemoval() throws IOException {
        var client = client();
        var account = client.store().accountStore()
                .setUsername("alice")
                .setUsernameState(UsernameState.ACTIVE)
                .setUsernameHasRecoveryPin(true);
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"999999999999999@lid","username_info":{"username":null,"state":null,"pin":null}}}}
                """);
        assertEquals(Optional.empty(), account.username());
        assertEquals(Optional.empty(), account.usernameState());
        assertEquals(Optional.of(false), account.usernameHasRecoveryPin());
    }

    @Test
    @DisplayName("AccountSyncUsernameNotification leaves the recovery pin flag alone when the pin format is unknown")
    void accountSyncInvalidPin() throws IOException {
        var client = client();
        client.store().accountStore().setUsernameHasRecoveryPin(false);
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"999999999999999@lid","username_info":{"username":"alice","state":"ACTIVE","pin":"ab12cd"}}}}
                """);
        assertEquals(Optional.of(false), client.store().accountStore().usernameHasRecoveryPin());
    }

    @Test
    @DisplayName("AccountSyncUsernameNotification queries the username when it carries none")
    void accountSyncRefresh() throws IOException {
        var client = client().withUsernameHandler(() -> Optional.of("alice"));
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"999999999999999@lid","username_info":null}}}
                """);
        assertEquals(Optional.of("alice"), client.store().contactStore().findContactByJid(SELF_LID).flatMap(Contact::username));
    }

    @Test
    @DisplayName("AccountSyncUsernameNotification for another account is ignored")
    void accountSyncOther() throws IOException {
        var client = client();
        deliver(client, "AccountSyncUsernameNotification", """
                {"data":{"xwa2_notify_wa_user":{"lid_jid":"123456789012345@lid","username_info":{"username":"alice"}}}}
                """);
        assertEquals(Optional.empty(), client.store().accountStore().username());
        assertEquals(Optional.empty(), username(client));
    }

    private static UsyncResult usernameAnswer(UsyncQuery query, String username) {
        assertEquals(Optional.of(CONTACT_LID), query.users().getFirst().id());
        var answer = new StanzaBuilder().description("username");
        if (username != null) {
            answer.content(username);
        }
        var user = new StanzaBuilder().description("user").attribute("jid", CONTACT_LID).content(answer.build()).build();
        var list = new StanzaBuilder().description("list").content(user).build();
        var usync = new StanzaBuilder().description("usync").content(list).build();
        return query.parseResponse(new StanzaBuilder().description("iq").attribute("type", "result").content(usync).build());
    }

    private static void deliverSideSub(TestWhatsAppClient client) {
        deliver(client, "UsernameUpdateNotification", """
                {"data":{"xwa2_notify_username_on_update_side_sub":{"hash":"%s"}}}
                """.formatted(ContactHashes.compute(CONTACT_LID.user())));
    }

    @Test
    @DisplayName("UsernameUpdateNotification queries the username of the contact named by hash")
    void sideSub() throws IOException {
        var client = client().withUsyncHandler(query -> usernameAnswer(query, "alice"));
        var phone = Jid.of("15550001111@s.whatsapp.net");
        client.store().contactStore().addNewContact(phone);
        client.store().contactStore().registerLidMapping(phone, CONTACT_LID);
        deliverSideSub(client);
        assertEquals(Optional.of("alice"), username(client));
        assertEquals(Optional.empty(), client.store().contactStore().findContactByJid(phone).flatMap(Contact::chosenName));
    }

    @Test
    @DisplayName("UsernameUpdateNotification clears the username the server no longer reports")
    void sideSubRemoval() throws IOException {
        var client = client().withUsyncHandler(query -> usernameAnswer(query, null));
        client.store().contactStore().addNewContact(CONTACT_LID).setUsername("alice");
        deliverSideSub(client);
        assertEquals(Optional.empty(), username(client));
    }

    @Test
    @DisplayName("UsernameUpdateNotification keeps the username when the query fails")
    void sideSubFailure() throws IOException {
        var client = client().withUsyncHandler(_ -> {
            throw new IllegalStateException("closed");
        });
        client.store().contactStore().addNewContact(CONTACT_LID).setUsername("alice");
        deliverSideSub(client);
        assertEquals(Optional.of("alice"), username(client));
    }

    @Test
    @DisplayName("UsernameUpdateNotification skips address book contacts")
    void sideSubAddressBook() throws IOException {
        var queries = new AtomicInteger();
        var client = client().withUsyncHandler(query -> {
            queries.incrementAndGet();
            return usernameAnswer(query, "alice");
        });
        client.store().contactStore().addNewContact(CONTACT_LID).setFullName("Alice");
        deliverSideSub(client);
        assertEquals(0, queries.get());
    }
}
