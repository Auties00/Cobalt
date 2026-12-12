package com.github.auties00.cobalt.sync.handler;

import com.alibaba.fastjson2.JSON;
import com.github.auties00.cobalt.listener.linked.LinkedChatAssignmentChangedListener;
import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClient;
import com.github.auties00.cobalt.telemetry.log.Log;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.wire.linked.chat.ChatAssignmentBuilder;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.sync.mutation.MutationApplicationResult;
import com.github.auties00.cobalt.wire.linked.sync.SyncPatchType;
import com.github.auties00.cobalt.wire.linked.sync.action.chat.ChatAssignmentAction;
import com.github.auties00.cobalt.wire.linked.sync.data.SyncdOperation;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppBusinessStore;
import com.github.auties00.cobalt.sync.crypto.DecryptedMutation;

import java.lang.System.Logger.Level;

/**
 * Routes a business chat to a specific agent in response to {@code agentChatAssignment} sync mutations.
 *
 * <p>This handler drives the Business inbox agent-routing surface where a
 * single chat is assigned to (or unassigned from) a named agent. When the
 * assignment changes on another device, the server replays it here and the
 * result becomes observable through
 * {@link LinkedWhatsAppBusinessStore#findChatAssignment(Jid)}.
 *
 * @implNote
 * This implementation collapses WA Web's per-batch
 * {@code bulkCreateOrMerge} / {@code bulkRemove} /
 * {@code processChatAssignments} pipeline into per-mutation read-modify-write
 * operations on the typed quintet keyed by chat JID. WA Web's
 * downstream side effects (system-message creation,
 * {@code triggerChatAssignmentNotification}, and
 * {@code checkOrphanChatAssignments}) are intentionally omitted
 * because Cobalt has no UI notification or system-message pipeline
 * here.
 */
@WhatsAppWebModule(moduleName = "WAWebChatAssignmentSync")
public final class ChatAssignmentHandler implements WebAppStateActionHandler {
    /**
     * The logger for {@link ChatAssignmentHandler}.
     */
    private static final System.Logger LOGGER = Log.get(ChatAssignmentHandler.class);

    /**
     * Constructs the singleton chat-assignment handler.
     *
     * <p>The sync handler registry instantiates this once during client
     * bootstrap.
     */
    @WhatsAppWebExport(moduleName = "WAWebChatAssignmentSync", exports = "default", adaptation = WhatsAppAdaptation.ADAPTED)
    public ChatAssignmentHandler() {

    }

    @Override
    @WhatsAppWebExport(moduleName = "WAWebChatAssignmentSync", exports = "getAction", adaptation = WhatsAppAdaptation.DIRECT)
    public String actionName() {
        return ChatAssignmentAction.ACTION_NAME;
    }

    @Override
    @WhatsAppWebExport(moduleName = "WAWebChatAssignmentSync", exports = "collectionName", adaptation = WhatsAppAdaptation.DIRECT)
    public SyncPatchType collectionName() {
        return ChatAssignmentAction.COLLECTION_NAME;
    }

    @Override
    @WhatsAppWebExport(moduleName = "WAWebChatAssignmentSync", exports = "getVersion", adaptation = WhatsAppAdaptation.DIRECT)
    public int version() {
        return ChatAssignmentAction.ACTION_VERSION;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Validates the JSON index {@code ["agentChatAssignment", chatJid]} and
     * the {@link ChatAssignmentAction#deviceAgentID()} payload. The business store
     * holds the latest assignment even while its agent is unknown, so a later
     * reassignment or unassignment supersedes the pending value. A missing chat
     * still uses the chat orphan queue.
     */
    @Override
    @WhatsAppWebExport(moduleName = "WAWebChatAssignmentSync", exports = "applyMutations", adaptation = WhatsAppAdaptation.ADAPTED)
    public MutationApplicationResult applyMutation(LinkedWhatsAppClient client, DecryptedMutation.Trusted mutation) {
        try {
            var indexArray = JSON.parseArray(mutation.index());
            if (indexArray.size() <= 1) {
                if (Log.WARNING) LOGGER.log(Level.WARNING, "chat assignment mutation malformed: index size={0}", indexArray.size());
                return SyncdIndexUtils.malformedActionIndex(collectionName().name(), actionName());
            }
            var chatJidString = indexArray.getString(1);
            if (chatJidString == null || chatJidString.isEmpty()) {
                if (Log.WARNING) LOGGER.log(Level.WARNING, "chat assignment mutation malformed: missing chat jid");
                return SyncdIndexUtils.malformedActionIndex(collectionName().name(), actionName());
            }

            if (mutation.operation() != SyncdOperation.SET) {
                if (Log.DEBUG) LOGGER.log(Level.DEBUG, "chat assignment mutation unsupported: operation={0}", mutation.operation());
                return MutationApplicationResult.unsupported();
            }

            if (!(mutation.value().flatMap(sav -> sav.action()).orElse(null) instanceof ChatAssignmentAction action)) {
                if (Log.WARNING) LOGGER.log(Level.WARNING, "chat assignment mutation malformed: missing action value");
                return SyncdIndexUtils.malformedActionValue(collectionName().name());
            }

            var agentId = action.deviceAgentID().orElse("");
            var chatJid = Jid.of(chatJidString);
            var chat = client.store().chatStore().findChatByJid(chatJid);
            if (chat.isEmpty()) {
                if (Log.DEBUG) LOGGER.log(Level.DEBUG, "chat assignment mutation orphaned: chat not found {0}", chatJid);
                return MutationApplicationResult.orphan(chatJidString, "Chat");
            }

            updateAssignment(client, chat.get().toJid(), agentId);
            if (!agentId.isEmpty() && client.store().businessStore().findAgentState(agentId).isEmpty()) {
                return MutationApplicationResult.orphan(agentId, "Agent");
            }
            return MutationApplicationResult.success();
        } catch (Exception e) {
            if (Log.WARNING) LOGGER.log(Level.WARNING, "chat assignment mutation failed", e);
            return MutationApplicationResult.failed();
        }
    }

    /**
     * Removes earlier queued assignments superseded by a SET for either chat address.
     *
     * @param client the linked client
     * @param index the accepted mutation index
     */
    public static void removeSuperseded(LinkedWhatsAppClient client, String index) {
        var sync = client.store().syncStore();
        var collection = ChatAssignmentAction.COLLECTION_NAME;
        var pending = sync.findOrphanMutations(collection);
        if (pending.isEmpty()) {
            return;
        }
        var jid = Jid.of(JSON.parseArray(index).getString(1));
        var otherIndex = java.util.Optional.ofNullable(alternate(client, jid.withoutData())).map(other -> JSON.toJSONString(java.util.List.of(ChatAssignmentAction.ACTION_NAME, other.toString())));
        var superseded = pending.stream()
                .filter(orphan -> index.equals(orphan.index()) || otherIndex.filter(orphan.index()::equals).isPresent())
                .toList();
        if (!superseded.isEmpty()) {
            sync.removeOrphanMutations(collection, superseded);
        }
    }

    /**
     * Applies a synced or locally acknowledged assignment to the business store.
     *
     * @param client the linked client
     * @param chat the resolved chat address
     * @param agentId the agent identifier, or empty to clear
     */
    public static void updateAssignment(LinkedWhatsAppClient client, Jid chat, String agentId) {
        var business = client.store().businessStore();
        chat = chat.withoutData();
        var existing = business.findChatAssignment(latest(client, chat));
        business.recordAssignmentChange(chat);
        var other = alternate(client, chat);
        if (other != null) {
            business.removeChatAssignment(other);
        }
        if (agentId.isEmpty()) {
            business.removeChatAssignment(chat);
            if (existing.isPresent()) {
                notifyAssignment(client, chat);
            }
        } else {
            business.putChatAssignment(new ChatAssignmentBuilder()
                    .chatJid(chat)
                    .agentId(agentId)
                    .opened(existing.isPresent() && existing.get().opened())
                    .build());
            if (business.findAgentState(agentId).isPresent()
                    && existing.flatMap(value -> value.agentId()).filter(agentId::equals).isEmpty()) {
                notifyAssignment(client, chat);
            }
        }
    }

    /**
     * Delivers the resolved assignment snapshot to interested listeners.
     *
     * @param client the linked client
     * @param chat the resolved chat address
     */
    static void notifyAssignment(LinkedWhatsAppClient client, Jid chat) {
        var agent = client.findChatAgent(chat);
        if (agent.isEmpty() && ROUND.isBound()) {
            ROUND.get().chats.remove(chat);
            ROUND.get().chats.remove(alternate(client, chat));
        }
        for (var listener : client.store().listeners()) {
            if (listener instanceof LinkedChatAssignmentChangedListener typed) {
                Thread.startVirtualThread(() -> typed.onChatAssignmentChanged(client, chat, agent));
            }
        }
    }

    /**
     * Resolves an alternate address without letting unavailable contacts block delivery.
     *
     * @param client the linked client
     * @param chat the normalized address
     * @return the alternate address or null
     */
    private static Jid alternate(LinkedWhatsAppClient client, Jid chat) {
        try {
            var contacts = client.store().contactStore();
            return (chat.hasLidServer() ? contacts.findPhoneByLid(chat) : contacts.findLidByPhone(chat))
                    .map(Jid::withoutData).orElse(null);
        } catch (RuntimeException failure) {
            if (Log.WARNING) LOGGER.log(Level.WARNING, "Cannot resolve assignment alias", failure);
            return null;
        }
    }

    /**
     * Resolves the newest write across both addresses, including clears.
     *
     * @param client the linked client
     * @param address the requested address
     * @return the address of the latest change
     */
    public static Jid latest(LinkedWhatsAppClient client, Jid address) {
        var chat = address.withoutData();
        var other = alternate(client, chat);
        var business = client.store().businessStore();
        if (other != null && (business.assignmentOrder(other) > business.assignmentOrder(chat)
                || (business.assignmentOrder(chat) == 0 && business.findChatAssignment(chat).isEmpty()
                && business.findChatAssignment(other).isPresent()))) {
            return other;
        }
        return chat;
    }

    /**
     * Implicit removals pending the last page of a synchronous collection round.
     */
    private static final ScopedValue<Removed> ROUND = ScopedValue.newInstance();

    /**
     * Records potentially missing after an accepted snapshot.
     */
    private static final class Removed {
        /**
         * Previous agent identifiers.
         */
        private final java.util.Set<String> agents = new java.util.HashSet<>();
        /**
         * Previous chat addresses.
         */
        private final java.util.Set<Jid> chats = new java.util.HashSet<>();
    }

    /**
     * Delivers implicit removals once all saved pages have been applied.
     *
     * @param client the linked client
     * @param pages the synchronous work for this round
     * @param <T> the result type
     * @return the result of the sync
     */
    public static <T> T round(LinkedWhatsAppClient client, java.util.function.Supplier<T> pages) {
        var removed = new Removed();
        try {
            return ScopedValue.where(ROUND, removed).call(pages::get);
        } finally {
            var business = client.store().businessStore();
            removed.agents.stream().filter(id -> business.findAgentState(id).isEmpty())
                    .forEach(id -> AgentActionHandler.notifyAgent(client, id));
            removed.chats.stream().map(chat -> latest(client, chat)).distinct()
                    .filter(chat -> business.findChatAssignment(chat).isEmpty())
                    .forEach(chat -> notifyAssignment(client, chat));
        }
    }

    /**
     * Marks a removal already emitted by the normal agent handler.
     *
     * @param id the removed identifier
     */
    static void reported(String id) {
        if (ROUND.isBound()) {
            ROUND.get().agents.remove(id);
        }
    }

    /**
     * Resets the directory after snapshot verification, retaining prior keys for the final diff.
     *
     * @param client the linked client
     */
    public static void replace(LinkedWhatsAppClient client) {
        var business = client.store().businessStore();
        var removed = ROUND.get();
        business.agentStates().forEach(agent -> removed.agents.add(agent.agentId()));
        business.chatAssignments().forEach(chat -> removed.chats.add(latest(client, chat.chatJid())));
        business.clearAgentStates();
        business.clearChatAssignments();
        var sync = client.store().syncStore();
        var collection = ChatAssignmentAction.COLLECTION_NAME;
        var stale = sync.findOrphanMutations(collection).stream()
                .filter(entry -> entry.index().startsWith("[\"agentChatAssignment\""))
                .toList();
        if (!stale.isEmpty()) {
            sync.removeOrphanMutations(collection, stale);
        }
    }
}
