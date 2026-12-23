package com.github.auties00.cobalt.client.linked;

import com.github.auties00.cobalt.exception.linked.WhatsAppUsernameChangeException;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.wire.stanza.mex.MexError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("username change errors")
class UsernameChangeErrorTest {
    private static Stanza reply(String json) {
        return new StanzaBuilder()
                .description("iq")
                .attribute("type", "result")
                .content(new StanzaBuilder().description("result").content(json).build())
                .build();
    }

    private static Stanza refusal(int code) {
        return reply("""
                {"data":null,"errors":[{"message":"refused","extensions":{"error_code":%d,"severity":"CRITICAL"}}]}
                """.formatted(code));
    }

    @ParameterizedTest
    @CsvSource({"40601,NotAvailable", "40602,ChangeLimitReached", "40603,ChangeBlocked"})
    @DisplayName("each username error code has its own exception")
    void typed(int code, String type) {
        var exception = assertThrows(WhatsAppUsernameChangeException.class,
                () -> LiveLinkedWhatsAppClient.isUsernameChanged(refusal(code)));
        assertEquals(type, exception.getClass().getSimpleName());
        assertEquals(code, exception.errorCode());
    }

    @Test
    @DisplayName("a username error code on the reply itself is typed too")
    void iqError() {
        var reply = new StanzaBuilder()
                .description("iq")
                .attribute("type", "error")
                .content(new StanzaBuilder().description("error").attribute("code", 40603).attribute("text", "refused").build())
                .build();
        assertThrows(WhatsAppUsernameChangeException.ChangeBlocked.class,
                () -> LiveLinkedWhatsAppClient.isUsernameChanged(reply));
    }

    @Test
    @DisplayName("other failures are reported as not changed")
    void otherError() {
        assertFalse(LiveLinkedWhatsAppClient.isUsernameChanged(refusal(500)));
        assertFalse(LiveLinkedWhatsAppClient.isUsernameChanged(reply("{\"data\":{\"xwa2_username_set\":{\"result\":\"INVALID\"}}}")));
    }

    @Test
    @DisplayName("a successful reply is reported as changed")
    void success() {
        assertTrue(LiveLinkedWhatsAppClient.isUsernameChanged(reply("{\"data\":{\"xwa2_username_set\":{\"result\":\"SUCCESS\"}}}")));
    }

    @Test
    @DisplayName("the summary error wins, then the first coded one, then the first")
    void selection() {
        assertEquals(Optional.of(new MexError(40602, "summary")), MexError.of(reply("""
                {"errors":[{"message":"a","extensions":{"error_code":400}},{"message":"summary","extensions":{"error_code":40602,"is_summary":true}}]}
                """)));
        assertEquals(Optional.of(new MexError(400, "coded")), MexError.of(reply("""
                {"errors":[{"message":"a"},{"message":"coded","extensions":{"error_code":"400"}}]}
                """)));
        assertEquals(Optional.of(new MexError(500, "a")), MexError.of(reply("""
                {"errors":[{"message":"a"}]}
                """)));
        assertEquals(Optional.empty(), MexError.of(reply("{\"data\":{}}")));
        assertEquals(Optional.empty(), MexError.of(reply("{\"errors\":[]}")));
    }
}
