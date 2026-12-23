package com.github.auties00.cobalt.client.linked;

import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.util.GroupUsernames;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupMetadata;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupParticipant;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupParticipantBuilder;
import com.github.auties00.cobalt.wire.linked.chat.group.GroupParticipantSpec;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import com.github.auties00.cobalt.wire.stanza.mex.json.group.FetchGroupInfoIncludBotsMexResponse;
import com.github.auties00.cobalt.wire.stanza.mex.json.group.FetchGroupInfoMexResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("group metadata usernames")
class GroupMetadataUsernameTest {
    private static final Jid SELF = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid ALICE = Jid.of("111111111111111@lid");
    private static final Jid BOB = Jid.of("222222222222222@lid");
    private static final Jid CAROL = Jid.of("333333333333333@lid");
    private static final Jid DAVE = Jid.of("444444444444444@lid");
    private static final Jid DAVE_PN = Jid.of("15550004444@s.whatsapp.net");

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

    private void assertLearned() {
        assertEquals(Optional.of("alice"), username(ALICE));
        assertEquals(Optional.of("bob"), username(BOB));
        assertEquals(Optional.of("carol"), username(CAROL));
        assertEquals(Optional.of("dave"), username(DAVE));
        assertEquals(Optional.of("dave"), username(DAVE_PN));
    }

    private static Stanza participant() {
        return new StanzaBuilder().description("participant")
                .attribute("jid", DAVE)
                .attribute("phone_number", DAVE_PN)
                .attribute("username", "dave")
                .build();
    }

    @Test
    @DisplayName("a group stanza teaches the usernames of everyone it names")
    void stanza() {
        var description = new StanzaBuilder().description("description")
                .attribute("id", "1")
                .attribute("participant", CAROL)
                .attribute("participant_username", "carol")
                .build();
        GroupUsernames.learnGroup(store, new StanzaBuilder().description("group")
                .attribute("id", "120363000000000000")
                .attribute("creator", ALICE)
                .attribute("creator_username", "alice")
                .attribute("s_o", BOB)
                .attribute("s_o_username", "bob")
                .content(description, participant())
                .build());
        assertLearned();
    }

    @Test
    @DisplayName("a parsed participant exposes its username")
    void participantUsername() {
        assertEquals(Optional.of("dave"), LiveLinkedWhatsAppClient.parseMetadataParticipant(participant()).username());
    }

    @Test
    @DisplayName("the participant username survives serialization")
    void serialization() {
        var participant = new GroupParticipantBuilder().userJid(DAVE).username("dave").build();
        var decoded = GroupParticipantSpec.decode(GroupParticipantSpec.encode(participant));
        assertEquals(Optional.of("dave"), decoded.username());
    }

    @Test
    @DisplayName("a group info response teaches the usernames of everyone it names")
    void groupInfo() {
        var response = FetchGroupInfoMexResponse.of(reply("node")).orElseThrow();
        assertExposed(LiveLinkedWhatsAppClient.mapFetchGroupInfoToMetadata(store, response));
        assertLearned();
    }

    @Test
    @DisplayName("a group info response with bots teaches the usernames of everyone it names")
    void groupInfoWithBots() {
        var response = FetchGroupInfoIncludBotsMexResponse.of(reply("participant")).orElseThrow();
        assertExposed(LiveLinkedWhatsAppClient.mapFetchGroupInfoIncludeBotsToMetadata(store, response));
        assertLearned();
    }

    private static void assertExposed(GroupMetadata metadata) {
        assertEquals(Optional.of("dave"), metadata.participants().stream().findFirst().flatMap(GroupParticipant::username));
    }

    private static Stanza reply(String memberKey) {
        var json = """
                {"data":{"xwa2_group_query_by_id":{
                  "id":"120363000000000000@g.us",
                  "creator":{"id":"%s","username_info":{"username":"alice"}},
                  "subject":{"value":"group","creator":{"id":"%s","username_info":{"username":"bob"}}},
                  "description":{"id":"1","value":"text","creator":{"id":"%s","username_info":{"username":"carol"}}},
                  "participants":{"edges":[{"role":"MEMBER","%s":{"id":"%s","pn":"%s","username_info":{"username":"dave"}}}]}
                }}}
                """.formatted(ALICE, BOB, CAROL, memberKey, DAVE, DAVE_PN);
        return new StanzaBuilder()
                .description("iq")
                .content(new StanzaBuilder().description("result").content(json).build())
                .build();
    }
}
