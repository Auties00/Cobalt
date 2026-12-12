package com.github.auties00.cobalt.listener.linked;

import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClient;
import com.github.auties00.cobalt.wire.linked.sync.action.SyncAction;

/**
 * Specializes the existing app-state listener branch for typed business callbacks.
 */
public interface LinkedBusinessActionListener extends LinkedWebAppStateActionListener {
    /**
     * {@inheritDoc}
     */
    @Override
    default void onWebAppStateAction(LinkedWhatsAppClient whatsapp, SyncAction action, String index) {
    }
}
