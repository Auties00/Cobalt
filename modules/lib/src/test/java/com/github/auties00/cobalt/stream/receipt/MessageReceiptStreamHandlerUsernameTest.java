package com.github.auties00.cobalt.stream.receipt;

import com.github.auties00.cobalt.ack.AckSender;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.wam.TestWamService;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks that {@link MessageReceiptStreamHandler} keeps the {@code participant_username} a status receipt carries
 * for a LID participant, as {@code WAWebHandleStatusReceipt} does, and ignores it on other receipts.
 */
@DisplayName("MessageReceiptStreamHandler participant_username")
class MessageReceiptStreamHandlerUsernameTest {
    private static final Jid SELF_PN = Jid.of("393495089819@s.whatsapp.net");
    private static final Jid PARTICIPANT_LID = Jid.of("123456789012345@lid");

    private static TestWhatsAppClient client() throws IOException {
        var store = LinkedWhatsAppStoreFactory.temporary()
                .create(LinkedWhatsAppClientType.WEB, Long.parseLong(SELF_PN.user()));
        store.accountStore().setJid(SELF_PN);
        return TestWhatsAppClient.create().withStore(store);
    }

    private static void deliver(TestWhatsAppClient client, String from) {
        var handler = new MessageReceiptStreamHandler(client, null, TestWamService.create(client), new AckSender(client));
        var receipt = new StanzaBuilder()
                .description("receipt")
                .attribute("id", "3EB0C0FFEE")
                .attribute("from", from)
                .attribute("participant", PARTICIPANT_LID)
                .attribute("participant_username", "alice")
                .attribute("type", "read")
                .attribute("t", 1780000000)
                .build();
        handler.handle(receipt);
    }

    private static Optional<String> username(TestWhatsAppClient client) {
        return client.store().contactStore().findContactByJid(PARTICIPANT_LID).flatMap(Contact::username);
    }

    @Test
    @DisplayName("a status receipt from a LID participant stores its username")
    void statusReceipt() throws IOException {
        var client = client();
        deliver(client, "status@broadcast");
        assertEquals(Optional.of("alice"), username(client));
    }

    @Test
    @DisplayName("a group receipt leaves the contact untouched")
    void groupReceipt() throws IOException {
        var client = client();
        deliver(client, "120363000000000000@g.us");
        assertEquals(Optional.empty(), username(client));
    }
}
