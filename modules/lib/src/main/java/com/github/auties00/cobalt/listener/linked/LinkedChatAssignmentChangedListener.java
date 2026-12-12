package com.github.auties00.cobalt.listener.linked;

import com.github.auties00.cobalt.client.linked.BusinessAgent;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClient;
import com.github.auties00.cobalt.wire.core.jid.Jid;

import java.util.Optional;

/**
 * Observes changes to WhatsApp Business chat assignments.
 */
@FunctionalInterface
public interface LinkedChatAssignmentChangedListener extends LinkedBusinessActionListener {
    /**
     * Reports a change after the local business store has been updated.
     *
     * @param whatsapp the client emitting the event
     * @param chat the assigned or unassigned chat
     * @param agent the current agent, or empty on unassignment
     */
    void onChatAssignmentChanged(LinkedWhatsAppClient whatsapp, Jid chat, Optional<BusinessAgent> agent);
}
