package com.github.auties00.cobalt.client.linked;

import com.github.auties00.cobalt.exception.linked.WhatsAppServerRuntimeException;
import com.github.auties00.cobalt.exception.linked.WhatsAppUsernameLookupException;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStoreFactory;
import com.github.auties00.cobalt.util.ContactUsernames;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.contact.Contact;
import com.github.auties00.cobalt.wire.linked.contact.UsernameResolution;
import com.github.auties00.cobalt.wire.stanza.mex.json.user.SetUsernameKeyMexRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("UsernameResolver")
class UsernameResolverTest {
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

    private UsernameResolution resolve(Stanza... users) {
        var usync = new StanzaBuilder()
                .description("usync")
                .content(new StanzaBuilder().description("list").content(users).build())
                .build();
        return resolveUsync(usync);
    }

    private UsernameResolution resolveUsync(Stanza usync) {
        var response = new StanzaBuilder()
                .description("iq")
                .attribute("type", "result")
                .content(usync)
                .build();
        return UsernameResolver.resolve(store, UsernameResolver.query("alice", null).parseResponse(response));
    }

    private static StanzaBuilder contact(String type) {
        return new StanzaBuilder().description("contact").attribute("type", type).attribute("username", "alice");
    }

    private static Stanza user(Jid jid, Stanza... children) {
        return new StanzaBuilder().description("user").attribute("jid", jid).content(children).build();
    }

    private static Stanza error(int code) {
        return new StanzaBuilder().description("error").attribute("code", code).attribute("text", "refused").build();
    }

    private Optional<String> username(Jid jid) {
        return store.contactStore().findContactByJid(jid).flatMap(Contact::username);
    }

    @Test
    @DisplayName("asks for the LID of the username and for its business profile")
    void request() {
        var usync = UsernameResolver.query("@alice", "AB12CD").toNode().build().getChild("usync").orElseThrow();
        assertTrue(usync.hasAttribute("mode", "query"));
        assertTrue(usync.hasAttribute("context", "interactive"));

        var query = usync.getChild("query").orElseThrow();
        assertTrue(query.getChild("contact").orElseThrow().hasAttribute("addressing_mode", "lid"));
        assertTrue(query.hasChild("business"));

        var user = usync.getChild("list").flatMap(list -> list.getChild("user")).orElseThrow();
        assertFalse(user.hasAttribute("jid"));
        var contact = user.getChild("contact").orElseThrow();
        assertTrue(contact.hasAttribute("username", "alice"));
        assertTrue(contact.hasAttribute("pin", "AB12CD"));
    }

    @Test
    @DisplayName("omits the pin when no key is given")
    void requestWithoutKey() {
        var usync = UsernameResolver.query("alice", null).toNode().build().getChild("usync").orElseThrow();
        var contact = usync.getChild("list")
                .flatMap(list -> list.getChild("user"))
                .flatMap(user -> user.getChild("contact"))
                .orElseThrow();
        assertFalse(contact.hasAttribute("pin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234", "123456", "AB12CD", "ABCDEF"})
    @DisplayName("accepts 4 digit and 6 character keys for lookups and for the own key")
    void validKeys(String key) {
        assertEquals(Optional.of(key), UsernameResolver.query("alice", key).users().getFirst().pin());
        assertTrue(new SetUsernameKeyMexRequest(key).toStanza().build().getChild("query")
                .flatMap(Stanza::toContentString)
                .orElseThrow()
                .contains("\"" + key + "\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "12345", "ABCD", "ab12cd", "AB12C!", "AB12CDE"})
    @DisplayName("rejects any other key without repeating it")
    void invalidKeys(String key) {
        var exception = assertThrows(IllegalArgumentException.class, () -> UsernameResolver.query("alice", key));
        assertEquals("The username key must be 4 digits or 6 uppercase letters and digits", exception.getMessage());
    }

    @Test
    @DisplayName("rejects a blank username")
    void blankUsername() {
        assertThrows(IllegalArgumentException.class, () -> UsernameResolver.query("@", null));
    }

    @Test
    @DisplayName("reports the LID of a found account and stores its username")
    void found() {
        assertEquals(new UsernameResolution.Found(LID, "alice"), resolve(user(LID, contact("in").build())));
        assertEquals(Optional.of("alice"), username(LID));
    }

    @Test
    @DisplayName("pairs a business phone number with the LID")
    void foundBusiness() {
        var business = new StanzaBuilder().description("business").attribute("pn_jid", PHONE).build();
        resolve(user(LID, contact("in").build(), business));
        assertEquals(Optional.of(PHONE), store.contactStore().findPhoneByLid(LID));
        assertEquals(Optional.of("alice"), username(PHONE));
    }

    @Test
    @DisplayName("removes a stored username the answer no longer carries")
    void foundWithoutUsername() {
        ContactUsernames.learn(store, LID, null, "old");
        var contact = new StanzaBuilder().description("contact").attribute("type", "in").build();
        assertEquals(new UsernameResolution.Found(LID, null), resolve(user(LID, contact)));
        assertEquals(Optional.empty(), username(LID));
    }

    @Test
    @DisplayName("reports a protected username when the entry has no address")
    void keyRequired() {
        var user = new StanzaBuilder().description("user").content(contact("in").build()).build();
        assertEquals(new UsernameResolution.KeyRequired("alice"), resolve(user));
        assertTrue(store.contactStore().contacts().stream().allMatch(entry -> entry.username().isEmpty()));
    }

    @Test
    @DisplayName("reports an unused username")
    void notFound() {
        assertEquals(new UsernameResolution.NotFound(), resolve());
        var user = new StanzaBuilder().description("user").content(contact("out").build()).build();
        assertEquals(new UsernameResolution.NotFound(), resolve(user));
    }

    @Test
    @DisplayName("maps the key attempt limits to typed exceptions")
    void rateLimits() {
        var requester = assertThrows(WhatsAppUsernameLookupException.RequesterRateLimited.class,
                () -> resolveUsync(protocolError(42901)));
        assertEquals(42901, requester.errorCode());
        var target = assertThrows(WhatsAppUsernameLookupException.TargetRateLimited.class,
                () -> resolveUsync(protocolError(42902)));
        assertEquals(42902, target.errorCode());
    }

    @Test
    @DisplayName("maps a limit reported on the user entry")
    void userRateLimit() {
        var contact = new StanzaBuilder().description("contact").content(error(42902)).build();
        var user = new StanzaBuilder().description("user").content(contact).build();
        assertThrows(WhatsAppUsernameLookupException.TargetRateLimited.class, () -> resolve(user));
    }

    @Test
    @DisplayName("maps a limit reported on the whole request")
    void requestRateLimit() {
        var response = new StanzaBuilder()
                .description("iq")
                .attribute("type", "error")
                .content(error(42901))
                .build();
        var result = UsernameResolver.query("alice", null).parseResponse(response);
        assertThrows(WhatsAppUsernameLookupException.RequesterRateLimited.class,
                () -> UsernameResolver.resolve(store, result));
    }

    @Test
    @DisplayName("reports other rejections as server failures")
    void otherError() {
        assertThrows(WhatsAppServerRuntimeException.class, () -> resolveUsync(protocolError(500)));
    }

    private static Stanza protocolError(int code) {
        var contact = new StanzaBuilder().description("contact").content(error(code)).build();
        return new StanzaBuilder()
                .description("usync")
                .content(new StanzaBuilder().description("result").content(contact).build(),
                        new StanzaBuilder().description("list").build())
                .build();
    }
}
