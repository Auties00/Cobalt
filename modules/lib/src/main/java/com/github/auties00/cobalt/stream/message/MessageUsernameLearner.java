package com.github.auties00.cobalt.stream.message;

import com.github.auties00.cobalt.message.receive.stanza.MessageReceiveStanza;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.util.ContactUsernames;
import com.github.auties00.cobalt.wire.core.jid.Jid;

/**
 * Stores the usernames an incoming message stanza carries for its sender and recipients.
 */
@WhatsAppWebModule(moduleName = "WAWebLearnUsernamesFromIncomingMsg")
final class MessageUsernameLearner {
    /**
     * Prevents instantiation.
     */
    private MessageUsernameLearner() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Applies the usernames of a message stanza to the stored contacts.
     *
     * <p>A one-to-one or status message from a LID that names the sender's phone number but no username means the
     * sender gave the username up, so the stored one is removed. Group and broadcast messages never remove a username.
     *
     * @implNote
     * This implementation stores a username whenever the server sends one, while WA Web ignores all of them until the
     * {@code username_contact_display} AB prop is on. The removal does follow the prop, because a missing username
     * says nothing about an account the server does not send usernames to.
     *
     * @param store         the store to update
     * @param stanza        the parsed message stanza
     * @param removeMissing whether a missing username may remove the stored one
     */
    @WhatsAppWebExport(moduleName = "WAWebLearnUsernamesFromIncomingMsg",
            exports = "collectUsernameInfoUpdatesFromIncomingMsg", adaptation = WhatsAppAdaptation.ADAPTED)
    static void learn(LinkedWhatsAppStore store, MessageReceiveStanza stanza, boolean removeMissing) {
        switch (stanza.messageType()) {
            case GROUP -> ContactUsernames.learn(store, stanza.senderJid(),
                    (stanza.senderJid().hasLidServer() ? stanza.participantPn() : stanza.participantLid()).orElse(null),
                    stanza.participantUsername().orElse(null));
            case PEER_BROADCAST -> {
                for (var participant : stanza.bclParticipants()) {
                    ContactUsernames.learn(store, participant.peerRecipientLid().orElse(participant.jid()),
                            participant.peerRecipientPn().orElse(null),
                            participant.peerRecipientUsername().orElse(null));
                }
            }
            case OTHER_BROADCAST -> stanza.participantLid()
                    .or(() -> stanza.participant().filter(Jid::hasLidServer))
                    .ifPresent(lid -> ContactUsernames.learn(store, lid,
                            stanza.participantPn().or(stanza::participant).orElse(null),
                            stanza.participantUsername().orElse(null)));
            case CHAT, PEER_CHAT, DIRECT_PEER_STATUS, OTHER_STATUS -> {
                learnSender(store, stanza, removeMissing);
                learnRecipient(store, stanza);
            }
        }
    }

    /**
     * Applies the username of the sender of a one-to-one or status message.
     *
     * @param store         the store to update
     * @param stanza        the parsed message stanza
     * @param removeMissing whether a missing username may remove the stored one
     */
    private static void learnSender(LinkedWhatsAppStore store, MessageReceiveStanza stanza, boolean removeMissing) {
        var sender = stanza.senderJid();
        var senderPn = stanza.senderPn().orElse(null);
        if (stanza.username().isPresent()) {
            ContactUsernames.learn(store, sender, senderPn != null ? senderPn : stanza.senderLid().orElse(null),
                    stanza.username().get());
        } else if (removeMissing && senderPn != null && sender.hasLidServer()) {
            ContactUsernames.forget(store, sender, senderPn);
        }
    }

    /**
     * Applies the username of the recipient of a message this account sent from another device.
     *
     * @param store  the store to update
     * @param stanza the parsed message stanza
     */
    private static void learnRecipient(LinkedWhatsAppStore store, MessageReceiveStanza stanza) {
        stanza.peerRecipientLid()
                .or(() -> stanza.recipient().or(stanza::recipientLid).filter(Jid::hasLidServer))
                .ifPresent(lid -> ContactUsernames.learn(store, lid, stanza.peerRecipientPn().orElse(null),
                        stanza.peerRecipientUsername().orElse(null)));
    }
}
