package com.github.auties00.cobalt.util;

import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;

/**
 * Stores the usernames carried by group metadata and group notifications.
 *
 * <p>A group stanza names its members, its creator, and the last editors of its subject and description. Each of them
 * may carry a username next to the JID. A missing username says nothing here, so a stored one is never removed.
 */
@WhatsAppWebModule(moduleName = "WAWebLidMappingUsernameLearnUtils")
public final class GroupUsernames {
    /**
     * Prevents instantiation.
     */
    private GroupUsernames() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Stores the usernames of a {@code <group>} stanza.
     *
     * @param store the store to update
     * @param group the {@code <group>} stanza
     */
    @WhatsAppWebExport(moduleName = "WAWebLidMappingUsernameLearnUtils",
            exports = "processParsedGroupInfosForLidMappingAndUsernames", adaptation = WhatsAppAdaptation.ADAPTED)
    public static void learnGroup(LinkedWhatsAppStore store, Stanza group) {
        learnChildren(store, group, "participant");
        learn(store, group, "creator", "creator_pn", "creator_username");
        learn(store, group, "s_o", "s_o_pn", "s_o_username");
        group.getChild("description")
                .ifPresent(description -> learn(store, description, "participant", "participant_pn", "participant_username"));
    }

    /**
     * Stores the usernames of a group {@code <notification>} stanza.
     *
     * <p>These are the usernames of the author, of the participants and membership requesters named by each action, of
     * the author of a new subject, and of everyone named by a nested {@code <group>}.
     *
     * @param store        the store to update
     * @param notification the {@code <notification>} stanza
     */
    @WhatsAppWebExport(moduleName = "WAWebLidMappingUsernameLearnUtils",
            exports = "processParsedGroupNotificationForLidMappingAndUsernames", adaptation = WhatsAppAdaptation.ADAPTED)
    public static void learnNotification(LinkedWhatsAppStore store, Stanza notification) {
        learn(store, notification, "participant", "participant_pn", "participant_username");
        for (var action : notification.children()) {
            learnChildren(store, action, "participant");
            learnChildren(store, action, "requested_user");
            if (action.hasDescription("subject")) {
                learn(store, action, "s_o", "s_o_pn", "s_o_username");
            }
            action.streamChildren("group")
                    .forEach(group -> learnGroup(store, group));
        }
    }

    /**
     * Stores the username of every child that names a user.
     *
     * @param store       the store to update
     * @param parent      the stanza holding the children
     * @param description the description of the children to read
     */
    private static void learnChildren(LinkedWhatsAppStore store, Stanza parent, String description) {
        parent.streamChildren(description)
                .forEach(child -> learn(store, child, "jid", child.hasAttribute("lid") ? "lid" : "phone_number", "username"));
    }

    /**
     * Stores the username held by one set of attributes.
     *
     * @param store       the store to update
     * @param stanza      the stanza holding the attributes
     * @param userKey     the attribute naming the user
     * @param pairedKey   the attribute with the other address of the user
     * @param usernameKey the attribute with the username
     */
    private static void learn(LinkedWhatsAppStore store, Stanza stanza, String userKey, String pairedKey, String usernameKey) {
        var username = stanza.getAttributeAsString(usernameKey, null);
        if (username != null) {
            ContactUsernames.learn(store, stanza.getAttributeAsJid(userKey, null),
                    stanza.getAttributeAsJid(pairedKey, null), username);
        }
    }
}
