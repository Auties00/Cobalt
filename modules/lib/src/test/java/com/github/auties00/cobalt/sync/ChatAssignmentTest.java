package com.github.auties00.cobalt.sync;

import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.device.DeviceFixtures;
import com.github.auties00.cobalt.listener.linked.LinkedAgentChangedListener;
import com.github.auties00.cobalt.listener.linked.LinkedChatAssignmentChangedListener;
import com.github.auties00.cobalt.sync.crypto.DecryptedMutation;
import com.github.auties00.cobalt.sync.factory.ChatAssignmentMutationFactory;
import com.github.auties00.cobalt.sync.handler.AgentActionHandler;
import com.github.auties00.cobalt.sync.handler.ChatAssignmentHandler;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.sync.SyncPatchType;
import com.github.auties00.cobalt.wire.linked.sync.action.SyncActionValue;
import com.github.auties00.cobalt.wire.linked.sync.action.SyncActionValueBuilder;
import com.github.auties00.cobalt.wire.linked.sync.action.chat.ChatAssignmentAction;
import com.github.auties00.cobalt.wire.linked.sync.action.chat.ChatAssignmentActionBuilder;
import com.github.auties00.cobalt.wire.linked.sync.action.chat.ChatAssignmentActionSpec;
import com.github.auties00.cobalt.wire.linked.sync.action.device.AgentActionBuilder;
import com.github.auties00.cobalt.wire.linked.sync.data.SyncdOperation;
import com.github.auties00.cobalt.wire.linked.sync.mutation.MutationApplicationResult;
import com.github.auties00.cobalt.wire.linked.sync.mutation.OrphanMutationEntryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ChatAssignmentTest {
    private final Jid pn = Jid.of("chat@s.whatsapp.net");
    private final Jid lid = Jid.of("chat@lid");
    private final TestWhatsAppClient client = TestWhatsAppClient.create()
            .withStore(DeviceFixtures.temporaryStore(Jid.of("0@s.whatsapp.net"), null));
    private final AgentActionHandler agents = new AgentActionHandler();
    private final ChatAssignmentHandler assignments = new ChatAssignmentHandler();
    private final String index = "[\"agentChatAssignment\",\"chat@lid\"]";

    ChatAssignmentTest() {
        client.store().accountStore().setName("Business");
        client.store().contactStore().registerLidMapping(pn, lid);
        client.store().chatStore().addNewChat(pn);
    }

    private DecryptedMutation.Trusted mutation(String key, SyncActionValue value, SyncdOperation operation) {
        return new DecryptedMutation.Trusted(key, value, operation, Instant.EPOCH, 7);
    }

    private void agent(String id, Integer device, boolean deleted) {
        var value = new SyncActionValueBuilder().agentAction(new AgentActionBuilder()
                .name("Agent").deviceID(device).isDeleted(deleted).build()).build();
        assertEquals(MutationApplicationResult.success(), agents.applyMutation(client,
                mutation("[\"deviceAgent\",\"" + id + "\"]", value, SyncdOperation.SET)));
    }

    private void assign(String id) {
        var value = new SyncActionValueBuilder().chatAssignment(new ChatAssignmentActionBuilder()
                .deviceAgentID(id).build()).build();
        var expected = id != null && !id.isEmpty() && client.findAgent(id).isEmpty()
                ? MutationApplicationResult.orphan(id, "Agent")
                : MutationApplicationResult.success();
        assertEquals(expected, assignments.applyMutation(client, mutation(index, value, SyncdOperation.SET)));
    }

    @Test
    @DisplayName("Agent updates distinguish a soft deletion from a REMOVE")
    void roster() throws InterruptedException {
        var updates = new LinkedBlockingQueue<Boolean>();
        client.store().addListener((LinkedAgentChangedListener) (source, id, value) -> updates.add(value.isPresent()));
        agent("a", 0, false);
        assertEquals(true, updates.poll(2, TimeUnit.SECONDS));
        assertTrue(client.agents().getFirst().currentDevice());
        assertEquals("Business", client.agents().getFirst().name());
        agent("a", null, true);
        assertEquals(true, updates.poll(2, TimeUnit.SECONDS));
        assertTrue(client.agents().getFirst().deleted());
        assertEquals(-1, client.agents().getFirst().deviceId());
        agents.applyMutation(client, mutation("[\"deviceAgent\",\"a\"]", null, SyncdOperation.REMOVE));
        assertEquals(false, updates.poll(2, TimeUnit.SECONDS));
        assertTrue(client.agents().isEmpty());
    }

    @Test
    @DisplayName("Late agents resolve only the latest assignment and lookups accept both addresses")
    void lifecycle() throws InterruptedException {
        var updates = new LinkedBlockingQueue<String>();
        client.store().addListener((LinkedChatAssignmentChangedListener) (source, chat, value) ->
                updates.add(value.map(agent -> agent.id()).orElse("")));
        assign("stale");
        assign("a");
        agent("stale", null, false);
        assertTrue(client.findChatAgent(pn).isEmpty());
        agent("a", 1, false);
        assertEquals("a", updates.poll(2, TimeUnit.SECONDS));
        assertEquals("a", client.findChatAgent(lid).orElseThrow().id());
        assertEquals(List.of(pn), client.assignedChats("a"));
        agent("b", 2, false);
        assign("b");
        assertEquals("b", updates.poll(2, TimeUnit.SECONDS));
        assertTrue(client.assignedChats("a").isEmpty());
        assertEquals(MutationApplicationResult.unsupported(), assignments.applyMutation(client,
                mutation(index, null, SyncdOperation.REMOVE)));
        assertEquals(MutationApplicationResult.malformed(), assignments.applyMutation(client,
                mutation(index, null, SyncdOperation.SET)));
        assertEquals(MutationApplicationResult.malformed(), agents.applyMutation(client,
                mutation("[\"deviceAgent\",\"a\"]", null, SyncdOperation.SET)));
        assertEquals("b", client.findChatAgent(pn).orElseThrow().id());
        assign("");
        assertEquals("", updates.poll(2, TimeUnit.SECONDS));
        assertTrue(client.findChatAgent(pn).isEmpty());
        assign("a");
        assign(null);
        assertTrue(client.findChatAgent(lid).isEmpty());
    }

    @Test
    @DisplayName("A new SET removes an older pending assignment under the alternate address")
    void superseded() {
        var pending = new OrphanMutationEntryBuilder().index(index).actionVersion(7).operation(SyncdOperation.SET)
                .timestamp(Instant.EPOCH).modelId("old").modelType("Agent")
                .value(new SyncActionValueBuilder().chatAssignment(new ChatAssignmentActionBuilder().deviceAgentID("old").build()).build())
                .build();
        client.store().syncStore().addOrphanMutation(SyncPatchType.REGULAR, pending);
        ChatAssignmentHandler.removeSuperseded(client, "[\"agentChatAssignment\",\"chat@s.whatsapp.net\"]");
        assertTrue(client.store().syncStore().findOrphanMutations(SyncPatchType.REGULAR).isEmpty());
    }

    @Test
    @DisplayName("Both outbound mutations use regular v7 SET and serialize the empty unassignment field")
    void outbound() {
        assertEquals(SyncPatchType.REGULAR, assignments.collectionName());
        assertEquals(SyncPatchType.REGULAR, agents.collectionName());
        assertEquals(7, agents.version());
        for (var id : List.of("a", "")) {
            var mutation = new ChatAssignmentMutationFactory().createChatAssignmentMutation(lid, id, Instant.EPOCH).mutation();
            assertEquals(index, mutation.index());
            assertEquals(7, mutation.actionVersion());
            assertEquals(SyncdOperation.SET, mutation.operation());
            var action = assertInstanceOf(ChatAssignmentAction.class, mutation.value().orElseThrow().action().orElseThrow());
            assertArrayEquals(id.isEmpty() ? new byte[]{10, 0} : new byte[]{10, 1, 'a'}, ChatAssignmentActionSpec.encode(action));
        }
    }

    @Test
    @DisplayName("The newest alias wins in both orders")
    void lateAssignment() {
        late(false);
    }

    @Test
    @DisplayName("A clear before contact sync wins in both orders")
    void lateClear() {
        late(true);
    }

    private void late(boolean clear) {
        agent("old", 1, false);
        agent("new", 2, false);
        for (boolean reverse : List.of(false, true)) {
            var phone = Jid.of("other" + reverse + "@s.whatsapp.net");
            var local = Jid.of("other" + reverse + "@lid");
            client.store().chatStore().addNewChat(phone);
            client.store().chatStore().addNewChat(local);
            var last = reverse ? phone : local;
            ChatAssignmentHandler.updateAssignment(client, reverse ? local : phone, "old");
            ChatAssignmentHandler.updateAssignment(client, last, clear ? "" : "new");
            client.store().contactStore().registerLidMapping(phone, local);
            for (var key : List.of(phone, local)) {
                assertEquals(clear ? "" : "new", client.findChatAgent(key).map(a -> a.id()).orElse(""));
            }
            assertTrue(client.assignedChats("old").isEmpty());
            assertEquals(!clear, client.assignedChats("new").contains(last));
        }
    }

    @Test
    @DisplayName("Assignment listeners preserve the sealed listener cases")
    void listenerCases() {
        assertFalse(List.of(com.github.auties00.cobalt.listener.linked.LinkedListener.class.getPermittedSubclasses())
                .contains(LinkedAgentChangedListener.class));
    }

    @Test
    @DisplayName("The persistent store restores assignments and clears with the regular cursor")
    void restart(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var factory = new com.github.auties00.cobalt.store.linked.protobuf.persistent.PersistentLinkedWhatsAppStoreFactory(directory);
        var type = com.github.auties00.cobalt.client.linked.LinkedWhatsAppClientType.WEB;
        var id = java.util.UUID.randomUUID();
        var original = factory.create(type, id);
        original.accountStore().setClientVersion(new com.github.auties00.cobalt.wire.linked.device.pairing.ClientAppVersion(1));
        var close = original.getClass().getDeclaredMethod("close");
        close.setAccessible(true);
        client.withStore(original);
        var other = Jid.of("other@lid");
        try {
            original.chatStore().addNewChat(lid);
            agent("a", 1, false);
            assign("a");
            ChatAssignmentHandler.updateAssignment(client, pn, "");
            ChatAssignmentHandler.updateAssignment(client, other, "a");
            original.syncStore().updateWebAppStateVersion(SyncPatchType.REGULAR, 7, new byte[128]);
            original.save();
            original.await();
        } finally {
            close.invoke(original);
        }
        var restored = factory.load(type, id).orElseThrow();
        try {
            client.withStore(restored);
            assertEquals(7L, restored.syncStore().findWebAppState(SyncPatchType.REGULAR).version());
            assertEquals("a", client.agents().getFirst().id());
            assertEquals("a", client.findChatAgent(other).orElseThrow().id());
            restored.contactStore().registerLidMapping(pn, lid);
            assertTrue(client.findChatAgent(lid).isEmpty());
            assertEquals(List.of(other), client.assignedChats("a"));
        } finally {
            close.invoke(restored);
        }
    }
}
