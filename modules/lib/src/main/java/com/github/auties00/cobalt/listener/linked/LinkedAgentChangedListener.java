package com.github.auties00.cobalt.listener.linked;

import com.github.auties00.cobalt.client.linked.BusinessAgent;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClient;

import java.util.Optional;

/**
 * Observes changes to WhatsApp Business agents.
 */
@FunctionalInterface
public interface LinkedAgentChangedListener extends LinkedBusinessActionListener {
    /**
     * Reports a change after the local business store has been updated.
     *
     * @param whatsapp the client emitting the event
     * @param agentId the changed agent identifier
     * @param agent the current agent, or empty on removal
     */
    void onAgentChanged(LinkedWhatsAppClient whatsapp, String agentId, Optional<BusinessAgent> agent);
}
