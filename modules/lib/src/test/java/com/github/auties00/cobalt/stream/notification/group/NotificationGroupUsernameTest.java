package com.github.auties00.cobalt.stream.notification.group;

import com.github.auties00.cobalt.ack.AckSender;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.wam.TestWamService;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupMetadataBuilder;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupParticipant;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("NotificationGroupStreamHandler usernames")
class NotificationGroupUsernameTest {
    private static final Jid SELF = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid GROUP = Jid.of("120363000000000000@g.us");
    private static final Jid ALICE = Jid.of("111111111111111@lid");
    private static final Jid ALICE_PN = Jid.of("15550001111@s.whatsapp.net");
    private static final Jid BOB = Jid.of("222222222222222@lid");
    private static final Jid CAROL = Jid.of("333333333333333@lid");

    private TestWhatsAppClient client;

    @BeforeEach
    void setUp() throws IOException {
        var store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF.user()));
        store.accountStore().setJid(SELF);
        client = TestWhatsAppClient.create().withStore(store);
    }

    private void deliver(StanzaBuilder notification) {
        new NotificationGroupStreamHandler(client, TestWamService.create(client), new AckSender(client))
                .handle(notification.build());
    }

    private static StanzaBuilder notification(Stanza action) {
        return new StanzaBuilder()
                .description("notification")
                .attribute("id", "1")
                .attribute("type", "w:gp2")
                .attribute("from", GROUP)
                .attribute("t", 1780000000)
                .content(action);
    }

    private static StanzaBuilder user(String description, Jid jid) {
        return new StanzaBuilder().description(description).attribute("jid", jid);
    }

    private void storeMetadata() {
        client.store().chatStore().addChatMetadata(new GroupMetadataBuilder()
                .jid(GROUP)
                .subject("group")
                .participants(new LinkedHashSet<>())
                .build());
    }

    private Optional<String> username(Jid jid) {
        return client.store().contactStore().findContactByJid(jid).flatMap(Contact::username);
    }

    private Optional<String> participantUsername(Jid jid) {
        return client.store().chatStore().findChatMetadata(GROUP).orElseThrow().participants().stream()
                .filter(participant -> participant.userJid().equals(jid))
                .findFirst()
                .flatMap(GroupParticipant::username);
    }

    @Test
    @DisplayName("an added participant and the author are learned without group metadata")
    void add() {
        client.store().contactStore().addNewContact(ALICE_PN);
        var participant = user("participant", ALICE)
                .attribute("phone_number", ALICE_PN)
                .attribute("username", "alice")
                .build();
        deliver(notification(new StanzaBuilder().description("add").content(participant).build())
                .attribute("participant", BOB)
                .attribute("participant_username", "bob"));
        assertEquals(Optional.of("alice"), username(ALICE));
        assertEquals(Optional.of("alice"), username(ALICE_PN));
        assertEquals(Optional.of("bob"), username(BOB));
    }

    @Test
    @DisplayName("the stored participant exposes its username and keeps it across a promotion")
    void participant() {
        storeMetadata();
        deliver(notification(new StanzaBuilder().description("add")
                .content(user("participant", ALICE).attribute("username", "alice").build())
                .build()));
        assertEquals(Optional.of("alice"), participantUsername(ALICE));
        deliver(notification(new StanzaBuilder().description("promote")
                .content(user("participant", ALICE).build())
                .build()));
        assertEquals(Optional.of("alice"), participantUsername(ALICE));
        assertEquals(Optional.of("alice"), username(ALICE));
    }

    @Test
    @DisplayName("a subject change teaches the username of the subject owner")
    void subject() {
        deliver(notification(new StanzaBuilder().description("subject")
                .attribute("subject", "new")
                .attribute("s_o", ALICE)
                .attribute("s_o_username", "alice")
                .build()));
        assertEquals(Optional.of("alice"), username(ALICE));
    }

    @Test
    @DisplayName("a new group teaches the usernames of its creator, subject owner and participants")
    void create() {
        var group = new StanzaBuilder().description("group")
                .attribute("id", GROUP.user())
                .attribute("subject", "new")
                .attribute("creator", ALICE)
                .attribute("creator_username", "alice")
                .attribute("s_o", BOB)
                .attribute("s_o_username", "bob")
                .content(user("participant", CAROL).attribute("username", "carol").build())
                .build();
        deliver(notification(new StanzaBuilder().description("create").content(group).build()));
        assertEquals(Optional.of("alice"), username(ALICE));
        assertEquals(Optional.of("bob"), username(BOB));
        assertEquals(Optional.of("carol"), username(CAROL));
    }

    @Test
    @DisplayName("a membership request teaches the username of the requester")
    void membershipRequest() {
        deliver(notification(new StanzaBuilder().description("created_membership_requests")
                .attribute("request_method", "invite_link")
                .content(user("requested_user", ALICE).attribute("username", "alice").build())
                .build()));
        assertEquals(Optional.of("alice"), username(ALICE));
    }

    @Test
    @DisplayName("a missing username keeps the stored one")
    void missing() {
        client.store().contactStore().addNewContact(ALICE).setUsername("alice");
        deliver(notification(new StanzaBuilder().description("add")
                .content(user("participant", ALICE).attribute("phone_number", ALICE_PN).build())
                .build()));
        assertEquals(Optional.of("alice"), username(ALICE));
    }
}
