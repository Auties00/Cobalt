package com.github.auties00.cobalt.stream.message;

import com.github.auties00.cobalt.ack.AckSender;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.media.MediaConnectionService;
import com.github.auties00.cobalt.message.MessageService;
import com.github.auties00.cobalt.migration.LidMigrationService;
import com.github.auties00.cobalt.props.TestABPropsService;
import com.github.auties00.cobalt.quarantine.QuarantineService;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.sync.SnapshotRecoveryService;
import com.github.auties00.cobalt.sync.WebAppStateService;
import com.github.auties00.cobalt.tos.TosService;
import com.github.auties00.cobalt.util.ContactUsernames;
import com.github.auties00.cobalt.wam.TestWamService;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import com.github.auties00.cobalt.wire.linked.props.ABProp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("MessageStreamHandler usernames")
class MessageStreamHandlerUsernameTest {
    private static final Jid SELF_PN = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid SELF_LID = Jid.of("999999999999999@lid");
    private static final Jid PEER_PN = Jid.of("15550001111@s.whatsapp.net");
    private static final Jid PEER_LID = Jid.of("123456789012345@lid");
    private static final Jid GROUP = Jid.of("120363000000000000@g.us");
    private static final Jid BROADCAST = Jid.of("1700000000@broadcast");
    private static final Jid STATUS = Jid.of("status@broadcast");

    private TestWhatsAppClient client;

    @BeforeEach
    void setUp() throws IOException {
        var store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF_PN.user()));
        store.accountStore().setJid(SELF_PN);
        store.accountStore().setLid(SELF_LID);
        client = TestWhatsAppClient.create().withStore(store);
    }

    private static StanzaBuilder message(Jid from) {
        return new StanzaBuilder()
                .description("message")
                .attribute("id", "3EB0C0FFEE")
                .attribute("t", 1780000000)
                .attribute("type", "text")
                .attribute("from", from);
    }

    private void deliver(StanzaBuilder message) {
        deliver(message, true);
    }

    private void deliver(StanzaBuilder message, boolean displayEnabled) {
        var props = TestABPropsService.builder().build().set(ABProp.USERNAME_CONTACT_DISPLAY, displayEnabled);
        var handler = new MessageStreamHandler(client, inert(MessageService.class), inert(SnapshotRecoveryService.class),
                inert(WebAppStateService.class), inert(LidMigrationService.class), TestWamService.create(client),
                new AckSender(client), inert(MediaConnectionService.class), props, inert(TosService.class),
                inert(QuarantineService.class));
        handler.handle(message.build());
    }

    /** Returns a service whose methods do nothing and return {@code null} or {@code false}. */
    private static <T> T inert(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (_, method, _) -> method.getReturnType() == boolean.class ? false : null));
    }

    private LinkedWhatsAppStore store() {
        return client.store();
    }

    private Optional<String> username(Jid jid) {
        return store().contactStore().findContactByJid(jid).flatMap(Contact::username);
    }

    @Test
    @DisplayName("a one-to-one message stores the username of its sender")
    void chat() {
        store().contactStore().addNewContact(PEER_PN);
        deliver(message(PEER_LID).attribute("sender_pn", PEER_PN).attribute("username", "alice"));
        assertEquals(Optional.of("alice"), username(PEER_LID));
        assertEquals(Optional.of("alice"), username(PEER_PN));
    }

    @Test
    @DisplayName("a username is stored even when the display prop is off")
    void chatPropOff() {
        deliver(message(PEER_LID).attribute("username", "alice"), false);
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }

    @Test
    @DisplayName("a one-to-one message with a phone number and no username removes the stored one")
    void chatRemoval() {
        ContactUsernames.learn(store(), PEER_LID, null, "alice");
        deliver(message(PEER_LID).attribute("sender_pn", PEER_PN));
        assertEquals(Optional.empty(), username(PEER_LID));
    }

    @Test
    @DisplayName("a missing username keeps the stored one without a phone number or with the display prop off")
    void chatKept() {
        ContactUsernames.learn(store(), PEER_LID, null, "alice");
        deliver(message(PEER_LID));
        assertEquals(Optional.of("alice"), username(PEER_LID));
        deliver(message(PEER_LID).attribute("sender_pn", PEER_PN), false);
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }

    @Test
    @DisplayName("a message sent from another own device stores the username of its recipient")
    void ownMessage() {
        deliver(message(SELF_LID).attribute("recipient", PEER_LID).attribute("peer_recipient_username", "alice"));
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }

    @Test
    @DisplayName("a group message stores the username of the participant and never removes it")
    void group() {
        deliver(message(GROUP).attribute("participant", PEER_LID).attribute("participant_username", "alice"));
        assertEquals(Optional.of("alice"), username(PEER_LID));
        deliver(message(GROUP).attribute("participant", PEER_LID).attribute("participant_pn", PEER_PN));
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }

    @Test
    @DisplayName("a status stores the username of its author and removes a missing one")
    void status() {
        deliver(message(STATUS).attribute("participant", PEER_LID).attribute("username", "alice"));
        assertEquals(Optional.of("alice"), username(PEER_LID));
        deliver(message(STATUS).attribute("participant", PEER_LID).attribute("sender_pn", PEER_PN));
        assertEquals(Optional.empty(), username(PEER_LID));
    }

    @Test
    @DisplayName("a received broadcast stores the username of a LID participant and never removes it")
    void broadcast() {
        deliver(message(BROADCAST).attribute("participant", PEER_PN).attribute("participant_lid", PEER_LID)
                .attribute("participant_username", "alice"));
        assertEquals(Optional.of("alice"), username(PEER_LID));
        deliver(message(BROADCAST).attribute("participant", PEER_LID).attribute("sender_pn", PEER_PN));
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }

    @Test
    @DisplayName("a received broadcast without a LID stores nothing")
    void broadcastWithoutLid() {
        deliver(message(BROADCAST).attribute("participant", PEER_PN).attribute("participant_username", "alice"));
        assertEquals(Optional.empty(), username(PEER_PN));
    }

    @Test
    @DisplayName("a broadcast sent from another own device stores the username of every recipient")
    void ownBroadcast() {
        Stanza recipient = new StanzaBuilder()
                .description("to")
                .attribute("jid", PEER_PN)
                .attribute("peer_recipient_lid", PEER_LID)
                .attribute("peer_recipient_username", "alice")
                .build();
        deliver(message(BROADCAST)
                .attribute("participant", SELF_PN)
                .content(new StanzaBuilder().description("participants").content(recipient).build()));
        assertEquals(Optional.of("alice"), username(PEER_LID));
    }
}
